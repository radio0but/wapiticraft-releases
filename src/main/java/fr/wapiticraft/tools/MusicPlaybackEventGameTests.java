package fr.wapiticraft.tools;

import fr.wapiticraft.tools.api.DrumRollHitEvent;
import fr.wapiticraft.tools.api.PianoNoteEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WapiticraftTools.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MusicPlaybackEventGameTests {
    private MusicPlaybackEventGameTests() {}

    @GameTest(template = "empty")
    public static void audibleDrumRollHitPostsWorldTargetEvent(GameTestHelper helper) {
        if (!(helper.getLevel() instanceof ServerLevel level)) {
            helper.fail("Drum event test requires a server level"); return;
        }
        BlockPos matLocal = new BlockPos(2, 1, 2);
        BlockPos mat = helper.absolutePos(matLocal);
        helper.setBlock(matLocal.below(), Blocks.STONE);
        helper.setBlock(matLocal, ModRegistry.DRUM_MAT.get());
        helper.setBlock(matLocal.above(), ModRegistry.DRUM_KICK.get().defaultBlockState());
        if (!(level.getBlockEntity(mat) instanceof DrumMatBlockEntity drumMat)) {
            helper.fail("Drum mat block entity was not created"); return;
        }
        drumMat.setPattern(new DrumRollDocument(120, 1,
            java.util.List.of(new DrumRollDocument.Hit(0, 0, 0, 83))));

        HitCapture capture = new HitCapture(level, mat);
        NeoForge.EVENT_BUS.register(capture);
        try {
            if (!DrumMatPlayback.start(level, mat, drumMat, false)) {
                helper.fail("Drum Roll did not start despite a real kick piece and matching hit"); return;
            }
            DrumRollHitEvent event = capture.hit;
            if (event == null || event.level() != level || !event.drumMatPos().equals(mat)
                    || !event.target().equals(StudioTarget.world(mat))
                    || event.drumIndex() != 0 || event.midiPitch() != 36 || event.velocity() != 83
                    || event.bar() != 0 || event.step() != 0
                    || event.source() != DrumRollHitEvent.Source.DRUM_ROLL) {
                helper.fail("The public event must describe the audible hit and its actual mat target"); return;
            }
        } finally {
            DrumMatPlayback.stop(level, mat);
            NeoForge.EVENT_BUS.unregister(capture);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void pianoMidiPitchClassIgnoresOctave(GameTestHelper helper) {
        int c3 = PianoNoteEvent.pitchClassForMidi(48);
        int c4 = PianoNoteEvent.pitchClassForMidi(60);
        int c5 = PianoNoteEvent.pitchClassForMidi(72);
        int cSharpAcrossOctaves = PianoNoteEvent.pitchClassForMidi(61);
        if (c3 != 0 || c4 != c3 || c5 != c3 || cSharpAcrossOctaves != 1
                || PianoNoteEvent.pitchClassForMidi(-1) != 11) {
            helper.fail("Piano notes must address the same key across octaves using floor-mod pitch classes"); return;
        }
        helper.succeed();
    }

    private static final class HitCapture {
        private final ServerLevel level;
        private final BlockPos mat;
        private DrumRollHitEvent hit;

        private HitCapture(ServerLevel level, BlockPos mat) { this.level = level; this.mat = mat; }

        @SubscribeEvent
        public void onHit(DrumRollHitEvent event) {
            if (event.level() == level && event.drumMatPos().equals(mat)) hit = event;
        }
    }
}
