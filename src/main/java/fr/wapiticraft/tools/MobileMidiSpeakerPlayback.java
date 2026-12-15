package fr.wapiticraft.tools;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** MIDI playback for a speaker stored in a moving Create contraption. */
@EventBusSubscriber(modid = WapiticraftTools.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class MobileMidiSpeakerPlayback {
    private static final long TICK_MICROS = 50_000L;
    private static final String STEAM_NAMESPACE = "pipeorgans";
    private static final Map<Key, Playback> ACTIVE = new HashMap<>();

    private MobileMidiSpeakerPlayback() {}

    public static boolean start(ServerLevel level, StudioTarget target, PianoRollDocument document, float volume) {
        if (!target.isContraption() || !Double.isFinite(volume) || volume < 0 || volume > 1) return false;
        List<Note> notes = new ArrayList<>();
        for (PianoRollDocument.Track track : document.tracks()) {
            String register = registerFor(track);
            for (PianoRollDocument.Note note : track.notes()) {
                notes.add(new Note(note.startTick(), note.pitch(), note.velocity(), register));
                if (notes.size() > MusicSpeakerBlockEntity.MAX_SCHEDULED_NOTES) return false;
            }
        }
        if (notes.isEmpty()) return false;
        notes.sort(Comparator.comparingInt(Note::tick));
        ACTIVE.put(new Key(level, target), new Playback(document.tempoMicrosPerQuarter(), List.copyOf(notes), volume));
        return true;
    }

    public static void setVolume(StudioTarget target, float volume) {
        if (!Double.isFinite(volume)) return;
        for (var entry : ACTIVE.entrySet()) if (entry.getKey().target.equals(target)) {
            entry.getValue().volume = Math.max(0, Math.min(1, volume));
        }
    }

    public static void stop(ServerLevel level, StudioTarget target) {
        ACTIVE.remove(new Key(level, target));
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        ACTIVE.entrySet().removeIf(entry -> {
            Key key = entry.getKey();
            Playback playback = entry.getValue();
            Vec3 source = worldCenter(key.level, key.target).orElse(null);
            if (source == null) return true;
            playback.elapsedMicros += TICK_MICROS;
            long tick = playback.elapsedMicros * PianoRollDocument.TICKS_PER_QUARTER / playback.tempoMicrosPerQuarter;
            while (playback.next < playback.notes.size() && playback.notes.get(playback.next).tick() <= tick) {
                Note note = playback.notes.get(playback.next++);
                SoundEvent sound = resolveSound(note.register(), note.pitch());
                float pitch = (float) Math.pow(2.0, (note.pitch() - sampleRoot(note.pitch())) / 12.0);
                float gain = playback.volume * note.velocity() / 127.0F;
                key.level.playSound(null, source.x, source.y, source.z, sound, SoundSource.RECORDS, gain, pitch);
            }
            return playback.next >= playback.notes.size();
        });
    }

    private static Optional<Vec3> worldCenter(ServerLevel level, StudioTarget target) {
        BlockPos pos = target.position();
        if (!target.isContraption()) {
            if (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(ModRegistry.MIDI_SPEAKER.get())) return Optional.empty();
            return Optional.of(Vec3.atCenterOf(pos));
        }
        if (!(level.getEntity(target.contraptionId()) instanceof AbstractContraptionEntity moving)
            || moving.getContraption() == null) return Optional.empty();
        var info = moving.getContraption().getBlocks().get(pos);
        if (info == null || !info.state().is(ModRegistry.MIDI_SPEAKER.get())) return Optional.empty();
        return Optional.of(moving.toGlobalVector(new Vec3(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5), 1.0F));
    }

    private static String registerFor(PianoRollDocument.Track track) {
        if (SoundOfSteamInstrument.findById(track.soundOfSteamInstrument()).isPresent()) return track.soundOfSteamInstrument();
        return switch (track.program()) {
            case 40 -> "gamba";
            case 41 -> "viola";
            case 69 -> "english-horn";
            case 70 -> "bassoon";
            case 72 -> "piccolo";
            default -> SoundOfSteamInstrument.DEFAULT_REGISTER_ID;
        };
    }

    private static SoundEvent resolveSound(String register, int midiPitch) {
        ResourceLocation soundId = ResourceLocation.fromNamespaceAndPath(STEAM_NAMESPACE,
            register.replace('-', '_') + "_" + sampleTier(midiPitch));
        return BuiltInRegistries.SOUND_EVENT.getOptional(soundId).orElse(SoundEvents.NOTE_BLOCK_HARP.value());
    }

    private static String sampleTier(int pitch) {
        if (pitch < 36) return "deep";
        if (pitch < 48) return "low";
        if (pitch < 60) return "medium";
        if (pitch < 72) return "high";
        return "superhigh";
    }

    private static int sampleRoot(int pitch) {
        if (pitch < 36) return 30;
        if (pitch < 48) return 42;
        if (pitch < 60) return 54;
        if (pitch < 72) return 66;
        return 78;
    }

    private record Key(ServerLevel level, StudioTarget target) {}
    private record Note(int tick, int pitch, int velocity, String register) {}
    private static final class Playback {
        private final int tempoMicrosPerQuarter;
        private final List<Note> notes;
        private long elapsedMicros;
        private int next;
        private float volume;
        private Playback(int tempoMicrosPerQuarter, List<Note> notes, float volume) {
            this.tempoMicrosPerQuarter = tempoMicrosPerQuarter;
            this.notes = notes;
            this.volume = volume;
        }
    }
}
