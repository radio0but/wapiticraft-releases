package fr.wapiticraft.musicians;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.pathfinder.Path;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

/** Owns the complete bedtime route so movement goals cannot interrupt a Strat return or bed approach. */
final class GuitarSleepReturnGoal extends Goal {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int BED_PATH_RETRY_TICKS = 20;
    private static final int BED_PATH_NO_PROGRESS_TICKS = 40;
    private static final int BED_TRACE_INTERVAL_TICKS = 10;
    private static final int MAX_BED_TRACE_SAMPLES = 64;
    private final MusicianEntity musician;
    private final GuitarPracticeGoal returnController;
    private long nextBedPathRetryAt;
    private BlockPos bedApproach;
    private Path bedApproachPath;
    private final Set<BlockPos> failedBedApproaches = new HashSet<>();
    private BlockPos routingBed;
    private double bestBedApproachDistance = Double.POSITIVE_INFINITY;
    private int bedRouteNoProgressTicks;
    private String bedNavigationDiagnostics = "not-attempted";
    private String lastBedApproachScan = "not-scanned";
    private long nextBedTraceAt;
    private int bedTraceSamples;

    GuitarSleepReturnGoal(MusicianEntity musician) {
        this.musician = musician;
        this.returnController = new GuitarPracticeGoal(musician);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean hasCarriedPracticeStack() {
        return GuitarPracticeGoal.shouldGuaranteeCarriedInstrumentDrop(musician);
    }

    @Override public boolean canUse() {
        return !musician.isSleeping() && MusicianNeeds.sleepReturnRequested(musician)
                && musician.level() instanceof ServerLevel level
                && MusicianNeeds.assignedBed(musician, level) != null;
    }

    @Override public boolean canContinueToUse() {
        return !musician.isSleeping() && MusicianNeeds.sleepReturnRequested(musician)
                && musician.level() instanceof ServerLevel level
                && MusicianNeeds.assignedBed(musician, level) != null;
    }

    @Override public void start() {
        nextBedPathRetryAt = 0L;
        bedApproach = null;
        bedApproachPath = null;
        failedBedApproaches.clear();
        routingBed = null;
        bedRouteNoProgressTicks = 0;
        bestBedApproachDistance = Double.POSITIVE_INFINITY;
        bedNavigationDiagnostics = "not-attempted";
        lastBedApproachScan = "not-scanned";
        nextBedTraceAt = 0L;
        bedTraceSamples = 0;
        if (musician.level() instanceof ServerLevel level) {
            tickBedtime(level);
        }
    }

    @Override public void tick() {
        if (musician.level() instanceof ServerLevel level) {
            tickBedtime(level);
        }
    }

    private void tickBedtime(ServerLevel level) {
        logBedRouteTrace(level, false);
        var assigned=MusicianNeeds.assignedBed(musician,level);
        if(assigned!=null)ShowTravelGoal.leaveOrdinarySeat(musician,level,assigned);
        if (hasCarriedPracticeStack()) {
            try {
                returnController.tickSleepReturn(level);
            } catch (IndexOutOfBoundsException exception) {
                LOGGER.error("Index error during bedtime Strat return for musician {} at {}",
                        musician.getUUID(), musician.blockPosition(), exception);
                throw exception;
            }
            return;
        }

        // Keep this same priority-1 goal running after the Strat is committed.
        // A separate lower-priority bed goal could be delayed or repeatedly
        // preempted while GoalSelector transitions between stages.
        BlockPos bed = MusicianNeeds.assignedBed(musician, level);
        if (bed == null) {
            bedApproach = null;
            bedApproachPath = null;
            bedNavigationDiagnostics = "assigned bed unavailable";
            return;
        }
        if (!bed.equals(routingBed)) {
            routingBed = bed;
            failedBedApproaches.clear();
            bedApproach = null;
            bedApproachPath = null;
            bedRouteNoProgressTicks = 0;
            bestBedApproachDistance = Double.POSITIVE_INFINITY;
            nextBedPathRetryAt = 0L;
        }
        double x = bed.getX() + 0.5D;
        double y = bed.getY() + 0.5D;
        double z = bed.getZ() + 0.5D;
        musician.getLookControl().setLookAt(x, y, z);
        if (musician.distanceToSqr(x, y, z) < 4.0D) {
            musician.getNavigation().stop();
            nextBedPathRetryAt = 0L;
            bedApproach = null;
            bedApproachPath = null;
            musician.startSleeping(bed);
            return;
        }
        if (bedApproach != null
                && (!isUsableApproach(level, bedApproach) || !bedApproach.closerThan(bed, 2.0D))) {
            musician.getNavigation().stop();
            bedApproach = null;
            bedApproachPath = null;
            bedRouteNoProgressTicks = 0;
            nextBedPathRetryAt = 0L;
        }
        if (bedApproach != null && !musician.getNavigation().isDone()
                && !musician.getNavigation().isStuck()) {
            Vec3 current = musician.position();
            double remaining = current.distanceToSqr(bedApproach.getX() + 0.5D,
                    bedApproach.getY(), bedApproach.getZ() + 0.5D);
            if (bestBedApproachDistance - remaining >= 0.25D) {
                bestBedApproachDistance = remaining;
                bedRouteNoProgressTicks = 0;
            } else if (++bedRouteNoProgressTicks >= BED_PATH_NO_PROGRESS_TICKS) {
                BlockPos stalledApproach = bedApproach;
                failedBedApproaches.add(stalledApproach);
                musician.getNavigation().stop();
                bedApproach = null;
                bedApproachPath = null;
                bedRouteNoProgressTicks = 0;
                bestBedApproachDistance = Double.POSITIVE_INFINITY;
                nextBedPathRetryAt = level.getGameTime();
                LOGGER.info("Musician bedtime approach stalled uuid={} time={} approach={} failedApproaches={}",
                        musician.getUUID(), level.getGameTime(), stalledApproach, failedBedApproaches);
            }
        }
        // Do not replace a valid path every few ticks: longer approaches need
        // time to consume their nodes, especially after dismounting a Create seat.
        // Restart only when navigation actually finishes or reports stuck.
        long now = level.getGameTime();
        if ((musician.getNavigation().isDone() || musician.getNavigation().isStuck())
                && now >= nextBedPathRetryAt) {
            BedApproach approach = findBedApproach(level, bed);
            if (approach == null) {
                bedApproach = null;
                bedApproachPath = null;
                nextBedPathRetryAt = now + BED_PATH_RETRY_TICKS;
                bedNavigationDiagnostics = "no-reachable-approach; " + lastBedApproachScan
                        + "; nextRetry=" + nextBedPathRetryAt;
                LOGGER.info("Musician bedtime route has no reachable approach uuid={} time={} pos={} bed={} {}",
                        musician.getUUID(), now, musician.position(), bed, bedNavigationDiagnostics);
                return;
            }
            bedApproach = approach.position();
            bestBedApproachDistance = musician.distanceToSqr(bedApproach.getX() + 0.5D,
                    bedApproach.getY(), bedApproach.getZ() + 0.5D);
            bedRouteNoProgressTicks = 0;
            // PathFinder can reuse/mutate its result while other cardinal cells
            // are probed. Rebuild the selected route after the scan so its
            // terminal node still corresponds to the chosen approach.
            bedApproachPath = pathToApproach(level, bedApproach);
            if (bedApproachPath == null || !bedApproachPath.canReach()) {
                failedBedApproaches.add(bedApproach);
                bedApproach = null;
                bedApproachPath = null;
                bedRouteNoProgressTicks = 0;
                bestBedApproachDistance = Double.POSITIVE_INFINITY;
                nextBedPathRetryAt = now + BED_PATH_RETRY_TICKS;
                bedNavigationDiagnostics = "selected approach lost path after scan; " + lastBedApproachScan;
                return;
            }
            boolean accepted = musician.getNavigation() instanceof ShowPathNavigation bedNavigation
                    ? bedNavigation.moveToBedPath(bedApproachPath)
                    : musician.getNavigation().moveTo(bedApproachPath, 1.0D);
            nextBedPathRetryAt = now + BED_PATH_RETRY_TICKS;
            bedNavigationDiagnostics = "approach=" + bedApproach + ", pathEnd="
                    + bedApproachPath.getNodePos(bedApproachPath.getNodeCount() - 1)
                    + ", moveToAccepted=" + accepted
                    + ", canReach=" + bedApproachPath.canReach()
                    + ", nodes=" + bedApproachPath.getNodeCount()
                    + ", pathDone=" + bedApproachPath.isDone()
                    + ", navTarget=" + musician.getNavigation().getTargetPos()
                    + ", navDone=" + musician.getNavigation().isDone()
                    + ", scan=" + lastBedApproachScan
                    + ", retryAt=" + nextBedPathRetryAt;
            LOGGER.info("Musician bedtime path retry uuid={} time={} {}", musician.getUUID(), now,
                    bedNavigationDiagnostics);
        }
    }

    private void logBedRouteTrace(ServerLevel level, boolean force) {
        long now = level.getGameTime();
        if (bedTraceSamples >= MAX_BED_TRACE_SAMPLES || (!force && now < nextBedTraceAt)) return;
        nextBedTraceAt = now + BED_TRACE_INTERVAL_TICKS;
        bedTraceSamples++;
        Path path = musician.getNavigation().getPath();
        int nextIndex = path == null ? -1 : path.getNextNodeIndex();
        BlockPos nextNode = path != null && nextIndex >= 0 && nextIndex < path.getNodeCount()
                ? path.getNodePos(nextIndex) : null;
        double nextNodeDistance = nextNode == null ? -1.0D
                : musician.distanceToSqr(nextNode.getX() + 0.5D, nextNode.getY(), nextNode.getZ() + 0.5D);
        BlockPos feetPos = musician.blockPosition();
        BlockPos headPos = feetPos.above();
        var feetState = level.getBlockState(feetPos);
        var headState = level.getBlockState(headPos);
        var floorState = level.getBlockState(feetPos.below());
        var moveControl = musician.getMoveControl();
        String runningGoals = musician.goalSelector.getAvailableGoals().stream()
                .filter(wrapped -> wrapped.isRunning())
                .map(wrapped -> wrapped.getGoal().getClass().getSimpleName())
                .sorted().collect(java.util.stream.Collectors.joining(","));
        BlockPos bed = MusicianNeeds.assignedBed(musician, level);
        LOGGER.info("Musician bedtime route trace uuid={} time={} sample={}/{} pos={} aabb={} onGround={} feet={} feetCollision={} head={} headCollision={} floor={} floorSturdy={} bed={} bedApproach={} approachPath={} navDone={} navStuck={} navTarget={} pathNodes={} pathNextIndex={} pathNextNode={} nextNodeDistanceSq={} pathEnd={} moveWanted={} wanted=({},{},{}) delta={} noProgressTicks={} remainingApproachDistanceSq={} runningGoals={}",
                musician.getUUID(), now, bedTraceSamples, MAX_BED_TRACE_SAMPLES, musician.position(),
                musician.getBoundingBox(), musician.onGround(), feetPos,
                !feetState.getCollisionShape(level, feetPos).isEmpty(), headPos,
                !headState.getCollisionShape(level, headPos).isEmpty(), floorState,
                floorState.isFaceSturdy(level, feetPos.below(), Direction.UP), bed, bedApproach,
                bedApproachPath == null ? "none" : "canReach=" + bedApproachPath.canReach()
                        + ",nodes=" + bedApproachPath.getNodeCount() + ",done=" + bedApproachPath.isDone(),
                musician.getNavigation().isDone(), musician.getNavigation().isStuck(),
                musician.getNavigation().getTargetPos(), path == null ? 0 : path.getNodeCount(),
                nextIndex, nextNode, nextNodeDistance, path == null || path.getNodeCount() == 0
                        ? null : path.getNodePos(path.getNodeCount() - 1),
                moveControl.hasWanted(), moveControl.getWantedX(), moveControl.getWantedY(),
                moveControl.getWantedZ(), musician.getDeltaMovement(), bedRouteNoProgressTicks,
                bedApproach == null ? -1.0D : musician.distanceToSqr(bedApproach.getX() + 0.5D,
                        bedApproach.getY(), bedApproach.getZ() + 0.5D), runningGoals);
    }

    private BedApproach findBedApproach(ServerLevel level, BlockPos bed) {
        BedApproach best = null;
        StringBuilder scan = new StringBuilder();
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos candidate = bed.relative(direction);
            if (scan.length() > 0) scan.append(';');
            scan.append(direction.getName()).append(':').append(candidate);
            if (failedBedApproaches.contains(candidate)) {
                scan.append("=stalled-previously");
                continue;
            }
            String unusable = approachFailure(level, candidate);
            if (unusable != null) {
                scan.append('=').append(unusable);
                continue;
            }
            if (!candidate.closerThan(bed, 2.0D)) {
                scan.append("=outside-sleep-range");
                continue;
            }
            Path path = pathToApproach(level, candidate);
            if (path == null || !path.canReach() || path.getNodeCount() == 0) {
                scan.append("=no-path");
                continue;
            }
            BlockPos endpoint = pathEnd(path);
            if (!isUsableApproach(level, endpoint) || !endpoint.closerThan(bed, 2.0D)) {
                scan.append("=unsafe-endpoint:").append(endpoint);
                continue;
            }
            scan.append("=pathReachable:").append(path.canReach()).append(",nodes:").append(path.getNodeCount());
            if (best == null || path.getNodeCount() < best.nodeCount())
                best = new BedApproach(endpoint, path.getNodeCount());
        }
        if (best == null && !failedBedApproaches.isEmpty()) {
            // Every safe side was tried without movement. Allow another bounded
            // attempt later so temporary blockers or changed terrain can recover.
            failedBedApproaches.clear();
            scan.append(";retry-cycle-reset");
            nextBedPathRetryAt = level.getGameTime() + BED_PATH_RETRY_TICKS;
        }
        lastBedApproachScan = scan.toString();
        if (best == null) return null;
        // Keep only the chosen position and route length from the scan, never
        // a PathFinder object that later candidate probes may have mutated.
        Path selectedPath = pathToApproach(level, best.position());
        if (selectedPath == null || !selectedPath.canReach() || selectedPath.getNodeCount() == 0) return null;
        BlockPos endpoint = pathEnd(selectedPath);
        return isUsableApproach(level, endpoint) && endpoint.closerThan(bed, 2.0D)
                ? new BedApproach(endpoint, selectedPath.getNodeCount()) : null;
    }

