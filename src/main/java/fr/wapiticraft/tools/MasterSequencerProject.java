package fr.wapiticraft.tools;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Immutable, 4/4 master arrangement. All positions and lengths use the piano roll's PPQ ticks. */
public record MasterSequencerProject(int tempoBpm, int bars, boolean loopEnabled,
                                     int loopStartTick, int loopEndTick, List<Track> tracks) {
    public static final int TICKS_PER_BAR = PianoRollDocument.TICKS_PER_BAR;
    public static final int MIN_TEMPO_BPM = PianoRollDocument.MIN_TEMPO_BPM;
    public static final int MAX_TEMPO_BPM = PianoRollDocument.MAX_TEMPO_BPM;
    /** Arrangement length is deliberately bounded for predictable imports and playback. */
    public static final int MAX_BARS = 12;
    public static final int MAX_TRACKS = 32;
    public static final int MAX_CLIPS = 512;
    public static final int MAX_DRUM_HITS_PER_CLIP = 4_096;
    public static final int MAX_NAME_LENGTH = 48;
    public static final int MAX_ID_LENGTH = 128;
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");

    public MasterSequencerProject {
        if (tempoBpm < MIN_TEMPO_BPM || tempoBpm > MAX_TEMPO_BPM)
            throw new IllegalArgumentException("Tempo must be between " + MIN_TEMPO_BPM + " and " + MAX_TEMPO_BPM + " BPM");
        if (bars < 1 || bars > MAX_BARS)
            throw new IllegalArgumentException("Bars must be between 1 and " + MAX_BARS);
        long projectTicks = (long) bars * TICKS_PER_BAR;
        if (loopStartTick < 0 || loopEndTick < 0 || loopStartTick > projectTicks || loopEndTick > projectTicks)
            throw new IllegalArgumentException("Loop range must fit within the project");
        if (loopEnabled && loopEndTick <= loopStartTick)
            throw new IllegalArgumentException("An enabled loop must have a non-empty range");

        tracks = List.copyOf(Objects.requireNonNull(tracks, "tracks"));
        if (tracks.size() > MAX_TRACKS) throw new IllegalArgumentException("Too many tracks");
        Set<String> ids = new HashSet<>();
        int clipCount = 0;
        for (Track track : tracks) {
            Objects.requireNonNull(track, "tracks cannot contain null");
            if (!ids.add(track.id())) throw new IllegalArgumentException("Track IDs must be unique");
            clipCount = Math.addExact(clipCount, track.clips().size());
            for (Clip clip : track.clips()) {
                if (!ids.add(clip.id())) throw new IllegalArgumentException("Track and clip IDs must be unique");
                if ((long) clip.startTick() + clip.durationTicks() > projectTicks)
                    throw new IllegalArgumentException("A clip extends past the end of the project");
                if (clip.drumPattern() != null && clip.durationTicks() != (long) clip.drumPattern().bars() * TICKS_PER_BAR)
                    throw new IllegalArgumentException("A drum clip duration must match its pattern length");
            }
        }
        if (clipCount > MAX_CLIPS) throw new IllegalArgumentException("Too many clips");
    }

    public static MasterSequencerProject empty() {
        return new MasterSequencerProject(120, 4, false, 0, 4 * TICKS_PER_BAR,
            List.of(new Track("track-1", "Piano", false, 100, List.of())));
    }

    public long lengthTicks() { return (long) bars * TICKS_PER_BAR; }

    public MasterSequencerProject withTempo(int value) {
        return new MasterSequencerProject(value, bars, loopEnabled, loopStartTick, loopEndTick, tracks);
    }

    public MasterSequencerProject withBars(int value) {
        if (value < 1 || value > MAX_BARS) throw new IllegalArgumentException("Bars must be between 1 and " + MAX_BARS);
        long newLength = (long) value * TICKS_PER_BAR;
        int newLoopStart = (int) Math.min(loopStartTick, newLength);
        // The UI exposes the arrangement length, but not custom loop in/out points. A loop
        // beginning at tick zero therefore spans the full arrangement and must follow bar edits.
        // Keeping the old loopEndTick here made playback wrap at the former length (often 2 bars)
        // even while the measure selector displayed the new project length.
        int newLoopEnd = loopStartTick == 0
            ? (int) newLength
            : (int) Math.min(loopEndTick, newLength);
        boolean newLoopEnabled = loopEnabled && newLoopEnd > newLoopStart;
        List<Track> boundedTracks = tracks.stream().map(track -> new Track(track.id(), track.name(), track.muted(),
            track.volumePercent(), track.clips().stream().filter(clip -> clip.startTick() < newLength)
                .filter(clip -> clip.drumPattern() == null || newLength - clip.startTick() >= TICKS_PER_BAR)
                .map(clip -> truncateClip(clip, (int) (newLength - clip.startTick()))).toList())).toList();
        return new MasterSequencerProject(tempoBpm, value, newLoopEnabled, newLoopStart, newLoopEnd, boundedTracks);
    }

    private static Clip truncateClip(Clip clip, int availableTicks) {
        int duration = Math.min(clip.durationTicks(), availableTicks);
        if (clip.drumPattern() == null) return new Clip(clip.id(), clip.type(), clip.sourceId(), clip.startTick(), duration,
            null, clip.notePreview(), clip.waveformPreview(), clip.sourceOffsetTicks());
        int bars = Math.max(1, Math.min(clip.drumPattern().bars(), duration / TICKS_PER_BAR));
        DrumRollDocument pattern = clip.drumPattern().withBars(bars);
        return Clip.drum(clip.id(), clip.sourceId(), clip.startTick(), pattern);
    }

    public MasterSequencerProject withLoopEnabled(boolean value) {
        return new MasterSequencerProject(tempoBpm, bars, value, loopStartTick, loopEndTick, tracks);
    }

    public MasterSequencerProject withLoopRange(int startTick, int endTick) {
        return new MasterSequencerProject(tempoBpm, bars, loopEnabled, startTick, endTick, tracks);
    }

    public MasterSequencerProject withTracks(List<Track> value) {
        return new MasterSequencerProject(tempoBpm, bars, loopEnabled, loopStartTick, loopEndTick, value);
    }

    public enum ClipType { MIDI, DRUM, AUDIO }

    /** A mixer lane. Volume is an integer percentage so it is stable across UI and saves. */
    public record Track(String id, String name, boolean muted, int volumePercent, List<Clip> clips) {
        public Track {
            id = requireId(id, "track ID");
            name = requireName(name);
            if (volumePercent < 0 || volumePercent > 100) throw new IllegalArgumentException("Track volume must be 0–100");
            clips = List.copyOf(Objects.requireNonNull(clips, "clips"));
        }

        public Track withName(String value) { return new Track(id, value, muted, volumePercent, clips); }
        public Track withMuted(boolean value) { return new Track(id, name, value, volumePercent, clips); }
        public Track withVolume(int value) { return new Track(id, name, muted, value, clips); }
        public Track withClips(List<Clip> value) { return new Track(id, name, muted, volumePercent, value); }
    }

    /** sourceId is an application asset ID (never an arbitrary filesystem path). Drum clips snapshot their pattern. */
    public record Clip(String id, ClipType type, String sourceId, int startTick, int durationTicks,
                       DrumRollDocument drumPattern, List<PreviewNote> notePreview,
                       List<WaveformPoint> waveformPreview, int sourceOffsetTicks) {
        public Clip {
            id = requireId(id, "clip ID");
            type = Objects.requireNonNull(type, "type");
            sourceId = requireId(sourceId, "clip source ID");
            if (startTick < 0) throw new IllegalArgumentException("Clip start tick cannot be negative");
            if (durationTicks < 1) throw new IllegalArgumentException("Clip duration must be positive");
            if (sourceOffsetTicks < 0) throw new IllegalArgumentException("Clip source offset cannot be negative");
            if ((type == ClipType.DRUM) != (drumPattern != null))
                throw new IllegalArgumentException("Only drum clips carry an embedded drum pattern");
            if (drumPattern != null && drumPattern.hits().size() > MAX_DRUM_HITS_PER_CLIP)
                throw new IllegalArgumentException("Too many hits in drum clip");
            notePreview = List.copyOf(Objects.requireNonNullElse(notePreview, List.of()));
            waveformPreview = List.copyOf(Objects.requireNonNullElse(waveformPreview, List.of()));
            if (notePreview.size() > 64 || waveformPreview.size() > 128)
                throw new IllegalArgumentException("Clip preview exceeds its size limit");
            if (type != ClipType.MIDI && !notePreview.isEmpty())
                throw new IllegalArgumentException("Only MIDI clips may carry note previews");
            if (type != ClipType.AUDIO && !waveformPreview.isEmpty())
                throw new IllegalArgumentException("Only audio clips may carry waveform previews");
        }

        public Clip(String id, ClipType type, String sourceId, int startTick, int durationTicks,
                    DrumRollDocument drumPattern) {
            this(id, type, sourceId, startTick, durationTicks, drumPattern, List.of(), List.of(), 0);
        }

        public Clip(String id, ClipType type, String sourceId, int startTick, int durationTicks,
                    DrumRollDocument drumPattern, List<PreviewNote> notePreview,
                    List<WaveformPoint> waveformPreview) {
            this(id, type, sourceId, startTick, durationTicks, drumPattern, notePreview, waveformPreview, 0);
        }

        public static Clip midi(String id, String assetId, int startTick, int durationTicks) {
            return new Clip(id, ClipType.MIDI, assetId, startTick, durationTicks, null);
        }

        public static Clip midi(String id, String assetId, int startTick, int durationTicks,
                                List<PreviewNote> notes) {
            return new Clip(id, ClipType.MIDI, assetId, startTick, durationTicks, null, notes, List.of());
        }

        public static Clip audio(String id, String recordingId, int startTick, int durationTicks) {
            return new Clip(id, ClipType.AUDIO, recordingId, startTick, durationTicks, null);
        }

        public static Clip audio(String id, String recordingId, int startTick, int durationTicks,
                                 List<WaveformPoint> waveform) {
            return new Clip(id, ClipType.AUDIO, recordingId, startTick, durationTicks, null, List.of(), waveform);
        }

        public static Clip drum(String id, String patternId, int startTick, DrumRollDocument pattern) {
            Objects.requireNonNull(pattern, "pattern");
            return new Clip(id, ClipType.DRUM, patternId, startTick,
                Math.multiplyExact(pattern.bars(), TICKS_PER_BAR), pattern, List.of(), List.of(), 0);
        }
    }

    /** Compact clip-local preview metadata, independent from the playable asset. */
    public record PreviewNote(int startTick, int durationTicks, int pitch, int velocity) {
        public PreviewNote {
            if (startTick < 0 || durationTicks < 1 || pitch < 0 || pitch > 127 || velocity < 1 || velocity > 127)
                throw new IllegalArgumentException("Invalid MIDI preview note");
        }
    }

    /** Audio peak values normalized to the signed 8-bit range for a compact waveform display. */
    public record WaveformPoint(int minimum, int maximum) {
        public WaveformPoint {
            if (minimum < -127 || minimum > 127 || maximum < -127 || maximum > 127 || minimum > maximum)
                throw new IllegalArgumentException("Invalid waveform preview point");
        }
    }

    private static String requireId(String value, String label) {
        Objects.requireNonNull(value, label);
        if (value.length() > MAX_ID_LENGTH || !SAFE_ID.matcher(value).matches())
            throw new IllegalArgumentException(label + " must be a short, path-free asset identifier");
        return value;
    }

    private static String requireName(String value) {
        String name = Objects.requireNonNullElse(value, "").trim();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH)
            throw new IllegalArgumentException("Track name must contain 1–" + MAX_NAME_LENGTH + " characters");
        return name;
    }
}
