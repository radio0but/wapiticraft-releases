package fr.wapiticraft.settlers;

import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

final class SettlerPortraitGoal extends Goal {
    private final Resident r;
    private long next,until;
    private FamilyPortraitWalls.Target target;
    private Path path;
    private boolean done;
    SettlerPortraitGoal(Resident r){this.r=r;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    private boolean available(){return !r.isBaby()&&r.isAlive()&&!r.isSleeping()&&!r.isPassenger()&&!r.hunger().urgent()
        &&!r.interest().migrant();}
    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel level)||!available()||!r.homeLife().hasPortraitFrame(level,r)||level.getGameTime()<next||SettlerBedGoal.bedtime(level))return false;
        next=level.getGameTime()+100;target=FamilyPortraitWalls.get(level).target(level,r);if(target==null)return false;
        path=ResidentHome.close(r,target.approach())&&ResidentHome.sameSideOfWall(level,r,target.approach())
            ?null:ResidentHome.exactPath(r,Set.of(target.approach()));
        return path!=null||ResidentHome.close(r,target.approach())&&ResidentHome.sameSideOfWall(level,r,target.approach());
    }
    @Override public void start(){
        done=false;until=r.level().getGameTime()+SettlerTravel.timeBudget(r,path,160,.82);
        if(path!=null)r.getNavigation().moveTo(path,.82);else r.getNavigation().stop();
    }
    @Override public boolean canContinueToUse(){return !done&&available()&&r.level().getGameTime()<until;}
    @Override public void tick(){
        if(!(r.level() instanceof ServerLevel level)||target==null)return;
        if(ResidentHome.close(r,target.approach())){
            r.getNavigation().stop();
            r.getLookControl().setLookAt(target.cell().getX()+.5,target.cell().getY()+.5,target.cell().getZ()+.5);
            FamilyPortraitWalls.get(level).hang(level,r,target);done=true;
        }else if(r.getNavigation().isDone())done=true;
    }
    @Override public void stop(){r.getNavigation().stop();target=null;path=null;}
}
