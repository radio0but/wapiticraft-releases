package fr.wapiticraft.tools;

import java.util.List;
import java.util.Objects;

/** Immutable multi-track song data for the Wapiticraft piano roll. Bars use a 4/4 meter. */
public record PianoRollDocument(int tempoBpm, int bars, int tempoMicrosPerQuarter, List<Track> tracks) {
    public static final int TICKS_PER_QUARTER = 480;
    public static final int TICKS_PER_BAR = TICKS_PER_QUARTER * 4;
    public static final int MIN_TEMPO_BPM = 20;
    public static final int MAX_TEMPO_BPM = 300;
    public static final int MAX_BARS = 1024;
    public static final int MAX_TRACKS = 16;

    public PianoRollDocument {
        if (tempoBpm < MIN_TEMPO_BPM || tempoBpm > MAX_TEMPO_BPM) {
            throw new IllegalArgumentException("Tempo must be between " + MIN_TEMPO_BPM + " and " + MAX_TEMPO_BPM + " BPM");
        }
        if (tempoMicrosPerQuarter <= 0 || tempoMicrosPerQuarter > 0xFFFFFF) {
            throw new IllegalArgumentException("MIDI tempo must be a positive 24-bit microseconds-per-quarter value");
        }
        if (bars < 1 || bars > MAX_BARS) {
            throw new IllegalArgumentException("Bars must be between 1 and " + MAX_BARS);
        }
        tracks = List.copyOf(Objects.requireNonNull(tracks, "tracks"));
        if (tracks.isEmpty() || tracks.size() > MAX_TRACKS) {
            throw new IllegalArgumentException("A MIDI composition must contain between 1 and 16 tracks");
        }
        long songLengthTicks = (long) bars * TICKS_PER_BAR;
        for (Track track : tracks) {
            Objects.requireNonNull(track, "tracks cannot contain null");
            for (Note note : track.notes()) {
                if ((long) note.startTick() + note.durationTicks() > songLengthTicks) {
                    throw new IllegalArgumentException("A note extends past the end of the document");
                }
            }
        }
    }

    public static PianoRollDocument empty() {
        return new PianoRollDocument(120, 4, 500_000, List.of(new Track("Piano", 0, 0,
            SoundOfSteamInstrument.DEFAULT_REGISTER_ID, List.of())));
    }

    /** One editable MIDI channel/track. Program is the standard General MIDI patch, 0-127. */
    public record Track(String name, int channel, int program, String soundOfSteamInstrument, List<Note> notes) {
        public Track {
            name = Objects.requireNonNullElse(name, "Piste").trim();
            if (name.isEmpty()) name = "Piste";
            if (channel < 0 || channel > 15) throw new IllegalArgumentException("MIDI channel must be between 0 and 15");
            if (program < 0 || program > 127) throw new IllegalArgumentException("MIDI program must be between 0 and 127");
            soundOfSteamInstrument = Objects.requireNonNullElse(soundOfSteamInstrument, "");
            notes = List.copyOf(Objects.requireNonNull(notes, "notes"));
        }

        public Track withNotes(List<Note> replacement) {
            return new Track(name, channel, program, soundOfSteamInstrument, replacement);
        }

        public Track withInstrument(String id, int replacementProgram) {
            return new Track(name, channel, replacementProgram, id, notes);
        }
    }

    /** One pitched MIDI note. Start and duration are measured in PPQ ticks. */
    public record Note(int pitch, int startTick, int durationTicks, int velocity) {
        public Note {
            if (pitch < 0 || pitch > 127) throw new IllegalArgumentException("MIDI pitch must be between 0 and 127");
            if (startTick < 0) throw new IllegalArgumentException("Note start tick cannot be negative");
            if (durationTicks < 1) throw new IllegalArgumentException("Note duration must be at least one tick");
            if (velocity < 1 || velocity > 127) throw new IllegalArgumentException("MIDI velocity must be between 1 and 127");
        }
    }
}
