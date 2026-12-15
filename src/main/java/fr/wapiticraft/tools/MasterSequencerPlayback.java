package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.common.NeoForge;
import fr.wapiticraft.tools.api.PianoNoteEvent;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MidiFileFormat;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Server-side playback engine for the master sequencer terminal. */
public final class MasterSequencerPlayback {
    public static final int MAX_SCHEDULED_EVENTS = MusicSpeakerBlockEntity.MAX_SCHEDULED_NOTES;
    public static final int MAX_PENDING_EVENTS = 4_096;
    public static final int MAX_SOUNDS_PER_SERVER_TICK = 64;
    public static final int MAX_CONCURRENT_AUDIO_CLIPS = 8;
    private static final long AUDIO_FRAME_NANOS = 20_000_000L;
    private static final int MAX_AUDIO_FRAMES_PER_SERVER_TICK = 8;
    private static final int DRUM_MAT_RESCAN_TICKS = 20;
    private static final String SOUNDS_OF_STEAM_NAMESPACE = "pipeorgans";

    private final ServerLevel level;
    private final StudioTarget target;
    private final BlockPos terminalPos;
    private final WapitiComputerBlockEntity terminal;
    private final MasterSequencerTransport transport;
    private final ArrayDeque<ScheduledEvent> pendingEvents = new ArrayDeque<>();
    private final Map<String, BlockPos> activeMidiVoices = new HashMap<>();
    private final Set<BlockPos> midiVoiceOutputPositions = new java.util.HashSet<>();
    private final Map<String, ActivePianoKey> activePianoKeys = new HashMap<>();
    private final Map<StudioTarget, int[]> mobilePianoKeyCounts = new HashMap<>();
    private final Map<String, AudioClipStream> audioStreams = new HashMap<>();
    private Map<String, AudioClipInfo> audioClipInfos = Map.of();
    private List<ScheduledEvent> events = List.of();
    private Map<Integer, StudioTarget> drumMatByLane = Map.of();
    private int ticksUntilDrumMatScan;
    private boolean active;
    private boolean overflowReported;
    private int playheadPacketsUntilUpdate;
    private long audioFrameRemainderNanos;
    private StudioTarget speakerTarget;

    public MasterSequencerPlayback(ServerLevel level, BlockPos terminalPos,
                                   WapitiComputerBlockEntity terminal) {
        this(level, StudioTarget.world(terminalPos), terminal);
    }

    /** Creates a playback engine for a stationary or Create-contraption terminal. */
    public MasterSequencerPlayback(ServerLevel level, StudioTarget target,
                                   WapitiComputerBlockEntity terminal) {
        this.level = Objects.requireNonNull(level, "level");
        this.target = Objects.requireNonNull(target, "target");
        this.terminalPos = target.position().immutable();
        this.terminal = Objects.requireNonNull(terminal, "terminal");
        this.transport = new MasterSequencerTransport(terminal.getProject());
    }

    private BlockPos worldPosition(StudioTarget addressed) {
        if (!addressed.isContraption()) return addressed.position();
        if (!(level.getEntity(addressed.contraptionId()) instanceof com.simibubi.create.content.contraptions.AbstractContraptionEntity moving))
            return addressed.position();
        Vec3 center = moving.toGlobalVector(Vec3.atCenterOf(addressed.position()), 1.0F);
        return BlockPos.containing(center);
    }

    private List<StudioTarget> connectedTargets(FrequencyNetwork.Capability capability) {
        return FrequencyNetwork.findConnected(level, target, capability);
    }

    private List<BlockPos> connectedWorldPositions(FrequencyNetwork.Capability capability) {
        return connectedTargets(capability).stream().map(this::worldPosition).toList();
    }

    private StudioTarget outputTarget() { return speakerTarget == null ? target : speakerTarget; }

    /** Starts from the current transport position, returning an explicit failure when no playable content exists. */
    public OperationResult start() {
        if (active) return new OperationResult(Status.ALREADY_PLAYING, "Le séquenceur joue déjà.");
        MasterSequencerProject project = terminal.getProject();
        BuildResult built = buildSchedule(project);
        if (built.failure() != null) {
            return built.failure();
        }
        if (built.events().isEmpty()) {
            return new OperationResult(Status.NO_CONTENT,
                "Le projet ne contient aucun clip jouable.");
        }

        stopActiveMidiVoices();
        events = built.events();
        audioClipInfos = audioClipInfos(events);
        transport.setProject(project);
        transport.start();
        audioFrameRemainderNanos = 0L;
        pendingEvents.clear();
        overflowReported = false;
        active = true;
        scanNearbyDrumMats();
        broadcastPlayhead(transport.playheadTick(), true);
        refreshSpeakerPosition();
        return OperationResult.success(Status.STARTED, "Lecture du séquenceur démarrée.");
    }

    /** Stops playback immediately, discards queued catch-up events, and clears terminal redstone output. */
    public OperationResult stop() {
        boolean wasActive = active;
        active = false;
        transport.stop();
        pendingEvents.clear();
        events = List.of();
        audioClipInfos = Map.of();
        audioFrameRemainderNanos = 0L;
        if (!audioStreams.isEmpty()) broadcastAudioStop();
        closeAudioStreams();
        stopActiveMidiVoices();
        broadcastPlayhead(transport.playheadTick(), false);
        speakerTarget = null;
        return OperationResult.success(Status.STOPPED, wasActive ? "Lecture arrêtée." : "Le séquenceur était déjà arrêté.");
    }

    /** Advances one nominal Minecraft server tick (50 ms). */
    public TickResult tick() {
        return tick(MasterSequencerTransport.SERVER_TICK_NANOS);
    }

