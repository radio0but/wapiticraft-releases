package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WapiticraftTools.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WapitiComputerGameTests {
    private WapitiComputerGameTests() {}

    @GameTest(template = "empty")
    public static void chunkUnloadStopsTerminalWithoutReadingUnloadingBlockState(GameTestHelper helper) {
        BlockPos terminalLocal = new BlockPos(2, 1, 2);
        BlockPos terminalPos = helper.absolutePos(terminalLocal);
        helper.setBlock(terminalLocal.below(), Blocks.STONE);
        helper.setBlock(terminalLocal, ModRegistry.WAPITI_COMPUTER.get().defaultBlockState());

        if (!(helper.getLevel().getBlockEntity(terminalPos) instanceof WapitiComputerBlockEntity terminal)) {
            helper.fail("The Wapiti Computer must create its block entity before the unload check");
            return;
        }
        if (!WapitiComputerBlock.setPowered(helper.getLevel(), terminalPos, true)) {
            helper.fail("The test terminal must be powered before unload");
            return;
        }

        terminal.onChunkUnloaded();
        BlockState afterUnload = helper.getLevel().getBlockState(terminalPos);
        if (!afterUnload.getValue(WapitiComputerBlock.POWERED)) {
            helper.fail("Chunk unload must stop playback without reading or updating the unloading BlockState");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void blockEntityRemovalDoesNotUpdateUnloadingBlockState(GameTestHelper helper) {
        BlockPos terminalLocal = new BlockPos(2, 1, 2);
        BlockPos terminalPos = helper.absolutePos(terminalLocal);
        helper.setBlock(terminalLocal.below(), Blocks.STONE);
        helper.setBlock(terminalLocal, ModRegistry.WAPITI_COMPUTER.get().defaultBlockState());

        if (!(helper.getLevel().getBlockEntity(terminalPos) instanceof WapitiComputerBlockEntity terminal)) {
            helper.fail("The Wapiti Computer must create its block entity before the removal check");
            return;
        }
        if (!WapitiComputerBlock.setPowered(helper.getLevel(), terminalPos, true)) {
            helper.fail("The test terminal must be powered before removal");
            return;
        }

        terminal.setRemoved();
        BlockState afterRemoval = helper.getLevel().getBlockState(terminalPos);
        if (!afterRemoval.getValue(WapitiComputerBlock.POWERED)) {
            helper.fail("Block entity removal must not update the block state during chunk unload");
            return;
        }
        helper.succeed();
    }
}
