package fr.wapiticraft.settlers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.saveddata.SavedData;

/** Old bed registry plus physical grouping. The row, not each decorative spare bed, owns the capacity. */
final class SettlerBeds extends SavedData {
    private static final Factory<SettlerBeds> FACTORY=new Factory<>(SettlerBeds::new,SettlerBeds::load);
    private final Map<GlobalPos,UUID> beds=new HashMap<>();
    private final Map<GlobalPos,Direction> facings=new HashMap<>();
    private final Map<UUID,GlobalPos> claims=new HashMap<>();
    record SlotPair(BlockPos first,BlockPos second) {}
    private record Row(List<BlockPos> slots,boolean complete) {}

    static SettlerBeds get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,"wapiticraft_settlers_beds");
    }

    private static GlobalPos key(ServerLevel level,BlockPos head) {
        return GlobalPos.of(level.dimension(),head.immutable());
    }

    void add(ServerLevel level,BlockPos head,Direction facing) {
        var pos=key(level,head);
        if(!beds.containsKey(pos)) { beds.put(pos,null);setDirty(); }
        if(facings.put(pos,facing)!=facing) setDirty();
        reconcile(level,row(level,head));
    }

    void forget(ServerLevel level,BlockPos head) { forget(level,head,facings.get(key(level,head))); }

    void forget(ServerLevel level,BlockPos head,Direction facing) {
        var pos=key(level,head);
        CradleReservations.get(level).forget(level,head);
        if(!beds.containsKey(pos)) return;
        var former=beds.remove(pos);
        facings.remove(pos);
        if(former!=null) {
            claims.remove(former,pos);
            var other=SettlerCouples.get(level).partner(former);
            if(other!=null) release(other);
        }
        setDirty();
        if(facing!=null) {
            reconcile(level,row(level,head.relative(facing.getClockWise())));
            reconcile(level,row(level,head.relative(facing.getCounterClockWise())));
        }
    }

    private Direction facing(ServerLevel level,BlockPos head) {
        var pos=key(level,head);
        if(!level.hasChunkAt(head)) return facings.get(pos);
        var state=level.getBlockState(head);
        if(!state.is(Settlers.BED.get())||state.getValue(SettlerBed.PART)!=BedPart.HEAD) return null;
        var current=state.getValue(SettlerBed.FACING);
        if(!beds.containsKey(pos)) { beds.put(pos,null);setDirty(); }
        if(facings.put(pos,current)!=current) setDirty();
        return current;
    }

    private Row row(ServerLevel level,BlockPos head) {
        var facing=facing(level,head);
        if(facing==null) return new Row(List.of(),false);
        var left=new ArrayList<BlockPos>();var right=new ArrayList<BlockPos>();
        boolean complete=scan(level,head,facing.getCounterClockWise(),facing,left);
        complete=scan(level,head,facing.getClockWise(),facing,right)&&complete;
        var result=new ArrayList<BlockPos>(left.size()+1+right.size());
        for(int i=left.size()-1;i>=0;i--) result.add(left.get(i));
        result.add(head.immutable());result.addAll(right);
        return new Row(result,complete);
    }

    private boolean scan(ServerLevel level,BlockPos head,Direction side,Direction facing,List<BlockPos> slots) {
        var next=head.relative(side);
        while(true) {
            var other=facing(level,next);
            if(other!=facing) {
                // A legacy registry entry across an unloaded boundary is not safely classifiable yet.
                return other!=null || level.hasChunkAt(next) || !beds.containsKey(key(level,next));
            }
            slots.add(next);next=next.relative(side);
        }
    }

    SlotPair reservationPair(ServerLevel level,BlockPos head){
        var group=row(level,head);
        if(!group.complete()||group.slots().size()!=2)return null;
        var a=group.slots().get(0);var b=group.slots().get(1);
        return SettlerBed.hasLoadedPair(level,a)&&SettlerBed.hasLoadedPair(level,b)?new SlotPair(a,b):null;
    }
    UUID ownerAt(ServerLevel level,BlockPos p){return owner(level,p);}
    boolean sameDouble(ServerLevel level,BlockPos a,BlockPos b){
        var group=row(level,a);
        return group.complete()&&group.slots().size()>=2&&group.slots().contains(b);
    }

    BlockPos householdHead(ServerLevel level,BlockPos from,java.util.Set<BlockPos> room){
        return nearbyHeads(level,from).stream()
            .filter(head->head.getY()==from.getY()&&head.distSqr(from)<=64&&SettlerBed.hasLoadedPair(level,head))
            .filter(head->{
                var foot=SettlerBed.foot(head,level.getBlockState(head));
                for(Direction d:Direction.Plane.HORIZONTAL)
                    if(room.contains(head.relative(d))||room.contains(foot.relative(d)))return true;
                return false;
            }).findFirst().orElse(null);
    }

    private UUID owner(ServerLevel level,BlockPos p) { return beds.get(key(level,p)); }

    private void reconcile(ServerLevel level,Row row) {
        if(!row.complete()||row.slots().isEmpty()) return;
        var couples=SettlerCouples.get(level);
        var members=row.slots();
        var keep=new HashSet<UUID>();
        if(members.size()==1) {
            UUID one=owner(level,members.getFirst());
            if(one==null) return;
            UUID partner=couples.partner(one);
            if(partner==null) return;
            release(one);release(partner);
            return;
        }
        for(int i=0;i<members.size()-1;i++) {
            UUID a=owner(level,members.get(i)),b=owner(level,members.get(i+1));
            if(a!=null&&b!=null&&b.equals(couples.partner(a))&&a.equals(couples.partner(b))) {
                keep.add(a);keep.add(b);break;
            }
        }
        for(BlockPos p:members) {
            UUID a=owner(level,p);
            if(a!=null && !keep.contains(a)) {
                var bond=couples.bond(a);
                if(bond!=null&&bond.bereaved())continue;
                release(a);
                UUID partner=couples.partner(a);
                if(partner!=null) release(partner);
            }
        }
    }

    GlobalPos claimOf(UUID resident) { return claims.get(resident); }

    GlobalPos validClaim(ServerLevel level,UUID resident) {
        var pos=claimOf(resident);
        if(pos==null||!pos.dimension().equals(level.dimension())||!level.hasChunkAt(pos.pos())) return null;
        var group=row(level,pos.pos());
        if(!group.complete()) return null;
        reconcile(level,group);
        return claimOf(resident);
    }

    int services(ServerLevel level,BlockPos a,BlockPos b){return HouseholdStock.services(level,a,b);}

    boolean moveSingle(ServerLevel level,BlockPos head,UUID resident) {
        if(SettlerCouples.get(level).partner(resident)!=null||SettlerFamilies.get(level).hasDependent(level,resident)
                ||!SettlerBed.hasLoadedPair(level,head))return false;
        var group=row(level,head);
        if(!group.complete()||group.slots().size()!=1||owner(level,head)!=null)return false;
        release(resident);
        assign(level,head,resident);
        return true;
    }

    boolean claim(ServerLevel level,BlockPos head,UUID resident) {
        if(claims.containsKey(resident)||SettlerCouples.get(level).partner(resident)!=null
                ||!SettlerBed.hasLoadedPair(level,head)) return false;
        var group=row(level,head);
        if(!group.complete()||group.slots().size()!=1||owner(level,head)!=null) return false;
        assign(level,head,resident);return true;
    }

    boolean claimPair(ServerLevel level,SlotPair p,UUID a,UUID b,boolean move) {
        var couples=SettlerCouples.get(level);
        if(!b.equals(couples.partner(a))||!a.equals(couples.partner(b))||!move&&(claims.containsKey(a)||claims.containsKey(b))
                ||!SettlerBed.hasLoadedPair(level,p.first())||!SettlerBed.hasLoadedPair(level,p.second())) return false;
        var group=row(level,p.first());
        int i=group.slots().indexOf(p.first()),j=group.slots().indexOf(p.second());
        if(!group.complete()||i<0||j<0||Math.abs(i-j)!=1) return false;
        reconcile(level,group);
        if(group.slots().stream().anyMatch(pos->owner(level,pos)!=null)) return false;
        // Free both old claims only once the replacement is confirmed, on the same server tick.
        if(move){release(a);release(b);}
        assign(level,p.first(),a);assign(level,p.second(),b);return true;
    }

    /** Reserve the vacant half in the existing household, without touching its resident or cradle. */
    boolean joinWidowedHome(ServerLevel level,Resident survivor,Resident newcomer){
        UUID host=survivor.getUUID(),guest=newcomer.getUUID();
        var home=validClaim(level,host);
        if(home==null||!SettlerBed.hasLoadedPair(level,home.pos()))return false;
        var group=row(level,home.pos());
        if(!group.complete()||group.slots().size()<2
                ||group.slots().stream().anyMatch(p->owner(level,p)!=null&&!host.equals(owner(level,p))))return false;
        int index=group.slots().indexOf(home.pos());
        for(int neighbor:new int[]{index-1,index+1}){
            if(neighbor<0||neighbor>=group.slots().size())continue;
            var free=group.slots().get(neighbor);
            if(owner(level,free)!=null||!SettlerBed.hasLoadedPair(level,free)
                    ||SettlerBedGoal.route(level,newcomer,free)==null)continue;
            release(guest);assign(level,free,guest);return true;
        }
        return false;
    }

    private void assign(ServerLevel level,BlockPos head,UUID resident) {
        var pos=key(level,head);
        beds.put(pos,resident);claims.put(resident,pos);setDirty();
    }

    void clearClaims(){
        for(var id:List.copyOf(claims.keySet()))release(id);
    }

    void release(UUID resident) {
        var pos=claims.remove(resident);
        if(pos!=null && resident.equals(beds.get(pos))) {
            beds.put(pos,null);setDirty();
        }
    }

    private List<BlockPos> nearbyHeads(ServerLevel level,BlockPos from) {
        return headsWithin(level,from,32);
    }

    // Housing discovery can plan a town trip. Room-scoped checks still use the local lookup.
    private List<BlockPos> headsWithin(ServerLevel level,BlockPos from,int range) {
        return beds.keySet().stream().filter(p->p.dimension().equals(level.dimension())).map(GlobalPos::pos)
            .filter(p->Math.abs(p.getY()-from.getY())<=8 && p.distSqr(from)<=(double)range*range && level.hasChunkAt(p))
            .sorted(Comparator.comparingDouble((BlockPos p)->p.distSqr(from)).thenComparingLong(BlockPos::asLong)).toList();
    }

    List<BlockPos> nearestFree(ServerLevel level,BlockPos from) {
        var list=new ArrayList<BlockPos>();
        for(var head:headsWithin(level,from,SettlerTravel.RADIUS)) {
            var group=row(level,head);
            if(group.complete()&&group.slots().size()==1&&owner(level,head)==null) list.add(head);
        }
        var score=new HashMap<BlockPos,Integer>();
        for(var p:list)score.put(p,services(level,p,null));
        list.sort(Comparator.comparingInt((BlockPos p)->-score.get(p)).thenComparingDouble(p->p.distSqr(from)));
        return list;
    }

    List<SlotPair> nearestDoubles(ServerLevel level,BlockPos from,BlockPos other) {
        var pairs=new ArrayList<SlotPair>();var checked=new HashSet<BlockPos>();
        for(var head:headsWithin(level,from,SettlerTravel.RADIUS)) {
            if(!checked.add(head)) continue;
            var group=row(level,head);checked.addAll(group.slots());
            if(!group.complete()||group.slots().size()<2) continue;
            reconcile(level,group);
            if(group.slots().stream().anyMatch(p->owner(level,p)!=null)) continue;
            for(int i=0;i<group.slots().size()-1;i++) {
                var a=group.slots().get(i);var b=group.slots().get(i+1);
                if(!SettlerBed.hasLoadedPair(level,a)||!SettlerBed.hasLoadedPair(level,b)) continue;
                if(a.distSqr(from)+b.distSqr(other)<=a.distSqr(other)+b.distSqr(from)) {
                    pairs.add(new SlotPair(a,b));pairs.add(new SlotPair(b,a));
                } else { pairs.add(new SlotPair(b,a));pairs.add(new SlotPair(a,b)); }
            }
        }
        var scores=new HashMap<java.util.Set<BlockPos>,Integer>();
        for(var p:pairs)scores.computeIfAbsent(java.util.Set.of(p.first(),p.second()),ignored->services(level,p.first(),p.second()));
        pairs.sort(Comparator.comparingInt((SlotPair p)->-scores.get(java.util.Set.of(p.first(),p.second())))
            .thenComparingDouble(p->p.first().distSqr(from)+p.second().distSqr(other)));
        return pairs;
    }

    static SettlerBeds load(CompoundTag tag,HolderLookup.Provider registries) {
        var result=new SettlerBeds();
        for(Tag raw:tag.getList("Beds",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)raw;
            var dim=ResourceLocation.tryParse(row.getString("Dimension"));
            if(dim==null||!row.contains("Head",Tag.TAG_LONG)) continue;
            var bed=GlobalPos.of(ResourceKey.create(Registries.DIMENSION,dim),BlockPos.of(row.getLong("Head")));
            if(result.beds.containsKey(bed)) continue;
            UUID resident=row.hasUUID("Resident")?row.getUUID("Resident"):null;
            if(resident!=null && result.claims.putIfAbsent(resident,bed)!=null) resident=null;
            result.beds.put(bed,resident);
            var face=Direction.byName(row.getString("Facing"));
            if(face!=null && face.getAxis().isHorizontal()) result.facings.put(bed,face);
        }
        return result;
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        var rows=new ListTag();
        beds.forEach((bed,resident)->{
            var row=new CompoundTag();
            row.putString("Dimension",bed.dimension().location().toString());
            row.putLong("Head",bed.pos().asLong());
            if(resident!=null) row.putUUID("Resident",resident);
            var face=facings.get(bed);
            if(face!=null) row.putString("Facing",face.getName());
            rows.add(row);
        });
        tag.putInt("Format",2);tag.put("Beds",rows);return tag;
    }
}
