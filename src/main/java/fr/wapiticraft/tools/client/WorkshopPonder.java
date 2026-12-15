package fr.wapiticraft.tools.client;

import fr.wapiticraft.tools.DrumPieceBlock;
import fr.wapiticraft.tools.GuitarAmplifierBlock;
import fr.wapiticraft.tools.GuitarStandBlock;
import fr.wapiticraft.tools.ModRegistry;
import fr.wapiticraft.tools.PianoBlock;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

final class WorkshopPonder {
    private WorkshopPonder() {}

    static void register(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.forComponents(helper.asLocation("electric_guitar"), helper.asLocation("guitar_stand"))
            .addStoryBoard("drum_kit", WorkshopPonder::guitar);
        helper.forComponents(helper.asLocation("microphone"))
            .addStoryBoard("drum_kit", WorkshopPonder::microphone);
        helper.forComponents(helper.asLocation("soundkit_console"))
            .addStoryBoard("drum_kit", WorkshopPonder::sound_kit);
        helper.forComponents(helper.asLocation("piano_roll_terminal"))
            .addStoryBoard("drum_kit", WorkshopPonder::sequencer);
        helper.forComponents(helper.asLocation("piano_roll_terminal"), helper.asLocation("guitar_amplifier"))
            .addStoryBoard("drum_kit", WorkshopPonder::mobile_studio);
        helper.forComponents(helper.asLocation("treated_hide"), helper.asLocation("drum_head"), helper.asLocation("copper_wire"), helper.asLocation("circuit_board"))
            .addStoryBoard("drum_kit", WorkshopPonder::fabrication);
    }

