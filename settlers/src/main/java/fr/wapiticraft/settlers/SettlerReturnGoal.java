package fr.wapiticraft.settlers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.pathfinder.Path;

/** Go past the venue doors before choosing the resident's own home, not a random stroll inside. */
final class SettlerReturnGoal extends Goal {
    private final Resident r;
    private Path path;
    private boolean exitLeg,done;
    private long retry,deadline;

    SettlerReturnGoal(Resident r){this.r=r;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}

    private boolean available(){
        return r.isAlive()&&!r.isBaby()&&!r.isPassenger()&&!r.isSleeping()&&!r.isInWaterOrBubble()&&!r.isTalking();
    }

    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel level)||!r.interest().returningHome()||!available()
            ||level.getGameTime()<retry)return false;
        retry=level.getGameTime()+38+Math.floorMod(r.getId(),13);
        var interest=r.interest();
        var sign=interest.exitSign();
        exitLeg=false;path=null;
        if(sign!=null&&level.hasChunkAt(sign)&&level.getBlockEntity(sign) instanceof ShopMarker hall
            &&(hall.category()==ShopCategory.CONCERT_HALL||hall.category()==ShopCategory.RESTAURANT)&&hall.inside(r.blockPosition())){
            exitLeg=true;path=exit(level,hall,r);return path!=null;
        }
        interest.leftVenue();
        var claim=SettlerBeds.get(level).claimOf(r.getUUID());
        if(claim==null||!claim.dimension().equals(level.dimension())){interest.arrivedHome();return false;}
        if(!level.hasChunkAt(claim.pos()))return false;
        var bed=SettlerBeds.get(level).validClaim(level,r.getUUID());
        if(bed==null){interest.arrivedHome();return false;}
        var head=bed.pos();var state=level.getBlockState(head);
        var aims=ResidentHome.approaches(level,head,false);
        aims.addAll(ResidentHome.approaches(level,SettlerBed.foot(head,state),false));
        if(aims.stream().anyMatch(p->ResidentHome.close(r,p)&&ResidentHome.sameSideOfWall(level,r,p))){
            interest.arrivedHome();return false;
        }
        path=SettlerTravel.route(r,aims);return path!=null;
    }

    static Path exit(ServerLevel level,ShopMarker hall,Resident r){
        var area=hall.area();var entry=hall.entry();
        var candidates=new ArrayList<BlockPos>();
        for(int x=area.minX()-2;x<=area.maxX()+2;x++)
            for(int z=area.minZ()-2;z<=area.maxZ()+2;z++){
                if(x>=area.minX()&&x<=area.maxX()&&z>=area.minZ()&&z<=area.maxZ())continue;
                var p=new BlockPos(x,entry.getY(),z);
                if(!SettlerFamilies.walkable(level,p))continue;
                var block=level.getBlockState(p).getBlock();
                if(!(block instanceof DoorBlock||block instanceof FenceGateBlock))candidates.add(p);
            }
        candidates.sort(Comparator.comparingDouble((BlockPos p)->p.distSqr(entry)).thenComparing(BlockPos::compareTo));
        int first=Math.min(12,candidates.size());
        var near=ResidentHome.exactPath(r,new HashSet<>(candidates.subList(0,first)));
        if(near!=null||first==candidates.size())return near;
        Set<BlockPos> alternate=new HashSet<>(candidates.subList(first,candidates.size()));
        return ResidentHome.exactPath(r,alternate);
    }

    @Override public void start(){
        done=false;deadline=r.level().getGameTime()+SettlerTravel.timeBudget(r,path,580,.99);
        r.getNavigation().moveTo(path,r.hunger().urgent()?1.10:.99);
    }
    @Override public boolean canContinueToUse(){
        return !done&&available()&&r.level().getGameTime()<deadline
            &&(!r.getNavigation().isDone()||ResidentHome.close(r,path.getTarget()));
    }
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){
        if(!(r.level() instanceof ServerLevel level)||!ResidentHome.close(r,path.getTarget())
            ||!ResidentHome.sameSideOfWall(level,r,path.getTarget()))return;
        if(exitLeg){
            var sign=r.interest().exitSign();
            if(sign!=null&&level.getBlockEntity(sign) instanceof ShopMarker hall&&hall.inside(r.blockPosition()))return;
            r.interest().leftVenue();retry=level.getGameTime()+5;
        }else r.interest().arrivedHome();
        done=true;
    }
    @Override public void stop(){r.getNavigation().stop();path=null;}
}