    /** Advances using measured elapsed time, allowing delayed ticks to catch up without an unbounded sound burst. */
    public TickResult tick(long elapsedNanos) {
        if (!active) return new TickResult(null, 0, 0, false);
        MasterSequencerTransport.TickResult clock = transport.advanceElapsedNanos(elapsedNanos);
        if (clock.loopsCrossed() > 0) stopActiveMidiVoices();
        if (--ticksUntilDrumMatScan <= 0) scanNearbyDrumMats();
        if (level.getGameTime() % 20L == 0L) refreshSpeakerPosition();
        enqueueCrossedEvents(clock.intervals());
        int played = drainPendingEvents();
        int audioFrames = mixAndBroadcastAudioFrames(elapsedNanos);
        if (--playheadPacketsUntilUpdate <= 0) {
            broadcastPlayhead(clock.playheadEndTick(), clock.playing());
            playheadPacketsUntilUpdate = 2;
        }
        boolean dropped = queueOverflowThisTick;
        queueOverflowThisTick = false;

        if (!clock.playing() && pendingEvents.isEmpty()) {
            active = false;
            closeAudioStreams();
            broadcastAudioStop();
            stopActiveMidiVoices();
            broadcastPlayhead(clock.playheadEndTick(), false);
            speakerTarget = null;
        }
        return new TickResult(clock, played + audioFrames, pendingEvents.size(), dropped);
    }

    /** Applies edits to the saved project and preserves the transport cursor when possible. */
    public OperationResult updateProject(MasterSequencerProject replacement) {
        MasterSequencerProject project = Objects.requireNonNull(replacement, "replacement");
        terminal.setProject(project);
        transport.setProject(project);
        if (!active) return OperationResult.success(Status.UPDATED, "Projet mis à jour.");

        BuildResult built = buildSchedule(project);
        if (built.failure() != null || built.events().isEmpty()) {
            OperationResult failure = built.failure() != null ? built.failure()
                : new OperationResult(Status.NO_CONTENT, "Le projet ne contient aucun clip jouable.");
            stop();
            return failure;
        }
        stopActiveMidiVoices();
        events = built.events();
        Map<String, AudioClipInfo> previousAudioClipInfos = audioClipInfos;
        Map<String, AudioClipInfo> replacementInfos = audioClipInfos(events);
        boolean[] removedAudioStreamFlag = {false};
        audioStreams.entrySet().removeIf(entry -> {
            AudioClipInfo replacementInfo = replacementInfos.get(entry.getKey());
            if (replacementInfo != null && replacementInfo.equals(entry.getValue().info)) return false;
            entry.getValue().close();
            removedAudioStreamFlag[0] = true;
            return true;
        });
        audioClipInfos = replacementInfos;
        if (removedAudioStreamFlag[0]) broadcastAudioStop();
        audioStreams.forEach((clipId, stream) -> stream.volumePercent = replacementInfos.get(clipId).volumePercent());
        for (var entry : replacementInfos.entrySet()) {
            if (audioStreams.containsKey(entry.getKey()) || entry.getValue().equals(previousAudioClipInfos.get(entry.getKey()))) continue;
            AudioClipInfo info = entry.getValue();
            int cursor = transport.playheadTick();
            if (cursor < info.startTick() || cursor >= info.endTick()) continue;
            try {
                Path path = MasterSequencerAudioUploadService.findAssetPath(level.getServer(), info.sourceId())
                    .orElseThrow(() -> new IOException("Enregistrement WAV absent du monde"));
                AudioClipStream stream = AudioClipStream.open(path, info.volumePercent(), info);
                long ticksIntoClip = cursor - (long) info.startTick();
                long sourceTicks = info.sourceOffsetTicks() + ticksIntoClip;
                long framesIntoClip = sourceTicks * 60L * 50L
                    / ((long) project.tempoBpm() * PianoRollDocument.TICKS_PER_QUARTER);
                if (!stream.discardFrames((int) Math.min(Integer.MAX_VALUE, framesIntoClip))) {
                    stream.close();
                    continue;
                }
                audioStreams.put(entry.getKey(), stream);
            } catch (IOException | UnsupportedAudioFileException | IllegalArgumentException exception) {
                WapiticraftTools.LOGGER.warn("Impossible de repositionner le clip WAV {} à {}: {}",
                    info.sourceId(), terminalPos, safeMessage(exception));
            }
        }
        pendingEvents.clear();
        overflowReported = false;
        scanNearbyDrumMats();
        return OperationResult.success(Status.UPDATED, "Projet mis à jour.");
    }

    private static Map<String, AudioClipInfo> audioClipInfos(List<ScheduledEvent> schedule) {
        Map<String, AudioClipInfo> result = new HashMap<>();
        for (ScheduledEvent event : schedule) {
            if (event.type() == EventType.AUDIO) {
                result.put(event.clipId(), new AudioClipInfo(event.sourceId(), event.tick(), event.clipEndTick(),
                    event.trackVolume(), event.sourceOffsetTicks()));
            }
        }
        return Map.copyOf(result);
    }

    public boolean isPlaying() { return active; }
    public MasterSequencerTransport transport() { return transport; }