    private static void guitar(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("guitar", "Play and Store an Electric Guitar");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        var stand = util.grid().at(2, 1, 3);
        var amp = util.grid().at(4, 1, 3);
        var guitar = new ItemStack(ModRegistry.ELECTRIC_GUITAR.get());
        var standState = ModRegistry.GUITAR_STAND.get().defaultBlockState().setValue(GuitarStandBlock.HAS_GUITAR, true);
        scene.world().setBlock(stand, standState, false);
        scene.world().setBlock(stand.above(), standState.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), false);
        scene.world().showSection(util.select().fromTo(stand, stand.above()), Direction.DOWN);
        reveal(scene, util, amp, ModRegistry.GUITAR_AMPLIFIER.get().defaultBlockState());
        click(scene, util.vector().topOf(stand), ItemStack.EMPTY);
        caption(scene, util, stand, "Right-click a loaded guitar stand with an empty hand to take the guitar.");
        scene.world().modifyBlocks(util.select().fromTo(stand, stand.above()),
            state -> state.setValue(GuitarStandBlock.HAS_GUITAR, false), false);
        click(scene, util.vector().blockSurface(amp, Direction.NORTH), guitar);
        caption(scene, util, amp, "Hold the guitar and right-click the amp. Play your guitar to hear it through the amp.");
        scene.world().modifyBlock(amp, state -> state.setValue(GuitarAmplifierBlock.MODE, GuitarAmplifierBlock.Mode.GUITAR), false);
        scene.overlay().showOutline(PonderPalette.GREEN, amp, util.select().position(amp), 35);
        scene.idle(40);
        click(scene, util.vector().topOf(stand), guitar);
        caption(scene, util, stand, "Right-click the empty stand with the guitar to put it back.");
        scene.world().modifyBlocks(util.select().fromTo(stand, stand.above()),
            state -> state.setValue(GuitarStandBlock.HAS_GUITAR, true), false);
        scene.idle(25);
        scene.markAsFinished();
    }

    private static void microphone(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("microphone", "Record with the Wapiti-Microphone");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        var mic = util.grid().at(2, 1, 3);
        var amp = util.grid().at(4, 1, 3);
        reveal(scene, util, mic, ModRegistry.MICROPHONE.get().defaultBlockState());
        click(scene, util.vector().topOf(mic), ItemStack.EMPTY);
        caption(scene, util, mic, "Right-click the microphone. Name the recording and press RECORD to use your configured audio input.");
        for (int pulse = 0; pulse < 3; pulse++) {
            scene.overlay().showOutline(PonderPalette.RED, mic, util.select().position(mic), 10);
            scene.idle(18);
        }
        caption(scene, util, mic, "Press STOP RECORDING to save the WAV. Use PLAY to listen, or open a recording from the wav folder.");
        reveal(scene, util, amp, ModRegistry.GUITAR_AMPLIFIER.get().defaultBlockState()
            .setValue(GuitarAmplifierBlock.MODE, GuitarAmplifierBlock.Mode.MICROPHONE));
        scene.overlay().showLine(PonderPalette.GREEN, util.vector().topOf(mic), util.vector().topOf(amp), 65);
        caption(scene, util, amp, "Match the microphone's frequency to an amp in Microphone mode to play the recording in the world.");
        scene.markAsFinished();
    }

    private static void sound_kit(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("sound_kit", "Change Your Sound Kit");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        var console = util.grid().at(2, 1, 3);
        var mat = util.grid().at(4, 1, 3);
        reveal(scene, util, console, ModRegistry.SOUNDKIT_CONSOLE.get().defaultBlockState());
        click(scene, util.vector().topOf(console), ItemStack.EMPTY);
        caption(scene, util, console, "Right-click the Wapiti-Sound Console to choose sounds by register.");
        reveal(scene, util, mat, ModRegistry.DRUM_MAT.get().defaultBlockState());
        reveal(scene, util, mat.above(), ModRegistry.DRUM_KICK.get().defaultBlockState());
        caption(scene, util, console, "For percussion, open DRUM KIT, choose a kit and press APPLY KIT.");
        scene.overlay().showLine(PonderPalette.GREEN, util.vector().topOf(console), util.vector().topOf(mat.above()), 65);
        caption(scene, util, mat.above(), "Press GENERATE PACK to activate and reload your sounds. Play the same pattern again to hear the change.");
        scene.markAsFinished();
    }

    private static void sequencer(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("sequencer", "Arrange a Song in the Master Sequencer");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        var computer = util.grid().at(3, 1, 3);
        var piano = util.grid().at(1, 1, 2);
        var mic = util.grid().at(5, 1, 2);
        var amp = util.grid().at(5, 1, 4);
        var drumMat = util.grid().at(1, 1, 4);
        var drumAmp = drumMat.above();
        var kick = drumAmp.south();

        reveal(scene, util, computer, ModRegistry.WAPITI_COMPUTER.get().defaultBlockState());
        click(scene, util.vector().topOf(computer), ItemStack.EMPTY);
        caption(scene, util, computer, "Right-click the Wapiti-Computer to open the Master Sequencer and add a track.");
        caption(scene, util, computer, "Put the same two items in the computer's and each device's frequency slots, in the same order. Check the connection counts in the sequencer.");

        var pianoState = ModRegistry.PIANO.get().defaultBlockState();
        scene.world().setBlock(piano, pianoState, false);
        scene.world().setBlock(piano.above(), pianoState.setValue(PianoBlock.HALF, DoubleBlockHalf.UPPER), false);
        scene.world().showSection(util.select().fromTo(piano, piano.above()), Direction.DOWN);
        scene.idle(12);
        showConnection(scene, util, computer, piano.above());
        caption(scene, util, piano.above(), "Link a Wapiti-Piano to play melodic MIDI notes. Click an empty cell on a track to import a MIDI file.");

        reveal(scene, util, mic, ModRegistry.MICROPHONE.get().defaultBlockState());
        showConnection(scene, util, mic, computer);
        caption(scene, util, mic, "Link a Wapiti-Microphone for audio tracks. Select a track and press REC WAV, then STOP REC, to add a recording from your configured audio input.");
        reveal(scene, util, amp, ModRegistry.GUITAR_AMPLIFIER.get().defaultBlockState()
            .setValue(GuitarAmplifierBlock.MODE, GuitarAmplifierBlock.Mode.COMPUTER));
        showConnection(scene, util, computer, amp);
        caption(scene, util, amp, "You can also import an existing WAV. The sequencer uses a linked microphone for WAV playback and a linked amp to send the sound into the world.");

        scene.world().setBlock(drumMat.south(), ModRegistry.DRUM_MAT.get().defaultBlockState(), false);
        reveal(scene, util, drumMat, ModRegistry.DRUM_MAT.get().defaultBlockState());
        scene.world().showSection(util.select().position(drumMat.south()), Direction.DOWN);
        reveal(scene, util, kick, ModRegistry.DRUM_KICK.get().defaultBlockState());
        reveal(scene, util, drumAmp, ModRegistry.GUITAR_AMPLIFIER.get().defaultBlockState()
            .setValue(GuitarAmplifierBlock.MODE, GuitarAmplifierBlock.Mode.COMPUTER_DRUM));
        showConnection(scene, util, computer, drumAmp);
        caption(scene, util, drumAmp, "For drums, place an amp directly on a drum mat and match its frequency to the computer. It becomes a linked drum output.");
        caption(scene, util, kick, "Import a Drum Roll .drm.mid pattern on a track and press Play. The connected kit plays the hits for the drum pieces you installed.");
        for (int beat = 0; beat < 3; beat++) {
            scene.world().modifyBlock(kick, state -> state.setValue(DrumPieceBlock.HIT_FRAME, 1), false);
            scene.idle(3);
            scene.world().modifyBlock(kick, state -> state.setValue(DrumPieceBlock.HIT_FRAME, 0), false);
            scene.idle(9);
        }

        caption(scene, util, computer, "Drag a clip by its body to move it or drag an end to trim it. Press Play to hear the arrangement through the linked devices.");
        scene.markAsFinished();
    }

    private static void showConnection(SceneBuilder scene, SceneBuildingUtil util, BlockPos source, BlockPos destination) {
        scene.overlay().showLine(PonderPalette.GREEN, util.vector().topOf(source), util.vector().topOf(destination), 80);
    }

    private static void mobile_studio(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("mobile_studio", "Build a Moving Studio");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        var first = util.grid().at(1, 1, 2);
        var last = util.grid().at(4, 2, 3);
        scene.world().setBlocks(util.select().fromTo(1, 1, 2, 4, 1, 3), Blocks.SPRUCE_PLANKS.defaultBlockState(), false);
        var computer = util.grid().at(2, 2, 2);
        var amp = util.grid().at(3, 2, 2);
        scene.world().setBlock(computer, ModRegistry.WAPITI_COMPUTER.get().defaultBlockState(), false);
        scene.world().setBlock(amp, ModRegistry.GUITAR_AMPLIFIER.get().defaultBlockState()
            .setValue(GuitarAmplifierBlock.MODE, GuitarAmplifierBlock.Mode.COMPUTER), false);
        var platform = scene.world().showIndependentSection(util.select().fromTo(first, last), Direction.DOWN);
        scene.idle(16);
        caption(scene, util, computer, "Build the studio on a Create contraption. Attach the computer and amp to the same moving structure.");
        scene.overlay().showLine(PonderPalette.GREEN, util.vector().topOf(computer), util.vector().topOf(amp), 65);
        caption(scene, util, amp, "Use matching frequency items on both devices so the amp can play the computer's output on board.");
        scene.world().moveSection(platform, util.vector().of(0, 0, 2), 38);
        scene.idle(43);
        click(scene, util.vector().topOf(computer.south(2)), ItemStack.EMPTY);
        caption(scene, util, computer.south(2), "Once assembled, right-click the moving computer to open its sequencer.");
        scene.markAsFinished();
    }

    private static void fabrication(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("fabrication", "Make Studio Components");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        var station = util.grid().at(3, 1, 3);
        reveal(scene, util, station, createBlock("basin"));
        reveal(scene, util, station.below(), createBlock("blaze_burner")
            .setValue(com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HEAT_LEVEL,
                com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel.KINDLED));
        reveal(scene, util, station.above(2), createBlock("mechanical_mixer"));
        caption(scene, util, station, "Mix leather, an oak sapling and 250 mB of water in a heated basin to make treated hide.");
        demonstrateResult(scene, util, station, new ItemStack(ModRegistry.TREATED_HIDE.get()));
        scene.world().setBlock(station.below(), Blocks.SMOOTH_STONE.defaultBlockState(), false);
        scene.world().setBlock(station, createBlock("depot"), false);
        scene.world().setBlock(station.above(2), createBlock("mechanical_press"), false);
        caption(scene, util, station, "Press one treated hide to make two drum heads.");
        demonstrateResult(scene, util, station, new ItemStack(ModRegistry.DRUM_HEAD.get(), 2));
        scene.world().setBlock(station.above(2), Blocks.AIR.defaultBlockState(), false);
        scene.world().setBlock(station, createBlock("mechanical_saw"), false);
        caption(scene, util, station, "Cut one copper sheet with the mechanical saw to make four copper wires.");
        demonstrateResult(scene, util, station, new ItemStack(ModRegistry.COPPER_WIRE.get(), 4));
        scene.world().setBlock(station, createBlock("depot"), false);
        scene.world().setBlock(station.above(2), createBlock("deployer"), false);
        caption(scene, util, station, "Use a deployer to apply copper wire to a copper sheet and make a circuit board.");
        demonstrateResult(scene, util, station, new ItemStack(ModRegistry.CIRCUIT_BOARD.get()));
        scene.markAsFinished();
    }

    private static void reveal(SceneBuilder scene, SceneBuildingUtil util, BlockPos pos, BlockState state) {
        scene.world().setBlock(pos, state, false);
        scene.world().showSection(util.select().position(pos), Direction.DOWN);
        scene.idle(10);
    }

    private static void click(SceneBuilder scene, Vec3 target, ItemStack item) {
        scene.overlay().showControls(target, Pointing.DOWN, 27).rightClick().withItem(item);
        scene.idle(29);
    }

    private static void caption(SceneBuilder scene, SceneBuildingUtil util, BlockPos pos, String description) {
        scene.overlay().showText(125).attachKeyFrame().pointAt(util.vector().topOf(pos)).text(description);
        scene.idle(132);
    }

    private static BlockState createBlock(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", id)).defaultBlockState();
    }

    private static void demonstrateResult(SceneBuilder scene, SceneBuildingUtil util, BlockPos station, ItemStack result) {
        var entity = scene.world().createItemEntity(util.vector().topOf(station).add(0, 0.18, 0), Vec3.ZERO, result);
        scene.idle(35);
        scene.world().modifyEntity(entity, item -> item.discard());
    }
}
