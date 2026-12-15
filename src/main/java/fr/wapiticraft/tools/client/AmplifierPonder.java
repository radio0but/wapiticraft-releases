package fr.wapiticraft.tools.client;

import fr.wapiticraft.tools.GuitarAmplifierBlock;
import fr.wapiticraft.tools.ModRegistry;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

final class AmplifierPonder {
    private AmplifierPonder() {}

    static void register(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.addStoryBoard(helper.asLocation("guitar_amplifier"), "drum_kit", AmplifierPonder::showAmplifier);
    }

    private static void showAmplifier(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("amplifier", "Connect the Wapiti-Tube-Amp");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();

        BlockPos amp = util.grid().at(1, 2, 0);
        BlockPos computer = util.grid().at(4, 2, 0);
        var ampTop = util.vector().topOf(amp);
        var computerTop = util.vector().topOf(computer);
        scene.world().setBlock(amp.below(), net.minecraft.world.level.block.Blocks.SMOOTH_STONE.defaultBlockState(), false);
        scene.world().setBlock(amp, ModRegistry.GUITAR_AMPLIFIER.get().defaultBlockState(), false);
        scene.world().showSection(util.select().fromTo(amp.below(), amp), Direction.DOWN);
        scene.idle(16);
        scene.overlay().showText(120).attachKeyFrame().pointAt(ampTop)
            .text("The amp sends sound into the world. It is one of the most important parts of a Wapiticraft studio.");
        scene.idle(128);

        scene.overlay().showText(115).attachKeyFrame().pointAt(ampTop)
            .text("Hold an electric guitar and right-click the amp to send the guitar's sound through it.");
        scene.overlay().showControls(util.vector().blockSurface(amp, Direction.NORTH), Pointing.DOWN, 35)
            .rightClick().withItem(new ItemStack(ModRegistry.ELECTRIC_GUITAR.get()));
        scene.idle(38);
        scene.world().modifyBlock(amp, state -> state.setValue(GuitarAmplifierBlock.MODE,
            GuitarAmplifierBlock.Mode.GUITAR), false);
        scene.overlay().showOutline(PonderPalette.GREEN, amp, util.select().position(amp), 55);
        scene.idle(85);

        scene.world().setBlock(computer.below(), net.minecraft.world.level.block.Blocks.SMOOTH_STONE.defaultBlockState(), false);
        scene.world().setBlock(computer, ModRegistry.WAPITI_COMPUTER.get().defaultBlockState(), false);
        scene.world().showSection(util.select().fromTo(computer.below(), computer), Direction.DOWN);
        scene.idle(12);
        scene.overlay().showText(130).attachKeyFrame().pointAt(computerTop)
            .text("Put the same two items in the amp's and computer's frequency slots, in the same order.");
        scene.idle(138);
        var computerSide = util.vector().blockSurface(computer, Direction.EAST);
        showFrequencyItem(scene, computerSide.add(0, 0, 2 / 16.0), Items.COPPER_INGOT);
        showFrequencyItem(scene, computerSide.add(0, 0, 6 / 16.0), Items.IRON_INGOT);
        showFrequencyItem(scene, ampTop.add(-3 / 16.0, 0, -1 / 16.0), Items.COPPER_INGOT);
        showFrequencyItem(scene, ampTop.add(3 / 16.0, 0, -1 / 16.0), Items.IRON_INGOT);
        scene.world().modifyBlock(amp, state -> state.setValue(GuitarAmplifierBlock.MODE,
            GuitarAmplifierBlock.Mode.COMPUTER), false);
        scene.overlay().showLine(PonderPalette.GREEN, computerTop, ampTop, 75);
        scene.overlay().showText(100).attachKeyFrame().pointAt(ampTop)
            .text("The linked amp becomes the Wapiti-Computer's audio output.");
        scene.idle(108);

        scene.world().restoreBlocks(util.select().position(amp.below()));
        scene.world().showSection(util.select().fromTo(1, 1, 1, 4, 2, 6), Direction.DOWN);
        scene.world().modifyBlock(amp, state -> state.setValue(GuitarAmplifierBlock.MODE,
            GuitarAmplifierBlock.Mode.COMPUTER_DRUM), false);
        scene.idle(18);
        scene.overlay().showText(140).attachKeyFrame().pointAt(ampTop)
            .text("On a drum mat, the amp controls Drum Roll and plays the kit's sound. Matching the computer's frequency also links the kit to it.");
        scene.idle(148);
        scene.overlay().showText(110).attachKeyFrame().pointAt(util.vector().topOf(2, 1, 3))
            .text("Open Ponder on a drum mat or drum piece to see how to build and program the kit.");
        scene.idle(118);
        scene.markAsFinished();
    }

    private static void showFrequencyItem(SceneBuilder scene, net.minecraft.world.phys.Vec3 slot,
                                          net.minecraft.world.item.Item item) {
        scene.overlay().showControls(slot, Pointing.DOWN, 22).rightClick().withItem(new ItemStack(item));
        scene.idle(24);
    }
}
