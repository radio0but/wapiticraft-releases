package fr.wapiticraft.settlers;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

/** An accompanied elder walks the actual route to their own household; no teleportation. */
final class ElderHomeGoal extends Goal {
    private final Resident r;
    private Path path;
    private BlockPos target;
    private long next,deadline;
    ElderHomeGoal(Resident r){this.r=r;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    private boolean available(ServerLevel l){
        return r.needsEscort()&&r.isAlive()&&!r.isSleeping()&&!r.isPassenger()&&!r.isTalking()&&!r.isInWaterOrBubble()
            &&!r.hunger().urgent()&&(r.escortedHome(l)||r.homeCareActive(l));
    }
    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel l)||!available(l)||l.getGameTime()<next)return false;
        next=l.getGameTime()+40;
        var fridge=r.homeLife().fridge(l,r);
        if(fridge==null||!fridge.accepts(l,r))return false;
        var aims=ResidentHome.approaches(l,fridge.getBlockPos(),true);
        if(aims.stream().anyMatch(p->ResidentHome.close(r,p)&&ResidentHome.sameSideOfWall(l,r,p)))return false;
        path=SettlerTravel.route(r,aims);
        if(path==null)return false;
        target=path.getTarget();return true;
    }
    @Override public void start(){deadline=r.level().getGameTime()+SettlerTravel.timeBudget(r,path,360,.9);r.getNavigation().moveTo(path,.9);}
    @Override public boolean canContinueToUse(){
        return r.level() instanceof ServerLevel l&&available(l)&&l.getGameTime()<deadline
            &&!r.getNavigation().isDone()&&target!=null&&!ResidentHome.close(r,target);
    }
    @Override public void stop(){r.getNavigation().stop();path=null;target=null;}
}
