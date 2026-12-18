package fr.wapiticraft.settlers;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

final class FamilyPortraitWalls extends SavedData {
    private static final Factory<FamilyPortraitWalls> FACTORY=new Factory<>(FamilyPortraitWalls::new,FamilyPortraitWalls::load);
    private record Wall(BlockPos start,Direction face,int width,int height,BlockPos bed){
        BlockPos cell(int x,int y){return start.relative(face.getCounterClockWise(),x).above(y);}
    }
    record Target(Wall wall,BlockPos cell,BlockPos approach,UUID relative,FamilyPosterData image){}
    private final Map<BlockPos,List<Wall>> byBed=new HashMap<>();
    static FamilyPortraitWalls get(ServerLevel level){return level.getDataStorage().computeIfAbsent(FACTORY,"wapiticraft_portrait_walls");}

    String designate(ServerLevel level,BlockPos a,BlockPos b,Direction face,java.util.function.Predicate<BlockPos> editable){
        if(!face.getAxis().isHorizontal() || a.getX()*face.getStepX()+a.getZ()*face.getStepZ()
                 != b.getX()*face.getStepX()+b.getZ()*face.getStepZ())return "wall_plane";
        var right=face.getCounterClockWise();
        int across=(b.getX()-a.getX())*right.getStepX()+(b.getZ()-a.getZ())*right.getStepZ();
        int dy=b.getY()-a.getY(),w=Math.abs(across)+1,h=Math.abs(dy)+1;
        if(w>8||h>5)return "wall_size";
        var start=a.relative(right,Math.min(0,across)).below(-Math.min(0,dy)).relative(face);
        for(int x=0;x<w;x++)for(int y=0;y<h;y++){
            var air=start.relative(right,x).above(y);var wall=air.relative(face.getOpposite());
            if(!level.hasChunkAt(air)||!level.isInWorldBounds(air)||!level.getWorldBorder().isWithinBounds(air)
                ||!editable.test(air)||!editable.test(wall)||!FamilyPosterBlock.hasBacking(level,air,face)
                ||!level.getBlockState(air).isAir()&&!level.getBlockState(air).is(Settlers.SETTLER_PHOTO.get())&&!level.getBlockState(air).is(Settlers.YULE_PHOTO.get()))
                return "wall_blocked";
        }
        var center=start.relative(right,(w-1)/2);
        BlockPos bed=null;
        for(int n=0;n<=4&&bed==null;n++){
            var feet=center.below(n);
            bed=SettlerBeds.get(level).householdHead(level,feet,ResidentHome.roomFrom(level,feet));
        }
        if(bed==null){
            var restaurant=ShopDirectory.get(level).at(level,center);
            if(restaurant==null||!restaurant.enabled()||restaurant.category()!=ShopCategory.RESTAURANT)return "wall_bed";
            bed=restaurant.getBlockPos();
        }
        var list=byBed.computeIfAbsent(bed,k->new ArrayList<>());
        var origin=start.immutable();
        list.removeIf(old->old.start.equals(origin)&&old.face==face);
        if(list.size()>=6||byBed.size()>1024)return "wall_limit";
        list.add(new Wall(origin,face,w,h,bed.immutable()));setDirty();return "wall_saved";
    }
    private List<Wall> homeWalls(ServerLevel level,Resident r){
        var beds=SettlerBeds.get(level);var own=beds.claimOf(r.getUUID());
        if(own==null||!own.dimension().equals(level.dimension()))return List.of();
        var out=new ArrayList<>(byBed.getOrDefault(own.pos(),List.of()));
        var mate=SettlerCouples.get(level).partner(r.getUUID());
        var second=mate==null?null:beds.claimOf(mate);
        if(second!=null&&second.dimension().equals(level.dimension())&&!second.equals(own)
                &&beds.sameDouble(level,own.pos(),second.pos()))out.addAll(byBed.getOrDefault(second.pos(),List.of()));
        return out;
    }
    Target target(ServerLevel level,Resident r){
        var walls=homeWalls(level,r);if(walls.isEmpty())return null;
        var book=CivicBook.get(level);var me=book.person(r.getUUID());
        if(me==null||!me.alive())return null;
        var theirPartner=SettlerCouples.get(level).partner(me.id());
        var partner=book.person(theirPartner);
        Set<UUID> displayed=new HashSet<>();
        Wall option=null;BlockPos cell=null,approach=null;
        for(var w:walls)for(int y=0;y<w.height;y++)for(int x=0;x<w.width;x++){
            var p=w.cell(x,y);if(!level.hasChunkAt(p))continue;
            if(level.getBlockEntity(p) instanceof FamilyPosterBlock.Data picture&&picture.subject()!=null)displayed.add(picture.subject());
            var stand=p.atY(w.bed.getY());
            if(cell==null&&level.getBlockState(p).isAir()&&FamilyPosterBlock.hasBacking(level,p,w.face)
                    &&SettlerFamilies.walkable(level,stand)){
                option=w;cell=p;approach=stand;
            }
        }
        if(cell==null)return null;
        var known=new ArrayList<CivicBook.Person>();
        for(var relative:book.people.values()){
            if(displayed.contains(relative.id())||relative.id().equals(me.id()))continue;
            if(relative.id().equals(theirPartner)||CivicFunerals.kin(book,me,relative)
                    ||partner!=null&&childOf(book,partner,relative))known.add(relative);
        }
        known.sort(Comparator.comparingInt((CivicBook.Person p)->childOf(book,me,p)?0:p.id().equals(theirPartner)?1:2)
            .thenComparingInt(p->p.alive()?0:1).thenComparing(CivicBook.Person::name).thenComparing(CivicBook.Person::id));
        for(var p:known){
            var photo=FamilyPosterData.photo(level,book,p);
            if(!photo.cards().isEmpty())return new Target(option,cell,approach,p.id(),photo);
        }
        return null;
    }
    private static boolean childOf(CivicBook book,CivicBook.Person parent,CivicBook.Person child){
        var adoption=book.adoption(child.id());
        return parent.id().equals(child.first())||parent.id().equals(child.second())||adoption!=null
            &&(parent.id().equals(adoption.first())||parent.id().equals(adoption.second()));
    }
    boolean hang(ServerLevel level,Resident r,Target expected){
        if(!r.homeLife().hasPortraitFrame(level,r))return false;
        var target=target(level,r);
        if(target==null||!target.cell.equals(expected.cell)||!target.relative.equals(expected.relative)
                ||!ResidentHome.close(r,target.approach)||!ResidentHome.sameSideOfWall(level,r,target.approach))return false;
        var state=Settlers.SETTLER_PHOTO.get().defaultBlockState().setValue(FamilyPosterBlock.FACING,target.wall.face);
        if(!level.setBlock(target.cell,state,net.minecraft.world.level.block.Block.UPDATE_ALL))return false;
        if(!(level.getBlockEntity(target.cell) instanceof FamilyPosterBlock.Data picture)){
            level.removeBlock(target.cell,false);return false;
        }
        picture.subject(target.relative);picture.update(target.image);r.homeLife().usedPortraitFrame(level,r);
        return true;
    }
    boolean groupPhoto(ServerLevel level,Resident host,List<Resident> guests,Set<BlockPos> room,BlockPos restaurant){
        var ordered=guests.stream().sorted(Comparator.comparing(Resident::isBaby).thenComparing(Resident::getUUID)).limit(6).toList();
        if(ordered.size()<2)return false;
        var owner=ordered.stream().filter(r->!r.isBaby()&&r.homeLife().hasPortraitFrame(level,r))
            .filter(r->{var cupboard=r.homeLife().wardrobe(level,r);return cupboard!=null&&cupboard.accepts(level,r);})
            .findFirst().orElse(null);
        if(owner==null)return false;
        var walls=restaurant==null?homeWalls(level,host):byBed.getOrDefault(restaurant,List.of());
        for(var w:walls)for(int y=0;y<w.height;y++)for(int x=0;x+1<w.width;x++){
            var cell=w.cell(x,y);
            var second=FamilyPosterBlock.cell(cell,w.face,1);
            if(!fits(level,cell,w.face)||!fits(level,second,w.face))continue;
            if(restaurant==null&&room.stream().noneMatch(at->at.distSqr(cell)<=9))continue;
            var state=Settlers.YULE_PHOTO.get().defaultBlockState().setValue(FamilyPosterBlock.FACING,w.face);
            if(!level.setBlock(cell,state,net.minecraft.world.level.block.Block.UPDATE_ALL))continue;
            if(!(level.getBlockEntity(cell) instanceof FamilyPosterBlock.Data picture)
                    ||!level.setBlock(second,state.setValue(FamilyPosterBlock.PART,1),net.minecraft.world.level.block.Block.UPDATE_ALL)){
                level.removeBlock(cell,false);continue;
            }
            var cards=ordered.stream().map(r->new FamilyPosterData.Card(LifeStory.label(r.getName().getString()),
                r.lookCode(),"",-1,0,true,false)).toList();
            int children=0;
            for(int i=0;i<ordered.size();i++)if(ordered.get(i).isBaby())children|=1<<i;
            picture.update(new FamilyPosterData(CivicBook.day(level),cards,List.of(),false,children));
            owner.homeLife().usedPortraitFrame(level,owner);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLASH,cell.getX()+.5,cell.getY()+.5,cell.getZ()+.5,1,0,0,0,0);
            return true;
        }
        return false;
    }
    private static boolean fits(ServerLevel l,BlockPos cell,Direction face){
        return l.hasChunkAt(cell)&&l.isInWorldBounds(cell)&&l.getWorldBorder().isWithinBounds(cell)
            &&l.getBlockState(cell).isAir()&&FamilyPosterBlock.hasBacking(l,cell,face);
    }
    static FamilyPortraitWalls load(CompoundTag tag,HolderLookup.Provider provider){
        var result=new FamilyPortraitWalls();
        for(var raw:tag.getList("Walls",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;var face=Direction.byName(row.getString("Face"));
            if(face==null||!face.getAxis().isHorizontal())continue;
            var bed=BlockPos.of(row.getLong("Bed"));var list=result.byBed.computeIfAbsent(bed,k->new ArrayList<>());
            if(list.size()<6&&result.byBed.size()<=1024)list.add(new Wall(BlockPos.of(row.getLong("Start")),face,
                Math.clamp(row.getInt("Width"),1,8),Math.clamp(row.getInt("Height"),1,5),bed));
        }
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider provider){
        var rows=new ListTag();
        for(var list:byBed.values())for(var w:list){
            var t=new CompoundTag();t.putLong("Start",w.start.asLong());t.putLong("Bed",w.bed.asLong());
            t.putString("Face",w.face.getName());t.putInt("Width",w.width);t.putInt("Height",w.height);rows.add(t);
        }
        tag.put("Walls",rows);return tag;
    }
}
