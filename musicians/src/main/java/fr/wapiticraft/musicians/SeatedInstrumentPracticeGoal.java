package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.DrumMatBlock;
import fr.wapiticraft.tools.InstrumentSeatRegistry;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.core.Direction;
import org.slf4j.Logger;

/** Shared server-side seat, needs and skill loop for a recruited drummer or pianist. */
abstract class SeatedInstrumentPracticeGoal extends Goal {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SEARCH_RADIUS = 8;
    private static final int SEARCH_VERTICAL_RADIUS = 3;
    private static final int SEARCH_INTERVAL_TICKS = 200;
    private static final int NAV_RETRY_TICKS = 20;
    private static final int MAX_APPROACH_TICKS = 600;
    // Create seats are collision props; a path can settle at the nearest walkable cell
    // 2 blocks away, so mounting must tolerate that reachable stopping distance.
    private static final double MOUNT_DISTANCE_SQR = 6.25D;
    private static final int SEARCH_DIAGNOSTIC_INTERVAL_TICKS = 1200;
    private static final int NAV_DIAGNOSTIC_INTERVAL_TICKS = 100;
    private static final int APPROACH_TRACE_INTERVAL_TICKS = 10;
    private static final int MAX_APPROACH_TRACE_SAMPLES = 64;

    protected final MusicianEntity musician;
    private final PracticeInstrument instrument;
    private final ResourceLocation seatType;
    private BlockPos seatPos;
    private BlockPos stationPos;
    private BlockPos approachPos;
    private boolean seated;
    private long nextSearchAt;
    private long nextNavAt;
    private int approachTicks;
    private long nextSearchDiagnosticAt;
    private long nextNavDiagnosticAt;
    private long nextApproachTraceAt;
    private int approachTraceSamples;
    private String lastCandidateScan = "not scanned";

