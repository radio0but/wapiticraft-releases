package fr.wapiticraft.settlers;

import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;

/** Destination-specific city trips. Ordinary wandering, combat and bed discovery keep their old range. */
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
        private boolean travelling, recomputingTownPath;

        Navigation(Resident resident, Level level) { super(resident, level); }

        Path plan(ServerLevel level, Set<BlockPos> candidates) {
            BlockPos from = mob.blockPosition();
            Set<BlockPos> loaded = candidates.stream()
                .filter(p -> p.closerThan(from, RADIUS + 2.0) && level.hasChunkAt(p)
                    && level.getWorldBorder().isWithinBounds(p))
                .collect(Collectors.toUnmodifiableSet());
            if (loaded.isEmpty()) return null;
            Path result = compute(level, loaded, 8, false, 0);
            if (result == null || !result.canReach() || !loaded.contains(result.getTarget())) return null;
            plannedTownPath = result;
            return result;
        }

        private Path compute(ServerLevel level, Set<BlockPos> targets, int padding, boolean above, int reach) {
            double length = targets.stream().mapToDouble(p -> Math.sqrt(p.distSqr(mob.blockPosition()))).max().orElse(0);
            int range = Math.max(40, Math.min(132, (int)Math.ceil(12 + length * 1.38)));
            if (range > 48) {
                Quota quota = QUOTAS.computeIfAbsent(level, ignored -> new Quota());
                if (quota.tick != level.getGameTime()) { quota.tick = level.getGameTime(); quota.used = 0; }
                if (quota.used >= LONG_ROUTE_QUOTA) return null;
                quota.used++;
            }
            setMaxVisitedNodesMultiplier(range > 48 ? 2.5F : 1.8F);
            try {
                // Vanilla's navigation region reads loaded chunks with getChunkNow; it does not generate terrain.
                return super.createPath(targets, padding, above, reach, range);
            } finally { resetMaxVisitedNodesMultiplier(); }
        }

        @Override public boolean moveTo(Path candidate, double speed) {
            boolean town = candidate != null && candidate == plannedTownPath;
            boolean kept = super.moveTo(candidate, speed);
            travelling = kept && town;
            plannedTownPath = null;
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
            return loaded.isEmpty() ? null : compute(server, loaded, padding, above, reach);
        }

        @Override public void stop() {
            travelling = false;
            plannedTownPath = null;
            super.stop();
        }
    }
}