    private BuildResult buildSchedule(MasterSequencerProject project) {
        List<ScheduledEvent> result = new ArrayList<>();
        Map<String, PianoRollDocument> midiCache = new HashMap<>();
        boolean ignoredAudio = false;

        for (MasterSequencerProject.Track track : project.tracks()) {
            if (track.muted() || track.volumePercent() == 0) continue;
            for (MasterSequencerProject.Clip clip : track.clips()) {
                switch (clip.type()) {
                    case AUDIO -> {
                        Path path = MasterSequencerAudioUploadService.findAssetPath(level.getServer(), clip.sourceId())
                            .orElse(null);
                        if (path == null) return BuildResult.failure(new OperationResult(Status.AUDIO_ASSET_MISSING,
                            "Enregistrement audio introuvable : " + clip.sourceId()));
                        try (AudioClipStream ignored = AudioClipStream.open(path, track.volumePercent())) {
                            int endTick = Math.min((int) project.lengthTicks(),
                                Math.addExact(clip.startTick(), clip.durationTicks()));
                            if (project.loopEnabled() && clip.startTick() < project.loopEndTick()) {
                                endTick = Math.min(endTick, project.loopEndTick());
                            }
                            result.add(ScheduledEvent.audio(clip.startTick(), clip.id(), clip.sourceId(),
                                track.volumePercent(), endTick, clip.sourceOffsetTicks()));
                            result.add(ScheduledEvent.audioEnd(Math.max(clip.startTick(), endTick - 1), clip.id()));
                        } catch (IOException | UnsupportedAudioFileException | IllegalArgumentException exception) {
                            return BuildResult.failure(new OperationResult(Status.INVALID_AUDIO,
                                "WAV illisible ou non convertible en PCM 48 kHz : " + safeMessage(exception)));
                        }
                    }
                    case MIDI -> {
                        PianoRollDocument midi = midiCache.get(clip.sourceId());
                        if (midi == null) {
                            byte[] bytes = terminal.getMidiAsset(clip.sourceId());
                            if (bytes == null) return BuildResult.failure(new OperationResult(Status.MIDI_ASSET_MISSING,
                                "Source MIDI introuvable : " + clip.sourceId()));
                            try {
                                ByteArrayInputStream formatInput = new ByteArrayInputStream(bytes);
                                MidiFileFormat format = MidiSystem.getMidiFileFormat(formatInput);
                                if (format.getType() != 0 && format.getType() != 1) {
                                    return BuildResult.failure(new OperationResult(Status.INVALID_MIDI,
                                        "Le fichier MIDI doit être de type 0 ou 1 : " + clip.sourceId()));
                                }
                                Sequence sequence = MidiSystem.getSequence(new ByteArrayInputStream(bytes));
                                midi = PianoRollMidi.fromSequence(sequence).document();
                                midiCache.put(clip.sourceId(), midi);
                            } catch (IOException | InvalidMidiDataException | RuntimeException exception) {
                                return BuildResult.failure(new OperationResult(Status.INVALID_MIDI,
                                    "Fichier MIDI invalide (« " + clip.sourceId() + " ») : " + safeMessage(exception)));
                            }
                        }
                        addMidiEvents(result, clip, track, midi, project);
                    }
                    case DRUM -> addDrumEvents(result, clip, track);
                }
                if (result.size() > MAX_SCHEDULED_EVENTS) {
                    return BuildResult.failure(new OperationResult(Status.EVENT_LIMIT,
                        "Le projet dépasse la limite de " + MAX_SCHEDULED_EVENTS + " événements jouables."));
                }
            }
        }
        result.sort(Comparator.comparingInt(ScheduledEvent::tick));
        return new BuildResult(List.copyOf(result), ignoredAudio, null);
    }

    private static void addMidiEvents(List<ScheduledEvent> events, MasterSequencerProject.Clip clip,
                                      MasterSequencerProject.Track masterTrack, PianoRollDocument document,
                                      MasterSequencerProject project) {
        for (PianoRollDocument.Track midiTrack : document.tracks()) {
            String register = registerFor(midiTrack);
            for (int noteIndex = 0; noteIndex < midiTrack.notes().size(); noteIndex++) {
                PianoRollDocument.Note note = midiTrack.notes().get(noteIndex);
                int sourceStart = Math.max(note.startTick(), clip.sourceOffsetTicks());
                int sourceEnd = Math.min(note.startTick() + note.durationTicks(),
                    clip.sourceOffsetTicks() + clip.durationTicks());
                if (sourceEnd <= sourceStart) continue;
                int relativeStart = sourceStart - clip.sourceOffsetTicks();
                int relativeEnd = sourceEnd - clip.sourceOffsetTicks();
                int tick = Math.addExact(clip.startTick(), relativeStart);
                if (project.loopEnabled() && tick >= project.loopEndTick()) continue;
                if (midiTrack.channel() == 9) {
                    events.add(ScheduledEvent.midiDrum(tick, note.pitch(), note.velocity(), masterTrack.volumePercent()));
                } else {
                    String voiceId = clip.id() + ":" + midiTrack.channel() + ":" + noteIndex;
                    events.add(ScheduledEvent.midi(tick, note.pitch(), note.velocity(), register,
                        masterTrack.volumePercent(), voiceId));
                    long offOffset = relativeEnd;
                    if (project.loopEnabled() && tick + (offOffset - relativeStart) >= project.loopEndTick()) {
                        offOffset = Math.min(offOffset, Math.max((long) relativeStart + 1,
                            (long) project.loopEndTick() - clip.startTick() - 1));
                    }
                    int offTick = Math.addExact(clip.startTick(), Math.toIntExact(offOffset));
                    events.add(ScheduledEvent.midiOff(offTick, voiceId));
                }
                if (events.size() > MAX_SCHEDULED_EVENTS) return;
            }
        }
    }

