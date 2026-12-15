package fr.wapiticraft.musicians;

import com.mojang.logging.LogUtils;
import fr.wapiticraft.tools.GuitarStandBlock;
import fr.wapiticraft.tools.InstrumentSeatRegistry;
import fr.wapiticraft.tools.InstrumentStorageBlockEntity;
import fr.wapiticraft.tools.ModRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.UUID;
import org.slf4j.Logger;

/** Regression tests for cross-instrument priority and reservation. */
@GameTestHolder(Musicians.ID)
@PrefixGameTestTemplate(false)
public final class PracticeTargetArbitrationGameTests {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation STRAT_ID = ResourceLocation.fromNamespaceAndPath("wapiti_strat", "wapiti_strat");
    private PracticeTargetArbitrationGameTests() {}

    @GameTest(template = "bedtime_return", batch = "arbitration_skill_reservation")
    public static void globalArbitrationHonorsSkillThenFallsBackWhenDrumIsReserved(GameTestHelper helper) {
        prepareRoom(helper);
        BlockPos pianoSeat = helper.absolutePos(new BlockPos(5, 1, 2));
        BlockPos drumSeat = helper.absolutePos(new BlockPos(8, 2, 2));
        BlockPos guitarStand = helper.absolutePos(new BlockPos(11, 1, 2));
        placePiano(helper, pianoSeat);
        placeDrum(helper, drumSeat);
        ItemStack strat = new ItemStack(BuiltInRegistries.ITEM.get(STRAT_ID));
        if (strat.isEmpty() || !placeStand(helper, guitarStand, strat)) {
            helper.fail("Could not prepare a valid Wapiti-Strat target"); return;
        }

        MusicianEntity first = createMusician(helper, new BlockPos(3, 1, 2));
        MusicianEntity second = createMusician(helper, new BlockPos(4, 1, 2));
        if (first == null || second == null) return;
        setSkills(first, 20, 90, 10);
        setSkills(second, 20, 90, 10);

        if (!PracticeTargetArbiter.isBestTarget(first, helper.getLevel(),
                PracticeTargetArbiter.Activity.DRUMS, drumSeat)) {
            helper.fail("A free drum target must win when Drum skill is highest, even with piano and guitar candidates"); return;
        }
        if (!PracticeTargetArbiter.acquire(first, helper.getLevel(), PracticeTargetArbiter.Activity.DRUMS, drumSeat)) {
            helper.fail("The selected drum target must be leased atomically"); return;
        }
        if (PracticeTargetArbiter.isBestTarget(second, helper.getLevel(),
                PracticeTargetArbiter.Activity.DRUMS, drumSeat)) {
            helper.fail("A second musician must not be attracted to another musician's leased drum target"); return;
        }
        if (!PracticeTargetArbiter.isBestTarget(second, helper.getLevel(),
                PracticeTargetArbiter.Activity.PIANO, pianoSeat)) {
            helper.fail("When the highest-skill drum target is reserved, the next valid skill target must win"); return;
        }
        if (!PracticeTargetArbiter.isBestTarget(first, helper.getLevel(),
                PracticeTargetArbiter.Activity.DRUMS, drumSeat)
                || PracticeTargetArbiter.isBestTarget(first, helper.getLevel(),
                        PracticeTargetArbiter.Activity.PIANO, pianoSeat)) {
            helper.fail("A target lease must keep the current musician from switching activities mid-session"); return;
        }
        PracticeTargetArbiter.release(first, helper.getLevel());
        helper.succeed();
    }

