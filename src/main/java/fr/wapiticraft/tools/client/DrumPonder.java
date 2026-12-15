package fr.wapiticraft.tools.client;

import fr.wapiticraft.tools.WapiticraftTools;
import fr.wapiticraft.tools.GuitarAmplifierBlock;
import fr.wapiticraft.tools.ModRegistry;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.catnip.math.Pointing;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.foundation.PonderIndex;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

public final class DrumPonder implements PonderPlugin {
    public static void register() {
        PonderIndex.addPlugin(new DrumPonder());
    }

    @Override
    public String getModId() {
        return WapiticraftTools.MOD_ID;
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        AmplifierPonder.register(helper);
        StudioPonder.register(helper);
        WorkshopPonder.register(helper);
        helper.forComponents(
            helper.asLocation("drum_mat"), helper.asLocation("drum_stand"),
            helper.asLocation("drum_kick"), helper.asLocation("drum_snare"),
            helper.asLocation("drum_low_tom"), helper.asLocation("drum_mid_tom"),
            helper.asLocation("drum_high_tom"), helper.asLocation("drum_closed_hihat"),
            helper.asLocation("drum_open_hihat"), helper.asLocation("drum_crash"),
            helper.asLocation("drum_ride"), helper.asLocation("drum_seat"),
            helper.asLocation("drumsticks")
        ).addStoryBoard("drum_kit", DrumPonder::showKit);
    }

    private static void showKit(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("drum_kit", "Set Up and Program a Drum Kit");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(12);

        scene.world().showSection(util.select().fromTo(1, 1, 0, 4, 1, 6), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(105).attachKeyFrame().pointAt(util.vector().topOf(2, 1, 3))
            .text("Lay connected drum mats to make one kit.");
        scene.idle(115);

        scene.world().showSection(util.select().fromTo(1, 2, 2, 4, 2, 6), Direction.DOWN);
        scene.idle(18);
        scene.overlay().showText(130).attachKeyFrame().pointAt(util.vector().topOf(3, 2, 4))
            .text("Place the kick, hi-hat and cymbals on the mat. Put the snare and small toms on drum stands.");
        scene.idle(140);

        scene.world().showSection(util.select().position(1, 2, 0), Direction.DOWN);
        scene.world().modifyBlock(util.grid().at(1, 2, 0), state -> state.setValue(GuitarAmplifierBlock.MODE,
            GuitarAmplifierBlock.Mode.DRUM), false);
        scene.idle(15);
        scene.overlay().showText(115).attachKeyFrame().pointAt(util.vector().topOf(1, 2, 0))
            .text("Place the Wapiticraft amplifier directly on the mat. Right-click it to open Drum Roll.");
        scene.idle(125);

        scene.overlay().showText(145).attachKeyFrame().pointAt(util.vector().topOf(1, 2, 0))
            .text("Each installed piece adds a lane. Click cells to place or remove hits, then press Play to hear the pattern.");
        scene.idle(155);

        scene.overlay().showControls(util.vector().topOf(1, 2, 0), Pointing.DOWN, 22).rightClick();
        scene.idle(24);
        DrumRollPreview preview = new DrumRollPreview();
        scene.addInstruction(preview::open);
        scene.idle(64);
        BlockPos kick = util.grid().at(3, 2, 4);
        BlockPos snare = util.grid().at(2, 2, 3);
        BlockPos hiHat = util.grid().at(2, 2, 2);
        for (int bar = 0; bar < 2; bar++) {
            for (BlockPos piece : new BlockPos[]{kick, hiHat, snare, hiHat, kick, hiHat, snare, hiHat}) {
                animateHit(scene, piece);
            }
        }
        scene.addInstruction(ponder -> preview.setVisible(false));
        scene.idle(10);

        scene.overlay().showText(135).attachKeyFrame().pointAt(util.vector().topOf(1, 2, 0))
            .text("Adjust the tempo and measures, enable looping, or export a .drm.mid file to reopen later.");
        scene.idle(145);
        var amp = util.grid().at(1, 2, 0);
        var computer = util.grid().at(4, 2, 0);
        scene.world().setBlock(computer, ModRegistry.WAPITI_COMPUTER.get().defaultBlockState(), false);
        scene.world().showSection(util.select().fromTo(computer.below(), computer), Direction.DOWN);
        scene.idle(15);
        scene.world().modifyBlock(amp, state -> state.setValue(GuitarAmplifierBlock.MODE,
            GuitarAmplifierBlock.Mode.COMPUTER_DRUM), false);
        scene.overlay().showLine(PonderPalette.GREEN, util.vector().topOf(computer), util.vector().topOf(amp), 80);
        scene.overlay().showText(145).attachKeyFrame().pointAt(util.vector().topOf(amp))
            .text("Match the amp's frequency to the Wapiti-Computer to link this drum kit to it in Computer + Drum mode.");
        scene.idle(155);
        scene.markAsFinished();
    }
    private static void animateHit(SceneBuilder scene, BlockPos pos) {
        scene.world().modifyBlock(pos, state -> {
            var frame = state.getBlock().getStateDefinition().getProperty("hit_frame");
            return frame instanceof IntegerProperty property ? state.setValue(property, 1) : state;
        }, false);
        scene.idle(2);
        scene.world().modifyBlock(pos, state -> {
            var frame = state.getBlock().getStateDefinition().getProperty("hit_frame");
            return frame instanceof IntegerProperty property ? state.setValue(property, 0) : state;
        }, false);
        scene.idle(4);
    }
}
