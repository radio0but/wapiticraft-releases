package fr.wapiticraft.settlers;

import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;

/** Destination-specific city trips. Ordinary wandering and combat keep their local range. */
final class SettlerTravel {
    static final int RADIUS = 96;
    private static final int LONG_ROUTE_QUOTA = 16;
    private static final WeakHashMap<ServerLevel, Quota> QUOTAS = new WeakHashMap<>();
    private static final class Quota { long tick = -1; int used; }

    static Path route(Resident r, BlockPos target) {
        return target == null ? null : route(r, Set.of(target));
    }

    static Path route(Resident r, Set<BlockPos> targets) {
        return r.level() instanceof ServerLevel level && r.getNavigation() instanceof Navigation navigation
            ? navigation.plan(level, targets) : null;
    }

    static long timeBudget(Resident resident, Path path, int minimum, double speed) {
        // Slower elders need longer to traverse the same physical route, not false UNREACHABLE outcomes.
        double factor=resident.mobilityScale();
        if (path == null) return (long)Math.ceil(minimum/factor);
        double length = 0;
        for (int i = 1; i < path.getNodeCount(); i++)
            length += path.getNode(i - 1).distanceTo(path.getNode(i));
        return (long)Math.ceil(Math.max(minimum, Math.min(2400L, 160L + (long)Math.ceil(length * 10.0 / speed)))/factor);
    }

    static final class Navigation extends GroundPathNavigation {
        // GoalSelector can plan a replacement before calling stop() on the old goal.
        // Proposals are tied to the Path instance, not transient navigation state.
        private record Plan(int range,int padding,boolean above,int reach,boolean town) {}
        private final WeakHashMap<Path,Plan> plans=new WeakHashMap<>();
        private int travellingRange;
        private boolean travelling, recomputingPath;

        Navigation(Resident resident, Level level) { super(resident, level); }

        Path plan(ServerLevel level, Set<BlockPos> candidates) {
            BlockPos from = mob.blockPosition();
            Set<BlockPos> loaded = candidates.stream()
                .filter(p -> p.closerThan(from, RADIUS + 2.0) && level.hasChunkAt(p)
                    && level.getWorldBorder().isWithinBounds(p))
                .collect(Collectors.toUnmodifiableSet());
            if (loaded.isEmpty()) return null;
            int range=range(loaded);
            Path result = probe(level, loaded, 8, false, 0, range,true);
            // A city route may initially point away from its destination to exit a
            // building or descend stairs. A straight-line budget can cut off a
            // perfectly walkable detour. Retry only a genuine partial result and
            // keep the same global pathfinding quota / bounded search radius.
            if(result!=null&&!result.canReach()&&result.getNodeCount()>1){
                int extended=Math.min(132,Math.max(96,(int)Math.ceil(range*1.35)));
                if(extended>range){
                    result=probe(level,loaded,8,false,0,extended,true);
                    range=extended;
                }
            }
            if (result == null || !result.canReach() || !loaded.contains(result.getTarget())) return null;
            plans.put(result,new Plan(range,8,false,0,true));
            return result;
        }

