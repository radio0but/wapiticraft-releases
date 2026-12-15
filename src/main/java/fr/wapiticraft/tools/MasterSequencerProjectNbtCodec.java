package fr.wapiticraft.tools;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/** Versioned, bounded NBT codec for persisting a master project in a future computer block entity. */
public final class MasterSequencerProjectNbtCodec {
    private static final int FORMAT_VERSION = 1;

    private MasterSequencerProjectNbtCodec() {}

    public static CompoundTag encode(MasterSequencerProject project) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Format", FORMAT_VERSION);
        tag.putInt("Tempo", project.tempoBpm());
        tag.putInt("Bars", project.bars());
        tag.putBoolean("Loop", project.loopEnabled());
        tag.putInt("LoopStart", project.loopStartTick());
        tag.putInt("LoopEnd", project.loopEndTick());
        ListTag tracks = new ListTag();
        for (MasterSequencerProject.Track track : project.tracks()) {
            CompoundTag encodedTrack = new CompoundTag();
            encodedTrack.putString("Id", track.id());
            encodedTrack.putString("Name", track.name());
            encodedTrack.putBoolean("Muted", track.muted());
            encodedTrack.putInt("Volume", track.volumePercent());
            ListTag clips = new ListTag();
            for (MasterSequencerProject.Clip clip : track.clips()) clips.add(encodeClip(clip));
            encodedTrack.put("Clips", clips);
            tracks.add(encodedTrack);
        }
        tag.put("Tracks", tracks);
        return tag;
    }

    public static MasterSequencerProject decode(CompoundTag tag) {
        if (tag == null) throw new IllegalArgumentException("Project NBT is required");
        if (tag.getInt("Format") != FORMAT_VERSION) throw new IllegalArgumentException("Unsupported master project NBT version");
        ListTag encodedTracks = requireList(tag, "Tracks", MasterSequencerProject.MAX_TRACKS);
        List<MasterSequencerProject.Track> tracks = new ArrayList<>(encodedTracks.size());
        int totalClips = 0;
        for (int i = 0; i < encodedTracks.size(); i++) {
            CompoundTag encodedTrack = encodedTracks.getCompound(i);
            ListTag encodedClips = requireList(encodedTrack, "Clips", MasterSequencerProject.MAX_CLIPS);
            totalClips = Math.addExact(totalClips, encodedClips.size());
            if (totalClips > MasterSequencerProject.MAX_CLIPS) throw new IllegalArgumentException("Too many project clips");
            List<MasterSequencerProject.Clip> clips = new ArrayList<>(encodedClips.size());
            for (int j = 0; j < encodedClips.size(); j++) clips.add(decodeClip(encodedClips.getCompound(j)));
            tracks.add(new MasterSequencerProject.Track(encodedTrack.getString("Id"), encodedTrack.getString("Name"),
                encodedTrack.getBoolean("Muted"), encodedTrack.getInt("Volume"), clips));
        }
        int storedBars = tag.getInt("Bars");
        if (storedBars < 1 || storedBars > PianoRollDocument.MAX_BARS)
            throw new IllegalArgumentException("Invalid stored project length");
        int effectiveBars = Math.min(storedBars, MasterSequencerProject.MAX_BARS);
        int effectiveTicks = effectiveBars * MasterSequencerProject.TICKS_PER_BAR;
        List<MasterSequencerProject.Track> boundedTracks = new ArrayList<>(tracks.size());
        for (MasterSequencerProject.Track track : tracks) {
            List<MasterSequencerProject.Clip> boundedClips = new ArrayList<>();
            for (MasterSequencerProject.Clip clip : track.clips()) {
                if (clip.startTick() >= effectiveTicks) continue;
                int available = effectiveTicks - clip.startTick();
                if (clip.drumPattern() != null) {
                    int bars = Math.min(clip.drumPattern().bars(), available / MasterSequencerProject.TICKS_PER_BAR);
                    if (bars < 1) continue;
                    boundedClips.add(MasterSequencerProject.Clip.drum(clip.id(), clip.sourceId(), clip.startTick(),
                        clip.drumPattern().withBars(bars)));
                } else {
                    int duration = Math.min(clip.durationTicks(), available);
                    boundedClips.add(new MasterSequencerProject.Clip(clip.id(), clip.type(), clip.sourceId(),
                        clip.startTick(), duration, null, clip.notePreview(), clip.waveformPreview(), clip.sourceOffsetTicks()));
                }
            }
            boundedTracks.add(track.withClips(boundedClips));
        }
        int loopStart = Math.min(tag.getInt("LoopStart"), effectiveTicks);
        int loopEnd = Math.min(tag.getInt("LoopEnd"), effectiveTicks);
        boolean loop = tag.getBoolean("Loop") && loopEnd > loopStart;
        return new MasterSequencerProject(tag.getInt("Tempo"), effectiveBars, loop, loopStart, loopEnd, boundedTracks);
    }

    private static CompoundTag encodeClip(MasterSequencerProject.Clip clip) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", clip.id());
        tag.putString("Type", clip.type().name());
        tag.putString("Source", clip.sourceId());
        tag.putInt("Start", clip.startTick());
        tag.putInt("Duration", clip.durationTicks());
        tag.putInt("SourceOffset", clip.sourceOffsetTicks());
        if (!clip.notePreview().isEmpty()) {
            long[] notes = new long[clip.notePreview().size()];
            int noteIndex = 0;
            for (MasterSequencerProject.PreviewNote note : clip.notePreview()) {
                notes[noteIndex++] = (note.startTick() & 0x7FFFL)
                    | ((long) (note.durationTicks() & 0x7FFFL) << 15)
                    | ((long) (note.pitch() & 0x7F) << 30)
                    | ((long) (note.velocity() & 0x7F) << 37);
            }
            tag.putLongArray("NotePreview", notes);
        }
        if (!clip.waveformPreview().isEmpty()) {
            byte[] waveform = new byte[clip.waveformPreview().size() * 2];
            int pointIndex = 0;
            for (MasterSequencerProject.WaveformPoint point : clip.waveformPreview()) {
                waveform[pointIndex++] = (byte) point.minimum();
                waveform[pointIndex++] = (byte) point.maximum();
            }
            tag.putByteArray("WaveformPreview", waveform);
        }
        if (clip.drumPattern() != null) {
            DrumRollDocument pattern = clip.drumPattern();
            tag.putInt("DrumTempo", pattern.tempoBpm());
            tag.putInt("DrumBars", pattern.bars());
            ListTag hits = new ListTag();
            for (DrumRollDocument.Hit hit : pattern.hits()) {
                CompoundTag encodedHit = new CompoundTag();
                encodedHit.putInt("Bar", hit.bar());
                encodedHit.putInt("Step", hit.step());
                encodedHit.putInt("Drum", hit.drumIndex());
                encodedHit.putInt("Velocity", hit.velocity());
                hits.add(encodedHit);
            }
            tag.put("Hits", hits);
        }
        return tag;
    }

    private static MasterSequencerProject.Clip decodeClip(CompoundTag tag) {
        MasterSequencerProject.ClipType type;
        try {
            type = MasterSequencerProject.ClipType.valueOf(tag.getString("Type"));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unknown project clip type", exception);
        }
        DrumRollDocument pattern = null;
        if (type == MasterSequencerProject.ClipType.DRUM) {
            ListTag encodedHits = requireList(tag, "Hits", MasterSequencerProject.MAX_DRUM_HITS_PER_CLIP);
            List<DrumRollDocument.Hit> hits = new ArrayList<>(encodedHits.size());
            for (int i = 0; i < encodedHits.size(); i++) {
                CompoundTag hit = encodedHits.getCompound(i);
                hits.add(new DrumRollDocument.Hit(hit.getInt("Bar"), hit.getInt("Step"), hit.getInt("Drum"), hit.getInt("Velocity")));
            }
            pattern = new DrumRollDocument(tag.getInt("DrumTempo"), tag.getInt("DrumBars"), hits);
        } else if (tag.contains("Hits", Tag.TAG_LIST)) {
            throw new IllegalArgumentException("Only drum clips may contain a hit list");
        }
        List<MasterSequencerProject.PreviewNote> notes = new ArrayList<>();
        if (tag.contains("NotePreview", Tag.TAG_LONG_ARRAY)) {
            long[] encodedNotes = tag.getLongArray("NotePreview");
            if (encodedNotes.length > 64) throw new IllegalArgumentException("MIDI preview exceeds its size limit");
            for (long note : encodedNotes) {
                notes.add(new MasterSequencerProject.PreviewNote((int) (note & 0x7FFFL),
                    (int) ((note >>> 15) & 0x7FFFL), (int) ((note >>> 30) & 0x7F),
                    (int) ((note >>> 37) & 0x7F)));
            }
        }
        List<MasterSequencerProject.WaveformPoint> waveform = new ArrayList<>();
        if (tag.contains("WaveformPreview", Tag.TAG_BYTE_ARRAY)) {
            byte[] encodedWaveform = tag.getByteArray("WaveformPreview");
            if (encodedWaveform.length > 256 || encodedWaveform.length % 2 != 0)
                throw new IllegalArgumentException("Waveform preview exceeds its size limit");
            for (int i = 0; i < encodedWaveform.length; i += 2) {
                waveform.add(new MasterSequencerProject.WaveformPoint(encodedWaveform[i], encodedWaveform[i + 1]));
            }
        } else if (tag.contains("WaveformPreview", Tag.TAG_LIST)) {
            ListTag encodedWaveform = requireList(tag, "WaveformPreview", 128);
            for (int i = 0; i < encodedWaveform.size(); i++) {
                CompoundTag point = encodedWaveform.getCompound(i);
                waveform.add(new MasterSequencerProject.WaveformPoint(point.getInt("Min"), point.getInt("Max")));
            }
        }
        return new MasterSequencerProject.Clip(tag.getString("Id"), type, tag.getString("Source"),
            tag.getInt("Start"), tag.getInt("Duration"), pattern, notes, waveform,
            Math.max(0, tag.getInt("SourceOffset")));
    }

    private static ListTag requireList(CompoundTag parent, String key, int maximumSize) {
        if (!parent.contains(key, Tag.TAG_LIST)) throw new IllegalArgumentException("Missing project list: " + key);
        ListTag raw = (ListTag) parent.get(key);
        if (!raw.isEmpty() && raw.getElementType() != Tag.TAG_COMPOUND)
            throw new IllegalArgumentException("Project list must contain compounds: " + key);
        ListTag list = parent.getList(key, Tag.TAG_COMPOUND);
        if (list.size() > maximumSize) throw new IllegalArgumentException("Project list exceeds limit: " + key);
        return list;
    }
}
