package fr.wapiticraft.musicians;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;

final class ShowPathNavigation extends GroundPathNavigation {
    // The stage can be close across a wall even when the route through a door is long.
    private static final float SHOW_RANGE = 256;
    private static final float SHOW_NODE_MULTIPLIER = 4;
    private boolean followingShowPath;

    ShowPathNavigation(MusicianEntity musician, Level level) {
        super(musician, level);
    }

    boolean moveToShowPosition(Set<BlockPos> positions) {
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

    @Override
    public Path createPath(BlockPos position, int accuracy) {
        // Vanilla recomputes active paths when nearby blocks change.
        return followingShowPath ? findShowPath(Set.of(position)) : super.createPath(position, accuracy);
    }

    @Override
    public void stop() {
        followingShowPath = false;
        super.stop();
    }
}