    SeatedInstrumentPracticeGoal(MusicianEntity musician, PracticeInstrument instrument, ResourceLocation seatType) {
        this.musician = musician;
        this.instrument = instrument;
        this.seatType = seatType;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /** Session XP, fatigue and the shared quota advance on each real server tick. */
    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public boolean canUse() {
        if (!(musician.level() instanceof ServerLevel level)) return false;
        PracticeTargetArbiter.Activity activity = instrument == PracticeInstrument.PIANO
                ? PracticeTargetArbiter.Activity.PIANO : PracticeTargetArbiter.Activity.DRUMS;
        if (PracticeTargetArbiter.isLockedToAnotherActivity(musician, level, activity)) return false;
        long now = level.getGameTime();
        if (!MusicianInstrumentPractice.canStart(musician, instrument)) {
            logSearchDiagnostic(level, "eligibility blocked: " + eligibilityState());
            return false;
        }
        if (now < nextSearchAt) return false;
        Candidate candidate = findCandidate(level);
        if (candidate == null) {
            logSearchDiagnostic(level, "no candidate: " + lastCandidateScan);
            nextSearchAt = level.getGameTime() + SEARCH_INTERVAL_TICKS;
            return false;
        }
        if (!PracticeTargetArbiter.isBestTarget(musician, level, activity, candidate.seat())) {
            logSearchDiagnostic(level, "nearer practice target won global arbitration: " + activity
                    + " candidate=" + candidate.seat() + " winner="
                    + PracticeTargetArbiter.describeWinner(musician, level));
            nextSearchAt = level.getGameTime() + SEARCH_INTERVAL_TICKS;
            return false;
        }
        seatPos = candidate.seat();
        stationPos = candidate.station();
        logSearchDiagnostic(level, "candidate selected: seat=" + seatPos + ", station=" + stationPos
                + ", distanceSq=" + musician.distanceToSqr(seatPos.getX() + 0.5D, seatPos.getY(), seatPos.getZ() + 0.5D)
                + ", scan=" + lastCandidateScan);
        nextSearchAt = level.getGameTime() + SEARCH_INTERVAL_TICKS;
        return true;
    }

    private String eligibilityState() {
        var needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
        int food = needs.contains("Food") ? needs.getInt("Food") : 20;
        int rest = needs.contains("Rest") ? needs.getInt("Rest") : 20;
        return "recruited=" + musician.isRecruited() + ", sleeping=" + musician.isSleeping()
                + ", passenger=" + musician.isPassenger() + ", guitarPractice=" + musician.isGuitarPracticing()
                + ", performing=" + musician.isPerforming()
                + ", sleepReturn=" + MusicianNeeds.sleepReturnRequested(musician)
                + ", fatigue=" + MusicianPractice.fatigue(musician)
                + ", fatigueResumeMax=" + MusicianPractice.PRACTICE_RESUME_FATIGUE
                + ", skill=" + MusicianProfiles.skill(musician, instrument.skill())
                + ", food=" + food + "/" + MusicianPractice.MIN_START_FOOD
                + ", rest=" + rest + "/" + MusicianPractice.MIN_START_REST;
    }

    private void logSearchDiagnostic(ServerLevel level, String reason) {
        long now = level.getGameTime();
        if (now < nextSearchDiagnosticAt) return;
        nextSearchDiagnosticAt = now + SEARCH_DIAGNOSTIC_INTERVAL_TICKS;
        BlockPos center = musician.blockPosition();
        LOGGER.info("{} practice search musician={} time={} reason={} scanCenter={} fridgeRestriction={} restrictionRadius={} radius={} verticalRadius={}",
                instrument, musician.getUUID(), now, reason, center,
                musician.hasRestriction() ? musician.getRestrictCenter() : "none",
                musician.hasRestriction() ? musician.getRestrictRadius() : 0,
                SEARCH_RADIUS, SEARCH_VERTICAL_RADIUS);
    }

    @Override public boolean canContinueToUse() {
        if (!(musician.level() instanceof ServerLevel level) || seatPos == null || stationPos == null) return false;
        boolean eligible = seated ? MusicianInstrumentPractice.canContinue(musician, instrument)
                : MusicianInstrumentPractice.canStart(musician, instrument);
        if (!eligible) return false;
        if (seated && !musician.isAtPracticeSeat(instrument, seatPos)) return false;
        return level.hasChunkAt(seatPos) && level.hasChunkAt(stationPos)
                && !StageInstruments.isStageInstrument(level, stationPos)
                && isSeat(level.getBlockState(seatPos))
                && musician.isWithinRestriction(seatPos);
    }

    @Override public void start() {
        ServerLevel level = levelOrNull();
        if (level == null || seatPos == null || stationPos == null) {
            if (level != null) LOGGER.info("{} practice start cancelled musician={} time={} reason=missing-target seat={} station={}",
                    instrument, musician.getUUID(), level.getGameTime(), seatPos, stationPos);
            clearTarget(level);
            nextSearchAt = level == null ? 0L : level.getGameTime() + NAV_RETRY_TICKS;
            return;
        }
        ShowTravelGoal.leaveOrdinarySeat(musician,level,seatPos);
        PracticeTargetArbiter.Activity activity = instrument == PracticeInstrument.PIANO
                ? PracticeTargetArbiter.Activity.PIANO : PracticeTargetArbiter.Activity.DRUMS;
        boolean targetLease = PracticeTargetArbiter.acquire(musician, level, activity, seatPos);
        boolean claimed = targetLease && MusicianInstrumentPractice.tryClaim(level, seatPos, musician.getUUID());
        boolean occupied = InstrumentSeatRegistry.isOccupied(level, seatPos);
        if (!claimed || occupied) {
            LOGGER.info("{} practice start cancelled musician={} time={} seat={} station={} claimed={} occupied={} passenger={} vehicle={}",
                    instrument, musician.getUUID(), level.getGameTime(), seatPos, stationPos, claimed, occupied,
                    musician.isPassenger(), musician.getVehicle() == null ? "none" : musician.getVehicle().getClass().getName());
            clearTarget(level);
            nextSearchAt = level.getGameTime() + NAV_RETRY_TICKS;
            return;
        }
        seated = false;
        approachTicks = 0;
        approachTraceSamples = 0;
        nextApproachTraceAt = level.getGameTime();
        nextNavAt = 0L;
        approachPos = null;
        LOGGER.info("{} practice approach started musician={} time={} seat={} station={} position={} distanceSq={}",
                instrument, musician.getUUID(), level.getGameTime(), seatPos, stationPos, musician.position(),
                musician.distanceToSqr(seatPos.getX() + 0.5D, seatPos.getY(), seatPos.getZ() + 0.5D));
        navigateToSeat(level);
    }

    @Override public void tick() {
        if (!(musician.level() instanceof ServerLevel level) || seatPos == null || stationPos == null) return;
        MusicianInstrumentPractice.refreshClaim(level, seatPos, musician.getUUID());
        PracticeTargetArbiter.refresh(musician, level);
        if (!validStation(level)) {
            LOGGER.info("{} practice ended musician={} time={} reason=station-invalid seat={} station={} state={}",
                    instrument, musician.getUUID(), level.getGameTime(), seatPos, stationPos,
                    level.getBlockState(stationPos));
            endSession(level);
            return;
        }
        if (!seated) {
            approachTicks++;
            logApproachTrace(level, false);
            if (musician.isMountedAtInstrumentSeat(instrument, seatPos)) {
                beginSeatedPractice(level);
                return;
            }
            // Never accept an unrelated passenger (or an unmounted visual session) as a seat.
            if (musician.isPassenger()) {
                endSession(level);
                return;
            }
            if (InstrumentSeatRegistry.isOccupied(level, seatPos)) {
                endSession(level);
                return;
            }
            double mountDistanceSqr = musician.distanceToSqr(
                    seatPos.getX() + 0.5D, seatPos.getY(), seatPos.getZ() + 0.5D);
            if (mountDistanceSqr <= MOUNT_DISTANCE_SQR) {
                boolean mountedByCreate = InstrumentSeatRegistry.sitDown(level, seatPos, musician);
                LOGGER.info("{} practice sitDown musician={} time={} seat={} station={} distanceSq={} thresholdSq={} sitDown={} passenger={} vehicleClass={} vehiclePos={} exactMount={}",
                        instrument, musician.getUUID(), level.getGameTime(), seatPos, stationPos,
                        mountDistanceSqr, MOUNT_DISTANCE_SQR, mountedByCreate,
                        musician.isPassenger(), musician.getVehicle() == null ? "none" : musician.getVehicle().getClass().getName(),
                        musician.getVehicle() == null ? "none" : musician.getVehicle().blockPosition(),
                        musician.isMountedAtInstrumentSeat(instrument, seatPos));
                if (mountedByCreate && musician.isMountedAtInstrumentSeat(instrument, seatPos)) {
                    beginSeatedPractice(level);
                } else {
                    if (musician.isPassenger()) musician.stopRiding();
                    endSession(level);
                }
                return;
            }
            if (approachTicks >= MAX_APPROACH_TICKS) {
                logApproachTrace(level, true);
                endSession(level);
                return;
            }
            if ((musician.getNavigation().isDone() || musician.getNavigation().isStuck())
                    && level.getGameTime() >= nextNavAt) {
                navigateToSeat(level);
                logNavigationDiagnostic(level);
            }
            return;
        }

        if (!musician.isPassenger() || !musician.isAtPracticeSeat(instrument, seatPos)
                || !MusicianInstrumentPractice.canContinue(musician, instrument)) {
            endSession(level);
            return;
        }
        MusicianInstrumentPractice.recordActivePracticeTick(musician, instrument, level);
        if (!MusicianInstrumentPractice.canContinue(musician, instrument)) {
            endSession(level);
            return;
        }
        musician.tickAutonomousPracticeAnimation(instrument);
    }

    @Override public void stop() {
        boolean wasAtOurSeat = seatPos != null && musician.isAtPracticeSeat(instrument, seatPos);
        if(wasAtOurSeat && musician.level() instanceof ServerLevel seatLevel)ShowTravelGoal.leaveOrdinarySeat(musician,seatLevel,musician.getRestrictCenter());
        clearTarget(levelOrNull());
        seated = false;
    }

    private void beginSeatedPractice(ServerLevel level) {
        musician.getNavigation().stop();
        if (!musician.isMountedAtInstrumentSeat(instrument, seatPos)) {
            if (musician.isPassenger()) musician.stopRiding();
            endSession(level);
            return;
        }
        musician.beginInstrumentPractice(instrument, seatPos, stationPos);
        if (!musician.isAtPracticeSeat(instrument, seatPos) || !musician.isPerforming()) {
            if (musician.isPassenger()) musician.stopRiding();
            endSession(level);
            return;
        }
        seated = true;
        MusicianInstrumentPractice.refreshClaim(level, seatPos, musician.getUUID());
        PracticeTargetArbiter.refresh(musician, level);
    }

    private void endSession(ServerLevel level) {
        boolean wasAtOurSeat = seatPos != null && musician.isAtPracticeSeat(instrument, seatPos);
        if(wasAtOurSeat && musician.level() instanceof ServerLevel seatLevel)ShowTravelGoal.leaveOrdinarySeat(musician,seatLevel,musician.getRestrictCenter());
        clearTarget(level);
        nextSearchAt = level.getGameTime() + SEARCH_INTERVAL_TICKS;
        seated = false;
    }

    private void clearTarget(ServerLevel level) {
        boolean active = seatPos != null || musician.isPracticeSeatConfirmedForRender()
                || musician.isAtPracticeSeat(instrument, seatPos);
        if (active) {
            var vehicle = musician.getVehicle();
            LOGGER.info("{} practice session end transition musician={} time={} seat={} station={} passenger={} performing={} vehicleClass={} vehiclePos={} position={} delta={}",
                    instrument, musician.getUUID(), level == null ? -1L : level.getGameTime(), seatPos,
                    stationPos, musician.isPassenger(), musician.isPerforming(),
                    vehicle == null ? "none" : vehicle.getClass().getName(),
                    vehicle == null ? "none" : vehicle.blockPosition(), musician.position(),
                    musician.getDeltaMovement());
        }
        if (level != null && seatPos != null)
            MusicianInstrumentPractice.releaseClaim(level, seatPos, musician.getUUID());
        PracticeTargetArbiter.release(musician, level);
        seatPos = null;
        stationPos = null;
        approachPos = null;
        musician.endInstrumentPractice();
    }

    private ServerLevel levelOrNull() {
        return musician.level() instanceof ServerLevel level ? level : null;
    }

    /** Short, bounded trace for diagnosing the approach-to-mount transition. */
    private void logApproachTrace(ServerLevel level, boolean force) {
        long now = level.getGameTime();
        if (instrument != PracticeInstrument.PIANO || approachTraceSamples >= MAX_APPROACH_TRACE_SAMPLES
                || (!force && now < nextApproachTraceAt)) return;
        nextApproachTraceAt = now + APPROACH_TRACE_INTERVAL_TICKS;
        approachTraceSamples++;
        PathNavigation navigation = musician.getNavigation();
        Path path = navigation.getPath();
        BlockPos pathEnd = path == null || path.getNodeCount() == 0
                ? null : path.getNodePos(path.getNodeCount() - 1);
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
        double dx = seatPos.getX() + 0.5D - musician.getX();
        double dz = seatPos.getZ() + 0.5D - musician.getZ();
        double dy = seatPos.getY() - musician.getY();
        LOGGER.info("{} practice approach trace musician={} time={} sample={}/{} approachTicks={} seat={} approachPos={} position={} aabb={} onGround={} feet={} feetCollision={} head={} headCollision={} floor={} floorSturdy={} distanceSqSeat={} distanceSqApproach={} dx={} dy={} dz={} horizontalDistance={} verticalDistance={} navigationDone={} navigationStuck={} target={} pathEnd={} pathNodes={} nextIndex={} nextNode={} nextNodeDistanceSq={} moveWanted={} wanted=({},{},{}) delta={} runningGoals={}",
                instrument, musician.getUUID(), now, approachTraceSamples, MAX_APPROACH_TRACE_SAMPLES,
                approachTicks, seatPos, approachPos,
                musician.position(), musician.getBoundingBox(), musician.onGround(), feetPos,
                !feetState.getCollisionShape(level, feetPos).isEmpty(), headPos,
                !headState.getCollisionShape(level, headPos).isEmpty(), floorState,
                floorState.isFaceSturdy(level, feetPos.below(), Direction.UP),
                musician.distanceToSqr(seatPos.getX() + 0.5D, seatPos.getY(), seatPos.getZ() + 0.5D),
                approachPos == null ? -1.0D : musician.distanceToSqr(approachPos.getX() + 0.5D,
                        approachPos.getY(), approachPos.getZ() + 0.5D), dx, dy, dz,
                Math.sqrt(dx * dx + dz * dz), Math.abs(dy), navigation.isDone(), navigation.isStuck(),
                navigation.getTargetPos(), pathEnd, path == null ? 0 : path.getNodeCount(), nextIndex,
                nextNode, nextNodeDistance, moveControl.hasWanted(), moveControl.getWantedX(),
                moveControl.getWantedY(), moveControl.getWantedZ(), musician.getDeltaMovement(), runningGoals);
    }

    private void navigateToSeat(ServerLevel level) {
        nextNavAt = level.getGameTime() + NAV_RETRY_TICKS;
        SeatApproach approach = findSeatApproach(level);
        if (approach == null) {
            approachPos = null;
            musician.getNavigation().stop();
            LOGGER.info("{} practice has no reachable seat approach musician={} time={} seat={} station={} scan={}",
                    instrument, musician.getUUID(), level.getGameTime(), seatPos, stationPos, lastApproachScan);
            return;
        }
        approachPos = approach.position();
        Path selectedPath = createSeatApproachPath(musician, approachPos);
        if (selectedPath == null || !selectedPath.canReach() || selectedPath.getNodeCount() == 0) {
            approachPos = null;
            musician.getNavigation().stop();
            nextNavAt = level.getGameTime() + NAV_RETRY_TICKS;
            LOGGER.info("{} practice selected approach lost path after scan musician={} time={} seat={} approach={} scan={}",
                    instrument, musician.getUUID(), level.getGameTime(), seatPos, approach.position(), lastApproachScan);
            return;
        }
        BlockPos pathEnd = selectedPath.getNodePos(selectedPath.getNodeCount() - 1);
        if (seatApproachFailure(musician, level, pathEnd, stationPos) != null
                || pathEnd.distToCenterSqr(seatPos.getX() + 0.5D, seatPos.getY(), seatPos.getZ() + 0.5D) > 2.25D) {
            approachPos = null;
            musician.getNavigation().stop();
            nextNavAt = level.getGameTime() + NAV_RETRY_TICKS;
            LOGGER.info("{} practice selected path endpoint invalid musician={} time={} seat={} approach={} pathEnd={} scan={}",
                    instrument, musician.getUUID(), level.getGameTime(), seatPos, approach.position(), pathEnd, lastApproachScan);
            return;
        }
        approachPos = pathEnd.immutable();
        boolean accepted = musician.getNavigation().moveTo(selectedPath, 1.0D);
        LOGGER.info("{} practice approach path musician={} time={} seat={} approach={} pathEnd={} station={} accepted={} reachable={} nodes={}",
                instrument, musician.getUUID(), level.getGameTime(), seatPos, approachPos, pathEnd, stationPos,
                accepted, selectedPath.canReach(), selectedPath.getNodeCount());
    }

    private String lastApproachScan = "not-scanned";

    /**
     * Create seats are not valid walk targets for the mob pathfinder. Pick a clear,
     * reachable cell beside the exact claimed seat; tick() mounts only that seat once
     * the musician is close enough.
     */
    private SeatApproach findSeatApproach(ServerLevel level) {
        ReachableSeatApproach reachable = findReachableSeatApproach(musician, level, seatPos, stationPos);
        lastApproachScan = reachable == null ? "no reachable seat approach; see bounded Seat approach comparison log"
                : "reachable endpoint=" + reachable.position() + ", nodes=" + reachable.nodeCount();
        return reachable == null ? null : new SeatApproach(reachable.position(), reachable.nodeCount());
    }

    /** Shared by target arbitration and this goal so a target is never ranked by a different route test. */
    static ReachableSeatApproach findReachableSeatApproach(MusicianEntity musician, ServerLevel level,
            BlockPos seat, BlockPos station) {
        ReachableSeatApproach best = null;
        StringBuilder scan = new StringBuilder();
        Direction towardStation = level.getBlockState(seat).getValue(BlockStateProperties.HORIZONTAL_FACING);
        Direction[] order = {towardStation.getOpposite(), towardStation.getClockWise(),
                towardStation.getCounterClockWise(), towardStation};
        for (Direction direction : order) {
            BlockPos candidate = seat.relative(direction);
            if (scan.length() > 0) scan.append(';');
            scan.append(direction.getName()).append(':').append(candidate);
            String unusable = seatApproachFailure(musician, level, candidate, station);
            if (unusable != null) {
                scan.append('=').append(unusable);
                continue;
            }
            // A new NPC can be airborne for several ticks after spawning. Keep a geometrically
            // safe candidate; this same method will require a real route once it is grounded.
            if (!musician.onGround())
                return new ReachableSeatApproach(candidate.immutable(), Integer.MAX_VALUE);
            Path path = createSeatApproachPath(musician, candidate);
            if (path == null || !path.canReach() || path.getNodeCount() == 0) {
                scan.append("=path-rejected(canReach=").append(path != null && path.canReach())
                        .append(",nodes=").append(path == null ? -1 : path.getNodeCount())
                        .append(",end=").append(path == null || path.getNodeCount() == 0 ? "none"
                                : path.getNodePos(path.getNodeCount() - 1)).append(')');
                continue;
            }
            BlockPos endpoint = path.getNodePos(path.getNodeCount() - 1);
            if (seatApproachFailure(musician, level, endpoint, station) != null
                    || endpoint.distToCenterSqr(seat.getX() + 0.5D, seat.getY(), seat.getZ() + 0.5D) > 2.25D) {
                scan.append("=unsafe-endpoint:").append(endpoint);
                continue;
            }
            scan.append("=reachable:true,nodes:").append(path.getNodeCount()).append(",end:").append(endpoint)
                    ;
            if (best == null || path.getNodeCount() < best.nodeCount())
                best = new ReachableSeatApproach(endpoint.immutable(), path.getNodeCount());
        }
        return best;
    }

    private static Path createSeatApproachPath(MusicianEntity musician, BlockPos candidate) {
        Path exact = musician.getNavigation().createPath(candidate, 0);
        if (exact != null && exact.canReach()) return exact;
        return musician.getNavigation().createPath(candidate, 1);
    }

    private static String seatApproachFailure(MusicianEntity musician, ServerLevel level, BlockPos pos,
            BlockPos station) {
        if (pos.equals(station)) return "instrument-block";
        if (!musician.isWithinRestriction(pos)) return "outside-restriction";
        if (!level.hasChunkAt(pos) || !level.hasChunkAt(pos.above())
                || !level.hasChunkAt(pos.below()) || !level.hasChunkAt(pos.above(2))) return "unloaded";
        if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty())
            return "feet-collision:" + level.getBlockState(pos);
        if (!level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty())
            return "head-collision:" + level.getBlockState(pos.above());
        if (!level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP))
            return "no-floor:" + level.getBlockState(pos.below());
        return null;
    }

    record ReachableSeatApproach(BlockPos position, int nodeCount) {}

    private void logNavigationDiagnostic(ServerLevel level) {
        long now = level.getGameTime();
        if (now < nextNavDiagnosticAt) return;
        nextNavDiagnosticAt = now + NAV_DIAGNOSTIC_INTERVAL_TICKS;
        PathNavigation navigation = musician.getNavigation();
        var path = navigation.getPath();
        LOGGER.info("{} practice navigation musician={} time={} seat={} approach={} station={} position={} distanceSq={} done={} stuck={} target={} path={}",
                instrument, musician.getUUID(), now, seatPos, approachPos, stationPos, musician.position(),
                musician.distanceToSqr(seatPos.getX() + 0.5D, seatPos.getY(), seatPos.getZ() + 0.5D),
                navigation.isDone(), navigation.isStuck(), navigation.getTargetPos(),
                path == null ? "none" : "nodes=" + path.getNodeCount() + ",done=" + path.isDone());
    }

    private boolean isSeat(BlockState state) {
        return seatType.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    private boolean validStation(ServerLevel level) {
        if (instrument == PracticeInstrument.PIANO) {
            return pianoMatchesSeat(level, seatPos, stationPos);
        }
        return level.getBlockState(stationPos).is(fr.wapiticraft.tools.ModRegistry.DRUM_MAT.get())
                && !DrumMatBlock.getNearbyDrumIndices(level, stationPos).isEmpty();
    }

    private Candidate findCandidate(ServerLevel level) {
        // Search around the musician, not the fridge restriction anchor. The latter may be
        // many blocks away while the NPC is standing beside the instrument; candidates are
        // still filtered through isWithinRestriction below.
        BlockPos center = musician.blockPosition();
        Candidate best = null;
        double bestDistance = Double.MAX_VALUE;
        int seatBlocks = 0, restricted = 0, occupied = 0, noStation = 0, unreachable = 0, claimed = 0, valid = 0;
        ArrayList<String> candidateDiagnostics = new ArrayList<>(8);
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-SEARCH_RADIUS, -SEARCH_VERTICAL_RADIUS, -SEARCH_RADIUS),
                center.offset(SEARCH_RADIUS, SEARCH_VERTICAL_RADIUS, SEARCH_RADIUS))) {
            if (!level.hasChunkAt(pos) || !isSeat(level.getBlockState(pos))) continue;
            seatBlocks++;
            double distance = musician.distanceToSqr(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
            String rejection = null;
            if (!musician.isWithinRestriction(pos)) {
                restricted++;
                rejection = "outside-fridge-restriction(center=" + musician.getRestrictCenter()
                        + ",radius=" + musician.getRestrictRadius() + ")";
            }
            if (rejection == null && InstrumentSeatRegistry.isOccupied(level, pos)) {
                occupied++;
                rejection = "occupied";
            }
            BlockPos station = findStation(level, pos);
            if (rejection == null && station == null) {
                noStation++;
                rejection = stationFailure(level, pos);
            }
            if (rejection == null && !PracticeTargetArbiter.isReachableSeatTarget(
                    musician, level, pos, instrument, station)) {
                unreachable++;
                rejection = "no-reachable-seat-approach";
            }
            if (rejection == null && !MusicianInstrumentPractice.isClaimAvailable(level, pos, musician.getUUID())) {
                claimed++;
                rejection = "claimed-by-another-musician";
            }
            if (rejection == null) {
                valid++;
                if (distance < bestDistance || (distance == bestDistance
                        && (best == null || pos.asLong() < best.seat().asLong()))) {
                    best = new Candidate(pos.immutable(), station.immutable());
                    bestDistance = distance;
                }
            }
            if (candidateDiagnostics.size() < 8) {
                candidateDiagnostics.add(pos.immutable() + " block="
                        + BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock())
                        + " facing=" + level.getBlockState(pos).getValue(BlockStateProperties.HORIZONTAL_FACING)
                        + " distanceSq=" + distance + " station=" + station
                        + " decision=" + (rejection == null ? "valid" : "rejected:" + rejection));
            }
        }
        lastCandidateScan = "center=" + center + ",seatBlocks=" + seatBlocks + ",restricted=" + restricted
                + ",occupied=" + occupied + ",noStation=" + noStation + ",unreachable=" + unreachable + ",claimed=" + claimed
                + ",valid=" + valid + ",searchRadius=" + SEARCH_RADIUS + ",verticalRadius="
                + SEARCH_VERTICAL_RADIUS + ",fridgeRestriction=" + (musician.hasRestriction()
                        ? musician.getRestrictCenter() + "/" + musician.getRestrictRadius() : "none")
                + ",candidateDiagnostics=" + candidateDiagnostics;
        return best;
    }

    private String stationFailure(ServerLevel level, BlockPos seat) {
        if (instrument != PracticeInstrument.PIANO) return "no-drum-mat-near-seat:" + seat;
        BlockPos pianoPos = seat.relative(level.getBlockState(seat).getValue(BlockStateProperties.HORIZONTAL_FACING));
        if (!level.hasChunkAt(pianoPos)) return "piano-chunk-unloaded:" + seat + "->" + pianoPos;
        BlockState piano = level.getBlockState(pianoPos);
        if (!piano.is(fr.wapiticraft.tools.ModRegistry.PIANO.get()))
            return "no-lower-piano-at-facing:" + seat + "->" + pianoPos + ":" + BuiltInRegistries.BLOCK.getKey(piano.getBlock());
        if (piano.getValue(fr.wapiticraft.tools.PianoBlock.HALF) != DoubleBlockHalf.LOWER)
            return "piano-not-lower:" + seat + "->" + pianoPos;
        return "piano-facing-mismatch:" + seat + "->" + pianoPos + ":seat="
                + level.getBlockState(seat).getValue(BlockStateProperties.HORIZONTAL_FACING)
                + ",piano=" + piano.getValue(fr.wapiticraft.tools.PianoBlock.FACING);
    }

    private BlockPos findStation(ServerLevel level, BlockPos seat) {
        if (instrument == PracticeInstrument.PIANO) {
            BlockState seatState = level.getBlockState(seat);
            if (!seatType.equals(BuiltInRegistries.BLOCK.getKey(seatState.getBlock()))) return null;
            BlockPos piano = seat.relative(seatState.getValue(BlockStateProperties.HORIZONTAL_FACING));
            return pianoMatchesSeat(level, seat, piano) && !StageInstruments.isStageInstrument(level, piano)
                    ? piano.immutable() : null;
        }
        for (BlockPos candidate : BlockPos.betweenClosed(seat.offset(-3, -2, -3), seat.offset(3, 1, 3))) {
            if (!level.hasChunkAt(candidate) || !level.getBlockState(candidate).is(fr.wapiticraft.tools.ModRegistry.DRUM_MAT.get())) continue;
            if (!DrumMatBlock.getNearbyDrumIndices(level, candidate).isEmpty()
                    && !StageInstruments.isStageInstrument(level, candidate)) return candidate.immutable();
        }
        return null;
    }

    static boolean pianoMatchesSeat(ServerLevel level, BlockPos seat, BlockPos piano) {
        if (seat == null || piano == null || !level.hasChunkAt(seat) || !level.hasChunkAt(piano)) return false;
        BlockState seatState = level.getBlockState(seat);
        if (!InstrumentSeatRegistry.isPianoSeat(level, seat)) return false;
        Direction towardPiano = seatState.getValue(BlockStateProperties.HORIZONTAL_FACING);
        BlockState pianoState = level.getBlockState(piano);
        return seat.relative(towardPiano).equals(piano)
                && pianoState.is(fr.wapiticraft.tools.ModRegistry.PIANO.get())
                && pianoState.getValue(fr.wapiticraft.tools.PianoBlock.HALF) == DoubleBlockHalf.LOWER
                && pianoState.getValue(fr.wapiticraft.tools.PianoBlock.FACING) == towardPiano.getOpposite();
    }

    private record Candidate(BlockPos seat, BlockPos station) {}
    private record SeatApproach(BlockPos position, int nodeCount) {}
}