    private static void addDrumEvents(List<ScheduledEvent> events, MasterSequencerProject.Clip clip,
                                      MasterSequencerProject.Track track) {
        DrumRollDocument pattern = clip.drumPattern();
        if (pattern == null) return;
        int ticksPerStep = PianoRollDocument.TICKS_PER_QUARTER / 4;
        for (DrumRollDocument.Hit hit : pattern.hits()) {
            int offset = hit.bar() * MasterSequencerProject.TICKS_PER_BAR + hit.step() * ticksPerStep;
            if (offset >= clip.durationTicks()) continue;
            events.add(ScheduledEvent.drum(clip.startTick() + offset, hit.drumIndex(), hit.velocity(),
                track.volumePercent()));
            if (events.size() > MAX_SCHEDULED_EVENTS) return;
        }
    }

    private void enqueueCrossedEvents(List<MasterSequencerTransport.TickInterval> intervals) {
        queueOverflowThisTick = false;
        outer:
        for (MasterSequencerTransport.TickInterval interval : intervals) {
            int first = lowerBound(interval.fromTickInclusive());
            int end = lowerBound(interval.toTickExclusive());
            if (first == end) continue;
            for (long repetition = 0; repetition < interval.repetitions(); repetition++) {
                for (int i = first; i < end; i++) {
                    if (pendingEvents.size() >= MAX_PENDING_EVENTS) {
                        queueOverflowThisTick = true;
                        if (!overflowReported) {
                            WapiticraftTools.LOGGER.warn("Master sequencer event backlog exceeded {} at {}; dropping excess events",
                                MAX_PENDING_EVENTS, terminalPos);
                            overflowReported = true;
                        }
                        break outer;
                    }
                    pendingEvents.addLast(events.get(i));
                }
            }
        }
    }

