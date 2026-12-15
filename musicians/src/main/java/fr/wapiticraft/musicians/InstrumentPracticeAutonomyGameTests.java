package fr.wapiticraft.musicians;

import com.mojang.logging.LogUtils;
import fr.wapiticraft.tools.ModRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import org.slf4j.Logger;

/** End-to-end checks that let the entity's registered GoalSelector choose and run practice goals. */
@GameTestHolder(Musicians.ID)
@PrefixGameTestTemplate(false)
public final class InstrumentPracticeAutonomyGameTests {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int WAIT_TICKS = 700;
    private InstrumentPracticeAutonomyGameTests() {}

    @GameTest(template = "bedtime_return", batch = "isolated_piano_goal", timeoutTicks = WAIT_TICKS + 40)
    public static void registeredPianoGoalNavigatesMountsAndKeepsSession(GameTestHelper helper) {
        LOGGER.info("Piano autonomy GameTest method entry gameTime={} origin={}",
                helper.getLevel().getGameTime(), helper.absolutePos(BlockPos.ZERO));
        BlockPos seat = helper.absolutePos(new BlockPos(8, 1, 2));
        BlockPos piano = seat.east();
        prepareRoom(helper);
        helper.getLevel().setBlock(piano, ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF, DoubleBlockHalf.LOWER), 3);
        helper.getLevel().setBlock(piano.above(), ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF, DoubleBlockHalf.UPPER), 3);
        placeSeat(helper, seat, "piano_seat", Direction.EAST);
        startAutonomousSessionCheck(helper, PracticeInstrument.PIANO, seat, piano);
    }

    @GameTest(template = "bedtime_return", batch = "isolated_piano_anchor", timeoutTicks = WAIT_TICKS + 40)
    public static void registeredPianoGoalFindsSeatNearMusicianBeyondFridgeAnchor(GameTestHelper helper) {
        BlockPos seat = helper.absolutePos(new BlockPos(12, 1, 2));
        BlockPos piano = seat.east();
        BlockPos fridgeAnchor = helper.absolutePos(new BlockPos(0, 1, 2));
        prepareRoom(helper);
        helper.getLevel().setBlock(piano, ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF, DoubleBlockHalf.LOWER), 3);
        helper.getLevel().setBlock(piano.above(), ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF, DoubleBlockHalf.UPPER), 3);
        placeSeat(helper, seat, "piano_seat", Direction.EAST);
        startAutonomousSessionCheck(helper, PracticeInstrument.PIANO, seat, piano,
                helper.absolutePos(new BlockPos(10, 1, 2)), fridgeAnchor);
    }

    @GameTest(template = "bedtime_return", batch = "isolated_drum_autonomy", timeoutTicks = WAIT_TICKS + 40)
    public static void registeredDrumGoalNavigatesMountsAndKeepsSession(GameTestHelper helper) {
        BlockPos seat = helper.absolutePos(new BlockPos(8, 2, 2));
        BlockPos mat = helper.absolutePos(new BlockPos(9, 1, 2));
        prepareRoom(helper);
        // The drum rug is a raised floor tile; keep a supported, walkable platform
        // around the seat so the visitor can reach it from the room floor.
        for (int x = 7; x <= 9; x++) for (int z = 1; z <= 3; z++)
            helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 1, z)), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(mat, ModRegistry.DRUM_MAT.get().defaultBlockState(), 3);
        helper.getLevel().setBlock(mat.above(), ModRegistry.DRUM_KICK.get().defaultBlockState(), 3);
        placeSeat(helper, seat, "drum_seat", Direction.NORTH);
        helper.runAfterDelay(2, () -> {
            var seatState = helper.getLevel().getBlockState(seat);
            var seatBlockId = BuiltInRegistries.BLOCK.getKey(seatState.getBlock());
            boolean sturdySupport = helper.getLevel().getBlockState(seat.below())
                    .isFaceSturdy(helper.getLevel(), seat.below(), Direction.UP);
            boolean nearbyMat = fr.wapiticraft.tools.DrumPlacement.hasNearbyMat(helper.getLevel(), seat);
            if (!ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drum_seat").equals(seatBlockId)
                    || !sturdySupport || !nearbyMat
                    || !fr.wapiticraft.tools.DrumPlacement.hasNearbyMat(helper.getLevel(), seat)) {
                helper.fail("Drum practice fixture lost/invalidated its seat before spawning the musician; seat="
                        + seat + ", state=" + seatState + ", below="
                        + helper.getLevel().getBlockState(seat.below()) + ", mat="
                        + helper.getLevel().getBlockState(mat) + ", kick="
                        + helper.getLevel().getBlockState(mat.above()));
                return;
            }
            startAutonomousSessionCheck(helper, PracticeInstrument.DRUMS, seat, mat);
        });
    }

    private static void startAutonomousSessionCheck(GameTestHelper helper, PracticeInstrument instrument,
            BlockPos expectedSeat, BlockPos expectedStation) {
        startAutonomousSessionCheck(helper, instrument, expectedSeat, expectedStation,
                helper.absolutePos(new BlockPos(3, 1, 2)), null);
    }

    private static void startAutonomousSessionCheck(GameTestHelper helper, PracticeInstrument instrument,
            BlockPos expectedSeat, BlockPos expectedStation, BlockPos start, BlockPos restrictionCenter) {
        MusicianEntity musician = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (musician == null) {
            helper.fail("Could not create autonomous instrument-practice musician");
            return;
        }
        musician.moveTo(start.getX() + 0.5D, start.getY(), start.getZ() + 0.5D, 0.0F, 0.0F);
        CompoundTag saved = new CompoundTag();
        saved.putBoolean("Recruited", true);
        musician.readAdditionalSaveData(saved);
        CompoundTag needs = new CompoundTag();
        needs.putInt("Food", 20);
        needs.putInt("Rest", 20);
        musician.getPersistentData().put("WapiticraftNeeds", needs);
        MusicianProfiles.setSkill(musician, instrument.skill(), 25);
        // Deliberately leave AI enabled. The GameTest does not construct or invoke a Goal directly.
        if (!helper.getLevel().addFreshEntity(musician)) {
            helper.fail("Could not add autonomous practice musician to the test world");
            return;
        }
        // Apply the restriction after loading the synthetic save tag so it is the live anchor
        // seen by the AI, not an earlier transient value that entity loading could replace.
        if (restrictionCenter != null) musician.restrictTo(restrictionCenter, 16);
        logAutonomousPoll(helper, musician, instrument, expectedSeat, expectedStation, 0, "after-addFreshEntity");
        pollForAutonomousSession(helper, musician, instrument, expectedSeat, expectedStation,
                0, null, 0, 0, null);
    }

    private static void pollForAutonomousSession(GameTestHelper helper, MusicianEntity musician,
            PracticeInstrument instrument, BlockPos expectedSeat, BlockPos expectedStation,
            int elapsed, net.minecraft.world.phys.Vec3 seatedPosition, int stableTicks,
            int phase, net.minecraft.world.entity.Entity expectedVehicle) {
        helper.runAfterDelay(1, () -> {
            if (elapsed == 0 || elapsed == 20 || elapsed == 100 || elapsed >= WAIT_TICKS)
                logAutonomousPoll(helper, musician, instrument, expectedSeat, expectedStation,
                        elapsed, elapsed >= WAIT_TICKS ? "timeout" : "poll");
            if (musician.isVisiblySeatedInstrumentPassenger()) {
                boolean exactSession = musician.isPerforming()
                        && instrument.renderId().equals(musician.performanceInstrument())
                        && musician.getVehicle() != null
                        && (expectedVehicle == null || musician.getVehicle() == expectedVehicle)
                        && expectedSeat.equals(musician.getVehicle().blockPosition())
                        && expectedStation.equals(musician.activePracticeStation());
                if (!exactSession) {
                    helper.fail("Autonomous practice mounted the wrong seat/station or published mismatched state: "
                            + "instrument=" + musician.performanceInstrument() + ", vehicle="
                            + (musician.getVehicle() == null ? "none" : musician.getVehicle().blockPosition())
                            + ", station=" + musician.activePracticeStation());
                    return;
                }
                // Create's seat adjusts passenger Y on its first vehicle tick. Observe that
                // settling tick before capturing a baseline; then require 15 stable samples.
                if (phase == 0) {
                    pollForAutonomousSession(helper, musician, instrument, expectedSeat, expectedStation,
                            elapsed + 1, null, 0, 1, musician.getVehicle());
                    return;
                }
                if (phase == 1) {
                    pollForAutonomousSession(helper, musician, instrument, expectedSeat, expectedStation,
                            elapsed + 1, musician.position(), 0, 2, expectedVehicle);
                    return;
                }
                net.minecraft.world.phys.Vec3 baseline = seatedPosition;
                if (Math.abs(musician.getX() - baseline.x) > 0.05D
                        || Math.abs(musician.getY() - baseline.y) > 0.10D
                        || Math.abs(musician.getZ() - baseline.z) > 0.05D) {
                    helper.fail("Autonomous performer did not remain stable on the seat; position="
                            + musician.position() + ", baseline=" + baseline);
                    return;
                }
                if (stableTicks >= 14) {
                    helper.succeed();
                    return;
                }
                pollForAutonomousSession(helper, musician, instrument, expectedSeat, expectedStation,
                        elapsed + 1, baseline, stableTicks + 1, 2, expectedVehicle);
                return;
            }
            if (elapsed >= WAIT_TICKS) {
                var navigation = musician.getNavigation();
                var path = navigation.getPath();
                BlockPos pathEnd = path == null || path.getNodeCount() == 0
                        ? null : path.getNodePos(path.getNodeCount() - 1);
                CompoundTag needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
                String runningGoals = musician.goalSelector.getAvailableGoals().stream()
                        .filter(wrapped -> wrapped.isRunning())
                        .map(wrapped -> wrapped.getGoal().getClass().getSimpleName())
                        .sorted().collect(java.util.stream.Collectors.joining(","));
                helper.fail("Registered " + instrument + " GoalSelector did not start a confirmed seat session "
                        + "within " + WAIT_TICKS + " ticks; passenger=" + musician.isPassenger()
                        + ", performing=" + musician.isPerforming() + ", vehicle="
                        + (musician.getVehicle() == null ? "none" : musician.getVehicle().blockPosition())
                        + ", position=" + musician.position() + ", expectedSeat=" + expectedSeat
                        + ", expectedStation=" + expectedStation + ", distanceSqSeat="
                        + musician.distanceToSqr(expectedSeat.getX() + 0.5D, expectedSeat.getY(),
                                expectedSeat.getZ() + 0.5D)
                        + ", actualSeatBlock=" + BuiltInRegistries.BLOCK.getKey(
                                helper.getLevel().getBlockState(expectedSeat).getBlock())
                        + ", seatLoaded=" + helper.getLevel().hasChunkAt(expectedSeat)
                        + ", actualStationBlock=" + BuiltInRegistries.BLOCK.getKey(
                                helper.getLevel().getBlockState(expectedStation).getBlock())
                        + ", navDone=" + navigation.isDone() + ", navStuck=" + navigation.isStuck()
                        + ", navTarget=" + navigation.getTargetPos() + ", pathEnd=" + pathEnd
                        + ", pathNodes=" + (path == null ? 0 : path.getNodeCount())
                        + ", delta=" + musician.getDeltaMovement()
                        + ", recruited=" + musician.isRecruited() + ", sleeping=" + musician.isSleeping()
                        + ", eligible=" + MusicianInstrumentPractice.canStart(musician, instrument)
                        + ", food=" + (needs.contains("Food") ? needs.getInt("Food") : 20)
                        + ", rest=" + (needs.contains("Rest") ? needs.getInt("Rest") : 20)
                        + ", fatigue=" + MusicianPractice.fatigue(musician)
                        + ", sleepReturn=" + MusicianNeeds.sleepReturnRequested(musician)
                        + ", restricted=" + musician.hasRestriction() + ", restrictCenter="
                        + musician.getRestrictCenter() + "/" + musician.getRestrictRadius()
                        + ", runningGoals=" + runningGoals);
                return;
            }
            pollForAutonomousSession(helper, musician, instrument, expectedSeat, expectedStation,
                    elapsed + 1, seatedPosition, stableTicks, phase, expectedVehicle);
        });
    }

    private static void logAutonomousPoll(GameTestHelper helper, MusicianEntity musician,
            PracticeInstrument instrument, BlockPos expectedSeat, BlockPos expectedStation,
            int elapsed, String stage) {
        if (instrument != PracticeInstrument.PIANO) return;
        var level = helper.getLevel();
        var navigation = musician.getNavigation();
        var path = navigation.getPath();
        int nextIndex = path == null ? -1 : path.getNextNodeIndex();
        BlockPos nextNode = path != null && nextIndex >= 0 && nextIndex < path.getNodeCount()
                ? path.getNodePos(nextIndex) : null;
        String runningGoals = musician.goalSelector.getAvailableGoals().stream()
                .filter(wrapped -> wrapped.isRunning())
                .map(wrapped -> wrapped.getGoal().getClass().getSimpleName())
                .sorted().collect(java.util.stream.Collectors.joining(","));
        LOGGER.info("Piano autonomy diagnostic stage={} elapsed={} gameTime={} uuid={} pos={} onGround={} recruited={} eligible={} seat={} station={} bestCandidate={} seatIsWinner={} lease={} claimAvailable={} seatOccupied={} runningGoals={} navTarget={} navDone={} navStuck={} pathNodes={} nextIndex={} nextNode={} delta={}",
                stage, elapsed, level.getGameTime(), musician.getUUID(), musician.position(), musician.onGround(),
                musician.isRecruited(), MusicianInstrumentPractice.canStart(musician, instrument),
                expectedSeat, expectedStation, PracticeTargetArbiter.describeWinner(musician, level),
                PracticeTargetArbiter.isBestTarget(musician, level, PracticeTargetArbiter.Activity.PIANO, expectedSeat),
                PracticeTargetArbiter.describeLease(musician, level),
                MusicianInstrumentPractice.isClaimAvailable(level, expectedSeat, musician.getUUID()),
                fr.wapiticraft.tools.InstrumentSeatRegistry.isOccupied(level, expectedSeat), runningGoals,
                navigation.getTargetPos(), navigation.isDone(), navigation.isStuck(),
                path == null ? 0 : path.getNodeCount(), nextIndex, nextNode, musician.getDeltaMovement());
    }

    private static void prepareRoom(GameTestHelper helper) {
        // bedtime_return is a bounded 15x5x5 fixture. Clear only its interior and
        // rebuild a flat floor so each test has a predictable navigation route.
        for (int x = 0; x < 15; x++) {
            for (int z = 0; z < 5; z++) {
                for (int y = 0; y <= 2; y++) {
                    helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, y, z)), Blocks.AIR.defaultBlockState(), 3);
                }
                helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, z)), Blocks.STONE.defaultBlockState(), 3);
            }
        }
    }

    private static void placeSeat(GameTestHelper helper, BlockPos seat, String id, Direction facing) {
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", id));
        helper.getLevel().setBlock(seat, block.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing), 3);
    }
}
