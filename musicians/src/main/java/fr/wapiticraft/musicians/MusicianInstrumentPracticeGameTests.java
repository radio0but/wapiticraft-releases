package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.api.DrumRollHitEvent;
import fr.wapiticraft.tools.api.PianoNoteEvent;
import fr.wapiticraft.tools.InstrumentSeatRegistry;
import fr.wapiticraft.tools.ModRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

@GameTestHolder(Musicians.ID)
@PrefixGameTestTemplate(false)
public final class MusicianInstrumentPracticeGameTests {
    private static final Logger LOGGER = LogUtils.getLogger();
    private MusicianInstrumentPracticeGameTests() {}

    @GameTest(template = "empty")
    public static void instrumentSeatClaimsAreExclusiveAndReleased(GameTestHelper helper) {
        BlockPos seat = helper.absolutePos(new BlockPos(3, 1, 3));
        var first = java.util.UUID.randomUUID();
        var second = java.util.UUID.randomUUID();
        if (!MusicianInstrumentPractice.tryClaim(helper.getLevel(), seat, first)
                || !MusicianInstrumentPractice.tryClaim(helper.getLevel(), seat, first)
                || MusicianInstrumentPractice.tryClaim(helper.getLevel(), seat, second)) {
            helper.fail("A seated practice position must have one exclusive runtime owner"); return;
        }
        MusicianInstrumentPractice.releaseClaim(helper.getLevel(), seat, first);
        if (!MusicianInstrumentPractice.tryClaim(helper.getLevel(), seat, second)) {
            helper.fail("A released seat claim must be immediately available to another musician"); return;
        }
        MusicianInstrumentPractice.releaseClaim(helper.getLevel(), seat, second);
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 60)
    public static void fallingMusiciansDoNotAutoMountButPracticeCanMountSeats(GameTestHelper helper) {
        BlockPos drumSeat = helper.absolutePos(new BlockPos(4, 1, 4));
        BlockPos drumMat = drumSeat.below().east();
        BlockPos pianoSeat = helper.absolutePos(new BlockPos(9, 1, 4));
        BlockPos piano = pianoSeat.east();
        helper.getLevel().setBlock(drumSeat.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(drumMat, ModRegistry.DRUM_MAT.get().defaultBlockState(), 3);
        helper.getLevel().setBlock(pianoSeat.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(piano.below(), Blocks.STONE.defaultBlockState(), 3);
        var drumBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(
                "wapiticraft_tools", "drum_seat"));
        var pianoBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(
                "wapiticraft_tools", "piano_seat"));
        helper.getLevel().setBlock(drumSeat, drumBlock.defaultBlockState(), 3);
        helper.getLevel().setBlock(piano, ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF,
                        net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER), 3);
        helper.getLevel().setBlock(piano.above(), ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF,
                        net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 3);
        helper.getLevel().setBlock(pianoSeat, pianoBlock.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,
                        Direction.EAST), 3);
        MusicianEntity drummer = createMusician(helper);
        MusicianEntity pianist = createMusician(helper);
        if (drummer == null || pianist == null) return;
        drummer.moveTo(drumSeat.getX() + .5D, drumSeat.getY() + 3.0D, drumSeat.getZ() + .5D, 0, 0);
        pianist.moveTo(pianoSeat.getX() + .5D, pianoSeat.getY() + 3.0D, pianoSeat.getZ() + .5D, 0, 0);
        drummer.setNoGravity(false);
        pianist.setNoGravity(false);
        drummer.setDeltaMovement(0, -0.25D, 0);
        pianist.setDeltaMovement(0, -0.25D, 0);
        helper.runAfterDelay(20, () -> {
            if (drummer.isPassenger() || pianist.isPassenger()) {
                helper.fail("Create's fall handling must not auto-mount musicians on practice seats; drummer="
                        + drummer.isPassenger() + ", pianist=" + pianist.isPassenger()); return;
            }
            if (!InstrumentSeatRegistry.sitDown(helper.getLevel(), drumSeat, drummer)
                    || !InstrumentSeatRegistry.sitDown(helper.getLevel(), pianoSeat, pianist)) {
                helper.fail("Explicit musician practice mounting must still work after fall auto-mount is disabled"); return;
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void sleepReleasesCreateSeatAndPracticeClaim(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper);
        if (musician == null) return;
        BlockPos seat = helper.absolutePos(new BlockPos(3, 1, 3));
        BlockPos drumMat = seat.below().east();
        helper.getLevel().setBlock(seat.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(drumMat, ModRegistry.DRUM_MAT.get().defaultBlockState(), 3);
        var seatBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drum_seat"));
        helper.getLevel().setBlock(seat, seatBlock.defaultBlockState(), 3);
        if (!MusicianInstrumentPractice.tryClaim(helper.getLevel(), seat, musician.getUUID())) {
            helper.fail("Drum seat claim was not acquired"); return;
        }
        if (!InstrumentSeatRegistry.sitDown(helper.getLevel(), seat, musician)) {
            helper.fail("NPC should mount the Create drum seat"); return;
        }
        musician.beginInstrumentPractice(PracticeInstrument.DRUMS, seat, drumMat);
        if (!musician.isPassenger() || !musician.isPerforming()
                || !musician.isVisiblySeatedInstrumentPassenger()) {
            helper.fail("NPC should mount the Create drum seat and become an active performer"); return;
        }
        MusicianInstrumentPractice.releaseForSleep(helper.getLevel(), musician);
        if (musician.isPassenger() || musician.isPerforming()
                || !MusicianInstrumentPractice.isClaimAvailable(helper.getLevel(), seat, java.util.UUID.randomUUID())) {
            helper.fail("Sleep preparation must stop the pose, dismount, and release the seat claim"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void drumAndPianoProgressByPracticeTicksAndShareFatigue(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper);
        if (musician == null) return;
        BlockPos seat = helper.absolutePos(new BlockPos(4, 1, 4));
        BlockPos drums = helper.absolutePos(new BlockPos(5, 1, 4));
        prepareNeeds(musician);
        MusicianProfiles.setSkill(musician, MusicalSkill.DRUMS, 30);
        MusicianProfiles.setSkill(musician, MusicalSkill.PIANO, 40);
        CompoundTag progress = new CompoundTag();
        progress.putLong("DrumXp", 19L);
        musician.getPersistentData().put("WapiticraftInstrumentPractice", progress);
        if (!beginSeatedPractice(helper, musician, PracticeInstrument.DRUMS, seat, drums)) return;
        for (int tick = 0; tick < MusicianInstrumentPractice.XP_INTERVAL_TICKS - 1; tick++)
            MusicianInstrumentPractice.recordPracticeTick(musician, PracticeInstrument.DRUMS);
        if (MusicianInstrumentPractice.xp(musician, PracticeInstrument.DRUMS) != 19L
                || MusicianInstrumentPractice.practiceTicks(musician, PracticeInstrument.DRUMS)
                    != MusicianInstrumentPractice.XP_INTERVAL_TICKS - 1L) {
            helper.fail("Drum practice progression must be measured by loaded ticks, not note events"); return;
        }
        MusicianInstrumentPractice.recordPracticeTick(musician, PracticeInstrument.DRUMS);
        if (MusicianInstrumentPractice.xp(musician, PracticeInstrument.DRUMS) != 20L
                || MusicianInstrumentPractice.xp(musician, PracticeInstrument.PIANO) != 0L
                || MusicianProfiles.skill(musician, MusicalSkill.DRUMS) != 31
                || MusicianProfiles.skill(musician, MusicalSkill.PIANO) != 40
                || MusicianPractice.fatigue(musician) != MusicianPractice.FATIGUE_PER_XP) {
            helper.fail("A confirmed drum session must grant XP/skill only to drums and add shared fatigue"); return;
        }
        musician.endInstrumentPractice();
        musician.stopRiding();
        MusicianInstrumentPractice.releaseClaim(helper.getLevel(), seat, musician.getUUID());
        BlockPos pianoSeat = helper.absolutePos(new BlockPos(7, 1, 4));
        BlockPos piano = helper.absolutePos(new BlockPos(8, 1, 4));
        progress = musician.getPersistentData().getCompound("WapiticraftInstrumentPractice");
        progress.putLong("PianoXp", 19L);
        musician.getPersistentData().put("WapiticraftInstrumentPractice", progress);
        if (!beginSeatedPractice(helper, musician, PracticeInstrument.PIANO, pianoSeat, piano)) return;
        for (int tick = 0; tick < MusicianInstrumentPractice.XP_INTERVAL_TICKS; tick++)
            MusicianInstrumentPractice.recordPracticeTick(musician, PracticeInstrument.PIANO);
        if (MusicianInstrumentPractice.xp(musician, PracticeInstrument.PIANO) != 20L
                || MusicianInstrumentPractice.xp(musician, PracticeInstrument.DRUMS) != 20L
                || MusicianProfiles.skill(musician, MusicalSkill.PIANO) != 41
                || MusicianProfiles.skill(musician, MusicalSkill.DRUMS) != 31
                || MusicianPractice.fatigue(musician) != 2 * MusicianPractice.FATIGUE_PER_XP) {
            helper.fail("Confirmed piano practice must advance piano alone, with independent XP counters and shared fatigue"); return;
        }
        musician.endInstrumentPractice();
        musician.stopRiding();
        MusicianInstrumentPractice.releaseClaim(helper.getLevel(), pianoSeat, musician.getUUID());
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void seatedPracticeStopsAtSharedFatigueGate(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper);
        if (musician == null) return;
        prepareNeeds(musician);
        MusicianPractice.addFatigue(musician, MusicianPractice.PRACTICE_STOP_FATIGUE
                - MusicianPractice.FATIGUE_PER_XP);
        if (!beginSeatedPractice(helper, musician, PracticeInstrument.PIANO,
                helper.absolutePos(new BlockPos(4, 1, 4)), helper.absolutePos(new BlockPos(5, 1, 4)))) return;
        for (int tick = 0; tick < MusicianInstrumentPractice.XP_INTERVAL_TICKS; tick++)
            MusicianInstrumentPractice.recordPracticeTick(musician, PracticeInstrument.PIANO);
        if (MusicianPractice.fatigue(musician) != MusicianPractice.PRACTICE_STOP_FATIGUE
                || MusicianInstrumentPractice.xp(musician, PracticeInstrument.PIANO) != 1L
                || MusicianInstrumentPractice.canContinue(musician, PracticeInstrument.PIANO)
                || MusicianInstrumentPractice.recordPracticeTick(musician, PracticeInstrument.PIANO)) {
            helper.fail("Seated practice must stop at the existing fatigue threshold and never progress beyond it"); return;
        }
        musician.endInstrumentPractice();
        musician.stopRiding();
        MusicianInstrumentPractice.releaseClaim(helper.getLevel(), helper.absolutePos(new BlockPos(4, 1, 4)),
                musician.getUUID());
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void instrumentPracticeProgressPersistsButSessionDoesNot(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper);
        if (musician == null) return;
        prepareNeeds(musician);
        MusicianProfiles.setSkill(musician, MusicalSkill.PIANO, 42);
        BlockPos seat = helper.absolutePos(new BlockPos(4, 1, 4));
        BlockPos piano = helper.absolutePos(new BlockPos(5, 1, 4));
        if (!beginSeatedPractice(helper, musician, PracticeInstrument.PIANO, seat, piano)) return;
        for (int tick = 0; tick < MusicianInstrumentPractice.XP_INTERVAL_TICKS + 23; tick++)
            MusicianInstrumentPractice.recordPracticeTick(musician, PracticeInstrument.PIANO);
        CompoundTag saved = musician.saveWithoutId(new CompoundTag());
        musician.endInstrumentPractice();
        musician.stopRiding();
        MusicianInstrumentPractice.releaseClaim(helper.getLevel(), seat, musician.getUUID());
        MusicianEntity restored = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (restored == null) { helper.fail("Could not create instrument practice reload fixture"); return; }
        restored.load(saved.copy());
        if (!restored.isRecruited()
                || MusicianInstrumentPractice.xp(restored, PracticeInstrument.PIANO) != 1L
                || MusicianInstrumentPractice.practiceTicks(restored, PracticeInstrument.PIANO) != 23L
                || MusicianPractice.fatigue(restored) != MusicianPractice.FATIGUE_PER_XP
                || MusicianProfiles.skill(restored, MusicalSkill.PIANO) != 42
                || restored.isPerforming()) {
            helper.fail("Instrument XP, partial tick progress, skill and fatigue must persist without restoring a stale session"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void drumAndPianoEventsDriveOnlyMatchingSeatedMusician(GameTestHelper helper) {
        MusicianEntity drummer = createMusician(helper);
        MusicianEntity pianist = createMusician(helper);
        if (drummer == null || pianist == null) return;
        pianist.moveTo(helper.absolutePos(new BlockPos(10, 1, 2)).getX() + 0.5D,
                helper.absolutePos(new BlockPos(10, 1, 2)).getY(),
                helper.absolutePos(new BlockPos(10, 1, 2)).getZ() + 0.5D, 0.0F, 0.0F);
        BlockPos drumMat = helper.absolutePos(new BlockPos(4, 1, 4));
        BlockPos drumSeat = drumMat.south();
        BlockPos piano = helper.absolutePos(new BlockPos(8, 1, 4));
        BlockPos pianoSeat = piano.south();
        helper.getLevel().setBlock(drumMat.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(drumSeat.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(drumMat, ModRegistry.DRUM_MAT.get().defaultBlockState(), 3);
        helper.getLevel().setBlock(drumMat.above(), ModRegistry.DRUM_KICK.get().defaultBlockState(), 3);
        net.minecraft.world.level.block.Block drumSeatBlock = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drum_seat"));
        helper.getLevel().setBlock(drumSeat, drumSeatBlock.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,
                        Direction.NORTH), 3);

        helper.getLevel().setBlock(piano.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(pianoSeat.below(), Blocks.STONE.defaultBlockState(), 3);
        var pianoState = ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.SOUTH)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF,
                        net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER);
        helper.getLevel().setBlock(piano, pianoState, 3);
        helper.getLevel().setBlock(piano.above(), pianoState.setValue(
                fr.wapiticraft.tools.PianoBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 3);
        net.minecraft.world.level.block.Block pianoSeatBlock = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "piano_seat"));
        helper.getLevel().setBlock(pianoSeat, pianoSeatBlock.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,
                        Direction.NORTH), 3);
        if (!InstrumentSeatRegistry.sitDown(helper.getLevel(), drumSeat, drummer)
                || !InstrumentSeatRegistry.sitDown(helper.getLevel(), pianoSeat, pianist)) {
            helper.fail("Event routing fixtures must mount each musician on its matching Create seat"); return;
        }
        drummer.beginInstrumentPractice(PracticeInstrument.DRUMS, drumSeat, drumMat);
        pianist.beginInstrumentPractice(PracticeInstrument.PIANO, pianoSeat, piano);
        MusicianInstrumentEvents.drumRollHit(new DrumRollHitEvent(helper.getLevel(), drumMat, 0, 0, 0, 36, 100));
        if (drummer.performanceSequence() != 1L || pianist.performanceSequence() != 0L
                || drummer.performancePitchClass() != -1 || drummer.performanceVelocity() != 100) {
            helper.fail("A Drum Roll hit must animate only the musician at its occupied drum station"); return;
        }
        MusicianInstrumentEvents.pianoNote(new PianoNoteEvent(helper.getLevel(), piano, piano, "voice-a", 1, true, 90));
        if (pianist.performanceSequence() != 1L || pianist.performancePitchClass() != 1
                || pianist.performanceVelocity() != 90 || drummer.performanceSequence() != 1L) {
            helper.fail("A piano note must animate the matching pitch class without octave information"); return;
        }
        MusicianInstrumentEvents.pianoNote(new PianoNoteEvent(helper.getLevel(), piano, piano, "voice-a", 1, false, 0));
        if (pianist.performanceVelocity() != 0) {
            helper.fail("Piano note-off must release the rendered key"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void seatedNpcPracticesAutonomouslyAndPausesWhenNeedsFail(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper);
        if (musician == null) return;
        BlockPos seat = helper.absolutePos(new BlockPos(3, 1, 3));
        BlockPos drumMat = seat.below().east();
        helper.getLevel().setBlock(seat.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(drumMat, ModRegistry.DRUM_MAT.get().defaultBlockState(), 3);
        var seatBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drum_seat"));
        helper.getLevel().setBlock(seat, seatBlock.defaultBlockState(), 3);
        prepareNeeds(musician);
        if (!InstrumentSeatRegistry.sitDown(helper.getLevel(), seat, musician)) {
            helper.fail("NPC must be seated before autonomous practice strokes begin"); return;
        }
        musician.beginInstrumentPractice(PracticeInstrument.DRUMS, seat, drumMat);
        if (!musician.isVisiblySeatedInstrumentPassenger()) {
            helper.fail("Practice renderer state must be enabled only after a confirmed Create seat mount"); return;
        }
        var seatedPosition = musician.position();
        var seatedVelocity = musician.getDeltaMovement();

        musician.tickAutonomousPracticeAnimation(PracticeInstrument.DRUMS, 100L);
        long firstSequence = musician.performanceSequence();
        musician.tickAutonomousPracticeAnimation(PracticeInstrument.DRUMS, 101L);
        if (firstSequence != 1L || musician.performanceSequence() != firstSequence) {
            helper.fail("Seated NPCs should emit a visual stroke, then respect its cadence"); return;
        }
        musician.tickAutonomousPracticeAnimation(PracticeInstrument.DRUMS, 120L);
        if (musician.performanceSequence() <= firstSequence || !musician.isPassenger()
                || !musician.isAtPracticeSeat(PracticeInstrument.DRUMS, seat)
                || !musician.position().equals(seatedPosition)
                || !musician.getDeltaMovement().equals(seatedVelocity)) {
            helper.fail("Autonomous drum strokes must continue without playback while the NPC stays seated and motionless"); return;
        }

        long beforeNeedsGate = musician.performanceSequence();
        CompoundTag needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
        needs.putInt("Rest", MusicianPractice.MIN_CONTINUE_REST);
        musician.tickAutonomousPracticeAnimation(PracticeInstrument.DRUMS, 200L);
        if (musician.performanceSequence() != beforeNeedsGate) {
            helper.fail("Autonomous visual practice must pause when rest no longer meets the continuation gate"); return;
        }
        MusicianInstrumentPractice.releaseForSleep(helper.getLevel(), musician);
        if (musician.isPerforming() || musician.isPassenger()) {
            helper.fail("Stopping practice must clear its animation state and seat before resting"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "isolated_drum_fatigue", timeoutTicks = 260)
    public static void realDrumPracticeGoalReleasesSeatAtFatigueGate(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper);
        if (musician == null) return;
        BlockPos seat = helper.absolutePos(new BlockPos(3, 1, 2));
        BlockPos drumMat = seat.below().east();
        helper.getLevel().setBlock(seat.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(drumMat, ModRegistry.DRUM_MAT.get().defaultBlockState(), 3);
        helper.getLevel().setBlock(drumMat.above(), ModRegistry.DRUM_KICK.get().defaultBlockState(), 3);
        var seatBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drum_seat"));
        helper.getLevel().setBlock(seat, seatBlock.defaultBlockState(), 3);
        prepareNeeds(musician);
        // This test covers the drum session itself; give its intended activity
        // a stable lead in the shared skill-first arbiter.
        MusicianProfiles.setSkill(musician, MusicalSkill.DRUMS, 90);
        MusicianProfiles.setSkill(musician, MusicalSkill.PIANO, 0);
        MusicianProfiles.setSkill(musician, MusicalSkill.GUITAR, 0);

        DrumPracticeGoal goal = new DrumPracticeGoal(musician);
        if (!goal.canUse()) {
            helper.fail("Drum goal should find an available nearby mat and compatible seat"); return;
        }
        goal.start();
        goal.tick();
        if (!musician.isPassenger() || !musician.isPerforming()) {
            helper.fail("Drum goal should mount the nearby seat and begin its session"); return;
        }
        MusicianPractice.addFatigue(musician, MusicianPractice.PRACTICE_STOP_FATIGUE
                - MusicianPractice.FATIGUE_PER_XP);
        tickRealDrumGoal(helper, goal, musician, seat, 0);
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void pianoPracticeGoalKeepsMusicianMountedOnCreateSeat(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper);
        if (musician == null) return;
        BlockPos seat = helper.absolutePos(new BlockPos(3, 1, 2));
        BlockPos piano = seat.east();
        // Provide navigation floor beneath the four cells around this seat.
        for (int x = 1; x <= 5; x++) for (int z = 1; z <= 3; z++)
            helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, z)), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(seat.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(piano.below(), Blocks.STONE.defaultBlockState(), 3);
        var pianoState = ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF,
                        net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER);
        helper.getLevel().setBlock(piano, pianoState, 3);
        helper.getLevel().setBlock(piano.above(), pianoState.setValue(
                fr.wapiticraft.tools.PianoBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 3);
        net.minecraft.world.level.block.Block pianoSeatBlock = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "piano_seat"));
        helper.getLevel().setBlock(seat, pianoSeatBlock.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,
                        Direction.EAST), 3);
        prepareNeeds(musician);

        PianoPracticeGoal goal = new PianoPracticeGoal(musician);
        if (!goal.canUse()) {
            helper.fail("Piano practice goal must find a correctly oriented piano and its matching seat"); return;
        }
        goal.start();
        goal.tick();
        if (!musician.isSeatedInstrumentPractice() || !musician.isVisiblySeatedInstrumentPassenger()
                || !PracticeInstrument.PIANO.renderId().equals(musician.performanceInstrument())
                || !musician.isPassenger()
                || !musician.isAtPracticeSeat(PracticeInstrument.PIANO, seat)
                || !seat.equals(musician.getVehicle().blockPosition())
                || !piano.equals(musician.activePracticeStation())) {
            helper.fail("Piano practice must start only after mounting the Create seat facing the piano; "
                    + "passenger=" + musician.isPassenger() + ", vehicle="
                    + (musician.getVehicle() == null ? "none" : musician.getVehicle().blockPosition())
                    + ", seat=" + seat + ", station=" + musician.activePracticeStation()); return;
        }
        // Give Create's SeatEntity one real server tick to settle before using the position
        // baseline; its first passenger update can adjust the rider's vertical offset.
        helper.runAfterDelay(1, () -> {
            goal.tick();
            if (!musician.isSeatedInstrumentPractice() || !musician.isPassenger()
                    || musician.getVehicle() == null || !seat.equals(musician.getVehicle().blockPosition())) {
                helper.fail("Pianist must remain mounted after the Create seat's settling tick"); return;
            }
            var vehicle = musician.getVehicle();
            var seatedPosition = musician.position();
            tickPianoSeatStability(helper, goal, musician, seat, vehicle, seatedPosition, 40);
        });
    }

    private static void tickPianoSeatStability(GameTestHelper helper, PianoPracticeGoal goal,
            MusicianEntity musician, BlockPos seat, net.minecraft.world.entity.Entity vehicle,
            net.minecraft.world.phys.Vec3 seatedPosition, int remaining) {
        helper.runAfterDelay(1, () -> {
            if (!goal.canContinueToUse()) {
                helper.fail("Piano session stopped while needs were satisfied; remaining ticks=" + remaining); return;
            }
            goal.tick();
            if (!musician.isSeatedInstrumentPractice() || !musician.isPassenger()
                    || musician.getVehicle() != vehicle
                    || !seat.equals(musician.getVehicle().blockPosition())
                    || Math.abs(musician.getX() - seatedPosition.x) > 0.05D
                    || Math.abs(musician.getY() - seatedPosition.y) > 0.10D
                    || Math.abs(musician.getZ() - seatedPosition.z) > 0.05D) {
                helper.fail("Pianist must remain a stable passenger on the exact piano seat during practice; "
                        + "passenger=" + musician.isPassenger() + ", performing=" + musician.isPerforming()
                        + ", position=" + musician.position() + ", vehicle="
                        + (musician.getVehicle() == null ? "none" : musician.getVehicle().blockPosition())
                        + ", expectedSeat=" + seat); return;
            }
            if (remaining <= 1) {
                goal.stop();
                if (musician.isPassenger() || musician.isPerforming()) {
                    helper.fail("Stopping the piano goal must dismount and clear the performer state"); return;
                }
                MusicianInstrumentPractice.releaseForSleep(helper.getLevel(), musician);
                musician.discard();
                helper.succeed();
                return;
            }
            tickPianoSeatStability(helper, goal, musician, seat, vehicle, seatedPosition, remaining - 1);
        });
    }

    @GameTest(template = "empty")
    public static void pianoPracticeGoalReportsEligibilityAndStationGates(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper);
        if (musician == null) return;
        BlockPos seat = helper.absolutePos(new BlockPos(3, 1, 2));
        BlockPos piano = seat.east();
        // This empty-template fixture needs an actual floor for the adjacent approach cells.
        for (int x = 1; x <= 5; x++) for (int z = 1; z <= 3; z++)
            helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, z)), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(seat.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(piano.below(), Blocks.STONE.defaultBlockState(), 3);
        var pianoState = ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF,
                        net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER);
        helper.getLevel().setBlock(piano, pianoState, 3);
        helper.getLevel().setBlock(piano.above(), pianoState.setValue(
                fr.wapiticraft.tools.PianoBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 3);
        net.minecraft.world.level.block.Block pianoSeatBlock = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "piano_seat"));
        helper.getLevel().setBlock(seat, pianoSeatBlock.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,
                        Direction.EAST), 3);
        prepareNeeds(musician);

        CompoundTag visitorData = new CompoundTag();
        visitorData.putBoolean("Recruited", false);
        musician.readAdditionalSaveData(visitorData);
        if (new PianoPracticeGoal(musician).canUse()) {
            helper.fail("Visitors must not enter the recruited-only piano practice goal"); return;
        }
        CompoundTag recruitedData = new CompoundTag();
        recruitedData.putBoolean("Recruited", true);
        musician.readAdditionalSaveData(recruitedData);

        CompoundTag needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
        needs.putInt("Food", MusicianPractice.MIN_START_FOOD - 1);
        if (new PianoPracticeGoal(musician).canUse()) {
            helper.fail("Low food must prevent a piano practice candidate from being selected"); return;
        }
        needs.putInt("Food", 20);
        needs.putInt("Rest", MusicianPractice.MIN_START_REST - 1);
        if (new PianoPracticeGoal(musician).canUse()) {
            helper.fail("Low rest must prevent a piano practice candidate from being selected"); return;
        }
        needs.putInt("Rest", 20);

        helper.getLevel().setBlock(seat, pianoSeatBlock.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,
                        Direction.NORTH), 3);
        if (new PianoPracticeGoal(musician).canUse()) {
            helper.fail("A piano seat facing away from the adjacent piano must not be accepted"); return;
        }
        helper.getLevel().setBlock(seat, pianoSeatBlock.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,
                        Direction.EAST), 3);
        if (!new PianoPracticeGoal(musician).canUse()) {
            helper.fail("A recruited, rested musician must find the correctly oriented piano seat"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 360)
    public static void pianoPracticeStartsThroughRealGoalSelector(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper);
        if (musician == null) return;
        BlockPos seat = helper.absolutePos(new BlockPos(3, 1, 2));
        BlockPos piano = seat.east();
        for (int x = 2; x <= 4; x++)
            helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, 2)), Blocks.STONE.defaultBlockState(), 3);
        var pianoState = ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF,
                        net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER);
        helper.getLevel().setBlock(piano, pianoState, 3);
        helper.getLevel().setBlock(piano.above(), pianoState.setValue(
                fr.wapiticraft.tools.PianoBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 3);
        net.minecraft.world.level.block.Block pianoSeatBlock = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "piano_seat"));
        helper.getLevel().setBlock(seat, pianoSeatBlock.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,
                        Direction.EAST), 3);
        prepareNeeds(musician);
        musician.setNoGravity(false);
        musician.setNoAi(false);
        waitForRealPianoGoal(helper, musician, seat, new PianoPracticeMeasure(), 0);
    }

    @GameTest(template = "empty", timeoutTicks = 2_100)
    public static void pianoGoalReentersAfterFatigueRecovery(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper);
        if (musician == null) return;
        BlockPos seat = preparePianoGoalFixture(helper, musician);
        if (seat == null) return;
        MusicianPractice.addFatigue(musician, MusicianPractice.PRACTICE_RESUME_FATIGUE);
        musician.setNoAi(false);
        waitForSecondPianoSession(helper, musician, seat, false, false, 0);
    }

    private static void waitForSecondPianoSession(GameTestHelper helper, MusicianEntity musician,
            BlockPos seat, boolean firstSessionSeen, boolean fatigueStopSeen, int elapsed) {
        helper.runAfterDelay(1, () -> {
            boolean sawFirstSession = firstSessionSeen;
            boolean sawFatigueStop = fatigueStopSeen;
            if (elapsed >= 1_950) {
                helper.fail("Piano GoalSelector did not resume after the fatigue recovery cooldown; fatigue="
                        + MusicianPractice.fatigue(musician) + ", xp="
                        + MusicianInstrumentPractice.xp(musician, PracticeInstrument.PIANO)
                        + ", quota=" + MusicianPractice.dailyPracticeTicksUsed(musician,
                                Math.floorDiv(helper.getLevel().getDayTime(), 24_000L))
                        + ", passenger=" + musician.isPassenger() + ", performing=" + musician.isPerforming());
                return;
            }
            boolean active = musician.isPerforming()
                    && PracticeInstrument.PIANO.renderId().equals(musician.performanceInstrument());
            if (active && sawFatigueStop) {
                int dailyTicks = MusicianPractice.dailyPracticeTicksUsed(musician,
                        Math.floorDiv(helper.getLevel().getDayTime(), 24_000L));
                if (MusicianPractice.fatigue(musician) > MusicianPractice.PRACTICE_RESUME_FATIGUE
                        || MusicianInstrumentPractice.xp(musician, PracticeInstrument.PIANO) < 3L
                        || dailyTicks < 3 * MusicianInstrumentPractice.XP_INTERVAL_TICKS
                        || !musician.isPassenger() || !musician.isVisiblySeatedInstrumentPassenger()
                        || dailyTicks >= MusicianPractice.MAX_DAILY_PRACTICE_TICKS) {
                    helper.fail("The second live piano session must begin seated, recovered, and within the shared quota");
                    return;
                }
                MusicianInstrumentPractice.releaseForSleep(helper.getLevel(), musician);
                musician.discard();
                helper.succeed();
                return;
            }
            if (active) sawFirstSession = true;
            long pianoXp = MusicianInstrumentPractice.xp(musician, PracticeInstrument.PIANO);
            if (sawFirstSession && !active && !sawFatigueStop
                    && pianoXp >= 3L
                    && MusicianPractice.fatigue(musician) >= MusicianPractice.PRACTICE_STOP_FATIGUE) {
                if (musician.isPassenger()
                        || !MusicianInstrumentPractice.isClaimAvailable(helper.getLevel(), seat,
                                java.util.UUID.randomUUID())) {
                    helper.fail("The fatigue stop must dismount and release the real piano seat before recovery");
                    return;
                }
                sawFatigueStop = true;
            }
            waitForSecondPianoSession(helper, musician, seat, sawFirstSession, sawFatigueStop, elapsed + 1);
        });
    }

    @GameTest(template = "empty", batch = "isolated_quota_same_day", timeoutTicks = 400)
    public static void pianoGoalKeepsQuotaExhaustedAfterReloadSameDay(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper);
        if (musician == null) return;
        BlockPos seat = preparePianoGoalFixture(helper, musician);
        if (seat == null) return;
        // The shared arbiter compares every locally available activity. Keep
        // this fixture specifically about piano quota exhaustion rather than
        // allowing randomized guitar/drum skills or neighboring targets to
        // select another session first.
        MusicianProfiles.setSkill(musician, MusicalSkill.PIANO, 90);
        MusicianProfiles.setSkill(musician, MusicalSkill.GUITAR, 0);
        MusicianProfiles.setSkill(musician, MusicalSkill.DRUMS, 0);
        var level = helper.getLevel();
        long day = Math.floorDiv(level.getDayTime(), 24_000L);
        long syntheticTick = level.getGameTime() + 100_000L;
        for (int i = 0; i < MusicianPractice.MAX_DAILY_PRACTICE_TICKS - 1; i++) {
            if (!MusicianPractice.consumeDailyPracticeTick(musician, day, syntheticTick + i)) {
                helper.fail("Could not prepare the one-tick remaining daily quota fixture"); return;
            }
        }
        musician.setNoAi(false);
        waitForQuotaStopThenReload(helper, musician, seat, day, 0);
    }

    private static void waitForQuotaStopThenReload(GameTestHelper helper, MusicianEntity musician,
            BlockPos seat, long day, int elapsed) {
        helper.runAfterDelay(1, () -> {
            if (elapsed >= 320) {
                helper.fail("Live piano goal did not consume the final daily tick and stop");
                return;
            }
            if (MusicianPractice.dailyPracticeTicksUsed(musician, day) == MusicianPractice.MAX_DAILY_PRACTICE_TICKS
                    && !musician.isPerforming()) {
                if (musician.isPassenger()
                        || !MusicianInstrumentPractice.isClaimAvailable(helper.getLevel(), seat,
                                java.util.UUID.randomUUID())) {
                    helper.fail("Quota stop must release the piano passenger and its claim before reload");
                    return;
                }
                if (MusicianInstrumentPractice.practiceTicks(musician, PracticeInstrument.PIANO) != 1L) {
                    helper.fail("The real piano goal must spend its last quota tick on active progression before stopping");
                    return;
                }
                CompoundTag saved = musician.saveWithoutId(new CompoundTag());
                musician.discard();
                MusicianEntity restored = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
                if (restored == null) {
                    helper.fail("Could not create the daily quota reload fixture");
                    return;
                }
                restored.load(saved.copy());
                restored.setNoAi(false);
                restored.setNoGravity(false);
                if (!helper.getLevel().addFreshEntity(restored)) {
                    helper.fail("Could not add the same-day daily quota reload fixture");
                    return;
                }
                waitForQuotaStillExhaustedAfterReload(helper, restored, day, 0);
                return;
            }
            waitForQuotaStopThenReload(helper, musician, seat, day, elapsed + 1);
        });
    }

    private static void waitForQuotaStillExhaustedAfterReload(GameTestHelper helper, MusicianEntity musician,
            long day, int elapsed) {
        helper.runAfterDelay(1, () -> {
            boolean active = musician.isPerforming() || musician.isGuitarPracticing();
            int used = MusicianPractice.dailyPracticeTicksUsed(musician, day);
            if (active || musician.isPassenger()) {
                helper.fail("A same-day reload must not restart instrument practice after the shared quota is exhausted; quota="
                        + used + ", instrument=" + musician.performanceInstrument()
                        + ", passenger=" + musician.isPassenger());
                return;
            }
            if (elapsed >= 20) {
                if (used != MusicianPractice.MAX_DAILY_PRACTICE_TICKS || MusicianPractice.canStart(musician)) {
                    helper.fail("After 20 real ticks, the same-day quota must remain exhausted and block a new session; used="
                            + used + ", canStart=" + MusicianPractice.canStart(musician));
                    return;
                }
                musician.discard();
                helper.succeed();
                return;
            }
            waitForQuotaStillExhaustedAfterReload(helper, musician, day, elapsed + 1);
        });
    }

    private static BlockPos preparePianoGoalFixture(GameTestHelper helper, MusicianEntity musician) {
        BlockPos seat = helper.absolutePos(new BlockPos(3, 1, 2));
        BlockPos piano = seat.east();
        for (int x = 2; x <= 4; x++)
            helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, 2)), Blocks.STONE.defaultBlockState(), 3);
        var pianoState = ModRegistry.PIANO.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.PianoBlock.FACING, Direction.WEST)
                .setValue(fr.wapiticraft.tools.PianoBlock.HALF,
                        net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER);
        helper.getLevel().setBlock(piano, pianoState, 3);
        helper.getLevel().setBlock(piano.above(), pianoState.setValue(
                fr.wapiticraft.tools.PianoBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 3);
        net.minecraft.world.level.block.Block seatBlock = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "piano_seat"));
        helper.getLevel().setBlock(seat, seatBlock.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,
                        Direction.EAST), 3);
        prepareNeeds(musician);
        MusicianProfiles.setSkill(musician, MusicalSkill.PIANO, 0);
        musician.setNoGravity(false);
        return seat;
    }

    private static final class PianoPracticeMeasure {
        long startGameTime = Long.MIN_VALUE;
        int quotaAtStart;
        long partialTicksAtStart;
    }

    private static void waitForRealPianoGoal(GameTestHelper helper, MusicianEntity musician,
            BlockPos seat, PianoPracticeMeasure measure, int elapsed) {
        helper.runAfterDelay(1, () -> {
            boolean active = musician.isPassenger() && musician.isAtPracticeSeat(PracticeInstrument.PIANO, seat)
                    && musician.isPerforming() && musician.isVisiblySeatedInstrumentPassenger();
            if (active) {
                long now = helper.getLevel().getGameTime();
                int used = MusicianPractice.dailyPracticeTicksUsed(musician,
                        Math.floorDiv(helper.getLevel().getDayTime(), 24_000L));
                if (measure.startGameTime == Long.MIN_VALUE) {
                    measure.startGameTime = now;
                    measure.quotaAtStart = used;
                    measure.partialTicksAtStart = MusicianInstrumentPractice.practiceTicks(
                            musician, PracticeInstrument.PIANO);
                } else if (now - measure.startGameTime >= MusicianInstrumentPractice.XP_INTERVAL_TICKS) {
                    int chargedTicks = used - measure.quotaAtStart;
                    if (chargedTicks != MusicianInstrumentPractice.XP_INTERVAL_TICKS
                            || MusicianInstrumentPractice.xp(musician, PracticeInstrument.PIANO) != 1L
                            || MusicianInstrumentPractice.practiceTicks(musician, PracticeInstrument.PIANO)
                                    != measure.partialTicksAtStart) {
                        helper.fail("Exactly 200 live world ticks in a confirmed piano session must charge 200 quota ticks and grant one XP; elapsed="
                                + (now - measure.startGameTime) + ", quotaDelta=" + chargedTicks
                                + ", xp=" + MusicianInstrumentPractice.xp(musician, PracticeInstrument.PIANO));
                        return;
                    }
                    MusicianInstrumentPractice.releaseForSleep(helper.getLevel(), musician);
                    musician.discard();
                    helper.succeed();
                    return;
                }
            } else if (measure.startGameTime != Long.MIN_VALUE) {
                helper.fail("The live piano session stopped before a full 200-world-tick measurement interval; quota="
                        + MusicianPractice.dailyPracticeTicksUsed(musician,
                                Math.floorDiv(helper.getLevel().getDayTime(), 24_000L))
                        + ", fatigue=" + MusicianPractice.fatigue(musician));
                return;
            }
            if (measure.startGameTime == Long.MIN_VALUE && elapsed >= 120) {
                String running = musician.goalSelector.getAvailableGoals().stream()
                        .filter(wrapped -> wrapped.isRunning())
                        .map(wrapped -> wrapped.getGoal().getClass().getSimpleName())
                        .sorted().collect(java.util.stream.Collectors.joining(","));
                CompoundTag needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
                int food = needs.contains("Food") ? needs.getInt("Food") : 20;
                int rest = needs.contains("Rest") ? needs.getInt("Rest") : 20;
                LOGGER.error("Real piano GoalSelector GameTest timeout uuid={} pos={} seat={} passenger={} vehicle={} performing={} confirmedRender={} recruited={} food={} rest={} restriction={} center={} runningGoals={}",
                        musician.getUUID(), musician.position(), seat, musician.isPassenger(),
                        musician.getVehicle() == null ? "none" : musician.getVehicle().getClass().getSimpleName()
                                + "@" + musician.getVehicle().blockPosition(),
                        musician.isPerforming(), musician.isVisiblySeatedInstrumentPassenger(), musician.isRecruited(),
                        food, rest,
                        musician.hasRestriction(), musician.hasRestriction() ? musician.getRestrictCenter() : "none", running);
                helper.fail("Piano practice must start through the live GoalSelector, not only direct goal calls");
                return;
            }
            waitForRealPianoGoal(helper, musician, seat, measure, elapsed + 1);
        });
    }

    @GameTest(template = "bedtime_return", batch = "isolated_drum_bedtime", timeoutTicks = 180)
    public static void nightBedtimeDismountsDrummerAndSleepsAtAssignedBed(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper);
        if (musician == null) return;
        musician.setNoAi(false);
        musician.setNoGravity(false);

        // This route is longer than the small `empty` template. Use the open
        // 15x5x5 room and remove any template boundary cells from the walking
        // band before placing the seat, kit and bed.
        for (int x = 0; x < 15; x++) {
            for (int z = 0; z < 5; z++) {
                helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 1, z)), Blocks.AIR.defaultBlockState(), 3);
                helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 2, z)), Blocks.AIR.defaultBlockState(), 3);
                helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, z)), Blocks.STONE.defaultBlockState(), 3);
            }
        }
        BlockPos seat = helper.absolutePos(new BlockPos(3, 1, 3));
        BlockPos drumMat = helper.absolutePos(new BlockPos(3, 0, 4));
        helper.getLevel().setBlock(drumMat, ModRegistry.DRUM_MAT.get().defaultBlockState(), 3);
        helper.getLevel().setBlock(drumMat.above(), ModRegistry.DRUM_KICK.get().defaultBlockState(), 3);
        var seatBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drum_seat"));
        helper.getLevel().setBlock(seat, seatBlock.defaultBlockState(), 3);

        BlockPos bedFoot = helper.absolutePos(new BlockPos(8, 1, 3));
        BlockPos bedHead = bedFoot.relative(Direction.NORTH);
        var bedState = MusicianRegistry.MUSICIAN_BED.get().defaultBlockState()
                .setValue(MusicianBedBlock.FACING, Direction.NORTH)
                .setValue(MusicianBedBlock.PART, BedPart.FOOT)
                .setValue(MusicianBedBlock.OCCUPIED, false);
        helper.getLevel().setBlock(bedFoot, bedState, 3);
        MusicianRegistry.MUSICIAN_BED.get().setPlacedBy(helper.getLevel(), bedFoot, bedState, null,
                net.minecraft.world.item.ItemStack.EMPTY);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos approach = bedHead.relative(side);
            if (approach.equals(bedFoot)) continue;
            if (!helper.getLevel().hasChunkAt(approach) || !helper.getLevel().hasChunkAt(approach.above())
                    || !helper.getLevel().hasChunkAt(approach.below())
                    || !helper.getLevel().getBlockState(approach).getCollisionShape(helper.getLevel(), approach).isEmpty()
                    || !helper.getLevel().getBlockState(approach.above()).getCollisionShape(helper.getLevel(), approach.above()).isEmpty()
                    || !helper.getLevel().getBlockState(approach.below()).isFaceSturdy(helper.getLevel(), approach.below(), Direction.UP)) {
                helper.fail("Drummer bedtime approach must have clear feet/head and solid floor: " + approach
                        + ", feet=" + helper.getLevel().getBlockState(approach)
                        + ", head=" + helper.getLevel().getBlockState(approach.above())
                        + ", floor=" + helper.getLevel().getBlockState(approach.below()));
                return;
            }
        }
        prepareNeeds(musician);
        String bedKey = MusicianNeeds.bedKey(helper.getLevel(), bedHead);
        if (!MusicianNeeds.BedClaims.get(helper.getLevel()).claim(bedKey, musician.getUUID(), "Bedtime Test")) {
            helper.fail("Could not claim the musician's assigned bed"); return;
        }
        MusicianNeeds.setBed(musician, helper.getLevel(), bedHead);
        if (!MusicianInstrumentPractice.tryClaim(helper.getLevel(), seat, musician.getUUID())) {
            helper.fail("Could not claim the drum seat before bedtime"); return;
        }
        if (!InstrumentSeatRegistry.sitDown(helper.getLevel(), seat, musician)) {
            helper.fail("Fixture must mount the recruited musician on the Create seat"); return;
        }
        musician.beginInstrumentPractice(PracticeInstrument.DRUMS, seat, drumMat);
        if (!musician.isPassenger() || !musician.isPerforming()
                || !musician.isVisiblySeatedInstrumentPassenger()) {
            helper.fail("Fixture must begin with the recruited musician truly mounted on the Create seat"); return;
        }
        DrumPracticeGoal practiceGoal = new DrumPracticeGoal(musician);
        long previousDayTime = helper.getLevel().getDayTime();
        helper.getLevel().setDayTime(13000L);
        MusicianNeeds.tickNeeds(musician, helper.getLevel());
        // Needs evaluation is server-tick scheduled. Observe the transition
        // after one real entity tick rather than requiring it synchronously.
        helper.runAfterDelay(1, () -> assertDrummerDismountedForSleep(helper, musician, practiceGoal,
                bedHead, bedKey, seat, bedFoot, previousDayTime));
    }

    private static void assertDrummerDismountedForSleep(GameTestHelper helper, MusicianEntity musician,
            DrumPracticeGoal practiceGoal, BlockPos bedHead, String bedKey, BlockPos seat, BlockPos bedFoot,
            long previousDayTime) {
        boolean sleepRequested = MusicianNeeds.sleepReturnRequested(musician);
        if (!sleepRequested || musician.isPassenger()
                || musician.isPerforming()
                || Math.abs(musician.getY() - musician.blockPosition().getY()) > 0.05D
                || (musician.blockPosition().getX() == seat.getX()
                    && musician.blockPosition().getZ() == seat.getZ())
                || !helper.getLevel().getBlockState(musician.blockPosition())
                        .getCollisionShape(helper.getLevel(), musician.blockPosition()).isEmpty()
                || !helper.getLevel().getBlockState(musician.blockPosition().above())
                        .getCollisionShape(helper.getLevel(), musician.blockPosition().above()).isEmpty()
                || !MusicianInstrumentPractice.isClaimAvailable(helper.getLevel(), seat, java.util.UUID.randomUUID())
                || practiceGoal.canUse()) {
            failBedtimeTest(helper, previousDayTime,
                    "Night request must dismount clear of the Create seat, release its claim and prevent goal restart; "
                    + "position=" + musician.position() + ", seat=" + seat + ", feetState="
                    + helper.getLevel().getBlockState(musician.blockPosition())); return;
        }
        waitForDrummerGrounding(helper, musician, bedHead, bedKey, seat, bedFoot, previousDayTime, 1);
    }

    private static void waitForDrummerGrounding(GameTestHelper helper, MusicianEntity musician,
            BlockPos bedHead, String bedKey, BlockPos seat, BlockPos bedFoot, long previousDayTime, int elapsed) {
        helper.runAfterDelay(1, () -> {
            if (musician.onGround()) {
                verifyDrummerBedApproach(helper, musician, bedHead, bedKey, seat, bedFoot, previousDayTime, elapsed);
                return;
            }
            if (elapsed >= 20) {
                failBedtimeTest(helper, previousDayTime,
                        "Dismounted drummer did not settle on the floor within 20 ticks; position="
                        + musician.position() + ", delta=" + musician.getDeltaMovement()
                        + ", feet=" + helper.getLevel().getBlockState(musician.blockPosition())
                        + ", floor=" + helper.getLevel().getBlockState(musician.blockPosition().below()));
                return;
            }
            waitForDrummerGrounding(helper, musician, bedHead, bedKey, seat, bedFoot, previousDayTime, elapsed + 1);
        });
    }

    private static void verifyDrummerBedApproach(GameTestHelper helper, MusicianEntity musician,
            BlockPos bedHead, String bedKey, BlockPos seat, BlockPos bedFoot,
            long previousDayTime, int settleTicks) {
        BlockPos reachableApproach = null;
        StringBuilder routeScan = new StringBuilder();
        BlockPos startCell = musician.blockPosition();
        for (int step = 1; step <= 4; step++) {
            BlockPos probe = new BlockPos(startCell.getX() + step, startCell.getY(), startCell.getZ());
            var path = musician.getNavigation().createPath(probe, 0);
            if (path == null || !path.canReach()) path = musician.getNavigation().createPath(probe, 1);
            routeScan.append("probe+").append(step).append(':')
                    .append(path == null ? "null" : "reachable=" + path.canReach()
                            + ",nodes=" + path.getNodeCount() + ",end=" + (path.getNodeCount() == 0 ? "none"
                                    : path.getNodePos(path.getNodeCount() - 1)))
                    .append(';');
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos approach = bedHead.relative(side);
            if (approach.equals(bedFoot)) continue;
            if (routeScan.length() > 0) routeScan.append(';');
            var path = musician.getNavigation().createPath(approach, 0);
            int accuracy = 0;
            if (path == null || !path.canReach()) {
                path = musician.getNavigation().createPath(approach, 1);
                accuracy = 1;
            }
            BlockPos pathEnd = path == null || path.getNodeCount() == 0 ? null
                    : path.getNodePos(path.getNodeCount() - 1);
            boolean validPath = path != null && path.canReach() && pathEnd != null
                    && pathEnd.closerThan(bedHead, 2.0D)
                    && helper.getLevel().getBlockState(pathEnd).getCollisionShape(helper.getLevel(), pathEnd).isEmpty()
                    && helper.getLevel().getBlockState(pathEnd.below()).isFaceSturdy(
                            helper.getLevel(), pathEnd.below(), Direction.UP);
            routeScan.append(side.getName()).append(':').append(approach).append(" accuracy=").append(accuracy)
                    .append(" path=").append(path == null ? "null" : "reachable=" + path.canReach()
                            + ",nodes=" + path.getNodeCount() + ",end=" + pathEnd)
                    .append(",valid=").append(validPath);
            if (validPath) reachableApproach = approach;
        }
        if (reachableApproach == null) {
            failBedtimeTest(helper, previousDayTime,
                    "A drummer dismounted at floor height must have a reachable vanilla path to the clear bed approach; "
                    + "position=" + musician.position() + ", onGround=" + musician.onGround()
                    + ", delta=" + musician.getDeltaMovement()
                    + ", feet=" + helper.getLevel().getBlockState(musician.blockPosition())
                    + ", floor=" + helper.getLevel().getBlockState(musician.blockPosition().below())
                    + ", bedHead=" + bedHead + ", routes=" + routeScan);
            return;
        }
        waitUntilAssignedBedSleep(helper, musician, bedHead, bedKey, seat, previousDayTime, settleTicks, false);
    }

    private static void waitUntilAssignedBedSleep(GameTestHelper helper, MusicianEntity musician,
            BlockPos bedHead, String bedKey, BlockPos seat, long previousDayTime,
            int elapsed, boolean sleepGoalStarted) {
        helper.runAfterDelay(1, () -> {
            var sleepGoal = musician.goalSelector.getAvailableGoals().stream()
                    .filter(wrapped -> wrapped.getGoal() instanceof GuitarSleepReturnGoal)
                    .findFirst().orElse(null);
            if (elapsed > 0 && elapsed % 20 == 0) {
                var path = musician.getNavigation().getPath();
                int nextIndex = path == null ? -1 : path.getNextNodeIndex();
                String nextNode = path != null && nextIndex >= 0 && nextIndex < path.getNodeCount()
                        ? path.getNodePos(nextIndex).toString() : "none";
                LOGGER.info("Drummer bedtime route tick={} pos={} bed={} distSq={} navDone={} stuck={} target={} path={} next={}",
                        elapsed, musician.position(), bedHead,
                        musician.distanceToSqr(bedHead.getX() + .5D, bedHead.getY() + .5D, bedHead.getZ() + .5D),
                        musician.getNavigation().isDone(), musician.getNavigation().isStuck(),
                        musician.getNavigation().getTargetPos(),
                        path == null ? "none" : "nodes=" + path.getNodeCount() + ",index=" + nextIndex + ",done=" + path.isDone(),
                        nextNode);
            }
            if (musician.isSleeping()) {
                BlockPos actual = musician.getSleepingPos().orElse(null);
                if (!bedHead.equals(actual)
                        || !MusicianNeeds.BedClaims.get(helper.getLevel()).owns(bedKey, musician.getUUID())
                        || !MusicianInstrumentPractice.isClaimAvailable(helper.getLevel(), seat, java.util.UUID.randomUUID())
                        || musician.isPassenger() || musician.isPerforming()) {
                    failBedtimeTest(helper, previousDayTime,
                            "Bedtime must sleep at the assigned bed after releasing the Create seat and practice claim");
                    return;
                }
                helper.getLevel().setDayTime(previousDayTime);
                helper.succeed();
                return;
            }
            boolean running = sleepGoal != null && sleepGoal.isRunning();
            if (sleepGoalStarted && !running) {
                failBedtimeTest(helper, previousDayTime,
                        "The high-priority bedtime goal stopped before the drummer reached the assigned bed; position="
                        + musician.blockPosition() + ", navDone=" + musician.getNavigation().isDone()
                        + ", navTarget=" + musician.getNavigation().getTargetPos());
                return;
            }
            if (elapsed >= 20 && MusicianNeeds.sleepReturnRequested(musician) && !running) {
                failBedtimeTest(helper, previousDayTime,
                        "The high-priority bedtime goal did not start within its 20-tick scheduling grace; position="
                        + musician.blockPosition() + ", navDone=" + musician.getNavigation().isDone()
                        + ", navTarget=" + musician.getNavigation().getTargetPos());
                return;
            }
            if (elapsed >= 99) {
                var path = musician.getNavigation().getPath();
                int nextIndex = path == null ? -1 : path.getNextNodeIndex();
                String pathState = path == null ? "none" : "nodes=" + path.getNodeCount()
                        + ",index=" + nextIndex + ",done=" + path.isDone();
                String diagnostic = "Musician did not reach the assigned bed and sleep within 100 ticks; position="
                        + musician.blockPosition() + ", navDone=" + musician.getNavigation().isDone()
                        + ", navStuck=" + musician.getNavigation().isStuck()
                        + ", navTarget=" + musician.getNavigation().getTargetPos()
                        + ", distanceSq=" + musician.distanceToSqr(bedHead.getX() + .5D,
                                bedHead.getY() + .5D, bedHead.getZ() + .5D)
                        + ", path=" + pathState
                        + ", passenger=" + musician.isPassenger()
                        + ", feetState=" + helper.getLevel().getBlockState(musician.blockPosition())
                        + ", headState=" + helper.getLevel().getBlockState(musician.blockPosition().above())
                        + ", floorState=" + helper.getLevel().getBlockState(musician.blockPosition().below())
                        + ", sleepRequest=" + MusicianNeeds.sleepReturnRequested(musician)
                        + ", sleepGoal=" + (sleepGoal == null ? "not-registered"
                            : "priority=" + sleepGoal.getPriority() + ", running=" + sleepGoal.isRunning()
                                + ", canUse=" + sleepGoal.canUse()
                                + ", canContinue=" + sleepGoal.canContinueToUse()
                                + ", pathDiagnostics=" + ((GuitarSleepReturnGoal) sleepGoal.getGoal())
                                        .bedNavigationDiagnostics())
                        + ", bed=" + bedHead + ", bedState=" + helper.getLevel().getBlockState(bedHead);
                LOGGER.error("Drummer bedtime GameTest timed out: {}", diagnostic);
                failBedtimeTest(helper, previousDayTime, "Drummer bedtime route timed out; details are in latest.log.");
                return;
            }
            waitUntilAssignedBedSleep(helper, musician, bedHead, bedKey, seat, previousDayTime,
                    elapsed + 1, sleepGoalStarted || running);
        });
    }

    private static void failBedtimeTest(GameTestHelper helper, long previousDayTime, String message) {
        helper.getLevel().setDayTime(previousDayTime);
        helper.fail(message);
    }

    private static void tickRealDrumGoal(GameTestHelper helper, DrumPracticeGoal goal,
            MusicianEntity musician, BlockPos seat, int elapsed) {
        helper.runAfterDelay(1, () -> {
            goal.tick();
            if (elapsed + 1 < MusicianInstrumentPractice.XP_INTERVAL_TICKS) {
                if (!musician.isPassenger() || !musician.isPerforming()) {
                    helper.fail("Drum session ended before reaching its fatigue gate at real tick " + (elapsed + 1));
                    return;
                }
                tickRealDrumGoal(helper, goal, musician, seat, elapsed + 1);
                return;
            }
            goal.stop();
            if (MusicianInstrumentPractice.xp(musician, PracticeInstrument.DRUMS) != 1L
                    || MusicianPractice.fatigue(musician) != MusicianPractice.PRACTICE_STOP_FATIGUE
                    || musician.isPassenger() || musician.isPerforming()
                    || !MusicianInstrumentPractice.isClaimAvailable(helper.getLevel(), seat,
                            java.util.UUID.randomUUID())) {
                helper.fail("The real seated goal must stop at the shared fatigue gate, dismount and release its seat claim");
                return;
            }
            helper.succeed();
        });
    }

    private static void prepareNeeds(MusicianEntity musician) {
        CompoundTag needs = new CompoundTag();
        needs.putInt("Food", 20);
        needs.putInt("Rest", 20);
        musician.getPersistentData().put("WapiticraftNeeds", needs);
    }

    private static boolean beginSeatedPractice(GameTestHelper helper, MusicianEntity musician,
            PracticeInstrument instrument, BlockPos seat, BlockPos station) {
        helper.getLevel().setBlock(seat.below(), Blocks.STONE.defaultBlockState(), 3);
        String seatId = instrument == PracticeInstrument.DRUMS ? "drum_seat" : "piano_seat";
        net.minecraft.world.level.block.Block seatBlock = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", seatId));
        helper.getLevel().setBlock(seat, seatBlock.defaultBlockState(), 3);
        if (!MusicianInstrumentPractice.tryClaim(helper.getLevel(), seat, musician.getUUID())) {
            helper.fail("Practice progression fixture must claim its instrument seat before mounting");
            return false;
        }
        if (!InstrumentSeatRegistry.sitDown(helper.getLevel(), seat, musician)) {
            MusicianInstrumentPractice.releaseClaim(helper.getLevel(), seat, musician.getUUID());
            helper.fail("Practice progression fixture must mount the musician on a real Create instrument seat");
            return false;
        }
        musician.beginInstrumentPractice(instrument, seat, station);
        if (!musician.isPassenger() || !musician.isPerforming()
                || !musician.isVisiblySeatedInstrumentPassenger()) {
            musician.endInstrumentPractice();
            if (musician.isPassenger()) musician.stopRiding();
            MusicianInstrumentPractice.releaseClaim(helper.getLevel(), seat, musician.getUUID());
            helper.fail("Practice progression fixture must start from a confirmed seated session");
            return false;
        }
        return true;
    }

    private static MusicianEntity createMusician(GameTestHelper helper) {
        MusicianEntity musician = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (musician == null) { helper.fail("Could not create recruited musician for instrument practice test"); return null; }
        BlockPos pos = helper.absolutePos(new BlockPos(2, 1, 2));
        musician.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 0.0F, 0.0F);
        musician.setNoGravity(true);
        CompoundTag saved = new CompoundTag();
        saved.putBoolean("Recruited", true);
        musician.readAdditionalSaveData(saved);
        if (!helper.getLevel().addFreshEntity(musician)) {
            helper.fail("Could not add recruited musician for instrument practice test"); return null;
        }
        musician.setNoAi(true);
        return musician;
    }
}
