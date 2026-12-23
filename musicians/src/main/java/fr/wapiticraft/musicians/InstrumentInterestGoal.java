package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.ModRegistry;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.block.state.BlockState;

/** Occasional, bounded inspection of nearby Toolkit instruments. Never loads chunks. */
public final class InstrumentInterestGoal extends Goal {
    private final MusicianEntity musician;
    private BlockPos target;
    private BlockPos approach;
    private int remaining;

    public InstrumentInterestGoal(MusicianEntity musician) {
        this.musician = musician;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override public boolean canUse() {
        if (musician.getRandom().nextInt(300) != 0) return false;
        BlockPos center = musician.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-6, -2, -6), center.offset(6, 2, 6))) {
            if (!musician.level().hasChunkAt(pos) || !musician.isWithinRestriction(pos)) continue;
            BlockState state = musician.level().getBlockState(pos);
            if (state.is(ModRegistry.PIANO.get()) || state.is(ModRegistry.GUITAR_STAND.get()) || state.is(ModRegistry.DRUM_MAT.get())) {
                BlockPos safeApproach = findSafeApproach(pos);
                if (safeApproach == null) continue;
                target = pos.immutable();
                approach = safeApproach;
                return true;
            }
        }
        return false;
    }

    @Override public void start() {
        remaining = 160;
        if(approach!=null&&musician.level() instanceof net.minecraft.server.level.ServerLevel level)ShowTravelGoal.leaveOrdinarySeat(musician,level,approach);
        Path path = pathTo(approach);
        if (path == null || !path.canReach() || path.getNodeCount() == 0
                || !path.getNodePos(path.getNodeCount() - 1).equals(approach)) {
            remaining = 0;
            return;
        }
        musician.getNavigation().moveTo(path, .8D);
    }
    @Override public boolean canContinueToUse() {
        return remaining > 0 && target != null && approach != null
                && musician.level().hasChunkAt(target) && musician.level().hasChunkAt(approach)
                && musician.isWithinRestriction(approach);
    }
    @Override public void tick() {
        remaining--;
        musician.getLookControl().setLookAt(target.getX() + .5, target.getY() + .5, target.getZ() + .5);
        if (musician.distanceToSqr(approach.getX() + .5D, approach.getY(), approach.getZ() + .5D) <= .64D)
            musician.getNavigation().stop();
    }
    @Override public void stop() {
        musician.getNavigation().stop();
        target = null;
        approach = null;
    }

    private BlockPos findSafeApproach(BlockPos instrument) {
        BlockPos best = null;
        int bestNodes = Integer.MAX_VALUE;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos candidate = instrument.relative(direction);
            if (!isSafeApproach(candidate)) continue;
            Path path = pathTo(candidate);
            if (path == null || !path.canReach() || path.getNodeCount() == 0) continue;
            BlockPos end = path.getNodePos(path.getNodeCount() - 1);
            if (!isSafeApproach(end) || Math.abs(end.getX() - instrument.getX())
                    + Math.abs(end.getZ() - instrument.getZ()) != 1 || end.getY() != instrument.getY()) continue;
            if (path.getNodeCount() < bestNodes) {
                best = end.immutable();
                bestNodes = path.getNodeCount();
            }
        }
        return best;
    }

    private boolean isSafeApproach(BlockPos pos) {
        if (!musician.level().hasChunkAt(pos) || !musician.level().hasChunkAt(pos.above())
                || !musician.level().hasChunkAt(pos.below()) || !musician.isWithinRestriction(pos)) return false;
        return musician.level().getBlockState(pos).getCollisionShape(musician.level(), pos).isEmpty()
                && musician.level().getBlockState(pos.above()).getCollisionShape(musician.level(), pos.above()).isEmpty()
                && musician.level().getBlockState(pos.below()).isFaceSturdy(musician.level(), pos.below(), Direction.UP);
    }

    private Path pathTo(BlockPos destination) {
        PathNavigation navigation = musician.getNavigation();
        Path exact = navigation.createPath(destination, 0);
        if (exact != null && exact.canReach()) return exact;
        return navigation.createPath(destination, 1);
    }
}
