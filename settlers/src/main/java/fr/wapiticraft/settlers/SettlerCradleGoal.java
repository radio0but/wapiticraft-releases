package fr.wapiticraft.settlers;

import java.util.EnumSet;
import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Only children use this goal; a grown resident cannot claim a cradle. */
final class SettlerCradleGoal extends Goal {
    private final Resident child;
    private BlockPos crib,target;
    private Path path;
    private long nextTry,deadline;
    SettlerCradleGoal(Resident child){this.child=child;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}

    @Override public boolean canUse() {
        if(!(child.level() instanceof ServerLevel level) || !eligible(level) || level.getGameTime()<nextTry) return false;
        nextTry=level.getGameTime()+35;
        crib=child.childhood().home().pos();
        var approaches=new HashSet<BlockPos>();
        for(var d:Direction.Plane.HORIZONTAL) {
            var p=crib.relative(d);
            if(SettlerFamilies.walkable(level,p)) approaches.add(p);
        }
        if(approaches.isEmpty()) return false;
        target=approaches.stream().min(java.util.Comparator.comparingDouble(p->p.distSqr(child.blockPosition()))).orElse(null);
        if(target!=null&&child.position().distanceToSqr(Vec3.atBottomCenterOf(target))<.62) {path=null;return true;}
        path=child.getNavigation().createPath(approaches,0);
        if(path==null||!path.canReach()||!approaches.contains(path.getTarget())) return false;
        target=path.getTarget();return true;
    }
    @Override public void start(){
        deadline=child.level().getGameTime()+150;
        if(path!=null) child.getNavigation().moveTo(path,.80);
        tick();
    }
    @Override public void stop(){child.getNavigation().stop();path=null;target=null;crib=null;}
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public boolean canContinueToUse(){
        return child.level() instanceof ServerLevel level && eligible(level) && level.getGameTime()<deadline
            && target!=null && crib!=null && crib.equals(child.childhood().home().pos());
    }
    private boolean eligible(ServerLevel level) {
        var state=child.childhood();
        return state!=null&&!child.isSleeping()&&!child.isInWaterOrBubble()&&(SettlerBedGoal.bedtime(level)||child.joiningCradle())
            && state.home().dimension().equals(level.dimension()) && SettlerCradle.belongs(level,state.home().pos(),child.getUUID())
            && level.getBlockState(state.home().pos().above()).getCollisionShape(level,state.home().pos().above()).isEmpty();
    }
    @Override public void tick(){
        if(!(child.level() instanceof ServerLevel level)||!eligible(level)||target==null||crib==null) return;
        if(child.position().distanceToSqr(Vec3.atBottomCenterOf(target))<.62
                && child.position().distanceToSqr(Vec3.atBottomCenterOf(crib))<3.0) {
            child.getNavigation().stop();child.arrivedAtCradle();
            if(SettlerBedGoal.bedtime(level))child.startSleeping(crib);
        }
    }
}
