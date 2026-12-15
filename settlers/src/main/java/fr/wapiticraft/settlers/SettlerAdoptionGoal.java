package fr.wapiticraft.settlers;

import java.util.EnumSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.phys.Vec3;

/** An orphan travels on foot; this goal never teleports or loads chunks. */
final class SettlerAdoptionGoal extends Goal {
    private final Resident child;
    private SettlerFamilies.AdoptionTarget adoption;
    private net.minecraft.world.level.pathfinder.Path path;
    private Vec3 explore;
    private long nextTry, until;
    SettlerAdoptionGoal(Resident child){this.child=child;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}

    private boolean orphan(ServerLevel level){
        return child.isBaby()&&child.isAlive()&&!child.isSleeping()&&!child.isInWaterOrBubble()
            &&SettlerFamilies.get(level).orphan(level,child.getUUID());
    }
    @Override public boolean canUse(){
        if(!(child.level() instanceof ServerLevel level)||!orphan(level)||level.getGameTime()<nextTry)return false;
        nextTry=level.getGameTime()+40;
        adoption=SettlerFamilies.get(level).findAdoption(level,child);
        path=adoption==null?null:adoption.path();
        explore=adoption==null?LandRandomPos.getPos(child,12,3):null;
        return path!=null||explore!=null&&level.hasChunkAt(net.minecraft.core.BlockPos.containing(explore));
    }
    @Override public void start(){
        until=child.level().getGameTime()+(adoption==null?65:340);
        if(path!=null)child.getNavigation().moveTo(path,.88);
        else if(explore!=null)child.getNavigation().moveTo(explore.x,explore.y,explore.z,.83);
        tick();
    }
    @Override public boolean canContinueToUse(){
        return child.level() instanceof ServerLevel level&&orphan(level)&&level.getGameTime()<until
            &&(adoption!=null||!child.getNavigation().isDone());
    }
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){
        if(adoption==null||!(child.level() instanceof ServerLevel level)||!orphan(level))return;
        if(ResidentHome.close(child,path.getTarget())){
            SettlerFamilies.get(level).adopt(level,child,adoption);
            until=0;
        }else if(child.getNavigation().isDone())until=0;
    }
    @Override public void stop(){child.getNavigation().stop();adoption=null;path=null;explore=null;}
}