    private static BlockPos pathEnd(Path path) {
        return path.getNodePos(path.getNodeCount() - 1);
    }

    private Path pathToApproach(ServerLevel level, BlockPos candidate) {
        if (musician.getNavigation() instanceof ShowPathNavigation bedNavigation) {
            Path exact = bedNavigation.findBedPath(candidate, 0);
            return exact != null ? exact : bedNavigation.findBedPath(candidate, 1);
        }
        Path exact = musician.getNavigation().createPath(candidate, 0);
        if (exact != null && exact.canReach()) return exact;
        // A target within one walkable node is sufficient: sleep begins from
        // within two blocks of the bed, and the exact bed cell is obstructed.
        return musician.getNavigation().createPath(candidate, 1);
    }

    private boolean isUsableApproach(ServerLevel level, BlockPos pos) {
        return approachFailure(level, pos) == null;
    }

    private String approachFailure(ServerLevel level, BlockPos pos) {
        if (pos == null) return "no-position";
        if (!musician.isWithinRestriction(pos)) return "outside-restriction";
        if (!level.hasChunkAt(pos) || !level.hasChunkAt(pos.above()) || !level.hasChunkAt(pos.below())
                || !level.hasChunkAt(pos.above(2))) return "unloaded";
        if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty())
            return "feet-collision:" + level.getBlockState(pos);
        if (!level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty())
            return "head-collision:" + level.getBlockState(pos.above());
        if (!level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP))
            return "no-floor:" + level.getBlockState(pos.below());
        return null;
    }

    @Override public void stop() {
        returnController.stop();
        nextBedPathRetryAt = 0L;
        bedApproach = null;
        bedApproachPath = null;
        failedBedApproaches.clear();
        routingBed = null;
        bedRouteNoProgressTicks = 0;
        bestBedApproachDistance = Double.POSITIVE_INFINITY;
    }

    String diagnostics() { return returnController.returnDiagnostics(); }
    BlockPos lastStoredApproach() { return returnController.lastStoredApproach(); }
    String bedNavigationDiagnostics() { return bedNavigationDiagnostics; }

    private record BedApproach(BlockPos position, int nodeCount) {}
}
