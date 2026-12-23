package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.GuitarStandBlock;
import fr.wapiticraft.tools.api.GuitarInstruments;
import fr.wapiticraft.tools.ModRegistry;
import fr.wapiticraft.tools.InstrumentStorageBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Recruited musicians borrow a compatible guitar, practise, then return the original stack. */
public final class GuitarPracticeGoal extends Goal {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final ResourceLocation STRAT_ID = ResourceLocation.fromNamespaceAndPath("wapiti_strat", "wapiti_strat");
    private static final float PRACTICE_ACTIVITY = 0.4F;
    private static final int ARRIVAL_DISTANCE_SQUARED = 5;
    private static final double STAND_INTERACTION_DISTANCE_SQUARED = 9.0D;
    private static final int TARGET_RETRY_TICKS = MusicianPractice.STAND_SCAN_INTERVAL_TICKS;
    private static final int DESTINATION_RETRY_TICKS = 20;

    private enum Phase { NONE, SEEKING, PRACTISING, RETURNING }

    private final MusicianEntity musician;
    private final Set<BlockPos> failedDestinations = new HashSet<>();
    private final Set<BlockPos> failedApproaches = new HashSet<>();
    private final List<String> recentRouteAttempts = new ArrayList<>();
    private Phase phase = Phase.NONE;
    private BlockPos target;
    private BlockPos approachTarget;
    private long nextScanAt;
    private long nextApproachRetryAt;
    private int destinationRetry;
    private int targetTicks;
    private int lastDestinationCandidateCount;
    private int approachReplans;
    private BlockPos lastFailedApproach;
    private boolean lastDropAttempted;
    private boolean lastDropAccepted;
    private BlockPos lastDropPosition;
    private BlockPos lastStoredApproach;
    private String lastApproachScan = "not-scanned";

