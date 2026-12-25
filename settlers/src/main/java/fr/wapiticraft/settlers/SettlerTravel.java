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

    static long timeBudget(Path path, int minimum, double speed) {
        if (path == null) return minimum;
        double length = 0;
        for (int i = 1; i < path.getNodeCount(); i++)
            length += path.getNode(i - 1).distanceTo(path.getNode(i));
        return Math.max(minimum, Math.min(2400L, 160L + (long)Math.ceil(length * 10.0 / speed)));
    }

    static final class Navigation extends GroundPathNavigation {
        private Path plannedTownPath;
        private int plannedRange, travellingRange;
        private boolean travelling, recomputingTownPath;

        Navigation(Resident resident, Level level) { super(resident, level); }

        Path plan(ServerLevel level, Set<BlockPos> candidates) {
            BlockPos from = mob.blockPosition();
            Set<BlockPos> loaded = candidates.stream()
                .filter(p -> p.closerThan(from, RADIUS + 2.0) && level.hasChunkAt(p)
                    && level.getWorldBorder().isWithinBounds(p))
                .collect(Collectors.toUnmodifiableSet());
            if (loaded.isEmpty()) return null;
            int range=range(loaded);
            Path result = probe(level, loaded, 8, false, 0, range);
            // A city route may initially point away from its destination to exit a
            // building or descend stairs. A straight-line budget can cut off a
            // perfectly walkable detour. Retry only a genuine partial result and
            // keep the same global pathfinding quota / bounded search radius.
            if(result!=null&&!result.canReach()&&result.getNodeCount()>1){
                int extended=Math.min(132,Math.max(96,(int)Math.ceil(range*1.35)));
                if(extended>range){
                    result=probe(level,loaded,8,false,0,extended);
                    range=extended;
                }
            }
            if (result == null || !result.canReach() || !loaded.contains(result.getTarget())) return null;
            plannedTownPath = result;
            plannedRange=range;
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
        private Path probe(ServerLevel level,Set<BlockPos> targets,int padding,boolean above,int reach,int range){
            if(!canUpdatePath()||mob.getY()<level.getMinBuildHeight())return null;
            if(!claimQuota(level,range))return null;
            var evaluator=new net.minecraft.world.level.pathfinder.WalkNodeEvaluator();
            var live=getNodeEvaluator();evaluator.setCanPassDoors(live.canPassDoors());evaluator.setCanOpenDoors(live.canOpenDoors());
            evaluator.setCanFloat(live.canFloat());evaluator.setCanWalkOverFences(live.canWalkOverFences());
            int nodes=(int)Math.floor(mob.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE)*16);
            var finder=new net.minecraft.world.level.pathfinder.PathFinder(evaluator,nodes);
            BlockPos center=above?mob.blockPosition().above():mob.blockPosition();int radius=range+padding;
            var region=new net.minecraft.world.level.PathNavigationRegion(level,center.offset(-radius,-radius,-radius),center.offset(radius,radius,radius));
            return finder.findPath(region,mob,targets,range,reach,range>48?2.5F:1.8F);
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
            boolean town = candidate != null && candidate == plannedTownPath;
            plannedTownPath=null;
            if(town&&level instanceof ServerLevel server){
                // Commit only a selected route to the live navigator; this is where vanilla may set targetPos.
                BlockPos target=candidate.getTarget();
                Path committed=compute(server,Set.of(target),8,false,0,false,plannedRange);
                if(committed==null||!committed.canReach()||!target.equals(committed.getTarget()))return false;
                candidate=committed;
            }
            boolean kept = super.moveTo(candidate, speed);
            travelling = kept && town;
            travellingRange=travelling?plannedRange:0;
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
            recomputingTownPath = travelling && !isDone();
            try { super.recomputePath(); }
            finally { recomputingTownPath = false; }
            if (travelling && getPath() != null && !getPath().canReach()) stop();
        }

        @Override protected Path createPath(Set<BlockPos> targets, int padding, boolean above, int reach) {
            if (!recomputingTownPath || !(level instanceof ServerLevel server))
                return super.createPath(targets, padding, above, reach);
            Set<BlockPos> loaded = targets.stream().filter(p -> server.hasChunkAt(p)
                && p.closerThan(mob.blockPosition(), RADIUS + 2.0)
                && server.getWorldBorder().isWithinBounds(p)).collect(Collectors.toUnmodifiableSet());
            return loaded.isEmpty() ? null : compute(server, loaded, padding, above, reach,true,travellingRange);
        }

        @Override public void stop() {
            travelling = false;
            travellingRange=0;
            plannedTownPath = null;
            super.stop();
        }
    }
}