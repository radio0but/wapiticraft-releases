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
    private ShopMarker exitVenue;
    private long nextTry,deadline;
    SettlerCradleGoal(Resident child){this.child=child;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}

    @Override public boolean canUse() {
        if(!(child.level() instanceof ServerLevel level) || !eligible(level) || level.getGameTime()<nextTry) return false;
        nextTry=level.getGameTime()+35;
        crib=child.childhood().home().pos();
        exitVenue=null;
        var party=YuleParties.get(level).forGuest(child);
        ShopMarker here=party!=null&&party.venue!=null&&level.getBlockEntity(party.venue) instanceof ShopMarker shop
            ?shop:ShopDirectory.get(level).at(level,child.blockPosition());
        if(here!=null&&here.category()==ShopCategory.RESTAURANT&&here.inside(child.blockPosition())&&!here.inside(crib)){
            var exit=SettlerReturnGoal.exit(level,here,child);
            if(exit!=null){path=exit;target=exit.getTarget();exitVenue=here;return true;}
        }
        var approaches=new HashSet<BlockPos>();
        for(var d:Direction.Plane.HORIZONTAL) {
            var p=crib.relative(d);
            if(SettlerFamilies.walkable(level,p)) approaches.add(p);
        }
        if(approaches.isEmpty()) return false;
        target=approaches.stream().min(java.util.Comparator.comparingDouble(p->p.distSqr(child.blockPosition()))).orElse(null);
        if(target!=null&&child.position().distanceToSqr(Vec3.atBottomCenterOf(target))<.62) {path=null;return true;}
        path=ResidentHome.exactPath(child,approaches);
        if(path==null||!path.canReach()||!approaches.contains(path.getTarget())) return false;
        target=path.getTarget();return true;
    }
    @Override public void start(){
        deadline=child.level().getGameTime()+SettlerTravel.timeBudget(child,path,200,.80);
        if(path!=null) child.getNavigation().moveTo(path,.80);
        tick();
    }
    @Override public void stop(){child.getNavigation().stop();path=null;target=null;crib=null;exitVenue=null;}
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public boolean canContinueToUse(){
        return child.level() instanceof ServerLevel level && eligible(level) && level.getGameTime()<deadline
            && target!=null && crib!=null && crib.equals(child.childhood().home().pos());
    }
    private boolean eligible(ServerLevel level) {
        var state=child.childhood();
        return state!=null&&!YuleParties.holdsBed(level,child)&&!child.isSleeping()&&!child.isInWaterOrBubble()&&(YuleParties.childMaySleep(level,child)||child.joiningCradle())
            && state.home().dimension().equals(level.dimension()) && SettlerCradle.belongs(level,state.home().pos(),child.getUUID())
            && level.getBlockState(state.home().pos().above()).getCollisionShape(level,state.home().pos().above()).isEmpty();
    }
    @Override public void tick(){
        if(!(child.level() instanceof ServerLevel level)||!eligible(level)||target==null||crib==null) return;
        if(exitVenue!=null){
            if(!exitVenue.inside(child.blockPosition())){
                deadline=level.getGameTime();nextTry=deadline;
            }else if(child.getNavigation().isDone())deadline=level.getGameTime();
            return;
        }
        if(child.position().distanceToSqr(Vec3.atBottomCenterOf(target))<.62
                && child.position().distanceToSqr(Vec3.atBottomCenterOf(crib))<3.0) {
            child.getNavigation().stop();child.arrivedAtCradle();
            if(YuleParties.childMaySleep(level,child))child.sleepInCradle(crib,target);
        }
    }
}
