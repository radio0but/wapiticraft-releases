package fr.wapiticraft.musicians;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;

final class ShowPathNavigation extends GroundPathNavigation {
    // The stage can be close across a wall even when the route through a door is long.
    private static final float SHOW_RANGE = 256;
    private static final float SHOW_NODE_MULTIPLIER = 4;
    // A bed within the village restriction can still require a long staircase
    // detour. Keep this budget local to assigned-bed return; never globally
    // expand every navigation goal or use a partial route to claim sleep.
    // Vanilla's explored walked-distance can exceed the final route length
    // on an upstairs detour. A synthetic 37-node route first reached at 96.
    private static final float BED_RANGE = 96;
    private static final float BED_NODE_MULTIPLIER = 4;
    private BlockPos bedPathTarget;
    private boolean followingShowPath;

    ShowPathNavigation(MusicianEntity musician, Level level) {
        super(musician, level);
    }

    boolean moveToShowPosition(Set<BlockPos> positions) {
        bedPathTarget = null;
        Path route = findShowPath(positions);
        if (route == null) {
            stop();
            return false;
        }
        followingShowPath = moveTo(route, 1.1);
        return followingShowPath;
    }

    private Path findShowPath(Set<BlockPos> positions) {
        setMaxVisitedNodesMultiplier(SHOW_NODE_MULTIPLIER);
        try {
            double distance = positions.stream().mapToDouble(p -> Math.sqrt(p.distSqr(mob.blockPosition()))).max().orElse(0);
            float range = (float)Math.min(SHOW_RANGE, Math.max(128, 32 + distance * 2.0));
            Path route = super.createPath(positions, 8, false, 0, range);
            if (route == null || route.getEndNode() == null) return null;
            if (route.canReach()) return route;
            // A long trip may only be planned through currently loaded streets.
            // Follow a substantial advance and replan when the current segment ends.
            double remaining = Math.sqrt(route.getEndNode().asBlockPos().distSqr(route.getTarget()));
            double from = Math.sqrt(mob.blockPosition().distSqr(route.getTarget()));
            return from > 40 && route.getNodeCount() > 5 && from - remaining >= 8 ? route : null;
        } finally {
            resetMaxVisitedNodesMultiplier();
        }
    }

    private boolean bedApproachAllowed(BlockPos position) {
        if (!(mob instanceof MusicianEntity musician) || !(level instanceof ServerLevel server)
                || !MusicianNeeds.sleepReturnRequested(musician)) return false;
        BlockPos bed = MusicianNeeds.assignedBed(musician, server);
        return bed != null && position.closerThan(bed, 2.0D)
                && musician.isWithinRestriction(position) && server.hasChunkAt(position);
    }

    Path findBedPath(BlockPos position, int accuracy) {
        if (!bedApproachAllowed(position)) return null;
        Path shortRoute = super.createPath(position, accuracy);
        if (shortRoute != null && shortRoute.canReach()) return shortRoute;
        setMaxVisitedNodesMultiplier(BED_NODE_MULTIPLIER);
        try {
            Path route = super.createPath(Set.of(position), 8, false, accuracy, BED_RANGE);
            return route != null && route.canReach() ? route : null;
        } finally {
            resetMaxVisitedNodesMultiplier();
        }
    }

    boolean moveToBedPath(Path route) {
        if (route == null || !route.canReach() || !bedApproachAllowed(route.getTarget())) return false;
        followingShowPath = false;
        bedPathTarget = null;
        boolean accepted = super.moveTo(route, 1.0D);
        if (accepted) bedPathTarget = route.getTarget().immutable();
        return accepted;
    }

    @Override
    public Path createPath(BlockPos position, int accuracy) {
        // Vanilla recomputes active paths when nearby blocks change.
        if (followingShowPath) return findShowPath(Set.of(position));
        if (position.equals(bedPathTarget) && bedApproachAllowed(position)) return findBedPath(position, accuracy);
        return super.createPath(position, accuracy);
    }

    @Override
    public void stop() {
        followingShowPath = false;
        bedPathTarget = null;
        super.stop();
    }
}
