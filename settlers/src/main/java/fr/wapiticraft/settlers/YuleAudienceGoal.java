package fr.wapiticraft.settlers;

import java.util.EnumSet;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

final class YuleAudienceGoal extends Goal {
    private final Resident r;
    private YuleVisitors.Watch show;
    private Path path;
    private boolean returning;
    private long endReturn;
    private long retry;
    YuleAudienceGoal(Resident r){this.r=r;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel l)||r.homeCareActive(l)||!YuleParties.available(r)||r.isPassenger()||l.getGameTime()<retry)return false;
        show=YuleVisitors.watch(l,r);
        if(show==null)return false;
        retry=l.getGameTime()+25;
        returning=false;
        path=ResidentHome.exactPath(r,Set.of(show.aim()));
        return path!=null||atSeat();
    }
    @Override public void start(){if(path!=null)r.getNavigation().moveTo(path,1.0);}
    @Override public boolean canContinueToUse(){
        return r.level() instanceof ServerLevel l&&show!=null&&YuleParties.available(r)&&
            (!returning||l.getGameTime()<endReturn&&!r.getNavigation().isDone());
    }
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){
        if(!(r.level() instanceof ServerLevel l)||show==null||returning)return;
        if(YuleVisitors.watch(l,r)!=show){
            returning=true;endReturn=l.getGameTime()+140;
            var back=ResidentHome.exactPath(r,Set.of(show.origin()));
            if(back!=null)r.getNavigation().moveTo(back,1.0);
            return;
        }
        if(atSeat()){
            r.getNavigation().stop();
            YuleVisitors.arrived(l,r);
            var point=Vec3.atBottomCenterOf(show.stage()).add(0,1.05,0);
            float yaw=(float)(Math.atan2(point.z-r.getZ(),point.x-r.getX())*180/Math.PI)-90;
            r.setYRot(yaw);r.setYBodyRot(yaw);r.setYHeadRot(yaw);
            r.getLookControl().setLookAt(point.x,point.y,point.z,40,20);
        }else if(r.getNavigation().isDone()&&l.getGameTime()>=retry){
            retry=l.getGameTime()+25;
            var again=ResidentHome.exactPath(r,Set.of(show.aim()));
            if(again!=null)r.getNavigation().moveTo(again,1.0);
        }
    }
    private boolean atSeat(){return r.position().distanceToSqr(Vec3.atBottomCenterOf(show.aim()))<.81;}
    @Override public void stop(){r.getNavigation().stop();path=null;show=null;returning=false;}
}
