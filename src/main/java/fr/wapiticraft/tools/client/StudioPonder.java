package fr.wapiticraft.tools.client;

import fr.wapiticraft.tools.ModRegistry;
import fr.wapiticraft.tools.PianoBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

final class StudioPonder {
    private StudioPonder() {}

    static void register(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.forComponents(helper.asLocation("piano"), helper.asLocation("piano_seat"))
            .addStoryBoard("drum_kit", StudioPonder::piano);
        helper.addStoryBoard(helper.asLocation("midi_speaker"), "drum_kit", StudioPonder::speaker);
    }

    private static void piano(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("piano", "Open and Program the Piano Roll");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        var piano = util.grid().at(3, 1, 3);
        var top = util.vector().topOf(piano.above());
        var pianoState = ModRegistry.PIANO.get().defaultBlockState();
        scene.world().setBlock(piano, pianoState, false);
        scene.world().setBlock(piano.above(), pianoState.setValue(PianoBlock.HALF, DoubleBlockHalf.UPPER), false);
        scene.world().showSection(util.select().fromTo(piano, piano.above()), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showControls(top, Pointing.DOWN, 25).rightClick();
        scene.overlay().showText(105).attachKeyFrame().pointAt(top)
            .text("Right-click the Wapiti-Piano to open Piano Roll.");
        scene.idle(113);

        scene.overlay().showText(120).attachKeyFrame().pointAt(top)
            .text("Click the grid to place notes. Higher rows play higher pitches, and columns advance in time.");
        scene.idle(128);
        scene.overlay().showText(95).attachKeyFrame().pointAt(top)
            .text("Start playback to hear your melody.");
        for (int note = 0; note < 3; note++) {
            var spot = top.add(-0.35 + note * 0.3, 0, 0);
            scene.overlay().showLine(PonderPalette.GREEN, spot, spot.add(0, 0.5, 0), 10);
            scene.idle(18);
        }
        scene.idle(49);
        scene.markAsFinished();
    }

    private static void speaker(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("midi_player", "Play a MIDI File");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        var speaker = util.grid().at(3, 1, 3);
        var top = util.vector().topOf(speaker);
        scene.world().setBlock(speaker, ModRegistry.MIDI_SPEAKER.get().defaultBlockState(), false);
        scene.world().showSection(util.select().position(speaker), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showControls(top, Pointing.DOWN, 25).rightClick();
        scene.overlay().showText(105).attachKeyFrame().pointAt(top)
            .text("Right-click the Wapiti-MIDI Player to open its controls.");
        scene.idle(113);
        scene.overlay().showText(125).attachKeyFrame().pointAt(top)
            .text("Choose a MIDI from your midi_files folder, then start playback to hear it in the world.");
        for (int pulse = 0; pulse < 4; pulse++) {
            scene.overlay().showOutline(PonderPalette.GREEN, speaker, util.select().position(speaker), 12);
            scene.idle(20);
        }
        scene.idle(53);
        scene.overlay().showText(90).attachKeyFrame().pointAt(top)
            .text("Use Stop to end playback.");
        scene.idle(98);
        scene.markAsFinished();
    }
}
