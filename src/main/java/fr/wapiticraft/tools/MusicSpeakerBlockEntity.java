package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Server-authoritative MIDI playback anchored to the speaker's position. */
public final class MusicSpeakerBlockEntity extends BlockEntity {
    public static final int MAX_SCHEDULED_NOTES = 20_000;
    private static final long MICROS_PER_SERVER_TICK = 50_000L;
    private static final String SOUNDS_OF_STEAM_NAMESPACE = "pipeorgans";

    private List<ScheduledNote> sequence = List.of();
    private int nextNote;
    private int tempoMicrosPerQuarter = 500_000;
    private long elapsedMicros;
    private boolean playing;
    private List<BlockPos> showOutputs = List.of();
    private long showDurationMicros;
    private float volume = 1.0F;

    public MusicSpeakerBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.MIDI_SPEAKER_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, MusicSpeakerBlockEntity speaker) {
        if (!speaker.playing || !(level instanceof ServerLevel serverLevel)) return;

        speaker.elapsedMicros += MICROS_PER_SERVER_TICK;
        long currentMidiTick = speaker.elapsedMicros * PianoRollDocument.TICKS_PER_QUARTER
            / speaker.tempoMicrosPerQuarter;
        while (speaker.nextNote < speaker.sequence.size()
            && speaker.sequence.get(speaker.nextNote).startTick() <= currentMidiTick) {
            speaker.play(serverLevel, speaker.sequence.get(speaker.nextNote++));
        }
        if (speaker.nextNote >= speaker.sequence.size() && speaker.elapsedMicros >= speaker.showDurationMicros) {
            speaker.playing = false;
            speaker.setChanged();
        }
    }

    public boolean start(PianoRollDocument document) {
        if (playing && !showOutputs.isEmpty()) return false;
        List<ScheduledNote> notes = new ArrayList<>();
        for (PianoRollDocument.Track track : document.tracks()) {
            String register = registerFor(track);
            for (PianoRollDocument.Note note : track.notes()) {
                notes.add(new ScheduledNote(note.startTick(), note.pitch(), note.velocity(), register));
                if (notes.size() > MAX_SCHEDULED_NOTES) return false;
            }
        }
        notes.sort(Comparator.comparingInt(ScheduledNote::startTick));
        if (notes.isEmpty()) return false;

        showOutputs = List.of();
        showDurationMicros = 0;
        sequence = List.copyOf(notes);
        nextNote = 0;
        tempoMicrosPerQuarter = document.tempoMicrosPerQuarter();
        elapsedMicros = 0;
        playing = true;
        setChanged();
        return true;
    }

    public boolean isPlaying() { return playing; }

    public boolean startShow(PianoRollDocument document, List<BlockPos> outputs, long durationMicros) {
        if (playing || outputs.isEmpty() || !start(document)) return false;
        showOutputs = List.copyOf(outputs);
        showDurationMicros = durationMicros;
        return true;
    }

    public void setVolume(float volume) {
        this.volume = Math.max(0.0F, Math.min(1.0F, volume));
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putFloat("Volume", volume);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Volume")) setVolume(tag.getFloat("Volume"));
    }

    public boolean stop() {
        boolean wasPlaying = playing;
        playing = false;
        sequence = List.of();
        nextNote = 0;
        elapsedMicros = 0;
        setChanged();
        return wasPlaying;
    }

    private void play(ServerLevel level, ScheduledNote note) {
        SoundEvent sound = resolveSound(note.register(), note.pitch());
        int sampleRoot = sampleRoot(note.pitch());
        float pitch = (float) Math.pow(2.0, (note.pitch() - sampleRoot) / 12.0);
        float noteVolume = this.volume * note.velocity() / 127.0F;
        if (showOutputs.isEmpty()) {
            level.playSound(null, worldPosition, sound, SoundSource.RECORDS, noteVolume, pitch);
            return;
        }
        for (var player : level.players()) {
            BlockPos nearest = null;
            double best = Double.POSITIVE_INFINITY;
            for (BlockPos output : showOutputs) {
                if (!level.hasChunkAt(output)
                        || !(level.getBlockEntity(output) instanceof MusicSpeakerBlockEntity)) continue;
                double distance = output.distToCenterSqr(player.position());
                if (distance < best) {
                    best = distance;
                    nearest = output;
                }
            }
            double range = sound.getRange(noteVolume);
            if (nearest != null && best <= range * range) {
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(
                        BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), SoundSource.RECORDS,
                        nearest.getX() + .5, nearest.getY() + .5, nearest.getZ() + .5,
                        noteVolume, pitch, level.random.nextLong()));
            }
        }
    }

    private static SoundEvent resolveSound(String register, int midiPitch) {
        String tier = sampleTier(midiPitch);
        String eventPath = register.replace('-', '_') + "_" + tier;
        ResourceLocation soundId = ResourceLocation.fromNamespaceAndPath(SOUNDS_OF_STEAM_NAMESPACE, eventPath);
        return BuiltInRegistries.SOUND_EVENT.getOptional(soundId)
            .orElse(SoundEvents.NOTE_BLOCK_HARP.value());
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

    private static String registerFor(PianoRollDocument.Track track) {
        if (SoundOfSteamInstrument.findById(track.soundOfSteamInstrument()).isPresent()) {
            return track.soundOfSteamInstrument();
        }
        return switch (track.program()) {
            case 40 -> "gamba";
            case 41 -> "viola";
            case 69 -> "english-horn";
            case 70 -> "bassoon";
            case 72 -> "piccolo";
            default -> SoundOfSteamInstrument.DEFAULT_REGISTER_ID;
        };
    }

    @Override
    public void setRemoved() {
        playing = false;
        sequence = List.of();
        super.setRemoved();
    }

    private record ScheduledNote(int startTick, int pitch, int velocity, String register) {}
}
