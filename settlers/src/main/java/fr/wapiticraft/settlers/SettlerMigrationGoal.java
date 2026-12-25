package fr.wapiticraft.settlers;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Persistent departures, bounded pathfinding, and actual hunger while travelling. Never force loads a chunk. */
final class SettlerMigrationGoal extends Goal {
    private static final int[][] HEADINGS={{1,0},{1,1},{0,1},{-1,1},{-1,0},{-1,-1},{0,-1},{1,-1}};
    private final Resident r;
    private long next;
    private Path path;
    SettlerMigrationGoal(Resident r){this.r=r;setFlags(EnumSet.of(Flag.MOVE));}
    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel s)||!s.dimensionType().natural()||r.isBaby()||r.isInWaterOrBubble()
                ||r.isSleeping()||r.isPassenger()||r.isTalking()||r.homeCareActive(s)||s.getGameTime()<next)return false;
        next=s.getGameTime()+55+Math.floorMod(r.getId(),17);
        var interests=r.interest();
        if(!interests.migrant()){
            if(!interests.ready(r,s))return false;
            interests.startJourney(r,s);
        }
        if(settle(s))return false;
        var origin=interests.departure();
        var dir=HEADINGS[interests.heading()];
        var heading=new Vec3(dir[0],0,dir[1]);
        Path exploratory=null;
        double score=-Double.MAX_VALUE;
        for(int i=0;i<5;i++){
            var candidate=LandRandomPos.getPosTowards(r,24,9,r.position().add(heading.scale(30)));
            if(candidate==null)continue;
            var dest=BlockPos.containing(candidate);
            if(!s.hasChunkAt(dest)||!s.getWorldBorder().isWithinBounds(dest)||dest.distSqr(r.blockPosition())<20)continue;
            var trial=r.getNavigation().createPath(dest,0);
            if(trial==null||!trial.canReach()||!dest.equals(trial.getTarget()))continue;
            double progress=dest.distSqr(origin)-r.blockPosition().distSqr(origin);
            if(progress>score){score=progress;exploratory=trial;}
        }
        if(exploratory==null){interests.heading(interests.heading()+(r.getRandom().nextBoolean()?1:-1));return false;}
        path=exploratory;return true;
    }
    private boolean settle(ServerLevel s){
        var origin=r.interest().departure();
        if(r.blockPosition().distSqr(origin)<64*64)return false;
        var wanted=r.shopLife().interest(r);
        var shops=ShopDirectory.get(s).nearby(s,r.blockPosition(),28);
        for(var shop:shops.stream().limit(8).toList()){
            if(!ResidentInterest.hasStock(s,shop,wanted))continue;
            var shopRoute=r.getNavigation().createPath(shop.entry(),0);
            if(!shop.inside(r.blockPosition())&&(shopRoute==null||!shopRoute.canReach()))continue;
            var beds=SettlerBeds.get(s);
            for(var home:beds.nearestFree(s,r.blockPosition()).stream().filter(b->b.closerThan(shop.entry(),35)).limit(6).toList()){
                var homeRoute=SettlerBedGoal.route(s,r,home);
                if(homeRoute!=null&&beds.claim(s,home,r.getUUID())){
                    r.interest().finishJourney();r.arrivedAtNewHome(home);r.homeChanged();return true;
                }
            }
        }
        return false;
    }
    @Override public void start(){r.getNavigation().moveTo(path,1.02);}
    @Override public boolean canContinueToUse(){
        return r.interest().migrant()&&!r.isSleeping()&&!r.isInWaterOrBubble()&&!r.isTalking()
            &&!r.getNavigation().isDone();
    }
    @Override public void stop(){r.getNavigation().stop();path=null;}
}