    private int lowerBound(int tick) {
        int low = 0;
        int high = events.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (events.get(middle).tick() < tick) low = middle + 1;
            else high = middle;
        }
        return low;
    }

    private int drainPendingEvents() {
        int played = 0;
        while (played < MAX_SOUNDS_PER_SERVER_TICK && !pendingEvents.isEmpty()) {
            ScheduledEvent event = pendingEvents.removeFirst();
            play(event);
            played++;
        }
        return played;
    }

    private void play(ScheduledEvent event) {
        if (event.type() == EventType.MIDI_OFF) {
            stopMidiVoice(event.voiceId());
            return;
        }
        if (event.type() == EventType.MIDI
            && connectedTargets(FrequencyNetwork.Capability.PIANO).isEmpty()) return;
        if ((event.type() == EventType.MIDI_DRUM || event.type() == EventType.DRUM)
            && connectedTargets(FrequencyNetwork.Capability.DRUM).isEmpty()) return;
        if (event.type() == EventType.AUDIO
            && connectedTargets(FrequencyNetwork.Capability.MICROPHONE).isEmpty()) return;
        float velocity = event.velocity() / 127.0F;
        float trackVolume = event.trackVolume() / 100.0F;
        if (event.type() == EventType.MIDI) {
            SoundEvent sound = resolveSound(event.register(), event.pitch());
            int sampleRoot = sampleRoot(event.pitch());
            float pitch = (float) Math.pow(2.0, (event.pitch() - sampleRoot) / 12.0);
            startMidiVoice(event.voiceId(), outputPosition(), sound, trackVolume * velocity, pitch, event.pitch(),
                event.velocity());
        } else if (event.type() == EventType.MIDI_DRUM) {
            for (int lane = 0; lane < DrumRollDocument.DRUMS.size(); lane++) {
                if (DrumRollDocument.DRUMS.get(lane).midiPitch() == event.pitch()) {
                    playDrumLane(lane, Math.round(event.velocity() * trackVolume));
                    break;
                }
            }
        } else if (event.type() == EventType.DRUM) {
            playDrumLane(event.drumIndex(), Math.round(event.velocity() * trackVolume));
        } else if (event.type() == EventType.AUDIO) {
            try {
                if (!audioStreams.containsKey(event.clipId()) && audioStreams.size() >= MAX_CONCURRENT_AUDIO_CLIPS) {
                    WapiticraftTools.LOGGER.warn("Limite de {} clips audio simultanés atteinte à {}",
                        MAX_CONCURRENT_AUDIO_CLIPS, terminalPos);
                    return;
                }
                AudioClipStream previous = audioStreams.remove(event.clipId());
                if (previous != null) {
                    previous.close();
                    broadcastAudioStop();
                }
                if (audioStreams.isEmpty()) audioFrameRemainderNanos = 0L;
                Path path = MasterSequencerAudioUploadService.findAssetPath(level.getServer(), event.sourceId())
                    .orElseThrow(() -> new IOException("Enregistrement WAV absent du monde"));
                AudioClipInfo info = new AudioClipInfo(event.sourceId(), event.tick(), event.clipEndTick(),
                    event.trackVolume(), event.sourceOffsetTicks());
                AudioClipStream stream = AudioClipStream.open(path, event.trackVolume(), info);
                int sourceFrames = (int) Math.min(Integer.MAX_VALUE,
                    (long) event.sourceOffsetTicks() * 60L * 50L
                        / ((long) transport.project().tempoBpm() * PianoRollDocument.TICKS_PER_QUARTER));
                if (!stream.discardFrames(sourceFrames)) {
                    stream.close();
                    return;
                }
                audioStreams.put(event.clipId(), stream);
            } catch (IOException | UnsupportedAudioFileException | IllegalArgumentException exception) {
                WapiticraftTools.LOGGER.warn("Impossible de démarrer le clip WAV {} à {}: {}",
                    event.sourceId(), terminalPos, safeMessage(exception));
            }
        } else {
            AudioClipStream stream = audioStreams.remove(event.clipId());
            if (stream != null) {
                stream.close();
                if (audioStreams.isEmpty()) broadcastAudioStop();
            }
        }
    }

    private void startMidiVoice(String voiceId, BlockPos position, SoundEvent sound, float volume, float pitch,
                                int midiPitch, int velocity) {
        stopMidiVoice(voiceId);
        activeMidiVoices.put(voiceId, position.immutable());
        midiVoiceOutputPositions.add(position.immutable());
        setPianoKeyActive(voiceId, midiPitch, true, velocity);
        broadcastMidiNote(new MasterSequencerNotePayload(outputTarget(), target, voiceId, true,
            BuiltInRegistries.SOUND_EVENT.getKey(sound).toString(), Math.max(0, Math.min(1, volume)),
            Math.max(.25F, Math.min(4, pitch))));
    }

    private void stopMidiVoice(String voiceId) {
        BlockPos position = activeMidiVoices.remove(voiceId);
        setPianoKeyActive(voiceId, 0, false, 0);
        if (position != null) broadcastMidiNote(new MasterSequencerNotePayload(outputTarget(), target, voiceId,
            false, "", 0, 1));
    }

    private void stopActiveMidiVoices() {
        Set<BlockPos> positions = new java.util.HashSet<>(midiVoiceOutputPositions);
        positions.addAll(activeMidiVoices.values());
        if (positions.isEmpty()) positions.add(worldPosition(target));
        activeMidiVoices.clear();
        midiVoiceOutputPositions.clear();
        for (Map.Entry<String, ActivePianoKey> active : activePianoKeys.entrySet()) {
            ActivePianoKey key = active.getValue();
            for (BlockPos pianoPos : key.sections()) {
                PianoBlockEntity piano = PianoBlockEntity.getOrCreate(level, pianoPos);
                if (piano != null) piano.setPitchActive(key.pitchClass(), false);
                postPianoNote(pianoPos, active.getKey(), key.pitchClass(), false, 0);
            }
            for (StudioTarget piano : key.mobileSections())
                changeMobilePianoKey(piano, key.pitchClass(), false, active.getKey(), 0);
        }
        activePianoKeys.clear();
        for (BlockPos position : positions) {
            broadcastMidiNote(new MasterSequencerNotePayload(outputTarget(), target, "", false, "", 0, 1));
        }
    }

    /** Animates the same pitch class on every connected piano section, independent of octave. */
    private void setPianoKeyActive(String voiceId, int midiPitch, boolean active, int velocity) {
        ActivePianoKey previous = activePianoKeys.remove(voiceId);
        if (previous != null) {
            for (BlockPos pianoPos : previous.sections()) {
                PianoBlockEntity piano = PianoBlockEntity.getOrCreate(level, pianoPos);
                if (piano != null) piano.setPitchActive(previous.pitchClass(), false);
                postPianoNote(pianoPos, voiceId, previous.pitchClass(), false, 0);
            }
            for (StudioTarget piano : previous.mobileSections())
                changeMobilePianoKey(piano, previous.pitchClass(), false, voiceId, 0);
        }
        if (!active) return;
        int pitchClass = PianoNoteEvent.pitchClassForMidi(midiPitch);
        java.util.LinkedHashSet<BlockPos> sections = new java.util.LinkedHashSet<>();
        java.util.LinkedHashSet<StudioTarget> mobileSections = new java.util.LinkedHashSet<>();
        for (StudioTarget connectedPiano : connectedTargets(FrequencyNetwork.Capability.PIANO)) {
            if (connectedPiano.isContraption()) {
                mobileSections.add(connectedPiano);
            } else {
                sections.addAll(PianoBlock.assemblySections(level, connectedPiano.position()));
            }
        }
        List<BlockPos> immutableSections = sections.stream().map(BlockPos::immutable).toList();
        for (BlockPos pianoPos : immutableSections) {
            PianoBlockEntity piano = PianoBlockEntity.getOrCreate(level, pianoPos);
            if (piano != null) piano.setPitchActive(pitchClass, true);
            postPianoNote(pianoPos, voiceId, pitchClass, true, velocity);
        }
        List<StudioTarget> immutableMobile = List.copyOf(mobileSections);
        for (StudioTarget piano : immutableMobile)
            changeMobilePianoKey(piano, pitchClass, true, voiceId, velocity);
        if (!immutableSections.isEmpty() || !immutableMobile.isEmpty())
            activePianoKeys.put(voiceId, new ActivePianoKey(pitchClass, immutableSections, immutableMobile));
    }

    private void changeMobilePianoKey(StudioTarget piano, int pitchClass, boolean active,
                                     String voiceId, int velocity) {
        int[] counts = mobilePianoKeyCounts.computeIfAbsent(piano, ignored -> new int[12]);
        counts[pitchClass] = active ? counts[pitchClass] + 1 : Math.max(0, counts[pitchClass] - 1);
        int mask = 0;
        for (int key = 0; key < counts.length; key++) if (counts[key] > 0) mask |= 1 << key;
        if (mask == 0) mobilePianoKeyCounts.remove(piano);
        BlockPos world = worldPosition(piano);
        double x = world.getX() + 0.5, y = world.getY() + 0.5, z = world.getZ() + 0.5;
        PianoKeysAnimationPayload payload = new PianoKeysAnimationPayload(piano, mask);
        for (var listener : level.players()) {
            if (listener.distanceToSqr(x, y, z) <= 1_024.0) PacketDistributor.sendToPlayer(listener, payload);
        }
        postPianoNote(world, voiceId, pitchClass, active, active ? velocity : 0);
    }

    private void postPianoNote(BlockPos pianoPos, String voiceId, int pitchClass, boolean noteOn, int velocity) {
        NeoForge.EVENT_BUS.post(new PianoNoteEvent(level, pianoPos, worldPosition(target), voiceId,
            PianoNoteEvent.pitchClassForMidi(pitchClass), noteOn, velocity));
    }

    private record ActivePianoKey(int pitchClass, List<BlockPos> sections, List<StudioTarget> mobileSections) {}

    private void broadcastMidiNote(MasterSequencerNotePayload payload) {
        BlockPos source = worldPosition(payload.positionTarget());
        double x = source.getX() + .5, y = source.getY() + .7, z = source.getZ() + .5;
        for (var listener : level.players()) {
            if (listener.distanceToSqr(x, y, z) <= 1_024.0) PacketDistributor.sendToPlayer(listener, payload);
        }
    }

    /** A frequency-linked amp acts as the sequencer's speaker; otherwise sound stays at the terminal. */
    private BlockPos outputPosition() {
        return worldPosition(outputTarget());
    }

    private void refreshSpeakerPosition() {
        speakerTarget = connectedTargets(FrequencyNetwork.Capability.AMPLIFIER).stream().findFirst().orElse(null);
    }

    /** Reads elapsed 20 ms PCM frames, mixes tracks, then streams them to nearby clients. */
    private int mixAndBroadcastAudioFrames(long elapsedNanos) {
        if (audioStreams.isEmpty()) return 0;
        long accumulated = audioFrameRemainderNanos + Math.max(0L, elapsedNanos);
        long dueLong = accumulated / AUDIO_FRAME_NANOS;
        int framesToSend = (int) Math.min(dueLong, MAX_AUDIO_FRAMES_PER_SERVER_TICK);
        long skippedLong = Math.max(0L, dueLong - framesToSend);
        audioFrameRemainderNanos = accumulated % AUDIO_FRAME_NANOS;
        if (skippedLong > 500) {
            WapiticraftTools.LOGGER.warn("Flux WAV trop en retard à {}; abandon des clips actifs", terminalPos);
            closeAudioStreams();
            broadcastAudioStop();
            return 0;
        }
        if (skippedLong > 0) {
            int skipped = (int) skippedLong;
            for (AudioClipStream stream : audioStreams.values()) {
                if (!stream.startedThisTick && !stream.discardFrames(skipped)) stream.ended = true;
                stream.startedThisTick = false;
            }
            audioStreams.entrySet().removeIf(entry -> {
                if (!entry.getValue().ended) return false;
                entry.getValue().close();
                return true;
            });
        }
        int sent = 0;
        for (int frameIndex = 0; frameIndex < framesToSend && !audioStreams.isEmpty(); frameIndex++) {
            int[] mixed = new int[GuitarAudioPayload.FRAME_BYTES / 2];
            boolean hasSamples = false;
            var iterator = audioStreams.entrySet().iterator();
            while (iterator.hasNext()) {
                AudioClipStream stream = iterator.next().getValue();
                byte[] frame;
                try {
                    frame = stream.readFrame();
                } catch (IOException exception) {
                    WapiticraftTools.LOGGER.warn("Lecture d’un clip WAV interrompue à {}: {}", terminalPos,
                        safeMessage(exception));
                    stream.close();
                    iterator.remove();
                    continue;
                }
                if (frame == null) {
                    stream.close();
                    iterator.remove();
                    continue;
                }
                hasSamples = true;
                float gain = stream.volumePercent / 100.0F;
                for (int i = 0; i < mixed.length; i++) {
                    int sample = (short) ((frame[i * 2] & 0xff) | (frame[i * 2 + 1] << 8));
                    mixed[i] += Math.round(sample * gain);
                }
            }
            if (!hasSamples) {
                broadcastAudioStop();
                break;
            }
            byte[] pcm = new byte[GuitarAudioPayload.FRAME_BYTES];
            for (int i = 0; i < mixed.length; i++) {
                int sample = (int) Math.round(Math.tanh(mixed[i] / 32768.0) * Short.MAX_VALUE);
                pcm[i * 2] = (byte) sample;
                pcm[i * 2 + 1] = (byte) (sample >>> 8);
            }
            broadcastAudioFrame(pcm);
            sent++;
            audioStreams.values().forEach(stream -> stream.startedThisTick = false);
        }
        return sent;
    }

    private void broadcastAudioFrame(byte[] pcm) {
        BlockPos output = outputPosition();
        double x = output.getX() + 0.5;
        double y = output.getY() + 0.7;
        double z = output.getZ() + 0.5;
        for (var listener : level.players()) {
            if (listener.distanceToSqr(x, y, z) <= 1_024.0) {
                PacketDistributor.sendToPlayer(listener, new MasterSequencerAudioFramePayload(outputTarget(), pcm));
            }
        }
    }

    private void closeAudioStreams() {
        audioStreams.values().forEach(AudioClipStream::close);
        audioStreams.clear();
    }

    private void broadcastAudioStop() {
        BlockPos output = outputPosition();
        double x = output.getX() + 0.5;
        double y = output.getY() + 0.7;
        double z = output.getZ() + 0.5;
        for (var listener : level.players()) {
            if (listener.distanceToSqr(x, y, z) <= 1_024.0) {
                PacketDistributor.sendToPlayer(listener, new MasterSequencerAudioStopPayload(outputTarget()));
            }
        }
    }

    private void broadcastPlayhead(int tick, boolean playing) {
        BlockPos worldTerminal = worldPosition(target);
        double x = worldTerminal.getX() + 0.5;
        double y = worldTerminal.getY() + 0.7;
        double z = worldTerminal.getZ() + 0.5;
        MasterSequencerPlayheadPayload payload = new MasterSequencerPlayheadPayload(target,
            Math.max(0, Math.min(tick, (int) transport.project().lengthTicks())), playing);
        for (var listener : level.players()) {
            if (listener.distanceToSqr(x, y, z) <= 1_024.0) PacketDistributor.sendToPlayer(listener, payload);
        }
    }

    private void scanNearbyDrumMats() {
        Map<Integer, StudioTarget> lanes = new HashMap<>();
        for (StudioTarget amplifier : connectedTargets(FrequencyNetwork.Capability.DRUM)) {
            StudioTarget matTarget = amplifier.isContraption()
                ? StudioTarget.contraption(amplifier.contraptionId(), amplifier.position().below())
                : StudioTarget.world(amplifier.position().below());
            Set<Integer> available = amplifier.isContraption()
                ? MobileDrumPlayback.availableDrums(level, matTarget)
                : DrumMatBlock.getNearbyDrumIndices(level, matTarget.position());
            for (int lane : available) {
                lanes.putIfAbsent(lane, matTarget);
            }
            if (lanes.size() == DrumRollDocument.DRUMS.size()) break;
        }
        drumMatByLane = Map.copyOf(lanes);
        ticksUntilDrumMatScan = DRUM_MAT_RESCAN_TICKS;
    }

    private void playDrumLane(int lane, int velocity) {
        StudioTarget mat = drumMatByLane.get(lane);
        if (mat != null && mat.isContraption()
            && MobileDrumPlayback.triggerLane(level, mat, lane, Math.max(1, Math.min(127, velocity)))) return;
        DrumSound sound = drumSound(DrumRollDocument.DRUMS.get(lane).midiPitch());
        level.playSound(null, outputPosition(), sound.event(), SoundSource.RECORDS,
            Math.max(0.0F, Math.min(1.0F, velocity / 127.0F)) * 0.9F, sound.pitch());
        if (mat != null && !mat.isContraption()
                && DrumMatBlock.getNearbyDrumIndices(level, mat.position()).contains(lane)) {
            DrumMatBlock.animateNearbyDrum(level, mat.position(), lane);
            NeoForge.EVENT_BUS.post(new fr.wapiticraft.tools.api.DrumRollHitEvent(level, mat,
                mat.position(), -1, -1, lane, DrumRollDocument.DRUMS.get(lane).midiPitch(),
                Math.max(1, Math.min(127, velocity)),
                fr.wapiticraft.tools.api.DrumRollHitEvent.Source.MASTER_SEQUENCER));
        }
    }

    private static String registerFor(PianoRollDocument.Track track) {
        if (SoundOfSteamInstrument.findById(track.soundOfSteamInstrument()).isPresent()) {
            return track.soundOfSteamInstrument();
        }
        // Sound of Steam supplies organ stops rather than a General MIDI sound bank.
        // Preserve each channel's GM patch family and choose the nearest available stop.
        return switch (track.program() / 8) {
            case 1 -> "nasard";       // chromatic percussion
            case 3 -> "gamba";        // guitars
            case 4 -> "subbass";      // basses
            case 5 -> "viola";        // solo strings
            case 6 -> "vox-celeste";  // ensembles
            case 7 -> "trompette";    // brass
            case 8 -> "english-horn"; // reeds
            case 9 -> "hohlflute";    // pipes
            case 10 -> "chamade";     // synth leads
            case 11 -> "vox-celeste"; // synth pads
            case 12 -> "haunted-whistle"; // sound effects
            case 13 -> "krummhorn";   // ethnic instruments
            case 14 -> "oktav";       // pitched percussion
            case 15 -> "vox-humana";  // effects
            default -> SoundOfSteamInstrument.DEFAULT_REGISTER_ID;
        };
    }

    private static SoundEvent resolveSound(String register, int midiPitch) {
        String eventPath = register.replace('-', '_') + "_" + sampleTier(midiPitch);
        ResourceLocation soundId = ResourceLocation.fromNamespaceAndPath(SOUNDS_OF_STEAM_NAMESPACE, eventPath);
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

    private static DrumSound drumSound(int midiPitch) {
        return new DrumSound(DrumSoundRouting.forMidiPitch(midiPitch), 1.0F);
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    private boolean queueOverflowThisTick;

    private enum EventType { MIDI, MIDI_OFF, MIDI_DRUM, DRUM, AUDIO, AUDIO_END }

    private record ScheduledEvent(int tick, EventType type, int pitch, int velocity, String register,
                                  int drumIndex, int trackVolume, String clipId, String sourceId,
                                  int clipEndTick, String voiceId, int sourceOffsetTicks) {
        private static ScheduledEvent midi(int tick, int pitch, int velocity, String register, int volume,
                                           String voiceId) {
            return new ScheduledEvent(tick, EventType.MIDI, pitch, velocity, register, -1, volume, "", "", -1, voiceId, 0);
        }

        private static ScheduledEvent midiOff(int tick, String voiceId) {
            return new ScheduledEvent(tick, EventType.MIDI_OFF, -1, 0, "", -1, 0, "", "", -1, voiceId, 0);
        }

        private static ScheduledEvent midiDrum(int tick, int pitch, int velocity, int volume) {
            return new ScheduledEvent(tick, EventType.MIDI_DRUM, pitch, velocity, "", -1, volume, "", "", -1, "", 0);
        }

        private static ScheduledEvent drum(int tick, int drumIndex, int velocity, int volume) {
            return new ScheduledEvent(tick, EventType.DRUM, -1, velocity, "", drumIndex, volume, "", "", -1, "", 0);
        }

        private static ScheduledEvent audio(int tick, String clipId, String sourceId, int volume, int endTick, int sourceOffsetTicks) {
            return new ScheduledEvent(tick, EventType.AUDIO, -1, 127, "", -1, volume, clipId, sourceId, endTick, "", sourceOffsetTicks);
        }

        private static ScheduledEvent audioEnd(int tick, String clipId) {
            return new ScheduledEvent(tick, EventType.AUDIO_END, -1, 0, "", -1, 0, clipId, "", -1, "", 0);
        }
    }

    private record AudioClipInfo(String sourceId, int startTick, int endTick, int volumePercent, int sourceOffsetTicks) {}

    public static final class ShowWavStream implements AutoCloseable {
        private final AudioClipStream clip;

        private ShowWavStream(AudioClipStream clip) { this.clip = clip; }

        public static ShowWavStream open(Path path) throws IOException, UnsupportedAudioFileException {
            var file = new java.io.BufferedInputStream(java.nio.file.Files.newInputStream(
                    path, java.nio.file.LinkOption.NOFOLLOW_LINKS));
            try {
                if (!javax.sound.sampled.AudioFileFormat.Type.WAVE.equals(AudioSystem.getAudioFileFormat(file).getType()))
                    throw new IOException("Expected a WAV file");
                var input = AudioSystem.getAudioInputStream(file);
                var format = input.getFormat();
                if (!format.matches(AudioClipStream.OUTPUT) || input.getFrameLength() <= 0
                        || input.getFrameLength() > 128L * 1024 * 1024 / 4)
                    throw new IOException("Expected stereo PCM 48 kHz, 16-bit");
                return new ShowWavStream(new AudioClipStream(input, 100, null));
            } catch (IOException | UnsupportedAudioFileException | RuntimeException failure) {
                file.close();
                throw failure;
            }
        }

        public byte[] readFrame() throws IOException { return clip.readFrame(); }

        @Override public void close() { clip.close(); }
    }

    private static final class AudioClipStream implements AutoCloseable {
        private static final AudioFormat OUTPUT = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED,
            48_000, 16, 2, 4, 48_000, false);
        private final AudioInputStream stream;
        private final byte[] frame = new byte[GuitarAudioPayload.FRAME_BYTES];
        private final AudioClipInfo info;
        private int volumePercent;
        private boolean ended;
        private boolean startedThisTick = true;

        private AudioClipStream(AudioInputStream stream, int volumePercent, AudioClipInfo info) {
            this.stream = stream;
            this.volumePercent = volumePercent;
            this.info = info;
        }

        private static AudioClipStream open(Path path, int volumePercent)
            throws IOException, UnsupportedAudioFileException {
            return open(path, volumePercent, null);
        }

        private static AudioClipStream open(Path path, int volumePercent, AudioClipInfo info)
            throws IOException, UnsupportedAudioFileException {
            AudioInputStream input = AudioSystem.getAudioInputStream(path.toFile());
            try {
                AudioFormat source = input.getFormat();
                AudioInputStream converted;
                if (source.matches(OUTPUT)) converted = input;
                else if (AudioSystem.isConversionSupported(OUTPUT, source))
                    converted = AudioSystem.getAudioInputStream(OUTPUT, input);
                else throw new IOException("Le format WAV n’est pas convertible en PCM 48 kHz stéréo");
                return new AudioClipStream(converted, volumePercent, info);
            } catch (IOException | RuntimeException exception) {
                input.close();
                throw exception;
            }
        }

        private byte[] readFrame() throws IOException {
            if (ended) return null;
            java.util.Arrays.fill(frame, (byte) 0);
            int offset = 0;
            while (offset < frame.length) {
                int count = stream.read(frame, offset, frame.length - offset);
                if (count < 0) {
                    ended = true;
                    if (offset == 0) return null;
                    break;
                }
                if (count == 0) break;
                offset += count;
            }
            return frame;
        }

        private boolean discardFrames(int count) {
            if (count <= 0) return !ended;
            if (ended) return false;
            long bytesRemaining = (long) count * frame.length;
            byte[] scratch = new byte[frame.length];
            try {
                while (bytesRemaining > 0) {
                    long skipped = stream.skip(bytesRemaining);
                    if (skipped > 0) {
                        bytesRemaining -= skipped;
                        continue;
                    }
                    int read = stream.read(scratch, 0, (int) Math.min(scratch.length, bytesRemaining));
                    if (read < 0) {
                        ended = true;
                        return false;
                    }
                    if (read == 0) break;
                    bytesRemaining -= read;
                }
                return bytesRemaining == 0;
            } catch (IOException exception) {
                ended = true;
                return false;
            }
        }

        @Override public void close() {
            try { stream.close(); }
            catch (IOException ignored) { }
        }
    }

    private record DrumSound(SoundEvent event, float pitch) {}

    private record BuildResult(List<ScheduledEvent> events, boolean ignoredAudio, OperationResult failure) {
        private static BuildResult failure(OperationResult failure) {
            return new BuildResult(List.of(), false, failure);
        }
    }

    public enum Status { STARTED, STOPPED, UPDATED, ALREADY_PLAYING, NO_CONTENT, MIDI_ASSET_MISSING,
        INVALID_MIDI, AUDIO_ASSET_MISSING, INVALID_AUDIO, EVENT_LIMIT }

    public record OperationResult(Status status, String message) {
        public OperationResult {
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(message, "message");
        }

        public boolean successful() {
            return status == Status.STARTED || status == Status.STOPPED || status == Status.UPDATED
                || status == Status.ALREADY_PLAYING;
        }

        private static OperationResult success(Status status, String message) {
            return new OperationResult(status, message);
        }
    }

    public record TickResult(MasterSequencerTransport.TickResult transport, int soundsPlayed,
                             int queuedEvents, boolean backlogLimitReached) {}
}
