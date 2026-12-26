package fr.wapiticraft.settlers;

import fr.wapiticraft.settlers.domain.ResidentAge;
import fr.wapiticraft.settlers.domain.ResidentProfile;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;

/** Authoritative one-child slot for each couple; the entity itself carries the saved childhood clock. */
final class SettlerFamilies extends SavedData {
    private static final Factory<SettlerFamilies> FACTORY=new Factory<>(SettlerFamilies::new,SettlerFamilies::load);
    private record Key(UUID first,UUID second) {
        static Key of(UUID a,UUID b){return a.compareTo(b)<0 ? new Key(a,b) : new Key(b,a);}
    }
    private record Nursery(UUID child,GlobalPos cradle,long lastBirthDay) {}
    record AdoptionTarget(Resident a,Resident b,BlockPos crib,net.minecraft.world.level.pathfinder.Path path) {}
    record Move(Resident child,GlobalPos origin,GlobalPos destination) {}
    private final Map<Key,Nursery> families=new HashMap<>();
    private final Map<UUID,Key> active=new HashMap<>();
    private final Map<UUID,Key> byParent=new HashMap<>();

    static SettlerFamilies get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,"wapiticraft_settlers_families");
    }

    void clearRecords(){families.clear();active.clear();byParent.clear();setDirty();}

    private void store(Key key,Nursery record) {
        var old=families.put(key,record);
        if(old!=null&&old.child!=null){
            active.remove(old.child,key);byParent.remove(key.first,key);byParent.remove(key.second,key);
        }
        if(record.child!=null)index(key,record.child);
        setDirty();
    }

    private void index(Key key,UUID child){
        active.put(child,key);byParent.put(key.first,key);byParent.put(key.second,key);
    }

    boolean hasChildAt(ServerLevel level,BlockPos pos,UUID uuid) {
        var key=active.get(uuid);
        var r=key==null?null:families.get(key);
        return r!=null && uuid.equals(r.child) && r.cradle!=null && !orphan(level,uuid)
            && r.cradle.dimension().equals(level.dimension()) && r.cradle.pos().equals(pos);
    }

    private Nursery registered(ServerLevel level,UUID parent){
        var key=byParent.get(parent);
        if(key!=null){
            var nursery=families.get(key);
            if(nursery!=null&&nursery.child!=null&&!orphan(level,nursery.child))return nursery;
        }
        var partner=SettlerCouples.get(level).partner(parent);
        if(partner==null)return null;
        key=byParent.get(partner);
        if(key==null)return null;
        var nursery=families.get(key);
        var beds=SettlerBeds.get(level);
        var mine=beds.claimOf(parent);var theirs=beds.claimOf(partner);
        return nursery!=null&&nursery.child!=null&&mine!=null&&theirs!=null
            &&mine.dimension().equals(level.dimension())&&theirs.dimension().equals(level.dimension())
            &&beds.sameDouble(level,mine.pos(),theirs.pos())?nursery:null;
    }
    boolean hasDependent(ServerLevel level,UUID parent){
        return registered(level,parent)!=null;
    }
    private Nursery activeNursery(ServerLevel level,Resident parent){
        var n=registered(level,parent.getUUID());
        return n!=null&&n.child!=null&&n.cradle!=null&&n.cradle.dimension().equals(level.dimension())
            &&level.getEntity(n.child) instanceof Resident child&&child.isAlive()&&child.isBaby()?n:null;
    }
    Resident childOf(ServerLevel level,Resident parent){
        var n=activeNursery(level,parent);
        return n==null?null:(Resident)level.getEntity(n.child);
    }
    BlockPos nurseryOf(ServerLevel level,Resident parent){
        var n=activeNursery(level,parent);return n==null?null:n.cradle.pos();
    }
    boolean isGuardian(ServerLevel level,Resident parent){
        var n=activeNursery(level,parent);
        if(n==null)return false;
        var partner=SettlerCouples.get(level).nearbyPartner(parent,level);
        if(partner==null)return true;
        var point=net.minecraft.world.phys.Vec3.atBottomCenterOf(n.cradle.pos());
        double a=parent.position().distanceToSqr(point),b=partner.position().distanceToSqr(point);
        boolean homeA=a<=36,homeB=b<=36;
        if(homeA!=homeB)return homeA; // Never hand off care to a parent who is not home yet.
        if(!homeA&&Math.abs(a-b)>0.01)return a<b;
        boolean first=parent.getUUID().compareTo(partner.getUUID())<0;
        return first==(Math.floorMod(level.getDayTime()/12000,2)==0);
    }

    private boolean dead(ServerLevel level,UUID id){
        var person=CivicBook.get(level).person(id);
        return person!=null&&!person.alive();
    }
    boolean orphan(ServerLevel level,UUID id){
        var k=active.get(id);
        return k!=null&&dead(level,k.first)&&dead(level,k.second);
    }
    void parentDied(ServerLevel level,UUID deceased){
        var n=families.get(byParent.get(deceased));
        if(n!=null&&n.child!=null&&orphan(level,n.child))discardCrib(level,n.cradle,n.child);
    }
    private boolean solo(ServerLevel level,Resident r){
        var bond=SettlerCouples.get(level).bond(r.getUUID());
        return bond!=null&&bond.bereaved()&&dead(level,bond.partner());
    }
    boolean childUrgent(ServerLevel level,Resident r){
        var child=childOf(level,r);
        return child!=null&&child.hunger().urgent();
    }
    boolean canFetchAsSurvivor(ServerLevel level,Resident r){
        if(!hasDependent(level,r.getUUID())||r.homeLife().foodCarried()>0)return false;
        if(!solo(level,r)&&(!childUrgent(level,r)||SettlerCouples.get(level).nearbyPartner(r,level)!=null))return false;
        var f=r.homeLife().fridge(level,r);
        if(f!=null)return f.low();
        var child=childOf(level,r);
        return r.hunger().hungry()||child!=null&&child.hunger().hungry();
    }

    int reserveTarget(ServerLevel level,Resident r,HouseholdStock fridge){
        var other=SettlerCouples.get(level).nearbyPartner(r,level);
        if(other==null)return solo(level,r)&&hasDependent(level,r.getUUID())?9:HouseholdStock.CAPACITY;
        if(hasDependent(level,r.getUUID())||!r.age().fertile()||!other.age().fertile())return 9;
        // A new household can inherit an almost-full fridge with neither current
        // parent recorded. Reserving the final slot for each other would leave
        // both at CAPACITY-1 indefinitely. Let the first actual deposit start
        // the ledger; then reserve the remaining slot for the missing partner.
        if(!fridge.contributed(r.getUUID())&&!fridge.contributed(other.getUUID()))return HouseholdStock.CAPACITY;
        return HouseholdStock.CAPACITY-(fridge.contributed(other.getUUID())?0:1);
    }

    boolean stockingForChildren(ServerLevel level,Resident r){
        var other=SettlerCouples.get(level).nearbyPartner(r,level);
        return other!=null&&!hasDependent(level,r.getUUID())&&r.age().fertile()&&other.age().fertile();
    }
    boolean carryToChild(ServerLevel level,Resident r){
        return solo(level,r)&&childOf(level,r)!=null&&r.homeLife().fridge(level,r)==null;
    }

    private static HouseholdStock sharedFridge(ServerLevel level,Resident a,Resident b){
        var first=a.homeLife().fridge(level,a);
        var second=b.homeLife().fridge(level,b);
        return first!=null&&first==second?first:null;
    }

    /** A child shares a nearby parent's real purchase rather than shopping independently. */
    int shareMeal(ServerLevel level, Resident parent, int totalNutrition) {
        return shareMeal(level,parent,totalNutrition,32);
    }
    int shareMeal(ServerLevel level,Resident parent,int totalNutrition,int range) {
        if (totalNutrition < 2) return 0;
        var child=childOf(level,parent);
        if(child==null||child.distanceToSqr(parent)>range*range)return 0;
        return child.hunger().eat(totalNutrition / 2);
    }

    void visitHome(Resident adult,ServerLevel level) {
        if(adult.isBaby()||!adult.isSleeping()||!SettlerBedGoal.bedtime(level)) return;
        UUID a=adult.getUUID(),b=SettlerCouples.get(level).partner(a);
        if(b==null||a.compareTo(b)>0||!(level.getEntity(b) instanceof Resident other)
                ||!other.isAlive()||!other.isSleeping()||other.isBaby()) return;
        var registry=SettlerBeds.get(level);
        var first=registry.validClaim(level,a);var second=registry.validClaim(level,b);
        if(first==null||second==null||!first.dimension().equals(level.dimension())||!second.dimension().equals(level.dimension())
                ||!adult.getSleepingPos().filter(first.pos()::equals).isPresent()
                ||!other.getSleepingPos().filter(second.pos()::equals).isPresent()) return;
        var key=Key.of(a,b);
        var n=families.get(key);
        if(n!=null&&n.child!=null) {
            if(n.cradle!=null && (SettlerCradle.belongs(level,n.cradle.pos(),n.child) || !level.hasChunkAt(n.cradle.pos()))) return;
            if(level.getEntity(n.child) instanceof Resident existing && existing.isBaby() && existing.isAlive()) {
                var pos=findCradle(level,first.pos(),second.pos());
                if(pos!=null && build(level,pos,first.pos(),existing.getUUID())) {
                    var home=GlobalPos.of(level.dimension(),pos);
                    store(key,new Nursery(existing.getUUID(),home,n.lastBirthDay));
                    existing.moveCradle(home);
                }
            }
            return;
        }
        if(hasDependent(level,a)||hasDependent(level,b))return;
        if(!adult.age().fertile()||!other.age().fertile())return;
        long day=Math.floorDiv(level.getDayTime(),ResidentAge.DAY);
        if(n!=null && n.lastBirthDay==day) return;
        var reserve=sharedFridge(level,adult,other);
        if(reserve==null||reserve.foodCount()<HouseholdStock.CAPACITY||!reserve.contributed(a)||!reserve.contributed(b)
                ||adult.hunger().points()<10||other.hunger().points()<10)return;
        var pos=findCradle(level,first.pos(),second.pos());
        if(pos==null) return;
        var child=Settlers.RESIDENT.get().create(level);
        if(child==null) return;
        var home=GlobalPos.of(level.dimension(),pos);
        child.inheritFrom(adult,parentRole(adult),other,parentRole(other),null);
        child.startChildhood(new SettlerChildhood(home));
        child.moveTo(pos.getX()+.5,pos.getY()+.68,pos.getZ()+.5,adult.getYRot(),0);
        if(!build(level,pos,first.pos(),child.getUUID())) return;
        if(!level.addFreshEntity(child)) {
            if(SettlerCradle.belongs(level,pos,child.getUUID())) level.removeBlock(pos,false);
            return;
        }
        store(key,new Nursery(child.getUUID(),home,day));
        reserve.resetContributions();
        child.startSleeping(pos);
        for (var player : level.players()) {
            if (pos.distToCenterSqr(player.position()) <= 24 * 24) NativeProgress.award(player, "first_birth");
        }
        level.sendParticles(ParticleTypes.HEART,pos.getX()+.5,pos.getY()+.9,pos.getZ()+.5,7,.3,.18,.3,.025);
    }

    AdoptionTarget findAdoption(ServerLevel level,Resident child){
        var couples=SettlerCouples.get(level);
        var people=level.getEntitiesOfClass(Resident.class,child.getBoundingBox().inflate(42,8,42),
            p->!p.isBaby()&&p.isAlive()&&couples.partner(p.getUUID())!=null
                &&p.getUUID().compareTo(couples.partner(p.getUUID()))<0);
        people.sort(Comparator.comparingDouble((Resident r)->child.distanceToSqr(r)).thenComparing(Resident::getUUID));
        for(var a:people){
            var b=couples.nearbyPartner(a,level);
            if(b==null)continue;
            var pos=adoptableCrib(level,a,b);
            if(pos==null||pos.distSqr(child.blockPosition())>36*36)continue;
            var path=ResidentHome.route(level,child,pos,false);
            if(path!=null)return new AdoptionTarget(a,b,pos,path);
        }
        return null;
    }
    private BlockPos adoptableCrib(ServerLevel level,Resident a,Resident b){
        if(!a.isAlive()||!b.isAlive()||a.level()!=level||b.level()!=level||hasDependent(level,a.getUUID())
                ||!b.getUUID().equals(SettlerCouples.get(level).partner(a.getUUID()))||sharedFridge(level,a,b)==null)return null;
        var beds=SettlerBeds.get(level);
        var ap=beds.validClaim(level,a.getUUID());
        var bp=beds.validClaim(level,b.getUUID());
        return ap==null||bp==null?null:findCradle(level,ap.pos(),bp.pos());
    }
    boolean adopt(ServerLevel level,Resident child,AdoptionTarget target){
        UUID id=child.getUUID();
        if(!child.isBaby()||!orphan(level,id)||!target.crib.equals(adoptableCrib(level,target.a,target.b))
                ||child.blockPosition().distSqr(target.crib)>5)return false;
        var current=active.get(id);
        var old=families.get(current);
        var starter=SettlerBeds.get(level).claimOf(target.a.getUUID());
        if(starter==null||!build(level,target.crib,starter.pos(),id))return false;
        var pair=Key.of(target.a.getUUID(),target.b.getUUID());
        var past=families.get(pair);
        var home=GlobalPos.of(level.dimension(),target.crib);
        store(current,new Nursery(null,null,old.lastBirthDay));
        store(pair,new Nursery(id,home,past==null?Long.MIN_VALUE:past.lastBirthDay));
        discardCrib(level,old.cradle,id);
        child.moveCradle(home);
        child.beginCradleArrival();
        var surname=parentRole(target.a)==ResidentProfile.ParentRole.FATHER||parentRole(target.b)!=ResidentProfile.ParentRole.FATHER
            ?target.a:target.b;
        child.adoptSurname(surname.profile().familyName());
        CivicBook.get(level).adopt(level,child,target.a,target.b);
        level.sendParticles(ParticleTypes.HEART,child.getX(),child.getY()+.65,child.getZ(),7,.3,.18,.3,.025);
        return true;
    }

    Move prepareMove(ServerLevel level,Resident parent,SettlerBeds.SlotPair beds){
        var nursery=activeNursery(level,parent);
        if(nursery==null||!(level.getEntity(nursery.child) instanceof Resident child)||!child.isAlive())return null;
        var pos=findCradle(level,beds.first(),beds.second());
        if(pos==null||ResidentHome.route(level,child,pos,false)==null||!build(level,pos,beds.first(),child.getUUID()))return null;
        return new Move(child,nursery.cradle,GlobalPos.of(level.dimension(),pos));
    }

    void cancelMove(ServerLevel level,Move move){discardCrib(level,move.destination,move.child.getUUID());}
    void completeMove(ServerLevel level,Move move){
        var id=move.child.getUUID();
        var key=active.get(id);
        var before=families.get(key);
        if(key==null||before==null){cancelMove(level,move);return;}
        store(key,new Nursery(id,move.destination,before.lastBirthDay));
        discardCrib(level,move.origin,id);
        move.child.moveCradle(move.destination);
        move.child.beginCradleArrival();
    }

    private static ResidentProfile.ParentRole parentRole(Resident r) {
        return r.profile().gender()==ResidentProfile.Gender.MAN ? ResidentProfile.ParentRole.FATHER : ResidentProfile.ParentRole.OTHER;
    }

    private static boolean build(ServerLevel level,BlockPos pos,BlockPos head,UUID owner) {
        if(!available(level,pos)) return false;
        var facing=CradleReservations.get(level).facingFor(level,head,pos,level.getBlockState(head).getValue(SettlerBed.FACING));
        if(!level.setBlock(pos,Settlers.CRADLE.get().defaultBlockState().setValue(SettlerCradle.FACING,facing),Block.UPDATE_ALL)) return false;
        if(level.getBlockEntity(pos) instanceof SettlerCradle.Claim data) { data.bind(owner);return true; }
        // This exact block was placed above by this call; don't leave an unbound prop.
        if(level.getBlockState(pos).is(Settlers.CRADLE.get())) level.removeBlock(pos,false);
        return false;
    }

    void finish(ServerLevel current,Resident child,GlobalPos home) {
        var id=child.getUUID();
        var key=active.get(id);
        if(key!=null) {
            var old=families.get(key);
            if(old!=null&&id.equals(old.child)) {
                home=old.cradle!=null ? old.cradle : home;
                store(key,new Nursery(null,null,old.lastBirthDay));

            }
        }
        discardCrib(current,home,id);
    }

    private void discardCrib(ServerLevel current,GlobalPos home,UUID id){
        if(home==null)return;
        var level=current.getServer().getLevel(home.dimension());
        if(level==null||!SettlerCradle.belongs(level,home.pos(),id))return;
        if(level.getEntity(id) instanceof Resident child&&child.getSleepingPos().filter(home.pos()::equals).isPresent())
            child.stopSleeping();
        level.removeBlock(home.pos(),false);
        // Unloaded cribs invalidate themselves when their chunks load.
    }

    private static BlockPos findCradle(ServerLevel level,BlockPos a,BlockPos b) {
        return candidateCradle(level,a,b,CradleReservations.get(level).forPair(level,a,b));
    }
    static boolean validReservation(ServerLevel level,BlockPos a,BlockPos b,CradleReservations.Spot spot){
        return spot!=null&&spot.pos().equals(candidateCradle(level,a,b,spot));
    }
    private static BlockPos candidateCradle(ServerLevel level,BlockPos a,BlockPos b,CradleReservations.Spot preferred) {
        if(a.getY()!=b.getY()) return null;
        var stepsA=bedAccess(level,a);var stepsB=bedAccess(level,b);
        if(stepsA.isEmpty()||stepsB.isEmpty()) return null;
        var floor=new Floor(level,a,b);
        Set<BlockPos> before=floor.connected(stepsA,null);
        if(stepsB.stream().noneMatch(before::contains)) return null;
        var doors=before.stream().filter(p->level.getBlockState(p).getBlock() instanceof DoorBlock
            ||level.getBlockState(p).getBlock() instanceof FenceGateBlock).toList();
        var list=new ArrayList<BlockPos>();
        var bedParts=List.of(a,b,SettlerBed.foot(a,level.getBlockState(a)),SettlerBed.foot(b,level.getBlockState(b)));
        for(int x=Math.min(a.getX(),b.getX())-3;x<=Math.max(a.getX(),b.getX())+3;x++)
            for(int z=Math.min(a.getZ(),b.getZ())-3;z<=Math.max(a.getZ(),b.getZ())+3;z++) {
                var p=new BlockPos(x,a.getY(),z);
                // Leave the full one-block ring around the double bed free. An apparently reachable
                // grid route can still squeeze a walking adult against the cradle's rail on a turn.
                boolean keepsBedClear=bedParts.stream().noneMatch(part->Math.abs(part.getX()-p.getX())<=1
                    && Math.abs(part.getZ()-p.getZ())<=1);
                if(keepsBedClear && Math.min(p.distSqr(a),p.distSqr(b))<=10 && before.contains(p) && available(level,p)
                    &&!CradleReservations.get(level).blockedByOther(level,p,a,b))
                    list.add(p);
            }
        // An explicit reservation waits until BOTH places are safe. Automatic families retain the original placement path.
        if(preferred!=null){if(!list.contains(preferred.pos())||!list.contains(preferred.foot()))return null;list.clear();list.add(preferred.pos());}
        list.sort(Comparator.comparingDouble((BlockPos pos)->pos.distSqr(a)+pos.distSqr(b)).thenComparingLong(BlockPos::asLong));
        for(var chosen:list) {
            var beyond=floor.connected(stepsA,chosen);
            if(stepsB.stream().noneMatch(beyond::contains)||!beyond.containsAll(doors)) continue;
            int approaches=0;
            for(Direction side:Direction.Plane.HORIZONTAL) if(beyond.contains(chosen.relative(side))) approaches++;
            if(approaches>=2) return chosen;
        }
        return null;
    }

    private static Set<BlockPos> bedAccess(ServerLevel level,BlockPos head) {
        var result=new HashSet<BlockPos>();
        if(!SettlerBed.hasLoadedPair(level,head)) return result;
        var foot=SettlerBed.foot(head,level.getBlockState(head));
        for(var end:List.of(head,foot)) for(Direction side:Direction.Plane.HORIZONTAL) {
            var p=end.relative(side);
            if(walkable(level,p)) result.add(p);
        }
        return result;
    }

    private static boolean available(ServerLevel level,BlockPos p) {
        if(!level.hasChunkAt(p)||!level.getWorldBorder().isWithinBounds(p)||!level.getBlockState(p).isAir()
                ||!level.getBlockState(p.above()).isAir()||!walkable(level,p)) return false;
        for(Direction side:Direction.Plane.HORIZONTAL) {
            var neighbor=level.getBlockState(p.relative(side)).getBlock();
            if(neighbor instanceof DoorBlock||neighbor instanceof TrapDoorBlock||neighbor instanceof FenceGateBlock)
                return false;
        }
        return level.getEntities(null,new AABB(p).expandTowards(0,.5,0)).isEmpty();
    }

    static boolean walkable(ServerLevel level,BlockPos pos) {
        if(!level.hasChunkAt(pos)||!level.getWorldBorder().isWithinBounds(pos)
                ||!level.getFluidState(pos).isEmpty()||!level.getFluidState(pos.above()).isEmpty()) return false;
        var below=pos.below();
        if(!level.getBlockState(below).isFaceSturdy(level,below,Direction.UP)) return false;
        var at=level.getBlockState(pos);
        if(at.getBlock() instanceof DoorBlock||at.getBlock() instanceof FenceGateBlock) return true;
        return at.getCollisionShape(level,pos).isEmpty()
            && level.getBlockState(pos.above()).getCollisionShape(level,pos.above()).isEmpty();
    }

    private record Floor(ServerLevel level,BlockPos a,BlockPos b) {
        Set<BlockPos> connected(Set<BlockPos> starts,BlockPos blocked) {
            var found=new HashSet<BlockPos>();var queue=new ArrayDeque<BlockPos>();
            for(var start:starts) if(!start.equals(blocked)&&found.add(start)) queue.add(start);
            while(!queue.isEmpty()) {
                var p=queue.removeFirst();
                for(var side:Direction.Plane.HORIZONTAL) {
                    var next=p.relative(side);
                    if(next.equals(blocked)||found.contains(next)||next.getX()<Math.min(a.getX(),b.getX())-4
                        ||next.getX()>Math.max(a.getX(),b.getX())+4||next.getZ()<Math.min(a.getZ(),b.getZ())-4
                        ||next.getZ()>Math.max(a.getZ(),b.getZ())+4||!walkable(level,next)) continue;
                    found.add(next);queue.add(next);
                }
            }
            return found;
        }
    }

    private static SettlerFamilies load(CompoundTag tag,HolderLookup.Provider registries) {
        var result=new SettlerFamilies();
        for(Tag raw:tag.getList("Families",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)raw;
            if(!row.hasUUID("First")||!row.hasUUID("Second"))continue;
            UUID a=row.getUUID("First"), b=row.getUUID("Second");
            if(a.equals(b)) continue;
            var key=Key.of(a,b);
            if(result.families.containsKey(key)) continue;
            UUID child=row.hasUUID("Child")?row.getUUID("Child"):null;
            var dim=ResourceLocation.tryParse(row.getString("Dimension"));
            GlobalPos home=dim==null||!row.contains("Cradle",Tag.TAG_LONG) ? null :
                GlobalPos.of(ResourceKey.create(Registries.DIMENSION,dim),BlockPos.of(row.getLong("Cradle")));
            if(child!=null&&(home==null||child.equals(a)||child.equals(b)||result.active.containsKey(child))) child=null;
            result.families.put(key,new Nursery(child,child==null?null:home,row.getLong("LastBirthDay")));
            if(child!=null)result.index(key,child);
        }
        return result;
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){
        var rows=new ListTag();
        families.forEach((key,n)->{
            var row=new CompoundTag();row.putUUID("First",key.first);row.putUUID("Second",key.second);
            row.putLong("LastBirthDay",n.lastBirthDay);
            if(n.child!=null&&n.cradle!=null) {
                row.putUUID("Child",n.child);row.putString("Dimension",n.cradle.dimension().location().toString());
                row.putLong("Cradle",n.cradle.pos().asLong());
            }
            rows.add(row);
        });
        tag.putInt("Format",1);tag.put("Families",rows);return tag;
    }
}
