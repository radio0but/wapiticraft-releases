package fr.wapiticraft.tools.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;

import java.util.Objects;

/** Server-authoritative piano note lifecycle from a linked Wapiticraft master sequencer. */
public final class PianoNoteEvent extends Event {
    public enum Source { MASTER_SEQUENCER }

    private final ServerLevel level;
    private final BlockPos pianoPos;
    private final BlockPos computerPos;
    private final String voiceId;
    private final int pitchClass;
    private final boolean noteOn;
    private final int velocity;
    private final Source source;

    /** Maps any MIDI octave to the Toolkit's octave-independent keyboard key index. */
    public static int pitchClassForMidi(int midiPitch) {
        return Math.floorMod(midiPitch, 12);
    }

    public PianoNoteEvent(ServerLevel level, BlockPos pianoPos, BlockPos computerPos, String voiceId,
                          int pitchClass, boolean noteOn, int velocity) {
        this.level = Objects.requireNonNull(level, "level");
        this.pianoPos = Objects.requireNonNull(pianoPos, "pianoPos").immutable();
        this.computerPos = Objects.requireNonNull(computerPos, "computerPos").immutable();
        this.voiceId = Objects.requireNonNull(voiceId, "voiceId");
        if (voiceId.length() > 128 || pitchClass < 0 || pitchClass > 11
                || velocity < (noteOn ? 1 : 0) || velocity > 127 || (!noteOn && velocity != 0)) {
            throw new IllegalArgumentException("Invalid piano note event");
        }
        this.pitchClass = pitchClass;
        this.noteOn = noteOn;
        this.velocity = velocity;
        this.source = Source.MASTER_SEQUENCER;
    }

    public ServerLevel level() { return level; }
    public BlockPos pianoPos() { return pianoPos; }
    public BlockPos computerPos() { return computerPos; }
    public String voiceId() { return voiceId; }
    public int pitchClass() { return pitchClass; }
    public boolean noteOn() { return noteOn; }
    public int velocity() { return velocity; }
    public Source source() { return source; }
}
