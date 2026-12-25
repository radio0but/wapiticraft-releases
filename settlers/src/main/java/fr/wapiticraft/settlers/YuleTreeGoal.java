package fr.wapiticraft.settlers;
import java.util.EnumSet;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;
final class YuleTreeGoal extends Goal {
    private final Resident r;
    private long next,until,workAt;
    private boolean done;
    private TownCenters.Job job;
    private Path path;
    YuleTreeGoal(Resident r){this.r=r;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    private boolean ready(){
        return r.isAlive()&&!r.isBaby()&&!r.isSleeping()&&!r.isPassenger()&&!r.hunger().urgent()&&!r.interest().migrant();
    }
    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel l)||!ready()||r.homeCareActive(l)||l.getGameTime()<next||SettlerBedGoal.bedtime(l))return false;
        next=l.getGameTime()+22+r.getRandom().nextInt(14);
        job=TownCenters.get(l).find(l,r);
        if(job==null)return false;
        path=ResidentHome.close(r,job.approach())?null:ResidentHome.exactPath(r,Set.of(job.approach()));
        return path!=null||ResidentHome.close(r,job.approach());
    }
    @Override public void start(){
        var l=(ServerLevel)r.level();done=!TownCenters.get(l).claim(l,r,job);
        until=l.getGameTime()+240;workAt=0;
        if(!done&&path!=null)r.getNavigation().moveTo(path,.95);
    }
    @Override public boolean canContinueToUse(){return !done&&ready()&&r.level().getGameTime()<until;}
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){
        if(!(r.level() instanceof ServerLevel l)||job==null||done)return;
        if(!ResidentHome.close(r,job.approach())){if(r.getNavigation().isDone())done=true;return;}
        r.getNavigation().stop();
        r.getLookControl().setLookAt(job.cell().getX()+.5,job.cell().getY()+.5,job.cell().getZ()+.5);
        if(workAt==0){
            workAt=l.getGameTime()+(job.remove()?10:18);
            if(!job.remove())r.liftYulePiece(job.style());
        }
        if(l.getGameTime()>=workAt){TownCenters.get(l).step(l,r,job);done=true;}
    }
    @Override public void stop(){
        r.getNavigation().stop();
        if(job!=null&&r.level() instanceof ServerLevel l)TownCenters.get(l).release(r,job);
        r.liftYulePiece(-1);
        job=null;path=null;
    }
}
