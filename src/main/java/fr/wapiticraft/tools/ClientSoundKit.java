package fr.wapiticraft.tools;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.core.BlockPos;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.minecraft.server.packs.repository.PackRepository;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.HexFormat;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;

/** Interface strictement cliente. Elle ne contacte jamais le serveur Minecraft. */
@EventBusSubscriber(modid = WapiticraftTools.MOD_ID, value = Dist.CLIENT)
public final class ClientSoundKit {
    private static final String COMMAND_BLOCK_MARKER = "WAPITICRAFT_SOUNDKIT_OPEN";
    private static StudioTarget openedMasterTarget;
    private static int openedContraptionEntityId = -1;

    private ClientSoundKit() {}

    /** Évite que les bibliothèques embarquées par le launcher AppImage masquent celles du système. */
    private static ProcessBuilder externalTool(List<String> command) {
        ProcessBuilder process = new ProcessBuilder(command).redirectErrorStream(true);
        process.environment().remove("LD_LIBRARY_PATH");
        process.environment().remove("LD_PRELOAD");
        return process;
    }

    public static void initialize() {
        NeoForge.EVENT_BUS.addListener(ClientSoundKit::onSystemChat);
        NeoForge.EVENT_BUS.addListener(ClientSoundKit::onTerminalInteract);
        NeoForge.EVENT_BUS.addListener(WapiticraftTitleOverlay::onScreenInit);
        NeoForge.EVENT_BUS.addListener(WapiticraftTitleOverlay::render);
    }

