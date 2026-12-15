package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.GuitarStandBlock;
import fr.wapiticraft.tools.InstrumentSeatRegistry;
import fr.wapiticraft.tools.ModRegistry;
import fr.wapiticraft.tools.PianoBlock;
import java.util.Collections;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Musicians.ID)
@PrefixGameTestTemplate(false)
public final class StageInstrumentGameTests {
    private StageInstrumentGameTests() {}

    @GameTest(template = "empty")
    public static void stageGroupsInstrumentAssembliesAndCountsActualSeats(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(1, 1, 1));
        var stage = MusicianRegistry.STAGE_TILE.get().defaultBlockState();
        var mat = ModRegistry.DRUM_MAT.get().defaultBlockState();
        for (int x = 0; x < 7; x++) {
            level.setBlock(origin.offset(x, 0, 0), stage, 3);
        }
        for (int x = 0; x < 4; x++) {
            for (int z = 1; z <= 5; z++) {
                level.setBlock(origin.offset(-x, -1, z), Blocks.STONE.defaultBlockState(), 3);
                level.setBlock(origin.offset(-x, 0, z), mat, 3);
            }
        }
        var drumSeat = origin.offset(-2, 1, 4);
        level.setBlock(drumSeat, InstrumentSeatRegistry.DRUM_SEAT.get().defaultBlockState(), 3);
        level.setBlock(drumSeat.south(), ModRegistry.DRUM_KICK.get().defaultBlockState(), 3);

        var piano = ModRegistry.PIANO.get().defaultBlockState().setValue(PianoBlock.FACING, Direction.SOUTH);
        for (int x = 1; x <= 2; x++) {
            BlockPos base = origin.offset(x, 1, 0);
            level.setBlock(base, piano, 3);
            level.setBlock(base.above(), piano.setValue(PianoBlock.HALF, DoubleBlockHalf.UPPER), 3);
        }
        BlockPos pianoSeat = origin.offset(1, 1, 1);
        level.setBlock(pianoSeat.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(pianoSeat, InstrumentSeatRegistry.PIANO_SEAT.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH), 3);

        var guitarStand = ModRegistry.GUITAR_STAND.get().defaultBlockState();
        for (int x = 4; x <= 5; x++) {
            BlockPos base = origin.offset(x, 1, 0);
            var state = guitarStand.setValue(GuitarStandBlock.HAS_GUITAR, x == 4);
            level.setBlock(base, state, 3);
            level.setBlock(base.above(), state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), 3);
        }

        var layout = StageInstruments.scan(level, StageInstruments.tiles(level, origin));
        for (StageInstruments.Role role : java.util.List.of(StageInstruments.Role.PIANO, StageInstruments.Role.DRUMS, StageInstruments.Role.GUITAR)) {
            helper.assertTrue(Collections.frequency(layout.instruments().values(), role) == 1,
                    "Expected one instrument assembly for " + role);
        }
        helper.assertTrue(layout.seats().size() == 2
                        && layout.seats().get(pianoSeat) == StageInstruments.Role.PIANO
                        && layout.seats().get(drumSeat) == StageInstruments.Role.DRUMS,
                "Expected one real bench per seated instrument, including the bench far from the stage contact");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void stageDetectsDrumMatsAboveAndBelow(GameTestHelper helper) {
        var level = helper.getLevel();
        var stage = helper.absolutePos(new BlockPos(2, 3, 2));
        level.setBlock(stage.below(2), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(stage, MusicianRegistry.STAGE_TILE.get().defaultBlockState(), 3);
        var mat = ModRegistry.DRUM_MAT.get().defaultBlockState();
        level.setBlock(stage.below(), mat, 3);
        level.setBlock(stage.above(), mat, 3);
        var layout = StageInstruments.scan(level, StageInstruments.tiles(level, stage));
        helper.assertTrue(Collections.frequency(layout.instruments().values(), StageInstruments.Role.DRUMS) == 2,
                "Expected two separate kits touching the upper and lower faces");
        helper.assertTrue(layout.seats().isEmpty(), "Mats without benches must not provide drummer places");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void singerMatLinksToNearestMicrophoneOnTheSameStage(GameTestHelper helper) {
        var level = helper.getLevel();
        var stage = helper.absolutePos(new BlockPos(1, 1, 1));
        var tile = MusicianRegistry.STAGE_TILE.get().defaultBlockState();
        var microphone = ModRegistry.MICROPHONE.get().defaultBlockState();
        for (int x = 0; x < 5; x++) level.setBlock(stage.east(x), tile, 3);
        var marker = stage.east(1).above();
        var near = stage.east(2).above();
        var far = stage.east(4).above();
        var foreign = stage.east(1).south(2);
        level.setBlock(foreign, tile, 3);
        level.setBlock(foreign.above(), microphone, 3);
        level.setBlock(near, microphone, 3);
        level.setBlock(far, microphone, 3);
        level.setBlock(marker, MusicianRegistry.STAGE_POSITION_MAT.get().defaultBlockState()
                .setValue(StagePositionMat.SINGER, true), 3);
        var layout = StageInstruments.scan(level, StageInstruments.tiles(level, stage));
        helper.assertTrue(new StageInstruments.StandingStation(StageInstruments.Role.SINGING, near)
                .equals(layout.standing().get(marker)), "Singer must link to the closest microphone on its stage");
        level.removeBlock(near, false);
        layout = StageInstruments.scan(level, StageInstruments.tiles(level, stage));
        helper.assertTrue(new StageInstruments.StandingStation(StageInstruments.Role.SINGING, far)
                .equals(layout.standing().get(marker)), "A closer microphone on another stage must be ignored");
        helper.succeed();
    }
}
