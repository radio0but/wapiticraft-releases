package fr.wapiticraft.settlers;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** A family guard waits near the child instead of following the parent who is running errands. */
final class SettlerHomeGoal extends Goal {
    private final Resident r;
    private final boolean survivalOnly;
    private HouseholdStock stock;
    private BlockPos nursery;
    private boolean guard;
    private Path path;
    private BlockPos target;
    private long nextTry,until;
    SettlerHomeGoal(Resident r,boolean survivalOnly){this.r=r;this.survivalOnly=survivalOnly;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel level)||r.isBaby()||r.isSleeping()||r.isInWaterOrBubble()
                ||r.isPassenger()||level.getGameTime()<nextTry||survivalOnly&&!r.hunger().hungry())return false;
        nextTry=level.getGameTime()+20;
        var home=r.homeLife();
        stock=null;path=null;target=null;
        if(survivalOnly){
            var fridge=home.fridge(level,r);
            return fridge!=null&&fridge.foodCount()>0&&plan(level,fridge);
        }
        var families=SettlerFamilies.get(level);
        nursery=families.nurseryOf(level,r);
        guard=nursery!=null&&families.isGuardian(level,r);
        var fridge=home.fridge(level,r);
        if(home.fridgeTask(level,r,fridge)&&plan(level,fridge))return true;
        var wardrobe=home.wardrobe(level,r);
        if(home.hasGoods()&&plan(level,wardrobe))return true;
        if(!guard||families.canFetchAsSurvivor(level,r))return false;
        if(r.position().distanceToSqr(Vec3.atBottomCenterOf(nursery))<=8.0)return true;
        path=ResidentHome.route(level,r,nursery,false);
        return path!=null;
    }
    private boolean plan(ServerLevel level,HouseholdStock s){
        if(s==null)return false;
        var options=ResidentHome.approaches(level,s.getBlockPos(),true);
        target=options.stream().filter(p->ResidentHome.close(r,p)&&ResidentHome.sameSideOfWall(level,r,p))
            .findFirst().orElse(null);
        if(target==null){
            path=ResidentHome.exactPath(r,options);
            if(path==null)return false;
            target=path.getTarget();
        }
        stock=s;guard=false;return true;
    }
    @Override public void start(){
        until=r.level().getGameTime()+SettlerTravel.timeBudget(path,guard?65:260,survivalOnly?1.05:.88);
        if(path!=null)r.getNavigation().moveTo(path,survivalOnly?1.05:.88);
        else r.getNavigation().stop();
        tick();
    }
    @Override public boolean canContinueToUse(){
        if(!(r.level() instanceof ServerLevel level)||r.isSleeping()||r.isPassenger()||r.isInWaterOrBubble()||level.getGameTime()>=until)return false;
        if(guard){
            var families=SettlerFamilies.get(level);
            return families.isGuardian(level,r)&&!families.canFetchAsSurvivor(level,r);
        }
        return stock!=null&&!stock.isRemoved()&&(!survivalOnly||stock.foodCount()>0&&r.hunger().hungry())
            &&(!r.getNavigation().isDone()||ResidentHome.close(r,target));
    }
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){
        if(!(r.level() instanceof ServerLevel level))return;
        if(guard){
            if(nursery!=null&&r.position().distanceToSqr(Vec3.atBottomCenterOf(nursery))<5.0){
                r.getNavigation().stop();
                r.homeLife().feedAtCradle(level,r);
                r.getLookControl().setLookAt(nursery.getX()+.5,nursery.getY()+.6,nursery.getZ()+.5);
            }
        } else if(stock!=null&&ResidentHome.close(r,target)&&ResidentHome.sameSideOfWall(level,r,target)){
            r.getNavigation().stop();
            if(stock.fridge())r.homeLife().useFridge(level,r,stock);else r.homeLife().useWardrobe(level,r,stock);
            stock=null;
            nextTry=level.getGameTime()+60;
        }
    }
    @Override public void stop(){r.getNavigation().stop();stock=null;nursery=null;path=null;target=null;}
}