    @GameTest(template = "bedtime_return", batch = "arbitration_equal_skill")
    public static void equalSkillUsesNearestValidTargetAndFallsBackFromUnavailableTargets(GameTestHelper helper) {
        prepareRoom(helper);
        BlockPos pianoSeat = helper.absolutePos(new BlockPos(5, 1, 2));
        BlockPos drumSeat = helper.absolutePos(new BlockPos(9, 2, 2));
        BlockPos guitarStand = helper.absolutePos(new BlockPos(12, 1, 2));
        placePiano(helper, pianoSeat);
        placeDrum(helper, drumSeat);
        ItemStack strat = new ItemStack(BuiltInRegistries.ITEM.get(STRAT_ID));
        if (strat.isEmpty() || !placeStand(helper, guitarStand, strat)) {
            helper.fail("Could not prepare a valid Wapiti-Strat target"); return;
        }
        MusicianEntity musician = createMusician(helper, new BlockPos(3, 1, 2));
        if (musician == null) return;
        setSkills(musician, 50, 50, 50);
        if (!PracticeTargetArbiter.isBestTarget(musician, helper.getLevel(),
                PracticeTargetArbiter.Activity.PIANO, pianoSeat)) {
            helper.fail("Equal-skill targets must be ranked by distance to the interaction target"); return;
        }
        if (!MusicianInstrumentPractice.tryClaim(helper.getLevel(), drumSeat, UUID.randomUUID())) {
            helper.fail("Could not reserve the drum target for the availability check"); return;
        }
        if (PracticeTargetArbiter.isBestTarget(musician, helper.getLevel(),
                PracticeTargetArbiter.Activity.DRUMS, drumSeat)) {
            helper.fail("A reserved drum seat must not remain an attraction target"); return;
        }
        if (!PracticeTargetArbiter.isBestTarget(musician, helper.getLevel(),
                PracticeTargetArbiter.Activity.PIANO, pianoSeat)) {
            helper.fail("A claimed drum seat must be excluded before target ranking"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "bedtime_return", batch = "arbitration_grounded_fallback")
    public static void globalArbitrationFallsBackFromInaccessibleHighestSkillSeat(GameTestHelper helper) {
        prepareRoom(helper);
        BlockPos pianoSeat = helper.absolutePos(new BlockPos(5, 1, 2));
        BlockPos drumSeat = helper.absolutePos(new BlockPos(8, 2, 2));
        placePiano(helper, pianoSeat);
        helper.getLevel().setBlock(drumSeat.below(), Blocks.STONE.defaultBlockState(), 3);
        BlockPos mat = helper.absolutePos(new BlockPos(9, 1, 2));
        helper.getLevel().setBlock(mat, ModRegistry.DRUM_MAT.get().defaultBlockState(), 3);
        helper.getLevel().setBlock(mat.east().above(), ModRegistry.DRUM_KICK.get().defaultBlockState(), 3);
        helper.getLevel().setBlock(drumSeat, seatState("drum_seat", Direction.NORTH), 3);
        for (Direction direction : Direction.Plane.HORIZONTAL)
            helper.getLevel().setBlock(drumSeat.relative(direction), Blocks.STONE.defaultBlockState(), 3);

        MusicianEntity musician = createMusician(helper, new BlockPos(3, 1, 2));
        if (musician == null) return;
        // Keep the inaccessible drum as the highest-priority *eligible*
        // activity. Skill 100 is ineligible and would not exercise fallback.
        setSkills(musician, 50, 99, 10);
        musician.setNoAi(true);
        musician.setNoGravity(false);
        helper.runAfterDelay(10, () -> {
            musician.setNoAi(false);
            musician.setDeltaMovement(0.0D, -0.2D, 0.0D);
            waitForGroundedFallback(helper, musician, pianoSeat, drumSeat, 0);
        });
    }

    private static void waitForGroundedFallback(GameTestHelper helper, MusicianEntity musician,
            BlockPos pianoSeat, BlockPos drumSeat, int elapsed) {
        helper.runAfterDelay(1, () -> {
            if (!musician.onGround() && elapsed < 40) {
                waitForGroundedFallback(helper, musician, pianoSeat, drumSeat, elapsed + 1);
                return;
            }
            if (!musician.onGround()) {
                helper.fail("Grounded fallback fixture did not settle within 40 ticks; pos="
                        + musician.position() + ", delta=" + musician.getDeltaMovement()); return;
            }
            musician.setNoAi(true);
            if (PracticeTargetArbiter.isBestTarget(musician, helper.getLevel(),
                    PracticeTargetArbiter.Activity.DRUMS, drumSeat)) {
                helper.fail("An instrument seat with no reachable adjacent approach must not win by skill alone"); return;
            }
            if (!PracticeTargetArbiter.isBestTarget(musician, helper.getLevel(),
                    PracticeTargetArbiter.Activity.PIANO, pianoSeat)) {
                helper.fail("A valid piano target must receive fallback when the highest-skill drum seat is inaccessible"); return;
            }
            helper.succeed();
        });
    }

    @GameTest(template = "bedtime_return", batch = "arbitration_airborne")
    public static void airborneMusicianKeepsSeatCandidateAndConfirmsPathAfterLanding(GameTestHelper helper) {
        LOGGER.info("Airborne arbitration test method entry gameTime={} origin={}",
                helper.getLevel().getGameTime(), helper.absolutePos(BlockPos.ZERO));
        prepareRoom(helper);
        BlockPos pianoSeat = helper.absolutePos(new BlockPos(5, 1, 2));
        BlockPos drumSeat = helper.absolutePos(new BlockPos(8, 2, 2));
        placePiano(helper, pianoSeat);
        placeDrum(helper, drumSeat);
        MusicianEntity musician = createMusician(helper, new BlockPos(3, 3, 2));
        if (musician == null) return;
        logAirborneCallback(helper, musician, "initial-before-selection");
        musician.setNoAi(true);
        setSkills(musician, 20, 90, 10);
        if (musician.onGround()) {
            helper.fail("Airborne arbitration fixture unexpectedly spawned grounded"); return;
        }
        DrumPracticeGoal realGoal = new DrumPracticeGoal(musician);
        boolean goalCanUse = realGoal.canUse();
        logAirborneCallback(helper, musician, "after-real-goal-canUse=" + goalCanUse);
        boolean drumWins = PracticeTargetArbiter.isBestTarget(musician, helper.getLevel(),
                PracticeTargetArbiter.Activity.DRUMS, drumSeat);
        logAirborneCallback(helper, musician, "after-drum-arbitration=" + drumWins);
        boolean pianoWins = PracticeTargetArbiter.isBestTarget(musician, helper.getLevel(),
                PracticeTargetArbiter.Activity.PIANO, pianoSeat);
        logAirborneCallback(helper, musician, "after-piano-arbitration=" + pianoWins);
        if (!goalCanUse || !drumWins || pianoWins) {
            helper.fail("The real drum goal must retain the highest-skill seat candidate while airborne pathfinding is deferred"); return;
        }
        if (musician.isPassenger() || musician.isPerforming()) {
            helper.fail("An airborne goal selection must not mount the musician or publish performance state"); return;
        }
        logAirborneCallback(helper, musician, "scheduled-delay=10");
        helper.runAfterDelay(10, () -> {
            logAirborneCallback(helper, musician, "callback+10-before-ai");
            musician.setNoAi(false);
            helper.runAfterDelay(10, () -> {
            logAirborneCallback(helper, musician, "callback+20-after-ai");
            if (!musician.onGround()) {
                helper.fail("Musician did not land before the grounded pathability check"); return;
            }
            if (musician.isPassenger()) {
                if (!musician.isVisiblySeatedInstrumentPassenger()
                        || !drumSeat.equals(musician.getVehicle().blockPosition())) {
                    helper.fail("Grounded autonomous practice must mount only the confirmed exact drum seat"); return;
                }
            } else {
                if (SeatedInstrumentPracticeGoal.findReachableSeatApproach(musician, helper.getLevel(),
                        drumSeat, drumSeat.below().east()) == null) {
                    helper.fail("The safe drum seat must produce a real path once the musician is grounded"); return;
                }
                if (musician.isPerforming()) {
                    helper.fail("Drum performance must remain inactive until the seat is confirmed"); return;
                }
            }
            helper.succeed();
            });
        });
    }

    private static void logAirborneCallback(GameTestHelper helper, MusicianEntity musician, String stage) {
        LOGGER.info("Airborne arbitration callback stage={} gameTime={} uuid={} position={} blockPosition={} onGround={} noAi={} delta={} passenger={} performing={} vehicle={}",
                stage, helper.getLevel().getGameTime(), musician.getUUID(), musician.position(),
                musician.blockPosition(), musician.onGround(), musician.isNoAi(), musician.getDeltaMovement(),
                musician.isPassenger(), musician.isPerforming(),
                musician.getVehicle() == null ? "none" : musician.getVehicle().getClass().getSimpleName()
                        + "@" + musician.getVehicle().blockPosition());
    }

    @GameTest(template = "bedtime_return", batch = "arbitration_guitar_tiebreak")
    public static void guitarGoalUsesArbitersStableTieBreakForEquidistantStrats(GameTestHelper helper) {
        prepareRoom(helper);
        BlockPos firstStand = helper.absolutePos(new BlockPos(4, 1, 2));
        BlockPos secondStand = helper.absolutePos(new BlockPos(8, 1, 2));
        ItemStack strat = new ItemStack(BuiltInRegistries.ITEM.get(STRAT_ID));
        if (strat.isEmpty() || !placeStand(helper, firstStand, strat.copy())
                || !placeStand(helper, secondStand, strat.copy())) {
            helper.fail("Could not prepare two occupied Strat stands"); return;
        }
        MusicianEntity musician = createMusician(helper, new BlockPos(6, 1, 2));
        if (musician == null) return;
        setSkills(musician, 10, 10, 70);
        BlockPos expected = firstStand.asLong() < secondStand.asLong() ? firstStand : secondStand;
        BlockPos other = expected.equals(firstStand) ? secondStand : firstStand;
        if (!PracticeTargetArbiter.isBestTarget(musician, helper.getLevel(),
                PracticeTargetArbiter.Activity.GUITAR, expected)) {
            helper.fail("Stable distance ties must resolve to the same stand chosen by the guitar goal"); return;
        }
        GuitarPracticeGoal goal = new GuitarPracticeGoal(musician);
        if (!goal.canUse()) { helper.fail("Guitar goal did not accept its globally selected Strat stand"); return; }
        goal.start();
        boolean expectedReserved = ((InstrumentStorageBlockEntity) helper.getLevel().getBlockEntity(expected))
                .hasInstrumentReservation();
        boolean otherReserved = ((InstrumentStorageBlockEntity) helper.getLevel().getBlockEntity(other))
                .hasInstrumentReservation();
        if (!expectedReserved || otherReserved) {
            goal.stop();
            helper.fail("Guitar goal and global arbiter must reserve the same deterministic equidistant stand"); return;
        }
        goal.stop();
        if (((InstrumentStorageBlockEntity) helper.getLevel().getBlockEntity(expected)).hasInstrumentReservation()) {
            helper.fail("Stopping the guitar goal must release its selected stand reservation"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "arbitration_exact_mount")
    public static void pianoPerformanceRequiresExactMountedSeat(GameTestHelper helper) {
        BlockPos seat = helper.absolutePos(new BlockPos(3, 1, 3));
        BlockPos piano = seat.east();
        helper.getLevel().setBlock(seat.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(piano.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(piano, ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF, DoubleBlockHalf.LOWER), 3);
        helper.getLevel().setBlock(piano.above(), ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF, DoubleBlockHalf.UPPER), 3);
        helper.getLevel().setBlock(seat, seatState("piano_seat", Direction.EAST), 3);
        MusicianEntity musician = createMusician(helper, new BlockPos(2, 1, 3));
        if (musician == null) return;
        MusicianProfiles.setSkill(musician, MusicalSkill.PIANO, 42);
        MusicianProfiles.setSkill(musician, MusicalSkill.DRUMS, 70);
        CompoundTag progress = new CompoundTag();
        progress.putLong("PianoXp", 19L);
        progress.putLong("PianoPracticeTicks", MusicianInstrumentPractice.XP_INTERVAL_TICKS - 1L);
        musician.getPersistentData().put("WapiticraftInstrumentPractice", progress);

        musician.beginInstrumentPractice(PracticeInstrument.PIANO, seat, piano);
        boolean unmountedProgress = MusicianInstrumentPractice.recordPracticeTick(musician, PracticeInstrument.PIANO);
        if (unmountedProgress || MusicianInstrumentPractice.xp(musician, PracticeInstrument.PIANO) != 19L
                || MusicianInstrumentPractice.practiceTicks(musician, PracticeInstrument.PIANO)
                        != MusicianInstrumentPractice.XP_INTERVAL_TICKS - 1L
                || musician.isPerforming() || musician.isPracticeSeatConfirmedForRender()
                || musician.isVisiblySeatedInstrumentPassenger()) {
            helper.fail("Approach/unmounted state must not publish piano animation or advance its skill XP"); return;
        }
        if (!fr.wapiticraft.tools.InstrumentSeatRegistry.sitDown(helper.getLevel(), seat, musician)) {
            helper.fail("Piano test musician failed to mount the exact Create seat"); return;
        }
        musician.beginInstrumentPractice(PracticeInstrument.PIANO, seat, piano);
        MusicianInstrumentPractice.recordPracticeTick(musician, PracticeInstrument.PIANO);
        if (!musician.isPerforming() || !musician.isPracticeSeatConfirmedForRender()
                || !musician.isVisiblySeatedInstrumentPassenger()
                || MusicianInstrumentPractice.xp(musician, PracticeInstrument.PIANO) != 20L
                || MusicianProfiles.skill(musician, MusicalSkill.PIANO) != 43
                || MusicianProfiles.skill(musician, MusicalSkill.DRUMS) != 70) {
            helper.fail("A confirmed piano mount must publish animation and advance Piano only"); return;
        }
        musician.endInstrumentPractice();
        if (musician.isVisiblySeatedInstrumentPassenger() || musician.isPerforming()) {
            helper.fail("Ending piano practice must clear the synchronized animation gate"); return;
        }
        if (musician.isPassenger()) musician.stopRiding();
        helper.succeed();
    }

    private static void setSkills(MusicianEntity musician, int piano, int drums, int guitar) {
        MusicianProfiles.setSkill(musician, MusicalSkill.PIANO, piano);
        MusicianProfiles.setSkill(musician, MusicalSkill.DRUMS, drums);
        MusicianProfiles.setSkill(musician, MusicalSkill.GUITAR, guitar);
    }

    private static void prepareRoom(GameTestHelper helper) {
        for (int x = 0; x < 15; x++) for (int z = 0; z < 5; z++) {
            for (int y = 0; y <= 2; y++)
                helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, y, z)), Blocks.AIR.defaultBlockState(), 3);
            helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, z)), Blocks.STONE.defaultBlockState(), 3);
        }
    }

    private static MusicianEntity createMusician(GameTestHelper helper, BlockPos localPos) {
        MusicianEntity musician = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (musician == null) { helper.fail("Could not create arbitration-test musician"); return null; }
        BlockPos pos = helper.absolutePos(localPos);
        musician.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 0, 0);
        CompoundTag saved = new CompoundTag();
        saved.putBoolean("Recruited", true);
        musician.readAdditionalSaveData(saved);
        CompoundTag needs = new CompoundTag();
        needs.putInt("Food", 20);
        needs.putInt("Rest", 20);
        musician.getPersistentData().put("WapiticraftNeeds", needs);
        if (!helper.getLevel().addFreshEntity(musician)) {
            helper.fail("Could not add arbitration-test musician"); return null;
        }
        return musician;
    }

    private static void placePiano(GameTestHelper helper, BlockPos seat) {
        BlockPos piano = seat.east();
        helper.getLevel().setBlock(seat.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(piano.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(piano, ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF, DoubleBlockHalf.LOWER), 3);
        helper.getLevel().setBlock(piano.above(), ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF, DoubleBlockHalf.UPPER), 3);
        helper.getLevel().setBlock(seat, seatState("piano_seat", Direction.EAST), 3);
    }

    private static void placeDrum(GameTestHelper helper, BlockPos seat) {
        BlockPos mat = seat.below().east();
        helper.getLevel().setBlock(seat.below(), Blocks.STONE.defaultBlockState(), 3);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos support = seat.below().relative(direction);
            if (!support.equals(mat)) helper.getLevel().setBlock(support, Blocks.STONE.defaultBlockState(), 3);
        }
        helper.getLevel().setBlock(mat, ModRegistry.DRUM_MAT.get().defaultBlockState(), 3);
        helper.getLevel().setBlock(mat.above(), ModRegistry.DRUM_KICK.get().defaultBlockState(), 3);
        helper.getLevel().setBlock(seat, seatState("drum_seat", Direction.NORTH), 3);
    }

    private static BlockState seatState(String id, Direction facing) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", id))
                .defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
    }

    private static boolean placeStand(GameTestHelper helper, BlockPos lower, ItemStack instrument) {
        helper.getLevel().setBlock(lower.below(), Blocks.STONE.defaultBlockState(), 3);
        BlockState base = ModRegistry.GUITAR_STAND.get().defaultBlockState()
                .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER)
                .setValue(GuitarStandBlock.FACING, Direction.NORTH)
                .setValue(GuitarStandBlock.HAS_GUITAR, true)
                .setValue(GuitarStandBlock.CUSTOM_INSTRUMENT, true);
        helper.getLevel().setBlock(lower, base, 3);
        helper.getLevel().setBlock(lower.above(), base.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF,
                DoubleBlockHalf.UPPER), 3);
        if (!(helper.getLevel().getBlockEntity(lower) instanceof InstrumentStorageBlockEntity storage)) return false;
        storage.setInstrument(instrument);
        return true;
    }
}
