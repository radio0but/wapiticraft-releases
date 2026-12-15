package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.NeoForge;
import fr.wapiticraft.tools.api.DrumRollHitEvent;

import java.util.HashMap;
import java.util.Map;

/** Server-side, world-audible looping playback for a drum pattern attached to an amp. */
public final class DrumMatPlayback {
    private static final long MICROS_PER_SERVER_TICK = 50_000L;
    private static final Map<Key, Playback> PLAYING = new HashMap<>();

    private DrumMatPlayback() {}

    public static boolean start(ServerLevel level, BlockPos matPos, DrumMatBlockEntity mat, boolean loop) {
        DrumRollDocument pattern = mat.getPattern();
        java.util.Collection<Integer> availableDrums = DrumMatBlock.getNearbyDrumIndices(level, matPos);
        if (pattern.hits().stream().noneMatch(hit -> availableDrums.contains(hit.drumIndex()))) return false;
        PLAYING.put(new Key(level, matPos.immutable()), new Playback(pattern, loop));
        playStep(level, matPos, pattern, 0, availableDrums);
        return true;
    }

    /** Changes the saved pattern without stopping the loop or resetting its play position. */
    public static void updatePattern(ServerLevel level, BlockPos matPos, DrumMatBlockEntity mat) {
        Playback playback = PLAYING.get(new Key(level, matPos));
        if (playback == null) return;
        playback.replace(mat.getPattern());
    }

    public static void updatePattern(ServerLevel level, BlockPos matPos, DrumMatBlockEntity mat, boolean loop) {
        Playback playback = PLAYING.get(new Key(level, matPos));
        if (playback == null) return;
        playback.loop = loop;
        playback.replace(mat.getPattern());
    }

    public static boolean isPlaying(Level level, BlockPos matPos) {
        return level instanceof ServerLevel serverLevel && PLAYING.containsKey(new Key(serverLevel, matPos));
    }

    public static boolean isLooping(Level level, BlockPos matPos) {
        if (!(level instanceof ServerLevel serverLevel)) return false;
        Playback playback = PLAYING.get(new Key(serverLevel, matPos));
        return playback != null && playback.loop;
    }

    public static long tickPosition(Level level, BlockPos matPos) {
        if (!(level instanceof ServerLevel serverLevel)) return 0L;
        Playback playback = PLAYING.get(new Key(serverLevel, matPos));
        if (playback == null) return 0L;
        long microsPerStep = Math.max(1L, 60_000_000L / playback.pattern.tempoBpm() / 4L);
        long ticksPerStep = PianoRollDocument.TICKS_PER_QUARTER / 4L;
        return playback.playStep * ticksPerStep
            + playback.elapsedMicros * ticksPerStep / microsPerStep;
    }

    public static boolean stop(Level level, BlockPos matPos) {
        if (!(level instanceof ServerLevel serverLevel)) return false;
        return PLAYING.remove(new Key(serverLevel, matPos)) != null;
    }

    /** Called once per server tick by the mat block entity. */
    public static void serverTick(Level level, BlockPos matPos, DrumMatBlockEntity mat) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        Key key = new Key(serverLevel, matPos);
        Playback playback = PLAYING.get(key);
        if (playback == null) return;
        if (mat.getPattern().hits().isEmpty()) {
            PLAYING.remove(key);
            return;
        }

        playback.elapsedMicros += MICROS_PER_SERVER_TICK;
        long stepDurationMicros = 60_000_000L / playback.pattern.tempoBpm() / 4L;
        long totalSteps = (long) playback.pattern.bars() * DrumRollDocument.STEPS_PER_BAR;
        java.util.Collection<Integer> availableDrums = null;
        while (playback.elapsedMicros >= stepDurationMicros) {
            playback.elapsedMicros -= stepDurationMicros;
            if (playback.playStep + 1 >= totalSteps) {
                if (!playback.loop) {
                    PLAYING.remove(key);
                    return;
                }
                playback.playStep = 0;
            } else {
                playback.playStep++;
            }
            if (availableDrums == null) availableDrums = DrumMatBlock.getNearbyDrumIndices(serverLevel, matPos);
            playStep(serverLevel, matPos, playback.pattern, playback.playStep, availableDrums);
        }
    }

    private static void playStep(ServerLevel level, BlockPos matPos, DrumRollDocument pattern, long absoluteStep,
                                 java.util.Collection<Integer> availableDrums) {
        int bar = (int) (absoluteStep / DrumRollDocument.STEPS_PER_BAR);
        int step = (int) (absoluteStep % DrumRollDocument.STEPS_PER_BAR);
        BlockPos amplifierPos = matPos.above();
        for (DrumRollDocument.Hit hit : pattern.hits()) {
            if (hit.bar() != bar || hit.step() != step || !availableDrums.contains(hit.drumIndex())) continue;
            DrumRollDocument.Drum drum = DrumRollDocument.DRUMS.get(hit.drumIndex());
            SoundChoice sound = soundFor(drum.midiPitch());
            float volume = 0.9F * hit.velocity() / 127.0F;
            level.playSound(null, amplifierPos, sound.event(), SoundSource.RECORDS, volume, sound.pitch());
            DrumMatBlock.animateNearbyDrum(level, matPos, hit.drumIndex());
            NeoForge.EVENT_BUS.post(new DrumRollHitEvent(level, StudioTarget.world(matPos), matPos, bar, step,
                hit.drumIndex(), drum.midiPitch(), hit.velocity(), DrumRollHitEvent.Source.DRUM_ROLL));
        }
    }

    private static SoundChoice soundFor(int midiPitch) {
        return new SoundChoice(DrumSoundRouting.forMidiPitch(midiPitch), 1.0F);
    }

    private record Key(ServerLevel level, BlockPos pos) {
        private Key {
            pos = pos.immutable();
        }
    }

    private static final class Playback {
        private DrumRollDocument pattern;
        private boolean loop;
        private long playStep;
        private long elapsedMicros;

        private Playback(DrumRollDocument pattern, boolean loop) {
            this.pattern = pattern;
            this.loop = loop;
        }

        private void replace(DrumRollDocument updated) {
            long oldLength = (long) pattern.bars() * DrumRollDocument.STEPS_PER_BAR;
            double progress = oldLength == 0 ? 0 : (playStep + elapsedMicros / (double) Math.max(1,
                60_000_000L / pattern.tempoBpm() / 4L)) / oldLength;
            pattern = updated;
            long newLength = (long) updated.bars() * DrumRollDocument.STEPS_PER_BAR;
            playStep = Math.min(newLength - 1, (long) (progress * newLength));
            elapsedMicros = 0;
        }
    }

    private record SoundChoice(SoundEvent event, float pitch) {}
}