    public GuitarPracticeGoal(MusicianEntity musician) {
        this.musician = musician;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /** Active practice time and fatigue are measured in actual server ticks. */
    @Override public boolean requiresUpdateEveryTick() { return true; }

    static boolean isWapitiStrat(ItemStack stack) {
        return stack != null && !stack.isEmpty() && STRAT_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    static boolean isSupportedGuitar(ItemStack stack) {
        return GuitarInstruments.isGuitar(stack);
    }

    private boolean hasPracticeCargo() {
        return shouldGuaranteeCarriedInstrumentDrop(musician);
    }

    static boolean shouldGuaranteeCarriedInstrumentDrop(MusicianEntity musician) {
        return isSupportedGuitar(musician.getItemBySlot(EquipmentSlot.MAINHAND))
                || MusicianPractice.hasPendingCommitReturn(musician);
    }

    @Override public boolean canUse() {
        if (!(musician.level() instanceof ServerLevel level)) return false;
        if (MusicianNeeds.sleepReturnRequested(musician)) {
            if (!hasPracticeCargo()) return false;
            musician.setGuaranteedDrop(EquipmentSlot.MAINHAND);
            phase = Phase.RETURNING;
            return true;
        }
        if (MusicianPractice.hasPendingCommitReturn(musician)) {
            musician.setGuaranteedDrop(EquipmentSlot.MAINHAND);
            phase = Phase.RETURNING;
            return true;
        }
        if (PracticeTargetArbiter.isLockedToAnotherActivity(musician, level, PracticeTargetArbiter.Activity.GUITAR))
            return false;
        if (isSupportedGuitar(musician.getItemBySlot(EquipmentSlot.MAINHAND))) {
            musician.setGuaranteedDrop(EquipmentSlot.MAINHAND);
            if (MusicianPractice.canResumeCarriedGuitar(musician)) {
                phase = Phase.PRACTISING;
                musician.setGuitarPracticeState(true, PRACTICE_ACTIVITY);
            } else {
                phase = Phase.RETURNING;
                musician.setGuitarPracticeState(false, 0.0F);
            }
            return true;
        }
        if (!MusicianPractice.canStart(musician) || level.getGameTime() < nextScanAt) return false;
        target = findOccupiedGuitarStand(level);
        if (target == null) {
            nextScanAt = level.getGameTime() + TARGET_RETRY_TICKS;
            return false;
        }
        if (!PracticeTargetArbiter.isBestTarget(musician, level, PracticeTargetArbiter.Activity.GUITAR, target)) {
            LOGGER.info("Guitar practice target lost global arbitration musician={} target={} winner={}",
                    musician.getUUID(), target, PracticeTargetArbiter.describeWinner(musician, level));
            target = null;
            nextScanAt = level.getGameTime() + TARGET_RETRY_TICKS;
            return false;
        }
        phase = Phase.SEEKING;
        targetTicks = 0;
        return true;
    }

    @Override public boolean canContinueToUse() {
        if (MusicianPractice.hasPendingCommitReturn(musician)) return true;
        if (isSupportedGuitar(musician.getItemBySlot(EquipmentSlot.MAINHAND))) {
            return phase == Phase.RETURNING || (phase == Phase.PRACTISING && MusicianPractice.canContinue(musician));
        }
        return phase == Phase.SEEKING && target != null && MusicianPractice.canStart(musician)
                && musician.level().hasChunkAt(target);
    }

    @Override public void start() {
        if (!(musician.level() instanceof ServerLevel level)) return;
        ShowTravelGoal.leaveOrdinarySeat(musician,level,target!=null?target:musician.getRestrictCenter());
        if (MusicianPractice.hasPendingCommitReturn(musician) || phase == Phase.RETURNING) {
            beginReturn(level);
        } else if (phase == Phase.SEEKING) {
            if (target == null
                    || !PracticeTargetArbiter.acquire(musician, level, PracticeTargetArbiter.Activity.GUITAR, target)
                    || !GuitarStandBlock.tryReserveInstrument(level, target, musician.getUUID())) {
                if (target != null) GuitarStandBlock.releaseReservation(level, target, musician.getUUID());
                PracticeTargetArbiter.release(musician, level);
                target = null;
                phase = Phase.NONE;
                nextScanAt = level.getGameTime() + TARGET_RETRY_TICKS;
                return;
            }
            phase = Phase.SEEKING;
            navigateTo(target);
        }
    }

    @Override public void tick() {
        if (!(musician.level() instanceof ServerLevel level)) return;
        if (phase != Phase.NONE) PracticeTargetArbiter.refresh(musician, level);
        if (MusicianPractice.hasPendingCommitReturn(musician)) {
            if (phase != Phase.RETURNING) beginReturn(level);
            tickReturn(level);
            return;
        }
        if (isSupportedGuitar(musician.getItemBySlot(EquipmentSlot.MAINHAND)) && phase == Phase.RETURNING) {
            tickReturn(level);
            return;
        }
        if (isSupportedGuitar(musician.getItemBySlot(EquipmentSlot.MAINHAND)) && phase == Phase.NONE) {
            if (MusicianPractice.canResumeCarriedGuitar(musician)) {
                phase = Phase.PRACTISING;
                musician.setGuitarPracticeState(true, PRACTICE_ACTIVITY);
            } else {
                beginReturn(level);
                tickReturn(level);
                return;
            }
        }

        if (phase == Phase.SEEKING && target != null) {
            if (++targetTicks > 600) {
                if (target != null) GuitarStandBlock.releaseReservation(level, target, musician.getUUID());
                target = null;
                phase = Phase.NONE;
                PracticeTargetArbiter.release(musician, level);
                nextScanAt = level.getGameTime() + TARGET_RETRY_TICKS;
                musician.getNavigation().stop();
                return;
            }
            musician.getLookControl().setLookAt(target.getX() + .5, target.getY() + .5, target.getZ() + .5);
            if (musician.distanceToSqr(target.getX() + .5, target.getY(), target.getZ() + .5) <= ARRIVAL_DISTANCE_SQUARED) {
                if (acquireAt(level, target)) {
                    MusicianPractice.rememberReturnStand(musician, level, target);
                    musician.getNavigation().stop();
                    if (isSupportedGuitar(musician.getItemBySlot(EquipmentSlot.MAINHAND))) {
                        phase = Phase.PRACTISING;
                        musician.setGuitarPracticeState(true, PRACTICE_ACTIVITY);
                    } else {
                        beginReturn(level);
                    }
                } else {
                    GuitarStandBlock.releaseReservation(level, target, musician.getUUID());
                    target = null;
                    phase = Phase.NONE;
                    PracticeTargetArbiter.release(musician, level);
                    nextScanAt = level.getGameTime() + TARGET_RETRY_TICKS;
                }
            }
            return;
        }

        if (phase == Phase.PRACTISING) {
            if (!MusicianPractice.canContinue(musician)) {
                musician.setGuitarPracticeState(false, 0.0F);
                beginReturn(level);
                return;
            }
            MusicianPractice.recordActivePracticeTick(musician, level);
            if (!MusicianPractice.canContinue(musician)) {
                musician.setGuitarPracticeState(false, 0.0F);
                beginReturn(level);
            }
        }
    }

    @Override public void stop() {
        musician.getNavigation().stop();
        musician.setGuitarPracticeState(false, 0.0F);
        if (musician.level() instanceof ServerLevel level) {
            if (target != null) GuitarStandBlock.releaseReservation(level, target, musician.getUUID());
            PracticeTargetArbiter.release(musician, level);
        }
        target = null;
        approachTarget = null;
        failedApproaches.clear();
        nextApproachRetryAt = 0L;
        phase = Phase.NONE;
        // A borrowed guitar already in hand remains equipped. canUse() resumes the return
        // route after a higher-priority goal interrupts this one or a chunk reloads.
    }

    boolean acquireAt(ServerLevel level, BlockPos anyHalf) {
        if (!musician.isRecruited() || !MusicianPractice.canStart(musician)
                || !musician.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()) return false;
        BlockPos lower = GuitarStandBlock.getCompleteStandBase(level, anyHalf);
        if (lower == null || !(level.getBlockEntity(lower) instanceof InstrumentStorageBlockEntity storage)
                || !isSupportedGuitar(storage.instrument())) return false;
        ItemStack expectedInstrument = storage.instrument().copy();
        UUID owner = musician.getUUID();
        if (!GuitarStandBlock.tryReserveInstrument(level, lower, owner)) return false;
        ItemStack exactInstrument = GuitarStandBlock.takeReservedInstrument(level, lower, owner);
        if (exactInstrument.isEmpty()) {
            GuitarStandBlock.releaseReservation(level, lower, owner);
            return false;
        }
        if (!isSupportedGuitar(exactInstrument) || !ItemStack.isSameItemSameComponents(expectedInstrument, exactInstrument)
                || expectedInstrument.getCount() != exactInstrument.getCount()) {
            // If a stand changed between preview and commit, restore the exact
            // returned item there; otherwise drop it. Never begin practice with
            // an unexpected instrument.
            if (GuitarStandBlock.tryReserveEmptyStand(level, lower, owner)) {
                if (GuitarStandBlock.storeReservedInstrument(level, lower, owner, exactInstrument.copy())) {
                    MusicianPractice.clearPendingCommitReturn(musician);
                    return false;
                }
                GuitarStandBlock.releaseReservation(level, lower, owner);
            }
            ItemEntity unexpectedDrop = new ItemEntity(level, musician.getX(), musician.getY() + .5,
                    musician.getZ(), exactInstrument.copy());
            unexpectedDrop.setDefaultPickUpDelay();
            if (level.addFreshEntity(unexpectedDrop)) {
                MusicianPractice.clearPendingCommitReturn(musician);
                return false;
            }

            // Last-resort retention if the level refuses to add an item entity.
            // The ordinary path never equips this stack or treats it as practice.
            musician.setItemSlot(EquipmentSlot.MAINHAND, exactInstrument);
            musician.setGuaranteedDrop(EquipmentSlot.MAINHAND);
            MusicianPractice.markPendingCommitReturn(musician);
            return true;
        }
        musician.setItemSlot(EquipmentSlot.MAINHAND, exactInstrument);
        musician.setGuaranteedDrop(EquipmentSlot.MAINHAND);
        MusicianPractice.clearPendingCommitReturn(musician);
        return true;
    }

    void beginReturn(ServerLevel level) {
        musician.setGuitarPracticeState(false, 0.0F);
        musician.getNavigation().stop();
        phase = Phase.RETURNING;
        failedDestinations.clear();
        failedApproaches.clear();
        target = null;
        approachTarget = null;
        lastStoredApproach = null;
        selectDestination(level);
    }

    String returnDiagnostics() {
        double standDistance = target == null ? -1.0D : musician.distanceToSqr(
                target.getX() + .5D, target.getY(), target.getZ() + .5D);
        return "phase=" + phase + ", target=" + target + ", approach=" + approachTarget
                + ", approachReplans=" + approachReplans + ", standDistanceSq=" + standDistance
                + ", lastFailedApproach=" + lastFailedApproach
                + ", approachScan=" + lastApproachScan
                + ", recentRoutes=" + String.join("|", recentRouteAttempts)
                + ", lastStoredApproach=" + lastStoredApproach
                + ", emptyStandCandidates=" + lastDestinationCandidateCount
                + ", dropAttempted=" + lastDropAttempted + ", dropAccepted=" + lastDropAccepted
                + ", dropPosition=" + lastDropPosition;
    }

    void tickSleepReturn(ServerLevel level) {
        if (!hasPracticeCargo()) return;
        musician.setGuaranteedDrop(EquipmentSlot.MAINHAND);
        if (phase != Phase.RETURNING) beginReturn(level);
        tickReturn(level);
    }

    boolean isPractisingPhase() { return phase == Phase.PRACTISING; }
    boolean isReturningPhase() { return phase == Phase.RETURNING; }
    BlockPos lastStoredApproach() { return lastStoredApproach; }

    private void selectDestination(ServerLevel level) {
        ItemStack held = musician.getItemBySlot(EquipmentSlot.MAINHAND);
        if (!hasPracticeCargo()) {
            target = null;
            phase = Phase.NONE;
            return;
        }

        BlockPos remembered = MusicianPractice.rememberedReturnStand(musician, level);
        if (isStageReturn(level, remembered)) {
            target = remembered;
            targetTicks = 0;
            nextApproachRetryAt = 0L;
            return;
        }
        List<BlockPos> candidates = findEmptyStandCandidates(level);
        lastDestinationCandidateCount = candidates.size();
        if (remembered != null && candidates.remove(remembered)) candidates.add(0, remembered);
        target = candidates.stream().filter(pos -> !failedDestinations.contains(pos)).findFirst().orElse(null);
        if (target == null) {
            dropHeldStrat(level);
            return;
        }
        targetTicks = 0;
        failedApproaches.clear();
        lastFailedApproach = null;
        approachReplans = 0;
        nextApproachRetryAt = 0L;
        if (!navigateToApproach(target)) {
            if (distanceToStandSquared(target) <= STAND_INTERACTION_DISTANCE_SQUARED) {
                approachTarget = musician.blockPosition();
                return;
            }
            if (retryViableApproach(level)) return;
            failedDestinations.add(target);
            target = null;
            selectDestination(level);
        }
    }

    private boolean isStageReturn(ServerLevel level, BlockPos stand) {
        return stand != null && MusicianPractice.hasPendingCommitReturn(musician)
                && stand.equals(MusicianPractice.rememberedReturnStand(musician, level))
                && (!level.hasChunkAt(stand) || StageInstruments.isStageInstrument(level, stand));
    }

    void tickReturn(ServerLevel level) {
        if (target == null) {
            if (destinationRetry-- <= 0) {
                destinationRetry = DESTINATION_RETRY_TICKS;
                selectDestination(level);
            }
            return;
        }
        boolean stageReturn = isStageReturn(level, target);
        if (stageReturn && !level.hasChunkAt(target)) return;
        if (!level.hasChunkAt(target) || (!stageReturn && !musician.isWithinRestriction(target))) {
            failedDestinations.add(target);
            target = null;
            selectDestination(level);
            return;
        }
        if (!stageReturn && ++targetTicks > 600) {
            if (approachTarget != null) {
                lastFailedApproach = approachTarget;
                failedApproaches.add(approachTarget);
            }
            targetTicks = 0;
            scheduleApproachRetry(level);
            return;
        }
        musician.getLookControl().setLookAt(target.getX() + .5, target.getY() + .5, target.getZ() + .5);
        double standDistance = distanceToStandSquared(target);
        if (standDistance > STAND_INTERACTION_DISTANCE_SQUARED) {
            if (stageReturn) {
                if (musician.getNavigation().isDone() && level.getGameTime() >= nextApproachRetryAt) {
                    nextApproachRetryAt = level.getGameTime() + 20;
                    ShowTravelGoal.navigateAdjacent(musician, level, target);
                }
                return;
            }
            if (musician.getNavigation().isDone() || musician.getNavigation().isStuck()) {
                if (level.getGameTime() < nextApproachRetryAt) return;
                if (nextApproachRetryAt > 0L) {
                    failedApproaches.clear();
                    nextApproachRetryAt = 0L;
                }
                if (approachTarget != null) {
                    lastFailedApproach = approachTarget;
                    failedApproaches.add(approachTarget);
                }
                approachReplans++;
                if (!navigateToApproach(target)) {
                    if (retryViableApproach(level)) return;
                    failedDestinations.add(target);
                    target = null;
                    selectDestination(level);
                }
            }
            return;
        }

        UUID owner = musician.getUUID();
        ItemStack held = musician.getItemBySlot(EquipmentSlot.MAINHAND);
        if (hasPracticeCargo() && held.getCount() == 1 && GuitarStandBlock.tryReserveEmptyStand(level, target, owner)) {
            boolean stored = GuitarStandBlock.storeReservedInstrument(level, target, owner, held.copy());
            if (stored) {
                lastStoredApproach = approachTarget;
                musician.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                musician.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
                MusicianPractice.clearPendingCommitReturn(musician);
                MusicianPractice.clearReturnStand(musician);
                musician.getNavigation().stop();
                target = null;
                approachTarget = null;
                targetTicks = 0;
                nextApproachRetryAt = 0L;
                phase = Phase.NONE;
                failedDestinations.clear();
                failedApproaches.clear();
                nextScanAt = level.getGameTime() + TARGET_RETRY_TICKS;
                return;
            }
            GuitarStandBlock.releaseReservation(level, target, owner);
        }

        if (stageReturn) return;
        failedDestinations.add(target);
        target = null;
        selectDestination(level);
    }

    private boolean dropHeldStrat(ServerLevel level) {
        ItemStack held = musician.getItemBySlot(EquipmentSlot.MAINHAND);
        if (!hasPracticeCargo() || held.getCount() != 1) return false;
        ItemEntity drop = new ItemEntity(level, musician.getX(), musician.getY() + .5, musician.getZ(), held.copy());
        drop.setDefaultPickUpDelay();
        lastDropAttempted = true;
        lastDropPosition = drop.blockPosition();
        lastDropAccepted = level.addFreshEntity(drop);
        if (!lastDropAccepted) return false;
        musician.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        musician.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
        MusicianPractice.clearPendingCommitReturn(musician);
        MusicianPractice.clearReturnStand(musician);
        target = null;
        approachTarget = null;
        targetTicks = 0;
        nextApproachRetryAt = 0L;
        phase = Phase.NONE;
        return true;
    }

    private BlockPos findOccupiedGuitarStand(ServerLevel level) {
        BlockPos center = musician.blockPosition();
        List<BlockPos> candidates = new ArrayList<>();
        int radius = MusicianPractice.STAND_SEARCH_RADIUS;
        // Only inspect the 9,801 positions in the 33 x 9 x 33 bounded box,
        // and retry no more often than every ten seconds per musician.
        for (int y = -4; y <= 4; y++) for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
            BlockPos pos = center.offset(x, y, z);
            if (!level.hasChunkAt(pos) || !musician.isWithinRestriction(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (!state.is(ModRegistry.GUITAR_STAND.get())
                    || state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.LOWER) continue;
            BlockPos lower = GuitarStandBlock.getCompleteStandBase(level, pos);
            if (lower == null || !(level.getBlockEntity(lower) instanceof InstrumentStorageBlockEntity storage)
                    || storage.hasInstrumentReservation() || !isSupportedGuitar(storage.instrument())) continue;
            if (!PracticeTargetArbiter.isReachableGuitarTarget(musician, level, lower)) continue;
            candidates.add(lower);
        }
        candidates.sort(Comparator
                .comparingDouble((BlockPos pos) -> musician.distanceToSqr(pos.getX() + .5, pos.getY(), pos.getZ() + .5))
                .thenComparingLong(BlockPos::asLong));
        return candidates.isEmpty() ? null : candidates.get(0);
    }

    private List<BlockPos> findEmptyStandCandidates(ServerLevel level) {
        BlockPos center = musician.blockPosition();
        List<BlockPos> candidates = new ArrayList<>();
        int radius = MusicianPractice.STAND_SEARCH_RADIUS;
        for (int y = -4; y <= 4; y++) for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
            BlockPos pos = center.offset(x, y, z);
            if (!level.hasChunkAt(pos) || !musician.isWithinRestriction(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (!state.is(ModRegistry.GUITAR_STAND.get())
                    || state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.LOWER) continue;
            BlockPos lower = GuitarStandBlock.getCompleteStandBase(level, pos);
            if (lower == null || !(level.getBlockEntity(lower) instanceof InstrumentStorageBlockEntity storage)
                    || !storage.instrument().isEmpty() || storage.hasInstrumentReservation()) continue;
            candidates.add(lower);
        }
        candidates.sort(Comparator.comparingDouble(pos -> musician.distanceToSqr(pos.getX() + .5, pos.getY(), pos.getZ() + .5)));
        return candidates;
    }

    private void navigateTo(BlockPos pos) {
        failedApproaches.clear();
        approachReplans = 0;
        navigateToApproach(pos);
    }

    private boolean navigateToApproach(BlockPos pos) {
        if (pos == null) return false;
        approachTarget = null;

        // Guitar stands occupy the target block, so asking land navigation to
        // path to their center makes the path terminate without ever reaching
        // a valid destination. Route to the nearest walkable point around it;
        // the transaction remains validated against the stand itself.
        StringBuilder diagnostic = new StringBuilder("cardinals[");
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos side = pos.relative(direction);
            diagnostic.append(direction.getName()).append(':').append(describeApproachCell(side)).append(';');
        }
        diagnostic.append("] line[");
        BlockPos actorPos = musician.blockPosition();
        int dxToStand = pos.getX() - actorPos.getX();
        int dzToStand = pos.getZ() - actorPos.getZ();
        if (dxToStand == 0 || dzToStand == 0) {
            int steps = Math.max(Math.abs(dxToStand), Math.abs(dzToStand));
            for (int step = 0; step <= steps; step++) {
                int x = actorPos.getX() + Integer.signum(dxToStand) * step;
                int z = actorPos.getZ() + Integer.signum(dzToStand) * step;
                diagnostic.append(describeApproachCell(new BlockPos(x, pos.getY(), z))).append(';');
            }
        }
        diagnostic.append("] routes[");
        List<BlockPos> approaches = new ArrayList<>();
        // Include the immediate neighbors and the next ring so a decorative
        // collision beside the stand does not make an otherwise usable stand
        // appear unreachable. All candidates remain inside the interaction
        // radius; the transaction itself still revalidates the stand.
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (dx == 0 && dz == 0) continue;
            BlockPos candidate = pos.offset(dx, 0, dz);
            if (!failedApproaches.contains(candidate) && musician.isWithinRestriction(candidate)
                    && levelCanStandAt(candidate)) approaches.add(candidate);
        }
        approaches.sort(Comparator.comparingDouble(candidate -> musician.distanceToSqr(
                candidate.getX() + .5, candidate.getY(), candidate.getZ() + .5)));
        for (BlockPos approach : approaches) {
            approachTarget = approach;
            boolean accepted = musician.getNavigation().moveTo(
                    approach.getX() + .5, approach.getY(), approach.getZ() + .5, 0.8);
            var path = musician.getNavigation().getPath();
            String routeResult = approach + " move=" + accepted + " path="
                    + (path == null ? "null" : "nodes=" + path.getNodeCount() + ",done=" + path.isDone()
                        + ",nextIndex=" + path.getNextNodeIndex())
                    + " actor=" + musician.blockPosition();
            recentRouteAttempts.add(routeResult);
            if (recentRouteAttempts.size() > 24) recentRouteAttempts.remove(0);
            diagnostic.append(routeResult).append(';');
            if (accepted) {
                lastApproachScan = diagnostic.append(']').toString();
                return true;
            }
            lastFailedApproach = approach;
            failedApproaches.add(approach);
            musician.getNavigation().stop();
            approachReplans++;
        }
        lastApproachScan = diagnostic.append("] no-route").toString();
        approachTarget = null;
        return false;
    }

    private String describeApproachCell(BlockPos feet) {
        if (!musician.level().hasChunkAt(feet) || !musician.level().hasChunkAt(feet.above())
                || !musician.level().hasChunkAt(feet.below())) return feet + " unloaded";
        BlockState feetState = musician.level().getBlockState(feet);
        BlockState headState = musician.level().getBlockState(feet.above());
        BlockState floorState = musician.level().getBlockState(feet.below());
        String issue = !musician.isWithinRestriction(feet) ? "restriction"
                : !feetState.getCollisionShape(musician.level(), feet).isEmpty() ? "feet-collision"
                : !headState.getCollisionShape(musician.level(), feet.above()).isEmpty() ? "head-collision"
                : !floorState.isFaceSturdy(musician.level(), feet.below(), Direction.UP) ? "no-floor" : "valid";
        return feet + "[" + BuiltInRegistries.BLOCK.getKey(feetState.getBlock()) + ","
                + BuiltInRegistries.BLOCK.getKey(headState.getBlock()) + ","
                + BuiltInRegistries.BLOCK.getKey(floorState.getBlock()) + "," + issue + "]";
    }

    private boolean retryViableApproach(ServerLevel level) {
        if (failedApproaches.isEmpty()) return false;
        scheduleApproachRetry(level);
        return true;
    }

    private void scheduleApproachRetry(ServerLevel level) {
        approachTarget = null;
        musician.getNavigation().stop();
        nextApproachRetryAt = level.getGameTime() + DESTINATION_RETRY_TICKS;
    }

    private boolean levelCanStandAt(BlockPos feet) {
        if (!musician.level().hasChunkAt(feet) || !musician.level().hasChunkAt(feet.above())
                || !musician.level().hasChunkAt(feet.below())) return false;
        BlockState feetState = musician.level().getBlockState(feet);
        BlockState headState = musician.level().getBlockState(feet.above());
        BlockState floorState = musician.level().getBlockState(feet.below());
        return feetState.getCollisionShape(musician.level(), feet).isEmpty()
                && headState.getCollisionShape(musician.level(), feet.above()).isEmpty()
                && floorState.isFaceSturdy(musician.level(), feet.below(), Direction.UP);
    }

    private double distanceToStandSquared(BlockPos stand) {
        return musician.distanceToSqr(stand.getX() + .5D, stand.getY(), stand.getZ() + .5D);
    }
}
