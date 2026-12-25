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
    private boolean guard,urgentCare;
    private Path path;
    private BlockPos target,chair;
    private boolean tableServed;
    private long nextTry,until;
    SettlerHomeGoal(Resident r,boolean survivalOnly){this.r=r;this.survivalOnly=survivalOnly;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel level)||r.isBaby()||r.isSleeping()||r.isInWaterOrBubble()
                ||r.isPassenger()||level.getGameTime()<nextTry||survivalOnly&&!mustEatNow(level))return false;
        nextTry=level.getGameTime()+20;
        var home=r.homeLife();
        stock=null;path=null;target=null;chair=null;tableServed=false;guard=false;urgentCare=false;
        var families=SettlerFamilies.get(level);
        if(survivalOnly){
            nursery=families.nurseryOf(level,r);
            urgentCare=nursery!=null&&families.childUrgent(level,r)&&home.foodCarried()>0;
            if(urgentCare){
                guard=true;
                if(r.position().distanceToSqr(Vec3.atBottomCenterOf(nursery))<5.0)return true;
                path=ResidentHome.route(level,r,nursery,false);
                if(path!=null)return true;
                guard=false;urgentCare=false;
            }
            var fridge=home.fridge(level,r);
            return fridge!=null&&home.fridgeTask(level,r,fridge)&&plan(level,fridge);
        }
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
    private boolean mustEatNow(ServerLevel level){
        return SettlerFamilies.get(level).childUrgent(level,r)||r.hunger().hungry()&&(!YuleParties.holdsBed(level,r)||r.hunger().urgent());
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
        until=r.level().getGameTime()+SettlerTravel.timeBudget(r,path,guard?65:260,survivalOnly?1.05:.88);
        if(path!=null)r.getNavigation().moveTo(path,survivalOnly?1.05:.88);
        else r.getNavigation().stop();
        tick();
    }
    @Override public boolean canContinueToUse(){
        if(!(r.level() instanceof ServerLevel level)||r.isSleeping()||r.isInWaterOrBubble()||level.getGameTime()>=until)return false;
        if(chair!=null)return tableServed?r.isPassenger()&&chair.equals(r.venueChair()):stock!=null;
        if(r.isPassenger())return false;
        if(guard){
            var families=SettlerFamilies.get(level);
            return urgentCare?families.childUrgent(level,r)&&r.homeLife().foodCarried()>0:families.isGuardian(level,r)&&!families.canFetchAsSurvivor(level,r);
        }
        return stock!=null&&!stock.isRemoved()&&(!survivalOnly||mustEatNow(level)&&r.homeLife().fridgeTask(level,r,stock))
            &&(!r.getNavigation().isDone()||ResidentHome.close(r,target));
    }
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){
        if(!(r.level() instanceof ServerLevel level))return;
        if(chair!=null){
            if(tableServed){
                if(YuleParties.tabletop(level,chair)==null){r.stopRiding();until=level.getGameTime();}
                else VenueSeat.faceOccupant(level.getBlockState(chair),r);
                return;
            }
            if(r.hunger().urgent()||!VenueDirectory.exists(level,chair,false)||YuleParties.tabletop(level,chair)==null
                ||com.simibubi.create.content.contraptions.actors.seat.SeatBlock.isSeatOccupied(level,chair)){
                finishMeal(level,null);return;
            }
            if(!ResidentHome.close(r,target)&&!r.getNavigation().isDone())return;
            if(!ResidentHome.close(r,target)||!ResidentHome.sameSideOfWall(level,r,target)){finishMeal(level,null);return;}
            com.simibubi.create.content.contraptions.actors.seat.SeatBlock.sitDown(level,chair,r);
            if(!chair.equals(r.venueChair())){finishMeal(level,null);return;}
            VenueSeat.faceOccupant(level.getBlockState(chair),r);
            finishMeal(level,chair);
            return;
        }
        if(guard){
            if(nursery!=null&&r.position().distanceToSqr(Vec3.atBottomCenterOf(nursery))<5.0){
                r.getNavigation().stop();
                r.homeLife().feedAtCradle(level,r);
                r.getLookControl().setLookAt(nursery.getX()+.5,nursery.getY()+.6,nursery.getZ()+.5);
            }
        } else if(stock!=null&&ResidentHome.close(r,target)&&ResidentHome.sameSideOfWall(level,r,target)){
            r.getNavigation().stop();
            if(stock.fridge()){
                if(seekTable(level))return;
                r.homeLife().useFridge(level,r,stock);
            }else r.homeLife().useWardrobe(level,r,stock);
            stock=null;
            nextTry=level.getGameTime()+60;
        }
    }
    private boolean seekTable(ServerLevel level){
        if(r.hunger().urgent()||SettlerFamilies.get(level).childUrgent(level,r)||!r.homeLife().wantsMeal(level,r)||stock.foodCount()==0||YuleParties.holdsBed(level,r))return false;
        var venues=VenueDirectory.get(level);
        for(var spot:YuleParties.homeSeats(level,ResidentHome.room(level,stock.getBlockPos()),stock.getBlockPos()).stream().limit(6).toList()){
            boolean nearby=ResidentHome.close(r,spot.approach())&&ResidentHome.sameSideOfWall(level,r,spot.approach());
            var route=nearby?null:ResidentHome.exactPath(r,java.util.Set.of(spot.approach()));
            if(!nearby&&route==null||!venues.reserve(spot.seat(),r.getUUID(),level.getGameTime()))continue;
            chair=spot.seat();target=spot.approach();path=route;
            until=level.getGameTime()+75;
            if(route!=null)r.getNavigation().moveTo(route,1.0);
            return true;
        }
        return false;
    }
    private void finishMeal(ServerLevel level,BlockPos seat){
        if(stock!=null)r.homeLife().useFridge(level,r,stock,seat);
        stock=null;
        r.getNavigation().stop();
        tableServed=seat!=null;
        until=level.getGameTime()+(tableServed?64:0);
        if(tableServed)VenueDirectory.get(level).reserve(chair,r.getUUID(),level.getGameTime());
        nextTry=level.getGameTime()+80;
    }
    @Override public void stop(){
        r.getNavigation().stop();
        if(chair!=null&&r.level() instanceof ServerLevel level){
            // Give up the table rather than skipping a meal when furniture/navigation changes.
            if(stock!=null&&r.hunger().urgent()&&r.isAlive()&&r.distanceToSqr(Vec3.atBottomCenterOf(stock.getBlockPos()))<64)
                r.homeLife().useFridge(level,r,stock);
            if(chair.equals(r.venueChair()))r.stopRiding();
            VenueDirectory.get(level).release(chair,r.getUUID());
        }
        stock=null;nursery=null;path=null;target=null;chair=null;tableServed=false;
    }
}
