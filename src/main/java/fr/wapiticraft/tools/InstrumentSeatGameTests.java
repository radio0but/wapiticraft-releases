package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WapiticraftTools.MOD_ID)
@PrefixGameTestTemplate(false)
public final class InstrumentSeatGameTests {
    private InstrumentSeatGameTests() {}

    @GameTest(template = "empty")
    public static void drumSeatNeedsDrumMatAndDropsWhenMatIsRemoved(GameTestHelper helper) {
        BlockPos seat = new BlockPos(3, 2, 3);
        BlockPos mat = seat.below();
        helper.setBlock(mat.below(), Blocks.STONE);
        helper.setBlock(mat, ModRegistry.DRUM_MAT.get());
        BlockState seatState = InstrumentSeatRegistry.DRUM_SEAT.get().defaultBlockState()
            .setValue(DrumSeatBlock.FACING, Direction.EAST);
        helper.setBlock(seat, seatState);
        if (!InstrumentSeatRegistry.DRUM_SEAT.get().canSurvive(seatState, helper.getLevel(), helper.absolutePos(seat))) {
            helper.fail("Drum seat should survive on a supported drum mat"); return;
        }

        helper.getLevel().destroyBlock(helper.absolutePos(mat), false);
        helper.runAfterDelay(2, () -> {
            if (!helper.getBlockState(seat).isAir()) {
                helper.fail("Drum seat should be removed after its drum mat disappears"); return;
            }
            if (countDrops(helper, seat, InstrumentSeatRegistry.DRUM_SEAT_ITEM.get()) != 1) {
                helper.fail("Removing the drum mat should drop exactly one drum seat"); return;
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void pianoSeatFacesKeyboardAndDropsWhenPianoIsRemoved(GameTestHelper helper) {
        BlockPos piano = new BlockPos(4, 1, 4);
        BlockPos seat = piano.north();
        helper.setBlock(piano.below(), Blocks.STONE);
        helper.setBlock(seat.below(), Blocks.STONE);
        BlockState pianoLower = ModRegistry.PIANO.get().defaultBlockState()
            .setValue(PianoBlock.HALF, DoubleBlockHalf.LOWER)
            .setValue(PianoBlock.FACING, Direction.NORTH);
        helper.setBlock(piano, pianoLower);
        helper.setBlock(piano.above(), pianoLower.setValue(PianoBlock.HALF, DoubleBlockHalf.UPPER));

        BlockState towardKeyboard = InstrumentSeatRegistry.PIANO_SEAT.get().defaultBlockState()
            .setValue(PianoSeatBlock.FACING, Direction.SOUTH);
        BlockState facingAway = towardKeyboard.setValue(PianoSeatBlock.FACING, Direction.NORTH);
        if (!InstrumentSeatRegistry.PIANO_SEAT.get().canSurvive(towardKeyboard, helper.getLevel(), helper.absolutePos(seat))
                || InstrumentSeatRegistry.PIANO_SEAT.get().canSurvive(facingAway, helper.getLevel(), helper.absolutePos(seat))) {
            helper.fail("Piano seat must face the keyboard on the piano's front side"); return;
        }
        helper.setBlock(seat, towardKeyboard);

        helper.getLevel().destroyBlock(helper.absolutePos(piano), false);
        helper.runAfterDelay(2, () -> {
            if (!helper.getBlockState(seat).isAir()) {
                helper.fail("Piano seat should be removed after its piano disappears"); return;
            }
            if (countDrops(helper, seat, InstrumentSeatRegistry.PIANO_SEAT_ITEM.get()) != 1) {
                helper.fail("Removing the piano should drop exactly one piano seat"); return;
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void manuallyBrokenSeatsDropTheirItems(GameTestHelper helper) {
        BlockPos drum = new BlockPos(3, 2, 3);
        helper.setBlock(drum.below().below(), Blocks.STONE);
        helper.setBlock(drum.below(), ModRegistry.DRUM_MAT.get());
        helper.setBlock(drum, InstrumentSeatRegistry.DRUM_SEAT.get().defaultBlockState());
        if (!helper.getLevel().destroyBlock(helper.absolutePos(drum), true)) {
            helper.fail("Could not break the drum seat fixture"); return;
        }

        BlockPos piano = new BlockPos(7, 1, 4);
        BlockPos bench = piano.north();
        helper.setBlock(piano.below(), Blocks.STONE);
        helper.setBlock(bench.below(), Blocks.STONE);
        BlockState pianoLower = ModRegistry.PIANO.get().defaultBlockState()
            .setValue(PianoBlock.HALF, DoubleBlockHalf.LOWER)
            .setValue(PianoBlock.FACING, Direction.NORTH);
        helper.setBlock(piano, pianoLower);
        helper.setBlock(piano.above(), pianoLower.setValue(PianoBlock.HALF, DoubleBlockHalf.UPPER));
        helper.setBlock(bench, InstrumentSeatRegistry.PIANO_SEAT.get().defaultBlockState()
            .setValue(PianoSeatBlock.FACING, Direction.SOUTH));
        if (!helper.getLevel().destroyBlock(helper.absolutePos(bench), true)) {
            helper.fail("Could not break the piano seat fixture"); return;
        }
        if (countDrops(helper, drum, InstrumentSeatRegistry.DRUM_SEAT_ITEM.get()) != 1
                || countDrops(helper, bench, InstrumentSeatRegistry.PIANO_SEAT_ITEM.get()) != 1) {
            helper.fail("Manually breaking either seat must drop exactly its matching item"); return;
        }
        helper.succeed();
    }

    private static long countDrops(GameTestHelper helper, BlockPos center, Item item) {
        AABB area = new AABB(helper.absolutePos(center)).inflate(3);
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, area)
            .stream().filter(entity -> entity.getItem().is(item)).count();
    }
}