    private static void onTerminalInteract(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !event.getLevel().isClientSide) return;
        if (FrequencyEvents.targetedSlot(event.getLevel(), event.getPos(), event.getFace(),
            event.getHitVec().getLocation()) >= 0) return;
        if (event.getEntity().isShiftKeyDown()) return;
        if (event.getLevel().getBlockState(event.getPos()).is(ModRegistry.MICROPHONE.get())) {
            event.setCanceled(true);
            PacketDistributor.sendToServer(new MicrophoneAccessRequestPayload(StudioTarget.world(event.getPos())));
        } else if (event.getLevel().getBlockState(event.getPos()).is(ModRegistry.WAPITI_COMPUTER.get())) {
            event.setCanceled(true);
            openMasterSequencer(StudioTarget.world(event.getPos()));
        } else if (event.getLevel().getBlockState(event.getPos()).is(ModRegistry.PIANO.get())) {
            event.setCanceled(true);
            openPianoRoll();
        } else if (event.getLevel().getBlockState(event.getPos()).is(ModRegistry.SOUNDKIT_CONSOLE.get())) {
            event.setCanceled(true);
            open();
        } else if (event.getLevel().getBlockState(event.getPos()).is(ModRegistry.MIDI_SPEAKER.get())) {
            event.setCanceled(true);
            openMusicSpeaker(StudioTarget.world(event.getPos()));
        }
    }

    public static void receiveMicrophoneAccess(MicrophoneAccessResultPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) return;
        if (payload.computerLinked()) {
            minecraft.player.displayClientMessage(Component.translatable("message.wapiticraft_tools.microphone_connected_computer"), true);
            return;
        }
        MicrophoneLooper.open(minecraft.screen, payload.target(), payload.speakerAvailable());
    }

    private static void openMusicSpeaker(StudioTarget target) {
        Minecraft.getInstance().setScreen(new MusicSpeakerScreen(target));
    }

    /** Opens the local UI after Create reports a click on a moving studio block. */
    public static void openMovingStudioInterface(MovingStudioOpenPayload.InterfaceType interfaceType,
                                                 int contraptionEntityId, BlockPos localPos) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;
        Entity entity = minecraft.level.getEntity(contraptionEntityId);
        if (!(entity instanceof AbstractContraptionEntity)) {
            minecraft.gui.setOverlayMessage(Component.translatable("message.wapiticraft_tools.sequencer.missing"), false);
            return;
        }
        StudioTarget target = StudioTarget.fromClientEntity(entity, localPos);
        openedContraptionEntityId = contraptionEntityId;
        switch (interfaceType) {
            case COMPUTER -> openMasterSequencer(target);
            case PIANO -> openPianoRoll();
            case MICROPHONE -> PacketDistributor.sendToServer(new MicrophoneAccessRequestPayload(target));
            case SOUNDKIT -> open();
            case MIDI_SPEAKER -> openMusicSpeaker(target);
            case DRUM_ROLL -> PacketDistributor.sendToServer(new DrumMatOpenRequestPayload(target));
            case GUITAR_LINK -> GuitarAudioClient.toggleAmplifier(target);
        }
    }

    private static void onSystemChat(ClientChatReceivedEvent.System event) {
        if (event.isOverlay() || !COMMAND_BLOCK_MARKER.equals(event.getMessage().getString())) return;
        event.setCanceled(true);
        Minecraft.getInstance().execute(ClientSoundKit::open);
    }

    @SubscribeEvent
    public static void registerClientCommands(RegisterClientCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("soundkit")
            .executes(context -> open())
            .then(Commands.literal("ouvrir").executes(context -> open())));
        dispatcher.register(Commands.literal("pianoroll")
            .executes(context -> openPianoRoll()));
        dispatcher.register(Commands.literal("drumroll")
            .executes(context -> openDrumRoll()));
    }

    private static int open() {
        Minecraft.getInstance().setScreen(new SoundKitScreen(0));
        return 1;
    }

    private static int openPianoRoll() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(createPianoRoll(minecraft.screen, PianoRollDocument.empty(), "composition"));
        return 1;
    }

    private static void openMasterSequencer(StudioTarget target) {
        Minecraft minecraft = Minecraft.getInstance();
        openedMasterTarget = target;
        BlockPos terminalPos = target.position();
        WapitiComputerBlockEntity terminal = findClientComputer(target);
        MasterSequencerProject initialProject = terminal == null
            ? MasterSequencerProject.empty() : terminal.getProject();
        MasterSequencerScreen[] reference = new MasterSequencerScreen[1];
        MasterSequencerScreen screen = new MasterSequencerScreen(minecraft.screen, terminalPos, initialProject,
            new MasterSequencerScreen.Callbacks(
                project -> saveMasterProject(target, project),
                request -> {
                    openMasterClipPicker(reference[0], target, request);
                    return null;
                },
                project -> {
                    saveMasterProject(target, project);
                    PacketDistributor.sendToServer(new MasterSequencerTransportPayload(target, true));
                    reference[0].setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.play_requested"));
                },
                () -> {
                    PacketDistributor.sendToServer(new MasterSequencerTransportPayload(target, false));
                    reference[0].setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.stop_requested"));
                },
                () -> toggleMasterRecording(reference[0], target),
                MicrophoneLooper::isRecording));
        reference[0] = screen;
        screen.setLoading(true);
        minecraft.setScreen(screen);
        screen.setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.loading"));
        if (minecraft.getConnection() != null) {
            PacketDistributor.sendToServer(new MasterSequencerLoadPayload(target));
        }
    }

    private static WapitiComputerBlockEntity findClientComputer(StudioTarget target) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        if (!target.isContraption()) {
            return minecraft.level.getBlockEntity(target.position()) instanceof WapitiComputerBlockEntity computer
                ? computer : null;
        }
        Entity entity = minecraft.level.getEntity(openedContraptionEntityId);
        if (!(entity instanceof AbstractContraptionEntity moving) || moving.getContraption() == null
            || !entity.getUUID().equals(target.contraptionId())) return null;
        return moving.getContraption().getBlockEntityClientSide(target.position()) instanceof WapitiComputerBlockEntity computer
            ? computer : null;
    }

    private static void toggleMasterRecording(MasterSequencerScreen screen, StudioTarget target) {
        if (screen == null) return;
        if (MicrophoneLooper.isRecording()) {
            MicrophoneLooper.stopRecording();
            screen.setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.finalizing_wav"));
            return;
        }
        MasterSequencerScreen.ClipRequest request = screen.recordingRequest();
        if (request == null) {
            screen.setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.add_track_before_record"));
            return;
        }
        String name = "sequence-" + java.time.LocalDateTime.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        boolean started = MicrophoneLooper.startRecording(name, screen::setStatus, path -> {
            screen.setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.add_wav"));
            importMasterAudioClip(null, screen, target, request, path);
        }, failure -> WapiticraftTools.LOGGER.warn("Enregistrement du séquenceur interrompu", failure));
        if (started) screen.setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.recording_selected_track"));
    }

    public static void updateMasterPlayhead(BlockPos terminal, int tick, boolean playing) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof MasterSequencerScreen screen) {
            screen.updatePlayhead(terminal, tick, playing);
        }
    }

    public static void updateMasterPlayhead(StudioTarget target, int tick, boolean playing) {
        if (!target.equals(openedMasterTarget)) return;
        updateMasterPlayhead(target.position(), tick, playing);
    }

    public static void receiveMasterProject(MasterSequencerProjectSyncPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!(minecraft.screen instanceof MasterSequencerScreen screen)
            || !payload.target().equals(openedMasterTarget)) return;
        try {
            screen.loadProject(payload.target().position(), payload.decodeProject());
            screen.setConnections(payload.pianoCount(), payload.microphoneCount(),
                payload.amplifierCount(), payload.drumOutputCount());
        } catch (IOException | RuntimeException exception) {
            WapiticraftTools.LOGGER.warn("Impossible de charger le projet maître depuis le terminal {}",
                payload.target().position(), exception);
            screen.setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.project_unreadable"));
        }
    }

    /** Updates the animated keys on a piano connected to a moving computer. */
    public static void applyPianoKeys(StudioTarget pianoTarget, int activeMask) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || pianoTarget == null) return;
        if (!pianoTarget.isContraption()) {
            if (minecraft.level.getBlockEntity(pianoTarget.position()) instanceof PianoBlockEntity piano) {
                piano.setClientActiveMask(activeMask);
            }
            return;
        }
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (!(entity instanceof AbstractContraptionEntity moving)
                || !entity.getUUID().equals(pianoTarget.contraptionId())
                || moving.getContraption() == null) continue;
            if (moving.getContraption().getBlockEntityClientSide(pianoTarget.position()) instanceof PianoBlockEntity piano) {
                piano.setClientActiveMask(activeMask);
            }
            return;
        }
    }

    private static void saveMasterProject(StudioTarget target, MasterSequencerProject project) {
        try {
            PacketDistributor.sendToServer(MasterSequencerSavePayload.of(target, project));
        } catch (IllegalArgumentException | IllegalStateException exception) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.screen instanceof MasterSequencerScreen screen) {
                screen.setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.project_invalid", exception.getMessage()));
            }
        }
    }

    private static void openMasterClipPicker(MasterSequencerScreen screen, StudioTarget target,
                                             MasterSequencerScreen.ClipRequest request) {
        if (screen == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        Path midiDirectory = minecraft.gameDirectory.toPath().resolve("midi_files").toAbsolutePath().normalize();
        Path audioDirectory = minecraft.gameDirectory.toPath().resolve("guitar_recordings").toAbsolutePath().normalize();
        Path wavDirectory = minecraft.gameDirectory.toPath().resolve("wav").toAbsolutePath().normalize();
        minecraft.setScreen(new MasterSequencerFileScreen(screen, midiDirectory, List.of(audioDirectory, wavDirectory), path -> {
            if (path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".wav")) {
                if (minecraft.screen instanceof MasterSequencerFileScreen picker) {
                    importMasterAudioClip(picker, screen, target, request, path);
                }
                return;
            }
            try {
                MasterSequencerProject updated = addMasterClip(request, path);
                screen.setProject(updated);
                screen.setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.clip_added", path.getFileName().toString()));
                if (!path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".drm.mid")) {
                    String assetId = midiAssetId(path);
                    PacketDistributor.sendToServer(MasterSequencerMidiAssetPayload.of(
                        target, assetId, Files.readAllBytes(path)));
                }
                saveMasterProject(target, updated);
                minecraft.setScreen(screen);
            } catch (IOException | javax.sound.midi.InvalidMidiDataException | RuntimeException exception) {
                screen.setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.midi_add_failed", exception.getMessage()));
                WapiticraftTools.LOGGER.error("Échec de l’import d’un clip pour le séquenceur maître depuis {}", path, exception);
                minecraft.setScreen(screen);
            }
        }));
    }

    private static void importMasterAudioClip(MasterSequencerFileScreen picker, MasterSequencerScreen screen,
                                               StudioTarget target,
                                               MasterSequencerScreen.ClipRequest request, Path path) {
        Minecraft minecraft = Minecraft.getInstance();
        try {
            long size = Files.size(path);
            if (size < 1 || size > MasterSequencerAudioChunkPayload.MAX_FILE_BYTES) {
                throw new IOException("Le WAV doit contenir au maximum 64 Mio.");
            }
            WavPcmValidator.validate(path);
            int durationTicks = wavDurationTicks(path, request.project().tempoBpm());
            int cappedDurationTicks = (int) Math.min(durationTicks,
                (long) MasterSequencerProject.MAX_BARS * MasterSequencerProject.TICKS_PER_BAR - request.startTick());
            if (cappedDurationTicks < 1) throw new IOException("Le point de départ dépasse la limite de 12 mesures.");
            List<MasterSequencerProject.WaveformPoint> waveform = waveformPreview(path);
            byte[] wavBytes = Files.readAllBytes(path);
            if (picker != null) picker.setBusy("Envoi du WAV (" + Math.max(1, (size + 1_048_575) / 1_048_576)
                + " Mio)…");
            MasterSequencerAudioUploadClient.start(target, wavBytes, result -> {
                if (!result.success()) {
                    screen.setStatus(result.message());
                    minecraft.setScreen(screen);
                    return;
                }
                try {
                    MasterSequencerProject updated = addMasterAudioClip(request, result.assetId(), cappedDurationTicks,
                        path.getFileName().toString(), waveform);
                    screen.setProject(updated);
                    screen.setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.audio_clip_added", path.getFileName().toString()));
                    saveMasterProject(target, updated);
                } catch (RuntimeException exception) {
                    screen.setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.audio_add_failed", exception.getMessage()));
                }
                minecraft.setScreen(screen);
            });
        } catch (IOException | RuntimeException exception) {
            screen.setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.wav_import_failed", exception.getMessage()));
            WapiticraftTools.LOGGER.error("Échec de l’import d’un clip audio pour le séquenceur depuis {}", path, exception);
            minecraft.setScreen(screen);
        }
    }

    private static int wavDurationTicks(Path path, int tempoBpm) throws IOException {
        try (AudioInputStream stream = AudioSystem.getAudioInputStream(path.toFile())) {
            AudioFormat format = stream.getFormat();
            long frames = stream.getFrameLength();
            float frameRate = format.getFrameRate();
            if (frames < 1 || !Float.isFinite(frameRate) || frameRate <= 0.0F) {
                throw new IOException("La durée du WAV ne peut pas être déterminée.");
            }
            double durationSeconds = frames / (double) frameRate;
            double ticks = durationSeconds * tempoBpm * PianoRollDocument.TICKS_PER_QUARTER / 60.0;
            if (!Double.isFinite(ticks) || ticks > Integer.MAX_VALUE) {
                throw new IOException("La durée du WAV dépasse les limites du projet.");
            }
            return Math.max(1, (int) Math.ceil(ticks));
        } catch (javax.sound.sampled.UnsupportedAudioFileException exception) {
            throw new IOException("Le WAV n’est pas lisible par Java Sound.", exception);
        }
    }

    private static MasterSequencerProject addMasterAudioClip(MasterSequencerScreen.ClipRequest request,
                                                               String assetId, int durationTicks, String fileName,
                                                               List<MasterSequencerProject.WaveformPoint> waveform) {
        MasterSequencerProject project = request.project();
        int trackIndex = -1;
        for (int i = 0; i < project.tracks().size(); i++) {
            if (project.tracks().get(i).id().equals(request.trackId())) trackIndex = i;
        }
        if (trackIndex < 0) throw new IllegalArgumentException("La piste sélectionnée n’existe plus.");
        durationTicks = (int) Math.min(durationTicks,
            (long) MasterSequencerProject.MAX_BARS * MasterSequencerProject.TICKS_PER_BAR - request.startTick());
        if (durationTicks < 1) throw new IllegalArgumentException("Le point de départ dépasse la limite de 12 mesures.");
        int neededBars = (int) ((request.startTick() + (long) durationTicks + MasterSequencerProject.TICKS_PER_BAR - 1)
            / MasterSequencerProject.TICKS_PER_BAR);
        if (neededBars > project.bars()) project = project.withBars(neededBars);
        MasterSequencerProject.Track track = project.tracks().get(trackIndex);
        List<MasterSequencerProject.Clip> clips = new ArrayList<>(track.clips());
        clips.add(MasterSequencerProject.Clip.audio("clip-" + UUID.randomUUID().toString().replace("-", ""),
            assetId, request.startTick(), durationTicks, waveform));
        String cleanName = fileName.replaceFirst("(?i)\\.wav$", "").trim();
        String trackName = track.name().matches("(?i)Piste \\d+") && !cleanName.isEmpty()
            ? cleanName.substring(0, Math.min(cleanName.length(), MasterSequencerProject.MAX_NAME_LENGTH))
            : track.name();
        List<MasterSequencerProject.Track> tracks = new ArrayList<>(project.tracks());
        tracks.set(trackIndex, track.withName(trackName).withClips(clips));
        return project.withTracks(tracks);
    }

    private static List<MasterSequencerProject.WaveformPoint> waveformPreview(Path path) throws IOException {
        try (AudioInputStream stream = AudioSystem.getAudioInputStream(path.toFile())) {
            AudioFormat format = stream.getFormat();
            int frameSize = format.getFrameSize();
            int bits = format.getSampleSizeInBits();
            int channels = format.getChannels();
            long frames = stream.getFrameLength();
            if (frameSize < 1 || frames < 1 || (bits != 8 && bits != 16 && bits != 24 && bits != 32)) return List.of();
            byte[] raw = stream.readNBytes((int) Math.min(Integer.MAX_VALUE, frames * frameSize));
            List<MasterSequencerProject.WaveformPoint> points = new ArrayList<>(128);
            for (int bin = 0; bin < 128; bin++) {
                int from = (int) (frames * bin / 128);
                int to = Math.max(from + 1, (int) (frames * (bin + 1) / 128));
                int low = 0, high = 0;
                for (int frame = from; frame < to; frame++) {
                    int base = frame * frameSize;
                    for (int channel = 0; channel < channels; channel++) {
                        int sampleOffset = base + channel * (bits / 8);
                        if (sampleOffset + bits / 8 > raw.length) break;
                        int sample = sampleValue(raw, sampleOffset, bits, format.getEncoding() == AudioFormat.Encoding.PCM_UNSIGNED);
                        low = Math.min(low, sample);
                        high = Math.max(high, sample);
                    }
                }
                points.add(new MasterSequencerProject.WaveformPoint(low, high));
            }
            return List.copyOf(points);
        } catch (javax.sound.sampled.UnsupportedAudioFileException exception) {
            throw new IOException("Le WAV n’est pas lisible par Java Sound.", exception);
        }
    }

    private static int sampleValue(byte[] bytes, int offset, int bits, boolean unsigned) {
        int length = bits / 8;
        long value = 0;
        boolean bigEndian = false;
        for (int i = 0; i < length; i++) value |= (long) (bytes[offset + i] & 0xFF) << (8 * (bigEndian ? length - 1 - i : i));
        if (unsigned) value -= 1L << (bits - 1);
        else if ((value & (1L << (bits - 1))) != 0) value -= 1L << bits;
        return (int) Math.max(-127, Math.min(127, value * 127 / (1L << (bits - 1))));
    }

    private static MasterSequencerProject addMasterClip(MasterSequencerScreen.ClipRequest request, Path path)
        throws IOException, javax.sound.midi.InvalidMidiDataException {
        MasterSequencerProject project = request.project();
        int trackIndex = -1;
        for (int i = 0; i < project.tracks().size(); i++) {
            if (project.tracks().get(i).id().equals(request.trackId())) trackIndex = i;
        }
        if (trackIndex < 0) throw new IllegalArgumentException("La piste sélectionnée n’existe plus.");
        String fileName = path.getFileName().toString();
        String assetId = midiAssetId(path);
        MasterSequencerProject.Track track = project.tracks().get(trackIndex);
        MasterSequencerProject.Clip clip;
        if (fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".drm.mid")) {
            int startTick = request.startTick() / MasterSequencerProject.TICKS_PER_BAR
                * MasterSequencerProject.TICKS_PER_BAR;
            int availableBars = MasterSequencerProject.MAX_BARS - startTick / MasterSequencerProject.TICKS_PER_BAR;
            if (availableBars < 1) throw new IllegalArgumentException("Le point de départ dépasse la limite de 12 mesures.");
            DrumRollDocument drum = DrumRollMidi.read(path).document();
            drum = drum.withBars(Math.min(drum.bars(), availableBars));
            clip = MasterSequencerProject.Clip.drum("clip-" + UUID.randomUUID().toString().replace("-", ""),
                assetId, startTick, drum);
        } else {
            PianoRollDocument midi = PianoRollMidi.read(path).document();
            int duration = (int) Math.min((long) midi.bars() * MasterSequencerProject.TICKS_PER_BAR,
                (long) MasterSequencerProject.MAX_BARS * MasterSequencerProject.TICKS_PER_BAR - request.startTick());
            if (duration < 1) throw new IllegalArgumentException("Le point de départ dépasse la limite de 12 mesures.");
            clip = MasterSequencerProject.Clip.midi("clip-" + UUID.randomUUID().toString().replace("-", ""),
                assetId, request.startTick(), duration, notePreview(midi));
        }
        long clipEndTick = (long) request.startTick() + clip.durationTicks();
        if (clipEndTick > (long) MasterSequencerProject.MAX_BARS * MasterSequencerProject.TICKS_PER_BAR) {
            throw new IllegalArgumentException("Le clip dépasse la limite de 12 mesures.");
        }
        if (clipEndTick > project.lengthTicks()) {
            long requiredBars = (clipEndTick + MasterSequencerProject.TICKS_PER_BAR - 1L)
                / MasterSequencerProject.TICKS_PER_BAR;
            if (requiredBars > MasterSequencerProject.MAX_BARS) {
                throw new IllegalArgumentException("Ce MIDI dépasse la longueur maximale de "
                    + MasterSequencerProject.MAX_BARS + " mesures.");
            }
            project = project.withBars((int) requiredBars);
        }
        List<MasterSequencerProject.Track> tracks = new ArrayList<>(project.tracks());
        List<MasterSequencerProject.Clip> clips = new ArrayList<>(track.clips());
        clips.add(clip);
        tracks.set(trackIndex, track.withClips(clips));
        return project.withTracks(tracks);
    }

    private static List<MasterSequencerProject.PreviewNote> notePreview(PianoRollDocument midi) {
        List<MasterSequencerProject.PreviewNote> notes = new ArrayList<>(64);
        for (PianoRollDocument.Track track : midi.tracks()) {
            for (PianoRollDocument.Note note : track.notes()) {
                if (notes.size() == 64) return List.copyOf(notes);
                notes.add(new MasterSequencerProject.PreviewNote(note.startTick(), note.durationTicks(),
                    note.pitch(), note.velocity()));
            }
        }
        return List.copyOf(notes);
    }

    private static String midiAssetId(Path path) throws IOException {
        long size = Files.size(path);
        if (size <= 0 || size > MusicSpeakerPayload.MAX_MIDI_BYTES) {
            throw new IOException("Le MIDI doit contenir de 1 à 512 Ko.");
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path));
            String fileName = path.getFileName().toString()
                .replaceFirst("(?i)\\.drm\\.mid$", "")
                .replaceFirst("(?i)\\.(mid|midi)$", "");
            String slug = fileName.replaceAll("[^A-Za-z0-9._-]+", "-")
                .replaceAll("^[^A-Za-z0-9]+", "");
            if (slug.isEmpty()) slug = "clip";
            if (slug.length() > 80) slug = slug.substring(0, 80);
            return "midi-" + slug + "-" + HexFormat.of().formatHex(digest, 0, 12);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static PianoRollScreen createPianoRoll(Screen parent, PianoRollDocument document, String fileName) {
        Minecraft minecraft = Minecraft.getInstance();
        PianoRollScreen[] reference = new PianoRollScreen[1];
        PianoRollScreen screen = new PianoRollScreen(parent, document, fileName,
            new PianoRollScreen.PianoRollCallbacks(PianoRollPreview::play, PianoRollPreview::stop,
                (name, currentDocument) -> exportPianoRoll(reference[0], name, currentDocument),
                () -> openMidiPicker(parent, reference[0])));
        reference[0] = screen;
        return screen;
    }

    private static int openDrumRoll() {
        openDrumRoll(Minecraft.getInstance().screen);
        return 1;
    }

    private static void openDrumRoll(Screen parent) {
        Minecraft minecraft = Minecraft.getInstance();
        DrumRollScreen[] reference = new DrumRollScreen[1];
        DrumRollScreen screen = new DrumRollScreen(parent,
            new DrumRollScreen.Callbacks((sequence, loop) -> PianoRollPreview.playSequence(sequence, loop),
                PianoRollPreview::updateSequence,
                PianoRollPreview::stop,
                (name, document) -> exportDrumRoll(reference[0], name, document),
                current -> openDrumMidiPicker(current),
                document -> {},
                PianoRollPreview::stop));
        reference[0] = screen;
        minecraft.setScreen(screen);
    }

    public static void openDrumMidiPicker(DrumRollScreen currentEditor) {
        Minecraft minecraft = Minecraft.getInstance();
        Path directory = minecraft.gameDirectory.toPath().resolve("midi_files").toAbsolutePath().normalize();
        minecraft.setScreen(new DrumRollFileScreen(currentEditor, directory, path -> {
            try {
                DrumRollMidi.ImportResult imported = DrumRollMidi.read(path);
                String message = "Pattern chargé : " + path.getFileName();
                if (!imported.warnings().isEmpty()) message += " — " + imported.warnings().get(0);
                currentEditor.loadDocument(imported.document(), path.getFileName().toString(), message);
                minecraft.setScreen(currentEditor);
            } catch (IOException | javax.sound.midi.InvalidMidiDataException | RuntimeException exception) {
                currentEditor.setStatus(UiText.string("screen.wapiticraft_tools.drum_roll.status.read_failed", exception.getMessage()));
                WapiticraftTools.LOGGER.error("Échec de l’import Drum Roll depuis {}", path, exception);
                minecraft.setScreen(currentEditor);
            }
        }));
    }

    private static void exportDrumRoll(DrumRollScreen screen, String requestedName, DrumRollDocument document) {
        Minecraft minecraft = Minecraft.getInstance();
        String baseName = requestedName == null ? "" : requestedName.trim();
        baseName = baseName.replaceFirst("(?i)\\.drm\\.mid$", "")
            .replaceFirst("(?i)\\.(mid|midi)$", "")
            .replaceAll("[^\\p{L}\\p{N} _.-]", "_")
            .replaceAll("^\\.+", "")
            .trim();
        if (baseName.isEmpty()) baseName = "batterie";

        Path midiDirectory = minecraft.gameDirectory.toPath().resolve("midi_files").toAbsolutePath().normalize();
        Path destination = midiDirectory.resolve(baseName + ".drm.mid").normalize();
        if (!midiDirectory.equals(destination.getParent())) {
            screen.setStatus(UiText.string("screen.wapiticraft_tools.common.invalid_filename"));
            return;
        }
        try {
            DrumRollMidi.write(document, destination);
            screen.setStatus(UiText.string("screen.wapiticraft_tools.piano_roll.status.midi_created", destination.getFileName().toString()));
            if (minecraft.player != null) {
                minecraft.player.displayClientMessage(Component.translatable("screen.wapiticraft_tools.piano_roll.status.midi_created_folder", destination.getFileName().toString()), true);
            }
        } catch (IOException | javax.sound.midi.InvalidMidiDataException | RuntimeException exception) {
            screen.setStatus(UiText.string("screen.wapiticraft_tools.piano_roll.status.export_failed", exception.getMessage()));
            WapiticraftTools.LOGGER.error("Échec de l’export du Drum Roll vers {}", destination, exception);
        }
    }

    private static void openMidiPicker(Screen returnTo, PianoRollScreen currentEditor) {
        Minecraft minecraft = Minecraft.getInstance();
        Path directory = minecraft.gameDirectory.toPath().resolve("midi_files").toAbsolutePath().normalize();
        minecraft.setScreen(new PianoRollFileScreen(currentEditor, directory, path -> {
            try {
                PianoRollMidi.ImportResult imported = PianoRollMidi.read(path);
                PianoRollScreen editor = createPianoRoll(returnTo, imported.document(), stripMidiExtension(path.getFileName().toString()));
                String status = UiText.string("screen.wapiticraft_tools.piano_roll.status.midi_opened", path.getFileName().toString());
                if (!imported.warnings().isEmpty()) status += " — " + UiText.string("screen.wapiticraft_tools.piano_roll.status.import_warnings");
                editor.setStatus(status);
                minecraft.setScreen(editor);
            } catch (IOException | javax.sound.midi.InvalidMidiDataException | RuntimeException exception) {
                currentEditor.setStatus(UiText.string("screen.wapiticraft_tools.piano_roll.status.read_failed", exception.getMessage()));
                WapiticraftTools.LOGGER.error("Échec de l’import MIDI depuis {}", path, exception);
                minecraft.setScreen(currentEditor);
            }
        }));
    }

    private static String stripMidiExtension(String fileName) {
        return fileName.replaceFirst("(?i)\\.(mid|midi)$", "");
    }

    private static void exportPianoRoll(PianoRollScreen screen, String requestedName, PianoRollDocument document) {
        Minecraft minecraft = Minecraft.getInstance();
        String baseName = requestedName == null ? "" : requestedName.trim();
        baseName = baseName.replaceFirst("(?i)\\.(mid|midi)$", "")
            .replaceAll("[^\\p{L}\\p{N} _.-]", "_")
            .replaceAll("^\\.+", "")
            .trim();
        if (baseName.isEmpty()) baseName = "composition";

        Path midiDirectory = minecraft.gameDirectory.toPath().resolve("midi_files").toAbsolutePath().normalize();
        Path destination = midiDirectory.resolve(baseName + ".mid").normalize();
        if (!midiDirectory.equals(destination.getParent())) {
            screen.setStatus(UiText.string("screen.wapiticraft_tools.common.invalid_filename"));
            return;
        }

        Runnable writeFile = () -> {
            try {
                PianoRollMidi.write(document, destination);
                screen.setStatus(UiText.string("screen.wapiticraft_tools.piano_roll.status.midi_created", destination.getFileName().toString()));
                if (minecraft.player != null) {
                    minecraft.player.displayClientMessage(Component.translatable("screen.wapiticraft_tools.piano_roll.status.midi_created_folder", destination.getFileName().toString()), true);
                }
            } catch (IOException | javax.sound.midi.InvalidMidiDataException | RuntimeException exception) {
                screen.setStatus(UiText.string("screen.wapiticraft_tools.piano_roll.status.export_failed", exception.getMessage()));
                WapiticraftTools.LOGGER.error("Échec de l’export MIDI vers {}", destination, exception);
            } finally {
                minecraft.setScreen(screen);
            }
        };

        if (Files.exists(destination)) {
            minecraft.setScreen(new ConfirmScreen(confirmed -> {
                if (confirmed) writeFile.run();
                else minecraft.setScreen(screen);
            }, Component.translatable("screen.wapiticraft_tools.soundkit.replace_midi_title"),
                Component.translatable("screen.wapiticraft_tools.soundkit.replace_midi_message", destination.getFileName().toString()),
                Component.translatable("screen.wapiticraft_tools.common.replace"), Component.translatable("screen.wapiticraft_tools.common.cancel")));
        } else {
            writeFile.run();
        }
    }

    private static final class SoundKitScreen extends Screen {
        private int selected;
        private List<SoundPreset> presets = List.of();
        private final Map<String, SoundChoice> selections = new LinkedHashMap<>();
        private String drumKitId = "wapiticraft";
        private boolean selectionsInitialized;
        private String status = UiText.string("screen.wapiticraft_tools.soundkit.status.loading_presets");
        private int scrollRow;
        private boolean generating;

        private SoundKitScreen(int selected) {
            super(Component.translatable("screen.wapiticraft_tools.soundkit.title"));
            this.selected = selected;
        }

        @Override
        protected void init() {
            try {
                presets = SoundKitPackBuilder.loadPresets();
                if (!selectionsInitialized && !presets.isEmpty()) {
                    applyPreset(presets.get(Math.floorMod(selected, presets.size())));
                    selectionsInitialized = true;
                }
                if (presets.isEmpty()) {
                    status = UiText.string("screen.wapiticraft_tools.soundkit.status.no_presets");
                } else if (status.equals(UiText.string("screen.wapiticraft_tools.soundkit.status.loading_presets"))) {
                    status = UiText.string("screen.wapiticraft_tools.soundkit.status.choose_sounds");
                }
            } catch (IOException exception) {
                status = exception.getMessage();
            }

            int center = width / 2;
            int controlsY = 30;
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.soundkit.previous_preset"), button -> changePreset(-1)).bounds(center - 210, controlsY, 95, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.soundkit.apply"), button -> applyCurrentPreset()).bounds(center - 105, controlsY, 105, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.soundkit.next_preset"), button -> changePreset(1)).bounds(center + 10, controlsY, 95, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.soundkit.original"), button -> original()).bounds(center + 115, controlsY, 95, 20).build());

            int tableTop = 82;
            int tableBottom = height - 58;
            int visibleRows = Math.max(1, (tableBottom - tableTop) / 20);
            int first = Math.min(scrollRow, Math.max(0, SoundKitPackBuilder.STOPS.length - visibleRows));
            int left = 22;
            int stopWidth = Math.max(84, width / 5);
            int octaveWidth = 72;
            int kitWidth = Math.max(130, width - left * 2 - stopWidth - octaveWidth - 54);
            for (int index = first; index < Math.min(SoundKitPackBuilder.STOPS.length, first + visibleRows); index++) {
                Stop stop = SoundKitPackBuilder.STOPS[index];
                int rowY = tableTop + (index - first) * 20;
                SoundChoice choice = selections.getOrDefault(stop.folder(), new SoundChoice("original", 0));
                int x = left + stopWidth;
                addRenderableWidget(Button.builder(Component.literal("<"), button -> cycleKit(stop.folder(), -1)).bounds(x, rowY, 18, 18).build());
                addRenderableWidget(Button.builder(Component.literal(SoundKitPackBuilder.shortKit(choice.kitId())), button -> cycleKit(stop.folder(), 1)).bounds(x + 20, rowY, kitWidth, 18).build());
                x += kitWidth + 24;
                addRenderableWidget(Button.builder(Component.literal("-"), button -> changeOctave(stop.folder(), -1)).bounds(x, rowY, 18, 18).build());
                addRenderableWidget(Button.builder(Component.literal(Integer.toString(choice.octave())), button -> resetOctave(stop.folder())).bounds(x + 20, rowY, 30, 18).build());
                addRenderableWidget(Button.builder(Component.literal("+"), button -> changeOctave(stop.folder(), 1)).bounds(x + 52, rowY, 18, 18).build());
            }

            int y = height - 30;
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.soundkit.drum_kit"), button -> minecraft.setScreen(new DrumKitScreen(this))).bounds(center - 250, y, 120, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.soundkit.generate_pack"), button -> generate()).bounds(center - 120, y, 170, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.soundkit.voice"), button -> minecraft.setScreen(new VoiceScreen(this))).bounds(center + 60, y, 100, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.close"), button -> onClose()).bounds(center + 170, y, 80, 20).build());
        }

        private void changePreset(int direction) {
            if (presets.isEmpty()) return;
            selected = Math.floorMod(selected + direction, presets.size());
            status = UiText.string("screen.wapiticraft_tools.soundkit.status.preset_selected", presets.get(selected).name());
            clearWidgets();
            init();
        }

        private void applyCurrentPreset() {
            if (presets.isEmpty()) return;
            applyPreset(presets.get(Math.floorMod(selected, presets.size())));
            status = UiText.string("screen.wapiticraft_tools.soundkit.status.preset_applied", presets.get(selected).name());
            clearWidgets();
            init();
        }

        private void applyPreset(SoundPreset preset) {
            selections.clear();
            selections.putAll(preset.choices());
            drumKitId = SoundKitPackBuilder.isValidDrumKit(preset.drumKitId()) ? preset.drumKitId() : "wapiticraft";
            scrollRow = 0;
        }

        private void original() {
            selections.clear();
            for (int index = 0; index < presets.size(); index++) {
                if ("Défaut".equals(presets.get(index).name())) {
                    selected = index;
                    break;
                }
            }
            status = UiText.string("screen.wapiticraft_tools.soundkit.status.default_applied");
            clearWidgets();
            init();
        }

        private void cycleKit(String stop, int direction) {
            SoundChoice current = selections.getOrDefault(stop, new SoundChoice("original", 0));
            List<String> kits = SoundKitPackBuilder.availableKitIds();
            int index = kits.indexOf(current.kitId());
            String next = kits.get(Math.floorMod(index + direction, kits.size()));
            selections.put(stop, new SoundChoice(next, current.octave()));
            clearWidgets();
            init();
        }

        private void changeOctave(String stop, int direction) {
            SoundChoice current = selections.getOrDefault(stop, new SoundChoice("original", 0));
            selections.put(stop, new SoundChoice(current.kitId(), Math.max(-2, Math.min(2, current.octave() + direction))));
            clearWidgets();
            init();
        }

        private void resetOctave(String stop) {
            SoundChoice current = selections.getOrDefault(stop, new SoundChoice("original", 0));
            selections.put(stop, new SoundChoice(current.kitId(), 0));
            clearWidgets();
            init();
        }

        private void generate() {
            if (presets.isEmpty() || generating) return;
            String name = presets.get(Math.floorMod(selected, presets.size())).name();
            SoundPreset preset = new SoundPreset(name, Map.copyOf(selections), drumKitId);
            Path gameDirectory = minecraft.gameDirectory.toPath();
            try {
                Path studioDirectory = SoundKitPackBuilder.studioDirectory(gameDirectory);
                generating = true;
                status = UiText.string("screen.wapiticraft_tools.soundkit.status.generating", name);
                Thread worker = new Thread(() -> {
                    try {
                        Path pack = SoundKitPackBuilder.generate(preset, gameDirectory, studioDirectory);
                        minecraft.execute(() -> activateGeneratedPack(pack));
                    } catch (Exception exception) {
                        minecraft.execute(() -> {
                            generating = false;
                            status = UiText.string("screen.wapiticraft_tools.soundkit.status.generate_failed", exception.getMessage());
                        });
                    }
                }, "Wapiticraft-sound-kit-generator");
                worker.setDaemon(true);
                worker.start();
            } catch (IOException exception) {
                status = UiText.string("screen.wapiticraft_tools.soundkit.status.error", exception.getMessage());
            }
        }

        private void activateGeneratedPack(Path packFile) {
            try {
                Minecraft client = Minecraft.getInstance();
                PackRepository repository = client.getResourcePackRepository();
                repository.reload();

                String packId = "file/" + packFile.getFileName();
                if (!repository.isAvailable(packId)) {
                    throw new IOException("Minecraft ne détecte pas le pack généré : " + packFile.getFileName());
                }

                List<String> selectedPackIds = new ArrayList<>(repository.getSelectedIds());
                selectedPackIds.remove(packId);
                selectedPackIds.remove("file/Wapiticraft - Ma configuration.zip");
                // Minecraft lit les packs du dernier vers le premier : le dernier gagne en priorité.
                selectedPackIds.add(packId);
                repository.setSelected(selectedPackIds);

                List<String> activePackIds = new ArrayList<>(repository.getSelectedIds());
                if (!activePackIds.contains(packId)) {
                    throw new IOException("Minecraft n’a pas pu activer le pack généré.");
                }
                client.options.resourcePacks = activePackIds;
                client.options.save();
                status = UiText.string("screen.wapiticraft_tools.soundkit.status.reload");

                client.reloadResourcePacks().whenComplete((ignored, error) -> client.execute(() -> {
                    generating = false;
                    if (error != null) {
                        status = UiText.string("screen.wapiticraft_tools.soundkit.status.reload_failed", error.getMessage());
                    } else {
                        status = UiText.string("screen.wapiticraft_tools.soundkit.status.success");
                    }
                }));
            } catch (Exception exception) {
                generating = false;
                status = UiText.string("screen.wapiticraft_tools.soundkit.status.activate_failed", exception.getMessage());
            }
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            // Le fond vanilla (avec son flou) doit être dessiné AVANT notre panneau.
            // Appeler super.render() ici le redessinait au-dessus de tous nos textes.
            renderBackground(graphics, mouseX, mouseY, partialTick);
            graphics.fill(0, 0, width, height, 0xEE232A23);
            graphics.fill(18, 18, width - 18, height - 18, 0xFF303A30);
            graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.soundkit.title"), width / 2, 10, 0xFFFFDC6E);

            if (presets.isEmpty()) {
                drawWrapped(graphics, status, 30, 60, width - 60, 0xFFFF8080);
            } else {
                SoundPreset preset = presets.get(Math.floorMod(selected, presets.size()));
                graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.soundkit.preset_position", preset.name(), selected + 1, presets.size()), width / 2, 56, 0xFFB4D2B4);
                int tableTop = 82;
                int tableBottom = height - 58;
                int visibleRows = Math.max(1, (tableBottom - tableTop) / 20);
                int maximum = Math.max(0, SoundKitPackBuilder.STOPS.length - visibleRows);
                scrollRow = Math.min(scrollRow, maximum);
                int first = scrollRow;
                int left = 22;
                int stopWidth = Math.max(84, width / 5);
                graphics.drawString(font, Component.translatable("screen.wapiticraft_tools.soundkit.register"), left, tableTop - 11, 0xFFFFDC6E);
                graphics.drawString(font, Component.translatable("screen.wapiticraft_tools.soundkit.instrument"), left + stopWidth, tableTop - 11, 0xFFFFDC6E);
                graphics.drawString(font, Component.translatable("screen.wapiticraft_tools.soundkit.octave"), width - 88, tableTop - 11, 0xFFFFDC6E);
                graphics.enableScissor(12, tableTop, width - 12, tableBottom);
                for (int index = first; index < Math.min(SoundKitPackBuilder.STOPS.length, first + visibleRows); index++) {
                    Stop stop = SoundKitPackBuilder.STOPS[index];
                    int rowY = tableTop + (index - first) * 20;
                    graphics.fill(18, rowY - 1, width - 18, rowY + 18, (index & 1) == 0 ? 0x553B483B : 0x332A342A);
                    graphics.drawString(font, stop.name(), left, rowY + 5, 0xFFFFFFFF);
                }
                graphics.disableScissor();
                if (maximum > 0) {
                    int barHeight = Math.max(12, (tableBottom - tableTop) * visibleRows / SoundKitPackBuilder.STOPS.length);
                    int barY = tableTop + (tableBottom - tableTop - barHeight) * scrollRow / maximum;
                    graphics.fill(width - 16, tableTop, width - 12, tableBottom, 0xFF202820);
                    graphics.fill(width - 16, barY, width - 12, barY + barHeight, 0xFFB4D2B4);
                }
                graphics.drawString(font, Component.translatable("screen.wapiticraft_tools.soundkit.scroll_hint", first + 1, Math.min(SoundKitPackBuilder.STOPS.length, first + visibleRows), SoundKitPackBuilder.STOPS.length), 22, height - 52, 0xFFB4D2B4);
                drawWrapped(graphics, status, 22, height - 42, width - 44, 0xFFFFFFFF);
            }
            for (Renderable renderable : renderables) {
                renderable.render(graphics, mouseX, mouseY, partialTick);
            }
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
            if (!presets.isEmpty()) {
                int visibleRows = Math.max(1, (height - 58 - 82) / 20);
                int maximum = Math.max(0, SoundKitPackBuilder.STOPS.length - visibleRows);
                scrollRow = Math.max(0, Math.min(maximum, scrollRow - (int) Math.signum(deltaY)));
                clearWidgets();
                init();
                return true;
            }
            return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
        }

        private void drawWrapped(GuiGraphics graphics, String text, int x, int y, int maxWidth, int color) {
            int offset = 0;
            for (var line : font.split(Component.literal(text), maxWidth)) {
                graphics.drawString(font, line, x, y + offset, color);
                offset += 11;
            }
        }
    }

    /** Separate picker for the drum sound bank; organ stop selections remain on the main screen. */
    private static final class DrumKitScreen extends Screen {
        private final SoundKitScreen parent;

        private DrumKitScreen(SoundKitScreen parent) {
            super(Component.translatable("screen.wapiticraft_tools.soundkit.drum_kit_title"));
            this.parent = parent;
        }

        @Override
        protected void init() {
            addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(width / 2 - 65, height / 2 + 56, 130, 20).build());
        }

        @Override
        public void onClose() {
            Minecraft.getInstance().setScreen(parent);
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            renderBackground(graphics, mouseX, mouseY, partialTick);
            graphics.fill(0, 0, width, height, 0xEE232A23);
            graphics.fill(18, 18, width - 18, height - 18, 0xFF303A30);
            graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.soundkit.drum_kit_title"), width / 2, height / 2 - 65, 0xFFFFDC6E);
            graphics.drawCenteredString(font, SoundKitPackBuilder.drumKitName("wapiticraft"), width / 2, height / 2 - 36, 0xFFECECE8);
            graphics.drawCenteredString(font, SoundKitPackBuilder.drumKitLicense("wapiticraft"), width / 2, height / 2 - 16, 0xFFB4D2B4);
            int textY = height / 2 + 6;
            for (var line : font.split(Component.translatable("screen.wapiticraft_tools.soundkit.drum_kit_help"),
                    Math.max(80, Math.min(290, width - 40)))) {
                graphics.drawCenteredString(font, line, width / 2, textY, 0xFFB4D2B4);
                textY += 11;
            }
            for (Renderable renderable : renderables) renderable.render(graphics, mouseX, mouseY, partialTick);
        }
    }

    /** Enregistre des notes vocales localement ; aucun son ni fichier ne passe par le serveur. */
    private static final class VoiceScreen extends Screen {
        private static final String[] NOTES = {"C1", "C2", "C3", "C4", "C5"};
        private final SoundKitScreen parent;
        private String note = "C3";
        private EditBox kitName;
        private String status = UiText.string("screen.wapiticraft_tools.voice_assistant.status.ready");
        private volatile boolean recording;
        private volatile int progress;
        private int contentLeft;
        private int contentWidth;
        private int noteButtonsX;
        private int noteButtonWidth;
        private int notesY;
        private int progressY;
        private int statusY;
        private int statusBottom;

        private VoiceScreen(SoundKitScreen parent) {
            super(Component.translatable("screen.wapiticraft_tools.voice_assistant.title"));
            this.parent = parent;
        }

        @Override
        protected void init() {
            contentWidth = Math.max(120, Math.min(width - 32, 360));
            contentLeft = (width - contentWidth) / 2;
            int center = width / 2;
            int nameWidth = Math.min(240, contentWidth);
            int nameX = center - nameWidth / 2;
            kitName = addRenderableWidget(new EditBox(font, nameX, 40, nameWidth, 20, Component.translatable("screen.wapiticraft_tools.voice_assistant.kit_name")));
            kitName.setMaxLength(40);
            kitName.setValue("Mon instrument");

            notesY = 82;
            int noteGap = 4;
            noteButtonWidth = Math.max(20, Math.min(44, (contentWidth - noteGap * (NOTES.length - 1)) / NOTES.length));
            int notesWidth = NOTES.length * noteButtonWidth + noteGap * (NOTES.length - 1);
            noteButtonsX = center - notesWidth / 2;
            for (int index = 0; index < NOTES.length; index++) {
                String candidate = NOTES[index];
                addRenderableWidget(Button.builder(Component.literal(candidate), button -> {
                    note = candidate;
                    status = UiText.string("screen.wapiticraft_tools.voice_assistant.status.target_note", note);
                }).bounds(noteButtonsX + index * (noteButtonWidth + noteGap), notesY, noteButtonWidth, 20).build());
            }
            int listenWidth = Math.min(150, contentWidth);
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.voice_assistant.listen_note"), button -> playReference()).bounds(center - listenWidth / 2, 108, listenWidth, 20).build());

            progressY = 140;
            boolean stackActions = contentWidth < 280;
            int primaryY = height - (stackActions ? 52 : 30);
            if (stackActions) {
                int gap = 6;
                int primaryWidth = (contentWidth - gap) / 2;
                addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.voice_assistant.record_5s_short"), button -> record()).bounds(contentLeft, primaryY, primaryWidth, 20).build());
                addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.voice_assistant.create_kit"), button -> build()).bounds(contentLeft + primaryWidth + gap, primaryY, contentWidth - primaryWidth - gap, 20).build());
                int backWidth = Math.min(90, contentWidth);
                addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.back"), button -> minecraft.setScreen(parent)).bounds(center - backWidth / 2, height - 27, backWidth, 20).build());
            } else {
                int gap = 8;
                int backWidth = Math.min(68, Math.max(54, contentWidth / 5));
                int remaining = contentWidth - backWidth - gap * 2;
                int recordWidth = Math.max(82, remaining * 42 / 100);
                int buildWidth = remaining - recordWidth;
                addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.voice_assistant.record_5s"), button -> record()).bounds(contentLeft, primaryY, recordWidth, 20).build());
                addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.voice_assistant.create_kit"), button -> build()).bounds(contentLeft + recordWidth + gap, primaryY, buildWidth, 20).build());
                addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.back"), button -> minecraft.setScreen(parent)).bounds(contentLeft + recordWidth + gap + buildWidth + gap, primaryY, backWidth, 20).build());
            }
            statusY = 168;
            statusBottom = primaryY - 5;
        }

        private void record() {
            if (recording) return;
            recording = true;
            progress = 0;
            status = UiText.string("screen.wapiticraft_tools.voice_assistant.status.recording", note);
            new Thread(() -> {
                try {
                    VoiceKit.record(kitId(), note, value -> progress = value);
                    minecraft.execute(() -> status = UiText.string("screen.wapiticraft_tools.voice_assistant.status.note_saved", note));
                } catch (Exception exception) {
                    minecraft.execute(() -> status = UiText.string("screen.wapiticraft_tools.voice_assistant.status.mic_error", exception.getMessage()));
                } finally {
                    recording = false;
                }
            }, "Wapiticraft-voice-recorder").start();
        }

        private void build() {
            if (recording) return;
            status = UiText.string("screen.wapiticraft_tools.voice_assistant.status.building");
            new Thread(() -> {
                try {
                    VoiceKit.build(kitId(), kitName.getValue());
                    minecraft.execute(() -> status = UiText.string("screen.wapiticraft_tools.voice_assistant.status.kit_ready", kitName.getValue()));
                } catch (Exception exception) {
                    minecraft.execute(() -> status = UiText.string("screen.wapiticraft_tools.voice_assistant.status.create_failed", exception.getMessage()));
                }
            }, "Wapiticraft-voice-builder").start();
        }

        private String kitId() {
            return VoiceKit.personalKitId(kitName.getValue());
        }

        private void playReference() {
            status = UiText.string("screen.wapiticraft_tools.voice_assistant.status.reference", note);
            new Thread(() -> {
                try {
                    VoiceKit.playReference(note);
                } catch (Exception exception) {
                    minecraft.execute(() -> status = UiText.string("screen.wapiticraft_tools.voice_assistant.status.play_failed", exception.getMessage()));
                }
            }, "Wapiticraft-reference-tone").start();
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            renderBackground(graphics, mouseX, mouseY, partialTick);
            graphics.fill(0, 0, width, height, 0xEE232A23);
            graphics.fill(18, 18, width - 18, height - 18, 0xFF303A30);
            graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.voice_assistant.title"), width / 2, 15, 0xFFFFDC6E);
            graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.voice_assistant.kit_name"), width / 2, 28, 0xFFB4D2B4);
            graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.voice_assistant.instructions"), width / 2, 67, 0xFFFFFFFF);
            int selectedIndex = java.util.Arrays.asList(NOTES).indexOf(note);
            if (selectedIndex >= 0) {
                int selectedX = noteButtonsX + selectedIndex * (noteButtonWidth + 4);
                graphics.fill(selectedX - 1, notesY - 1, selectedX + noteButtonWidth + 1, notesY + 21, 0xFFFFDC6E);
            }
            graphics.fill(contentLeft, progressY, contentLeft + contentWidth, progressY + 12, 0xFF202820);
            graphics.fill(contentLeft, progressY, contentLeft + (contentWidth * progress / 100), progressY + 12, recording ? 0xFFFFDC6E : 0xFFB4D2B4);
            graphics.drawCenteredString(font, recording ? "Enregistrement : " + progress + " %" : "Note cible : " + note, width / 2, progressY + 15, 0xFFFFFFFF);
            drawWrapped(graphics, status, contentLeft, statusY, contentWidth, recording ? 0xFFFFDC6E : 0xFFFFFFFF, statusBottom);
            for (Renderable renderable : renderables) renderable.render(graphics, mouseX, mouseY, partialTick);
        }

        private void drawWrapped(GuiGraphics graphics, String text, int x, int y, int maxWidth, int color, int bottom) {
            int offset = 0;
            for (var line : font.split(Component.literal(text), maxWidth)) {
                if (y + offset + 9 > bottom) break;
                graphics.drawString(font, line, x, y + offset, color);
                offset += 11;
            }
        }
    }

    private record SoundPreset(String name, Map<String, SoundChoice> choices, String drumKitId) {
        List<String> summary() {
            List<String> lines = new ArrayList<>();
            for (Stop stop : SoundKitPackBuilder.STOPS) {
                SoundChoice choice = choices.get(stop.folder());
                if (choice != null && !"original".equals(choice.kitId())) lines.add(stop.name() + " → " + SoundKitPackBuilder.prettyKit(choice.kitId()));
            }
            lines.add("Drums → " + SoundKitPackBuilder.drumKitName(drumKitId).getString());
            return lines.isEmpty() ? List.of("Aucun remplacement : preset original.") : lines;
        }
    }

    private record SoundChoice(String kitId, int octave) {}
    private record Stop(String name, String folder, String prefix) {}

    private static final class VoiceKit {
        private static final String[] NOTES = {"C5", "C4", "C3", "C2", "C1"};
        private static final String[] SIZES = {"superhigh", "high", "medium", "low", "deep"};
        /*
         * Sound of Steam's Diapason samples are arranged by physical pipe size:
         * superhigh (tiny), high (small), medium, low (large), deep (huge).
         * Their unextended reference pitches are F#6, F#5, F#4, F#3 and F#2.
         * L'assistant étiquette ses cinq prises C1 à C5, mais les aligne sur
         * les cinq registres réellement utilisables : C1=deep, C2=low,
         * C3=medium, C4=high et C5=superhigh. Cela évite les deux notes
         * très graves et peu chantables de la table MIDI brute.
         *
         * The assistant remains self-contained: depending directly on pipeorgans' client
         * SoundEvent would make this screen fail when that optional mod is not loaded.
         */
        private static final Map<String, ReferenceTone> REFERENCE_TONES = Map.of(
            "C1", new ReferenceTone(65.4063913251, "deep"),
            "C2", new ReferenceTone(130.8127826503, "low"),
            "C3", new ReferenceTone(261.6255653006, "medium"),
            "C4", new ReferenceTone(523.2511306012, "high"),
            "C5", new ReferenceTone(1046.5022612024, "superhigh")
        );

        private interface Progress { void set(int value); }
        private record ReferenceTone(double frequency, String diapasonRange) {}

        private static void record(String kitId, String note, Progress progress) throws Exception {
            AudioFormat format = new AudioFormat(44_100, 16, 1, true, false);
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
            if (!AudioSystem.isLineSupported(info)) throw new IOException("Le micro système n'est pas disponible pour Java.");
            TargetDataLine line = (TargetDataLine) AudioSystem.getLine(info);
            try {
                line.open(format);
                line.start();
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                long end = System.nanoTime() + 5_000_000_000L;
                while (System.nanoTime() < end) {
                    int amount = line.read(buffer, 0, buffer.length);
                    if (amount > 0) bytes.write(buffer, 0, amount);
                    progress.set((int) Math.min(100, Math.max(0, (5_000_000_000L - (end - System.nanoTime())) / 50_000_000L)));
                }
                Path output = takes(kitId).resolve(note + ".wav");
                Files.createDirectories(output.getParent());
                try (AudioInputStream audio = new AudioInputStream(new ByteArrayInputStream(bytes.toByteArray()), format, bytes.size() / format.getFrameSize())) {
                    AudioSystem.write(audio, AudioFileFormat.Type.WAVE, output.toFile());
                }
            } finally {
                line.stop();
                line.close();
            }
        }

        private static void build(String kitId, String displayName) throws Exception {
            Path takes = takes(kitId);
            if (!Files.isDirectory(takes)) throw new IOException("Enregistre au moins une note avant de créer le kit.");
            Path output = takes.getParent();
            for (int index = 0; index < NOTES.length; index++) {
                String target = NOTES[index];
                Path source = closestTake(takes, target);
                if (source == null) throw new IOException("Enregistre au moins une note avant de créer le kit.");
                int sourceOctave = Integer.parseInt(source.getFileName().toString().substring(1, 2));
                int targetOctave = Integer.parseInt(target.substring(1));
                double ratio = Math.pow(2.0, targetOctave - sourceOctave);
                Process process = externalTool(List.of("ffmpeg", "-y", "-v", "error", "-i", source.toString(), "-af",
                    "asetrate=44100*" + ratio + ",aresample=48000,highpass=f=25,lowpass=f=18000,volume=-3dB",
                    "-ar", "48000", "-ac", "2", "-c:a", "libvorbis", "-q:a", "5", output.resolve(SIZES[index] + ".ogg").toString())).start();
                String log = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                if (process.waitFor() != 0) throw new IOException("FFmpeg n'a pas pu créer le kit : " + log);
            }
            Properties info = new Properties();
            info.setProperty("name", displayName.trim().isEmpty() ? "Mon instrument" : displayName.trim());
            try (OutputStream stream = Files.newOutputStream(output.resolve("wapiticraft-kit.properties"))) {
                info.store(stream, "Kit personnel Wapiticraft");
            }
        }

        private static void playReference(String note) throws Exception {
            ReferenceTone reference = REFERENCE_TONES.get(note);
            if (reference == null) throw new IOException(UiText.string("screen.wapiticraft_tools.voice_assistant.status.unknown_note", note));
            AudioFormat format = new AudioFormat(44_100, 16, 1, true, false);
            byte[] data = new byte[44_100 * 2 * 2]; // deux secondes
            for (int sample = 0; sample < 88_200; sample++) {
                double envelope = Math.min(1.0, Math.min(sample / 2205.0, (88_200 - sample) / 2205.0));
                double phase = 2.0 * Math.PI * reference.frequency() * sample / 44_100.0;
                // Une petite registration de diapason rend la fondamentale grave
                // nettement audible, sans changer sa hauteur ni dépendre du mod.
                double diapason = Math.sin(phase)
                    + 0.42 * Math.sin(phase * 2.0)
                    + 0.18 * Math.sin(phase * 3.0)
                    + 0.08 * Math.sin(phase * 4.0);
                short value = (short) (diapason * 0.19 * envelope * Short.MAX_VALUE);
                data[sample * 2] = (byte) value;
                data[sample * 2 + 1] = (byte) (value >>> 8);
            }
            try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
                line.open(format);
                line.start();
                line.write(data, 0, data.length);
                line.drain();
            }
        }

        private static Path closestTake(Path folder, String target) throws IOException {
            int wanted = Integer.parseInt(target.substring(1));
            Path best = null;
            int distance = Integer.MAX_VALUE;
            try (var files = Files.list(folder)) {
                for (Path file : files.filter(path -> path.getFileName().toString().matches("C[1-5]\\.wav")).toList()) {
                    int octave = Integer.parseInt(file.getFileName().toString().substring(1, 2));
                    if (Math.abs(octave - wanted) < distance) {
                        best = file;
                        distance = Math.abs(octave - wanted);
                    }
                }
            }
            return best;
        }

        private static String personalKitId(String displayName) {
            String safe = displayName == null ? "" : displayName.trim().toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
            return "personal/" + (safe.isEmpty() ? "mon-instrument" : safe);
        }

        private static Path takes(String kitId) throws IOException {
            return SoundKitPackBuilder.studioDirectory().resolve("sound-kits").resolve(kitId).resolve("takes");
        }
    }

    /** Génère exactement le même type de pack de ressources que Sound Kit Studio. */
    private static final class SoundKitPackBuilder {
        private static final String[] SIZES = {"superhigh", "high", "medium", "low", "deep"};
        private static final List<String> BASE_KIT_IDS = List.of(
            "original", "free/salamander-piano", "free/electric-piano-fm", "free/tonewheel-organ", "free/pipe-organ-cc0",
            "free/trumpet-vsco", "free/oboe-vsco", "free/violin-vsco", "free/orchestral-flute", "free/orchestral-clarinet",
            "free/orchestral-bassoon", "free/orchestral-cello", "free/orchestral-viola", "free/orchestral-contrabass",
            "free/orchestral-french-horn", "free/orchestral-trombone", "free/orchestral-harp", "free/tenor-saxophone-vcsl",
            "free/electric-guitar-clean", "free/electric-bass-jazz", "free/techno-bass", "free/techno-saw-lead", "free/techno-pad");
        private static final Stop[] STOPS = {
            new Stop("Bassoon", "bassoon", "bs_"), new Stop("Chamade", "chamade", "ch_"),
            new Stop("Diapason", "diapason", "d_"), new Stop("English Horn", "english_horn", "eh_"),
            new Stop("Gamba", "gamba", "gm_"), new Stop("Gedeckt", "gedeckt", "g_"),
            new Stop("Haunted Whistle", "haunted_whistle", "hw_"), new Stop("Hohlflute", "hohlflute", "hf_"),
            new Stop("Krummhorn", "krummhorn", "kh_"), new Stop("Nasard", "nasard", "n_"),
            new Stop("Oktav", "oktav", "ok_"), new Stop("Open Wood", "open_wood", "ow_"),
            new Stop("Piccolo", "piccolo", "p_"), new Stop("Posaune", "posaune", "ps_"),
            new Stop("Prestant", "prestant", "pr_"), new Stop("Rohrflote", "rohrflote", "rf_"),
            new Stop("Subbass", "subbass", "s_"), new Stop("Tierce", "tierce", "ti_"),
            new Stop("Trompette", "trompette", "t_"), new Stop("Untersatz", "untersatz", "u_"),
            new Stop("Viola", "viola", "vi_"), new Stop("Vox Celeste", "vox_celeste", "vc_"), new Stop("Vox Humana", "vox_humana", "vh_")
        };

        private static List<SoundPreset> loadPresets() throws IOException {
            Path studio = studioDirectory();
            List<SoundPreset> result = new ArrayList<>();
            // Aucun remplacement : les sons d'origine restent intégralement actifs.
            result.add(new SoundPreset("Défaut", Map.of(), "wapiticraft"));
            for (Path folder : List.of(studio.resolve("presets/builtin"), studio.resolve("presets/mes-presets"))) {
                if (!Files.isDirectory(folder)) continue;
                try (var files = Files.list(folder)) {
                    for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".wapiti-preset")).sorted().toList()) {
                        result.add(readPreset(file));
                    }
                }
            }
            return result;
        }

        private static List<String> availableKitIds() {
            List<String> result = new ArrayList<>(BASE_KIT_IDS);
            try {
                Path personal = studioDirectory().resolve("sound-kits/personal");
                if (Files.isDirectory(personal)) {
                    try (var folders = Files.list(personal)) {
                        for (Path folder : folders.filter(Files::isDirectory).sorted().toList()) {
                            String id = "personal/" + folder.getFileName();
                            if (!result.contains(id)) result.add(id);
                        }
                    }
                }
            } catch (IOException ignored) {
                // La bibliothèque peut être absente pendant le tout premier lancement.
            }
            return result;
        }

        private static boolean isValidDrumKit(String id) {
            return "wapiticraft".equals(id);
        }

        private static Component drumKitName(String id) {
            return Component.translatable("screen.wapiticraft_tools.soundkit.drumkit.wapiticraft");
        }

        private static Component drumKitLicense(String id) {
            return Component.translatable("screen.wapiticraft_tools.soundkit.drumkit.license.cc0");
        }

        private static SoundPreset readPreset(Path file) throws IOException {
            Properties data = new Properties();
            try (InputStream input = Files.newInputStream(file)) { data.load(input); }
            if (!"1".equals(data.getProperty("format"))) throw new IOException("Preset incompatible : " + file.getFileName());
            Map<String, SoundChoice> choices = new LinkedHashMap<>();
            for (Stop stop : STOPS) {
                String raw = data.getProperty("stop." + stop.folder());
                if (raw == null) continue;
                String[] parts = raw.split("\\|", -1);
                if (parts.length != 2) throw new IOException("Preset invalide : " + file.getFileName());
                choices.put(stop.folder(), new SoundChoice(parts[0], Integer.parseInt(parts[1])));
            }
            String drumKit = data.getProperty("drumKit", "wapiticraft");
            if ("minecraft".equals(drumKit)) drumKit = "wapiticraft";
            return new SoundPreset(data.getProperty("name", file.getFileName().toString()), choices,
                isValidDrumKit(drumKit) ? drumKit : "wapiticraft");
        }

        private static Path generate(SoundPreset preset, Path gameDirectory, Path studio) throws IOException {
            Path resourcePacks = gameDirectory.resolve("resourcepacks");
            Path output = resourcePacks.resolve("Wapiticraft - Real Instruments.zip");
            Files.createDirectories(resourcePacks);
            Path temporaryPack = Files.createTempFile(output.getParent(), "wapiticraft-sound-kit-", ".zip");
            try {
                try (OutputStream raw = Files.newOutputStream(temporaryPack); ZipOutputStream zip = new ZipOutputStream(raw)) {
                    JsonObject metadata = new JsonObject();
                    JsonObject packMetadata = new JsonObject();
                    packMetadata.addProperty("pack_format", 34);
                    packMetadata.addProperty("description", "Wapiticraft — " + preset.name());
                    metadata.add("pack", packMetadata);
                    put(zip, "pack.mcmeta", new Gson().toJson(metadata) + "\n");
                    for (Stop stop : STOPS) {
                        SoundChoice choice = preset.choices().get(stop.folder());
                        if (choice == null || "original".equals(choice.kitId())) continue;
                        Path kit = studio.resolve("sound-kits").resolve(choice.kitId());
                        for (String size : SIZES) {
                            Path source = octaveSample(kit, size, choice.octave());
                            if (source == null) throw new IOException("Son introuvable : " + kit.resolve(size + ".ogg").getFileName());
                            zip.putNextEntry(new ZipEntry("assets/pipeorgans/sounds/" + stop.folder() + "/" + stop.prefix() + size + ".ogg"));
                            if (choice.octave() == 0 || isNativeOctaveSample(source, kit, size, choice.octave())) {
                                Files.copy(source, zip);
                            } else {
                                Path transposed = null;
                                try {
                                    transposed = transpose(source, choice.octave());
                                    Files.copy(transposed, zip);
                                } finally {
                                    if (transposed != null) Files.deleteIfExists(transposed);
                                }
                            }
                            zip.closeEntry();
                        }
                    }
                    // The Toolkit JAR supplies the default drum sounds. This organ pack must not
                    // override a player's separate drum resource pack, even when generated at highest priority.
                    put(zip, "README.md", "Generated with WapitiCraft Toolkit.\nPreset: " + preset.name()
                        + "\nThe drum sounds come from the Toolkit or an enabled drum resource pack.\n");
                }
                try {
                    Files.move(temporaryPack, output, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                    Files.move(temporaryPack, output, StandardCopyOption.REPLACE_EXISTING);
                }
                Path previousGeneratedPack = resourcePacks.resolve("Wapiticraft - Ma configuration.zip");
                if (Files.exists(previousGeneratedPack)) {
                    Path backup = resourcePacks.resolve("Wapiticraft - Ma configuration.zip.disabled");
                    for (int suffix = 2; Files.exists(backup); suffix++) {
                        backup = resourcePacks.resolve("Wapiticraft - Ma configuration.zip.disabled-" + suffix);
                    }
                    Files.move(previousGeneratedPack, backup);
                }
            } finally {
                Files.deleteIfExists(temporaryPack);
            }
            return output;
        }

        /**
         * Sound Kit Studio may ship pre-rendered variants in native/oct+N (or
         * native/oct-N).  They are preferable to a generated pitch shift.
         */
        private static Path octaveSample(Path kit, String size, int octave) throws IOException {
            Path base = kit.resolve(size + ".ogg");
            if (octave == 0) return Files.isRegularFile(base) ? base : null;
            String suffix = octave > 0 ? "+" + octave : Integer.toString(octave);
            List<Path> candidates = List.of(
                kit.resolve("native").resolve("oct" + suffix).resolve(size + ".ogg"),
                kit.resolve("native").resolve("octave" + suffix).resolve(size + ".ogg"),
                kit.resolve(size + "-oct" + suffix + ".ogg"),
                kit.resolve(size + "_oct" + suffix + ".ogg")
            );
            for (Path candidate : candidates) {
                if (Files.isRegularFile(candidate)) return candidate;
            }
            return Files.isRegularFile(base) ? base : null;
        }

        private static boolean isNativeOctaveSample(Path source, Path kit, String size, int octave) {
            return octave != 0 && !source.equals(kit.resolve(size + ".ogg"));
        }

        /** Creates one short-lived OGG file, leaving the kit library untouched. */
        private static Path transpose(Path source, int octaves) throws IOException {
            requireCommand("rubberband", "Rubber Band est requis pour transposer les sons. Installe rubberband puis réessaie.");
            requireCommand("ffmpeg", "FFmpeg est requis pour convertir les sons transposés. Installe ffmpeg puis réessaie.");
            Path inputWav = Files.createTempFile("wapiticraft-octave-input-", ".wav");
            Path shiftedWav = Files.createTempFile("wapiticraft-octave-shifted-", ".wav");
            Path ogg = null;
            try {
                ogg = Files.createTempFile("wapiticraft-octave-", ".ogg");
                run("FFmpeg", List.of("ffmpeg", "-y", "-v", "error", "-i", source.toString(), inputWav.toString()));
                run("Rubber Band", List.of("rubberband", "--pitch", Integer.toString(octaves * 12), inputWav.toString(), shiftedWav.toString()));
                run("FFmpeg", List.of("ffmpeg", "-y", "-v", "error", "-i", shiftedWav.toString(), "-c:a", "libvorbis", "-q:a", "5", ogg.toString()));
                return ogg;
            } catch (IOException exception) {
                if (ogg != null) Files.deleteIfExists(ogg);
                throw exception;
            } finally {
                Files.deleteIfExists(inputWav);
                Files.deleteIfExists(shiftedWav);
            }
        }

        private static void requireCommand(String command, String unavailableMessage) throws IOException {
            try {
                Process process = externalTool(List.of(command, "--version")).start();
                String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
                int exitCode = process.waitFor();
                if (exitCode != 0) {
                    throw new IOException(unavailableMessage + " (code " + exitCode + ")" + (output.isEmpty() ? "." : " : " + output));
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException("Vérification de " + command + " interrompue.", exception);
            } catch (IOException exception) {
                if (exception.getMessage() != null && exception.getMessage().startsWith(unavailableMessage)) throw exception;
                throw new IOException(unavailableMessage + " (" + exception.getMessage() + ")", exception);
            }
        }

        private static void run(String tool, List<String> command) throws IOException {
            try {
                Process process = externalTool(command).start();
                String log = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
                if (process.waitFor() != 0) throw new IOException(tool + " n'a pas pu transposer le son" + (log.isEmpty() ? "." : " : " + log));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException(tool + " interrompu pendant la transposition.", exception);
            }
        }

        private static void put(ZipOutputStream zip, String name, String contents) throws IOException {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(contents.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }

        private static Path studioDirectory() throws IOException {
            return studioDirectory(Minecraft.getInstance().gameDirectory.toPath());
        }

        private static Path studioDirectory(Path gameDirectory) throws IOException {
            for (Path current = gameDirectory; current != null; current = current.getParent()) {
                Path candidate = current.resolve("sound-kit-studio");
                if (Files.isDirectory(candidate.resolve("sound-kits"))) return candidate;
            }
            throw new IOException("Sound Kit Studio introuvable. Garde le dossier sound-kit-studio à côté de Wapiticraft.");
        }

        private static String prettyKit(String kit) {
            return kit.replace("free/", "").replace("personal/", "Personnel: ").replace('-', ' ');
        }

        private static String shortKit(String kit) {
            if (kit.startsWith("personal/")) return personalName(kit);
            return switch (kit) {
                case "original" -> "Original";
                case "free/salamander-piano" -> "Piano Salamander";
                case "free/electric-piano-fm" -> "Piano électrique FM";
                case "free/tonewheel-organ" -> "Orgue Tonewheel";
                case "free/pipe-organ-cc0" -> "Orgue à tuyaux";
                case "free/trumpet-vsco" -> "Trompette";
                case "free/oboe-vsco" -> "Hautbois";
                case "free/violin-vsco" -> "Violon";
                case "free/orchestral-flute" -> "Flûte";
                case "free/orchestral-clarinet" -> "Clarinette";
                case "free/orchestral-bassoon" -> "Basson";
                case "free/orchestral-cello" -> "Violoncelle";
                case "free/orchestral-viola" -> "Alto";
                case "free/orchestral-contrabass" -> "Contrebasse";
                case "free/orchestral-french-horn" -> "Cor d'harmonie";
                case "free/orchestral-trombone" -> "Trombone";
                case "free/orchestral-harp" -> "Harpe";
                case "free/tenor-saxophone-vcsl" -> "Saxophone ténor";
                case "free/electric-guitar-clean" -> "Guitare électrique";
                case "free/electric-bass-jazz" -> "Basse électrique";
                case "free/techno-bass" -> "Basse techno";
                case "free/techno-saw-lead" -> "Lead techno";
                case "free/techno-pad" -> "Pad techno";
                case "personal/ma-voix" -> "Ma voix";
                default -> prettyKit(kit);
            };
        }

        private static String personalName(String kit) {
            try {
                Path infoFile = studioDirectory().resolve("sound-kits").resolve(kit).resolve("wapiticraft-kit.properties");
                if (Files.isRegularFile(infoFile)) {
                    Properties info = new Properties();
                    try (InputStream input = Files.newInputStream(infoFile)) { info.load(input); }
                    return info.getProperty("name", "Ma voix");
                }
            } catch (IOException ignored) {}
            String raw = kit.substring("personal/".length()).replace('-', ' ');
            return raw.equals("ma voix") ? "Ma voix" : raw;
        }

    }
}