        private int range(Set<BlockPos> targets){
            double length=targets.stream().mapToDouble(p -> Math.sqrt(p.distSqr(mob.blockPosition()))).max().orElse(0);
            return Math.max(40,Math.min(132,(int)Math.ceil(12+length*1.38)));
        }
        private boolean claimQuota(ServerLevel level,int range){
            if(range<=48)return true;
            Quota quota=QUOTAS.computeIfAbsent(level,ignored->new Quota());
            if(quota.tick!=level.getGameTime()){quota.tick=level.getGameTime();quota.used=0;}
            if(quota.used>=LONG_ROUTE_QUOTA)return false;
            quota.used++;return true;
        }
        // Goal canUse probes must never overwrite the active navigation target or reset its stuck timer.
        // Vanilla createPath mutates those fields even when it produces only a partial, unreachable path.
        private Path probe(ServerLevel level,Set<BlockPos> targets,int padding,boolean above,int reach,int range,boolean town){
            if(!canUpdatePath()||mob.getY()<level.getMinBuildHeight())return null;
            if(town&&!claimQuota(level,range))return null;
            var evaluator=new net.minecraft.world.level.pathfinder.WalkNodeEvaluator();
            var live=getNodeEvaluator();evaluator.setCanPassDoors(live.canPassDoors());evaluator.setCanOpenDoors(live.canOpenDoors());
            evaluator.setCanFloat(live.canFloat());evaluator.setCanWalkOverFences(live.canWalkOverFences());
            int nodes=(int)Math.floor(mob.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE)*16);
            var finder=new net.minecraft.world.level.pathfinder.PathFinder(evaluator,nodes);
            BlockPos center=above?mob.blockPosition().above():mob.blockPosition();int radius=range+padding;
            var region=new net.minecraft.world.level.PathNavigationRegion(level,center.offset(-radius,-radius,-radius),center.offset(radius,radius,radius));
            return finder.findPath(region,mob,targets,range,reach,town?(range>48?2.5F:1.8F):1.0F);
        }
        private Path compute(ServerLevel level,Set<BlockPos> targets,int padding,boolean above,int reach,boolean quota,int minimumRange){
            int range=Math.max(minimumRange,range(targets));
            if(quota&&!claimQuota(level,range))return null;
            setMaxVisitedNodesMultiplier(range > 48 ? 2.5F : 1.8F);
            try {
                // Vanilla's navigation region reads loaded chunks with getChunkNow; it does not generate terrain.
                return super.createPath(targets, padding, above, reach, range);
            } finally { resetMaxVisitedNodesMultiplier(); }
        }

        @Override public boolean moveTo(Path candidate, double speed) {
            var plan = candidate==null?null:plans.remove(candidate);
            if(plan!=null&&level instanceof ServerLevel server){
                // Recreate the selected proposal through vanilla only on commitment.
                // In particular, stop() on a previous goal cannot erase the new proposal.
                BlockPos target=candidate.getTarget();
                Path committed=plan.town
                    ?compute(server,Set.of(target),plan.padding,plan.above,plan.reach,false,plan.range)
                    :super.createPath(Set.of(target),plan.padding,plan.above,plan.reach,(float)plan.range);
                if(committed==null||(plan.town&&!committed.canReach())||!target.equals(committed.getTarget()))return false;
                candidate=committed;
            }
            boolean same=candidate!=null&&candidate==getPath();
            boolean kept = super.moveTo(candidate, speed);
            if(plan!=null){travelling=kept&&plan.town;travellingRange=travelling?plan.range:0;}
            else if(!kept||!same){travelling=false;travellingRange=0;}
            return kept;
        }

        @Override protected void doStuckDetection(net.minecraft.world.phys.Vec3 position) {
            // A distant trip has many waypoints. Measure time stuck at this waypoint,
            // not accumulated delay from all the waypoints the resident already passed.
            if (travelling && getPath() != null && !getPath().isDone()
                && !getPath().getNextNodePos().equals(timeoutCachedNode)) {
                timeoutTimer = 0;
            }
            super.doStuckDetection(position);
        }

        @Override public void recomputePath() {
            recomputingPath = true;
            try { super.recomputePath(); }
            finally { recomputingPath = false; }
            if (travelling && getPath() != null && !getPath().canReach()) stop();
        }

        @Override protected Path createPath(Set<BlockPos> targets,int padding,boolean above,int reach,float range) {
            if(!(level instanceof ServerLevel server))return super.createPath(targets,padding,above,reach,range);
            if(recomputingPath){
                if(!travelling)return super.createPath(targets,padding,above,reach,range);
                Set<BlockPos> loaded=targets.stream().filter(p->server.hasChunkAt(p)
                    &&p.closerThan(mob.blockPosition(),RADIUS+2.0)&&server.getWorldBorder().isWithinBounds(p))
                    .collect(Collectors.toUnmodifiableSet());
                return loaded.isEmpty()?null:compute(server,loaded,padding,above,reach,true,travellingRange);
            }
            if(targets.isEmpty())return null;
            // Ordinary vanilla probes must also be side-effect-free until a caller commits.
            // Maintain ordinary follow range and 1.0 node-budget multiplier.
            int localRange=(int)Math.ceil(range);
            Path result=probe(server,targets,padding,above,reach,localRange,false);
            if(result!=null)plans.put(result,new Plan(localRange,padding,above,reach,false));
            return result;
        }

        @Override public void stop() {
            travelling = false;
            travellingRange=0;
            // Do not clear proposals: a replacing goal may have planned one before this stop.
            super.stop();
        }
    }
}
