package fr.wapiticraft.tools;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import fr.wapiticraft.tools.api.GuitarInstruments;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.sound.SoundEngineLoadEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.ArrayDeque;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.prefs.Preferences;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Independent, client-owned live guitar input and spatial playback. */
@EventBusSubscriber(modid = WapiticraftTools.MOD_ID, value = Dist.CLIENT)
public final class GuitarAudioClient {
    private static final Preferences SETTINGS = Preferences.userNodeForPackage(GuitarAudioClient.class);
    private static final String INPUT_KEY = "guitar_input";
    private static final ConcurrentLinkedQueue<IncomingFrame> INCOMING = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<OutgoingFrame> OUTGOING = new ConcurrentLinkedQueue<>();
    private static final Map<StudioTarget, PlaybackStream> PLAYBACK_STREAMS = new ConcurrentHashMap<>();
    private static final AtomicBoolean DRAIN_SCHEDULED = new AtomicBoolean();
    private static final AtomicBoolean LOGGED_RECEIVE = new AtomicBoolean();
    private static final AtomicBoolean LOGGED_PLAYBACK = new AtomicBoolean();
    private static final AtomicBoolean LOGGED_TRANSMIT = new AtomicBoolean();
    private static final AtomicLong SENT_FRAMES = new AtomicLong();
    private static final AtomicLong RECEIVED_FRAMES = new AtomicLong();
    private static final int GUITAR_PLAYBACK_PREROLL_BUFFERS = 4;
    private static final int MASTER_PLAYBACK_PREROLL_BUFFERS = 2;
    private static final int MAX_QUEUED_INCOMING_FRAMES = 128;
    private static volatile Executor soundExecutor;
    private static volatile BlockPos linkedAmplifier;
    private static volatile StudioTarget linkedStudioAmplifier;
    private static volatile StudioTarget streamingMicrophone;
    private static StudioTarget showInput;

    public static synchronized void setShowInput(BlockPos bureau, boolean enabled) {
        var target = StudioTarget.world(bureau);
        if (enabled) showInput = target;
        else if (target.equals(showInput)) showInput = null;
        OUTGOING.clear();
    }

    private static volatile Capture capture;
    private static volatile GuitarAudioRecorder recorder;
    private static volatile boolean wavPlayback;
    private static volatile Thread wavStreamer;
    private static volatile AtomicBoolean wavStreamCancel = new AtomicBoolean();
    private static volatile long captureRetryAfterNanos;
    private static boolean wasInWorld;
    private static long lastNetworkReportNanos;
    private static long lastReportedSent;
    private static long lastReportedReceived;
    private static final DateTimeFormatter RECORDING_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            GuitarAudioRecorder active = recorder;
            if (active == null) return;
            active.stop("message.wapiticraft_tools.guitar.recording_game_closing");
            try {
                active.awaitFinished(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }, "Wapiticraft guitar recording shutdown"));
    }

    private GuitarAudioClient() {}

    /** Current RMS of the authorized local guitar input, for responsive cosmetic instrument poses. */
    public static float localGuitarInputActivity() {
        Capture active = capture;
        if (active == null || !active.transmitting || streamingMicrophone != null
            || (linkedStudioAmplifier == null && linkedAmplifier == null)) return 0.0F;
        long age = System.nanoTime() - active.lastActivityNanos;
        return age > 280_000_000L ? 0.0F : active.inputRms;
    }

    /** Uses the already-open guitar capture; does not open a second audio input. */
    static synchronized boolean startSharedRecording(Path destination, int maxSeconds,
                                                       GuitarAudioRecorder.Completion completion) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || capture == null || !capture.isAlive()
            || recorder != null) return false;
        GuitarAudioRecorder next = new GuitarAudioRecorder(destination, maxSeconds, (message, path, error) -> {
            synchronized (GuitarAudioClient.class) {
                if (recorder != null && recorder.destination().equals(path)) recorder = null;
            }
            completion.finished(message, path, error);
        });
        recorder = next;
        next.start();
        return true;
    }

    static synchronized void stopSharedRecording(Path destination) {
        GuitarAudioRecorder active = recorder;
        if (active != null && active.destination().equals(destination)) active.stop("message.wapiticraft_tools.guitar.recording_stopped");
    }

    @SubscribeEvent
    public static void clientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        boolean inWorld = player != null && minecraft.level != null;
        boolean holdingGuitar = inWorld && (GuitarInstruments.isGuitar(player.getMainHandItem())
            || GuitarInstruments.isGuitar(player.getOffhandItem()));
        StudioTarget target = showInput != null ? showInput : streamingMicrophone != null ? streamingMicrophone
            : holdingGuitar && linkedStudioAmplifier != null ? linkedStudioAmplifier
            : holdingGuitar && linkedAmplifier != null ? StudioTarget.world(linkedAmplifier) : null;
        boolean shouldTransmit = inWorld && target != null;
        if (inWorld) {
            ensureCaptureHealthy();
            wasInWorld = true;
        } else {
            if (wasInWorld) {
                stopRecording("message.wapiticraft_tools.guitar.recording_world_closed");
                stopCapture();
                stopPlayback();
                INCOMING.clear();
                streamingMicrophone = null;
                GuitaristAnimationClient.clearAll();
                wasInWorld = false;
            }
        }
        Capture activeCapture = capture;
        if (activeCapture != null) {
            activeCapture.amplifier = target;
            activeCapture.transmitting = shouldTransmit && !wavPlayback;
        }
        flushOutgoing(shouldTransmit, target);
    }

    public static synchronized boolean setMicrophoneStream(BlockPos microphone, boolean active) {
        return setMicrophoneStream(StudioTarget.world(microphone), active);
    }

    public static synchronized boolean setMicrophoneStream(StudioTarget microphone, boolean active) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.getConnection() == null) return false;
        if (active) {
            ensureCaptureHealthy();
            streamingMicrophone = microphone;
        } else if (microphone.equals(streamingMicrophone)) {
            streamingMicrophone = null;
        }
        PacketDistributor.sendToServer(new MicrophoneStreamControlPayload(microphone, active));
        return true;
    }

    public static boolean isStreamingMicrophone(BlockPos microphone) {
        return microphone != null && StudioTarget.world(microphone).equals(streamingMicrophone);
    }

    public static boolean isStreamingMicrophone(StudioTarget microphone) {
        return microphone != null && microphone.equals(streamingMicrophone);
    }

    static synchronized boolean streamWavToWorld(Path wav, StudioTarget microphone, boolean loop) {
        if (!isStreamingMicrophone(microphone) || Minecraft.getInstance().getConnection() == null) return false;
        stopWavStream();
        AtomicBoolean canceled = new AtomicBoolean();
        wavStreamCancel = canceled;
        wavPlayback = true;
        Thread worker = new Thread(() -> {
            long deadline = System.nanoTime();
            try {
                do {
                    try (javax.sound.sampled.AudioInputStream source = javax.sound.sampled.AudioSystem.getAudioInputStream(wav.toFile())) {
                        javax.sound.sampled.AudioFormat format = new javax.sound.sampled.AudioFormat(48_000, 16, 2, true, false);
                        try (javax.sound.sampled.AudioInputStream pcm = javax.sound.sampled.AudioSystem.getAudioInputStream(format, source)) {
                            byte[] frame = new byte[GuitarAudioPayload.FRAME_BYTES];
                            int read;
                            while (!canceled.get() && (read = readAudioFrame(pcm, frame)) > 0) {
                                if (read < frame.length) java.util.Arrays.fill(frame, read, frame.length, (byte) 0);
                                OUTGOING.add(new OutgoingFrame(microphone, frame.clone()));
                                while (OUTGOING.size() > 5) OUTGOING.poll();
                                deadline += 20_000_000L;
                                long wait = deadline - System.nanoTime();
                                if (wait > 0) java.util.concurrent.TimeUnit.NANOSECONDS.sleep(wait);
                            }
                        }
                    }
                } while (loop && !canceled.get() && microphone.equals(streamingMicrophone));
            } catch (Exception error) {
                WapiticraftTools.LOGGER.warn("Lecture WAV vers l’amplificateur interrompue", error);
            } finally {
                if (wavStreamer == Thread.currentThread()) {
                    wavPlayback = false;
                    OUTGOING.removeIf(frame -> frame.target.equals(microphone));
                    wavStreamer = null;
                }
            }
        }, "Wapiticraft microphone WAV stream");
        worker.setDaemon(true);
        wavStreamer = worker;
        worker.start();
        return true;
    }

    private static int readAudioFrame(javax.sound.sampled.AudioInputStream input, byte[] frame) throws java.io.IOException {
        int offset = 0;
        while (offset < frame.length) {
            int read = input.read(frame, offset, frame.length - offset);
            if (read < 0) return offset;
            offset += read;
        }
        return offset;
    }

    static synchronized void stopWavStream() {
        wavStreamCancel.set(true);
        Thread worker = wavStreamer;
        if (worker != null) worker.interrupt();
        wavPlayback = false;
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide || event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND
            || !GuitarInstruments.isGuitar(event.getItemStack())) return;
        if (event.getLevel().getBlockState(event.getPos()).is(ModRegistry.GUITAR_AMPLIFIER.get())) {
            toggleAmplifier(StudioTarget.world(event.getPos()));
        }
    }

    public static synchronized boolean toggleAmplifier(StudioTarget amplifier) {
        if (amplifier != null && amplifier.equals(linkedStudioAmplifier)) {
            linkedStudioAmplifier = null;
            linkedAmplifier = null;
            if (Minecraft.getInstance().player != null) {
                GuitaristAnimationClient.clear(Minecraft.getInstance().player.getUUID());
            }
            return false;
        }
        linkedStudioAmplifier = amplifier;
        linkedAmplifier = amplifier != null && !amplifier.isContraption() ? amplifier.position() : null;
        return amplifier != null;
    }

    @SubscribeEvent
    public static void registerClientCommands(RegisterClientCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("guitaraudio")
            .executes(context -> openSettings())
            .then(Commands.literal("record").executes(context -> startRecording()))
            .then(Commands.literal("stop").executes(context -> stopRecording("message.wapiticraft_tools.guitar.recording_stopped"))));
    }

    private static int startRecording() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (recorder != null && recorder.isRecording()) {
                tellPlayer("message.wapiticraft_tools.guitar.recording_already_active");
                return;
            }
            if (minecraft.player == null || minecraft.level == null || capture == null || !capture.isAlive()) {
                tellPlayer("message.wapiticraft_tools.guitar.recording_requires_world");
                return;
            }
            try {
                Path directory = minecraft.gameDirectory.toPath().resolve("guitar_recordings");
                Files.createDirectories(directory);
                String baseName = "guitar-" + LocalDateTime.now().format(RECORDING_STAMP);
                Path destination = directory.resolve(baseName + ".wav");
                int suffix = 2;
                while (Files.exists(destination)) destination = directory.resolve(baseName + "-" + suffix++ + ".wav");
                GuitarAudioRecorder next = new GuitarAudioRecorder(destination, 600,
                    (message, path, failure) -> minecraft.execute(() -> {
                        if (recorder == null || recorder.destination().equals(path)) recorder = null;
                        if (failure != null) WapiticraftTools.LOGGER.warn("Enregistrement guitare interrompu", failure);
                        if (failure != null) tellPlayer("message.wapiticraft_tools.guitar.recording_failed");
                        else if (path != null) Minecraft.getInstance().player.displayClientMessage(
                            Component.translatable("message.wapiticraft_tools.guitar.recording_saved", path.getFileName().toString()), true);
                        else tellPlayer(message);
                    }));
                next.start();
                recorder = next;
                tellPlayer("message.wapiticraft_tools.guitar.recording_started");
            } catch (Exception exception) {
                WapiticraftTools.LOGGER.error("Impossible de démarrer l’enregistrement WAV guitare", exception);
                tellPlayer("message.wapiticraft_tools.guitar.recording_create_failed");
            }
        });
        return 1;
    }

    private static int stopRecording(String message) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            GuitarAudioRecorder active = recorder;
            if (active == null || !active.isRecording()) {
                tellPlayer("message.wapiticraft_tools.guitar.no_recording");
                return;
            }
            active.stop(message);
        });
        return 1;
    }

    private static void tellPlayer(String message) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) minecraft.player.displayClientMessage(Component.translatable(message), true);
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stopWavStream();
        showInput = null;
        streamingMicrophone = null;
        MicrophoneLooper.stopPlayback();
        GuitarAudioRecorder active = recorder;
        if (active != null && active.isRecording()) {
            active.stop("message.wapiticraft_tools.guitar.recording_world_closed");
        }
    }

    @SubscribeEvent
    public static void onSoundEngineLoad(SoundEngineLoadEvent event) {
        try {
            Field executorField = null;
            for (Field field : event.getEngine().getClass().getDeclaredFields()) {
                if (Executor.class.isAssignableFrom(field.getType())) {
                    executorField = field;
                    break;
                }
            }
            if (executorField == null) throw new NoSuchFieldException("Minecraft sound executor not found");
            executorField.setAccessible(true);
            soundExecutor = (Executor) executorField.get(event.getEngine());
            PLAYBACK_STREAMS.clear(); // A device reload invalidates the old OpenAL source IDs.
        } catch (ReflectiveOperationException | RuntimeException exception) {
            soundExecutor = null;
            WapiticraftTools.LOGGER.error("Impossible de raccorder l’audio guitare au moteur sonore de Minecraft", exception);
        }
    }

    public static void receive(GuitarAudioPayload payload) {
        RECEIVED_FRAMES.incrementAndGet();
        if (LOGGED_RECEIVE.compareAndSet(false, true)) {
            WapiticraftTools.LOGGER.info("Premier paquet guitare reçu du serveur à {}", payload.target());
        }
        INCOMING.add(new IncomingFrame(payload.target(), payload.pcm(), true));
        trimIncomingFrames();
        scheduleAudioDrain();
    }

    public static void receiveMasterAudio(MasterSequencerAudioFramePayload payload) {
        INCOMING.add(new IncomingFrame(payload.target(), payload.pcm(), false));
        trimIncomingFrames();
        scheduleAudioDrain();
    }

    private static void trimIncomingFrames() {
        while (INCOMING.size() > MAX_QUEUED_INCOMING_FRAMES) INCOMING.poll();
    }

    /** Stops one spatial source, used when a master-sequencer WAV clip ends or playback stops. */
    public static void stopStream(BlockPos position) {
        if (position == null) return;
        stopStream(StudioTarget.world(position));
    }

    public static void stopStream(StudioTarget target) {
        if (target == null) return;
        INCOMING.removeIf(frame -> frame.target.equals(target));
        Executor executor = soundExecutor;
        if (executor == null) return;
        try {
            executor.execute(() -> {
                PlaybackStream stream = PLAYBACK_STREAMS.remove(target);
                if (stream == null) return;
                AL10.alSourceStop(stream.source);
                int queued = AL10.alGetSourcei(stream.source, AL10.AL_BUFFERS_QUEUED);
                while (queued-- > 0) AL10.alDeleteBuffers(AL10.alSourceUnqueueBuffers(stream.source));
                for (int buffer : stream.pendingBuffers) AL10.alDeleteBuffers(buffer);
                stream.pendingBuffers.clear();
                stream.buffers.clear();
                AL10.alDeleteSources(stream.source);
            });
        } catch (RuntimeException exception) {
            WapiticraftTools.LOGGER.debug("Master sequencer audio cleanup skipped during sound shutdown", exception);
        }
    }

    private static void flushOutgoing(boolean shouldTransmit, StudioTarget target) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!shouldTransmit || minecraft.getConnection() == null || target == null) {
            OUTGOING.clear();
            return;
        }
        // Keep network sends on Minecraft's client thread. If a tick stalls, discard stale
        // audio instead of building up audible latency.
        for (int sent = 0; sent < 4; sent++) {
            OutgoingFrame frame = OUTGOING.poll();
            if (frame == null) break;
            if (!frame.target.equals(target)) continue;
            PacketDistributor.sendToServer(new GuitarAudioPayload(frame.target, frame.pcm));
            SENT_FRAMES.incrementAndGet();
            if (LOGGED_TRANSMIT.compareAndSet(false, true)) {
                WapiticraftTools.LOGGER.info("Premier paquet guitare envoyé au serveur depuis {}", frame.target);
            }
        }
        long now = System.nanoTime();
        if (now - lastNetworkReportNanos >= 10_000_000_000L) {
            long sentNow = SENT_FRAMES.get();
            long receivedNow = RECEIVED_FRAMES.get();
            WapiticraftTools.LOGGER.info("Flux guitare sur 10 s : {} trames envoyées, {} reçues, {} en attente",
                sentNow - lastReportedSent, receivedNow - lastReportedReceived, OUTGOING.size());
            lastReportedSent = sentNow;
            lastReportedReceived = receivedNow;
            lastNetworkReportNanos = now;
        }
    }

    private static int openSettings() {
        Minecraft.getInstance().execute(() -> Minecraft.getInstance().setScreen(new InputScreen(Minecraft.getInstance().screen)));
        return 1;
    }

    private static synchronized void startCaptureIfNeeded() {
        if (capture != null || System.nanoTime() < captureRetryAfterNanos) return;
        capture = new Capture(SETTINGS.get(INPUT_KEY, ""));
        capture.start();
    }

    private static void ensureCaptureHealthy() {
        Capture active = capture;
        long now = System.nanoTime();
        if (active != null && (!active.isAlive() || active.isStalled(now))) {
            WapiticraftTools.LOGGER.warn("L’entrée guitare ne fournit plus de trames; redémarrage de la capture.");
            GuitarAudioRecorder activeRecorder = recorder;
            if (activeRecorder != null && activeRecorder.isRecording()) {
                activeRecorder.stop("message.wapiticraft_tools.guitar.recording_signal_lost");
            }
            stopCapture();
            captureRetryAfterNanos = now + 1_000_000_000L;
        }
        startCaptureIfNeeded();
    }

    private static synchronized void stopCapture() {
        Capture old = capture;
        capture = null;
        if (old != null) old.stopCapture();
    }

    private record IncomingFrame(StudioTarget target, byte[] pcm, boolean normalizeInput) {}
    private record OutgoingFrame(StudioTarget target, byte[] pcm) {}
    private static final class PlaybackStream {
        private final int source;
        private final int prerollBuffers;
        private final HashSet<Integer> buffers = new HashSet<>();
        private final ArrayDeque<Integer> pendingBuffers = new ArrayDeque<>();
        private long lastFrameNanos = System.nanoTime();
        private int lastPeak;
        private int inputPeak;
        private float inputGain = 3.0f;
        private boolean startedOnce;
        private long underruns;
        private long lastPlaybackReportNanos = System.nanoTime();

        private PlaybackStream(int source, int prerollBuffers) {
            this.source = source;
            this.prerollBuffers = prerollBuffers;
        }
    }

    private static void scheduleAudioDrain() {
        Executor executor = soundExecutor;
        if (executor == null || !DRAIN_SCHEDULED.compareAndSet(false, true)) return;
        try {
            executor.execute(() -> {
                try {
                    drainAudioOnSoundThread();
                } catch (Throwable exception) {
                    WapiticraftTools.LOGGER.warn("Lecture spatiale de la guitare impossible", exception);
                } finally {
                    DRAIN_SCHEDULED.set(false);
                    if (!INCOMING.isEmpty()) scheduleAudioDrain();
                }
            });
        } catch (RuntimeException exception) {
            DRAIN_SCHEDULED.set(false);
            WapiticraftTools.LOGGER.warn("Le moteur audio de Minecraft refuse le flux guitare", exception);
        }
    }

    private static void drainAudioOnSoundThread() {
        long now = System.nanoTime();
        IncomingFrame frame;
        while ((frame = INCOMING.poll()) != null) {
            boolean normalizeInput = frame.normalizeInput;
            PlaybackStream stream = PLAYBACK_STREAMS.computeIfAbsent(frame.target, target -> {
                int source = AL10.alGenSources();
                AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, AL10.AL_FALSE);
                AL10.alSourcei(source, 53248, 53251); // Minecraft's per-source linear attenuation.
                AL10.alSourcef(source, AL10.AL_ROLLOFF_FACTOR, 0.5f);
                AL10.alSourcef(source, AL10.AL_REFERENCE_DISTANCE, 1.0f);
                AL10.alSourcef(source, AL10.AL_MAX_DISTANCE, 32.0f);
                return new PlaybackStream(source, normalizeInput
                    ? GUITAR_PLAYBACK_PREROLL_BUFFERS : MASTER_PLAYBACK_PREROLL_BUFFERS);
            });
            stream.lastFrameNanos = now;
            // Minecraft's listener already applies the global master-volume gain.
            AL10.alSourcef(stream.source, AL10.AL_GAIN, 1.0f);
            Vec3 source = clientWorldPosition(frame.target);
            if (source == null) continue;
            AL10.alSource3f(stream.source, AL10.AL_POSITION, (float) source.x,
                (float) (source.y + 0.7), (float) source.z);
            int buffer = AL10.alGenBuffers();
            int peak = 0;
            int inputPeak = 0;
            ByteBuffer pcm = MemoryUtil.memAlloc(GuitarAudioPayload.FRAME_BYTES / 2).order(ByteOrder.nativeOrder());
            try {
                // A spatial amp is mono. Select the stronger side of the stereo pair so
                // phase-inverted interface channels cannot cancel one another.
                long leftEnergy = 0;
                long rightEnergy = 0;
                for (int i = 0; i < 960; i++) {
                    int offset = i * 4;
                    short left = (short) ((frame.pcm[offset] & 0xff) | (frame.pcm[offset + 1] << 8));
                    short right = (short) ((frame.pcm[offset + 2] & 0xff) | (frame.pcm[offset + 3] << 8));
                    leftEnergy += Math.abs((int) left);
                    rightEnergy += Math.abs((int) right);
                }
                boolean useLeft = leftEnergy >= rightEnergy;
                for (int i = 0; i < 960; i++) {
                    int offset = i * 4 + (useLeft ? 0 : 2);
                    short sample = (short) ((frame.pcm[offset] & 0xff) | (frame.pcm[offset + 1] << 8));
                    inputPeak = Math.max(inputPeak, Math.abs((int) sample));
                }
                // USB interfaces and pedal outputs can arrive at very low OpenAL levels.
                // Adapt per stream, with a floor gate and limiter so quiet inputs are audible
                // while louder playing remains unclipped.
                float targetGain = frame.normalizeInput
                    ? (inputPeak < 48 ? 1.0f : Math.min(64.0f, 14_000.0f / inputPeak)) : 1.0f;
                if (!frame.normalizeInput) stream.inputGain = 1.0f;
                else if (targetGain <= stream.inputGain) stream.inputGain = targetGain;
                else stream.inputGain = Math.min(targetGain, stream.inputGain * 1.5f);
                for (int i = 0; i < 960; i++) {
                    int offset = i * 4 + (useLeft ? 0 : 2);
                    short sample = (short) ((frame.pcm[offset] & 0xff) | (frame.pcm[offset + 1] << 8));
                    int boosted = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE,
                        Math.round(sample * stream.inputGain)));
                    peak = Math.max(peak, Math.abs(boosted));
                    pcm.putShort((short) boosted);
                }
                pcm.flip();
                AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO16, pcm, 48_000);
                int error = AL10.alGetError();
                if (error != AL10.AL_NO_ERROR) {
                    AL10.alDeleteBuffers(buffer);
                    throw new IllegalStateException("OpenAL a refusé le tampon guitare: " + error);
                }
            } finally {
                MemoryUtil.memFree(pcm);
            }
            stream.buffers.add(buffer);
            stream.pendingBuffers.addLast(buffer);
            stream.lastPeak = peak;
            stream.inputPeak = inputPeak;
        }

        for (var entry : PLAYBACK_STREAMS.entrySet()) {
            PlaybackStream stream = entry.getValue();
            Vec3 source = clientWorldPosition(entry.getKey());
            if (source == null) {
                stopStream(entry.getKey());
                continue;
            }
            AL10.alSource3f(stream.source, AL10.AL_POSITION, (float) source.x,
                (float) (source.y + 0.7), (float) source.z);
            int processed = AL10.alGetSourcei(stream.source, AL10.AL_BUFFERS_PROCESSED);
            while (processed-- > 0) {
                int buffer = AL10.alSourceUnqueueBuffers(stream.source);
                AL10.alDeleteBuffers(buffer);
                stream.buffers.remove(buffer);
            }
            int sourceState = AL10.alGetSourcei(stream.source, AL10.AL_SOURCE_STATE);
            if (sourceState == AL10.AL_PLAYING
                || stream.pendingBuffers.size() >= stream.prerollBuffers) {
                if (stream.startedOnce && sourceState == AL10.AL_STOPPED) stream.underruns++;
                while (!stream.pendingBuffers.isEmpty()) {
                    AL10.alSourceQueueBuffers(stream.source, stream.pendingBuffers.removeFirst());
                }
            }
            int queued = AL10.alGetSourcei(stream.source, AL10.AL_BUFFERS_QUEUED);
            if (queued > 0 && sourceState != AL10.AL_PLAYING) {
                AL10.alSourcePlay(stream.source);
                stream.startedOnce = true;
            }
            if (LOGGED_PLAYBACK.compareAndSet(false, true)) {
                int error = AL10.alGetError();
                WapiticraftTools.LOGGER.info(
                    "Flux guitare OpenAL à {} : état={}, tampons={}, pré-roll={}, niveau={}→{} (gain {}), erreur={}",
                    entry.getKey(), AL10.alGetSourcei(stream.source, AL10.AL_SOURCE_STATE),
                    queued, stream.prerollBuffers, stream.inputPeak,
                    stream.lastPeak, stream.inputGain, error);
            }
            if (stream.buffers.isEmpty() && now - stream.lastFrameNanos > 2_000_000_000L
                && PLAYBACK_STREAMS.remove(entry.getKey(), stream)) {
                AL10.alSourceStop(stream.source);
                AL10.alDeleteSources(stream.source);
            }
            if (now - stream.lastPlaybackReportNanos >= 10_000_000_000L) {
                int error = AL10.alGetError();
                WapiticraftTools.LOGGER.info(
                    "Sortie guitare sur 10 s à {} : état={}, en file={}, traités={}, reprises={}, niveau={}→{} (gain {}), OpenAL={}",
                    entry.getKey(), AL10.alGetSourcei(stream.source, AL10.AL_SOURCE_STATE),
                    AL10.alGetSourcei(stream.source, AL10.AL_BUFFERS_QUEUED),
                    AL10.alGetSourcei(stream.source, AL10.AL_BUFFERS_PROCESSED), stream.underruns,
                    stream.inputPeak, stream.lastPeak, stream.inputGain, error);
                stream.lastPlaybackReportNanos = now;
            }
        }
    }

    private static Vec3 clientWorldPosition(StudioTarget target) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        if (!target.isContraption()) {
            BlockPos pos = target.position();
            return new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        }
        for (var entity : minecraft.level.entitiesForRendering()) {
            if (entity instanceof com.simibubi.create.content.contraptions.AbstractContraptionEntity moving
                && entity.getUUID().equals(target.contraptionId())) {
                return moving.toGlobalVector(Vec3.atCenterOf(target.position()), 1.0F);
            }
        }
        return null;
    }

    private static void stopPlayback() {
        Executor executor = soundExecutor;
        if (executor == null) {
            PLAYBACK_STREAMS.clear();
            return;
        }
        try {
            executor.execute(() -> {
                for (PlaybackStream stream : PLAYBACK_STREAMS.values()) {
                    AL10.alSourceStop(stream.source);
                    int queued = AL10.alGetSourcei(stream.source, AL10.AL_BUFFERS_QUEUED);
                    while (queued-- > 0) {
                        int buffer = AL10.alSourceUnqueueBuffers(stream.source);
                        AL10.alDeleteBuffers(buffer);
                        stream.buffers.remove(buffer);
                    }
                    while (!stream.pendingBuffers.isEmpty()) {
                        int buffer = stream.pendingBuffers.removeFirst();
                        AL10.alDeleteBuffers(buffer);
                        stream.buffers.remove(buffer);
                    }
                    AL10.alDeleteSources(stream.source);
                }
                PLAYBACK_STREAMS.clear();
                INCOMING.clear();
            });
        } catch (RuntimeException exception) {
            WapiticraftTools.LOGGER.debug("Audio guitar cleanup skipped during sound shutdown", exception);
        }
    }

    private static final class Capture extends Thread {
        private final String inputDevice;
        private volatile boolean running = true;
        private volatile boolean transmitting;
        private volatile StudioTarget amplifier;
        private volatile long lastSampleNanos;
        private volatile long lastActivityNanos;
        private volatile float inputRms;

        private Capture(String inputDevice) {
            super("Wapiticraft guitar audio capture");
            setDaemon(true);
            this.inputDevice = inputDevice;
        }

        @Override
        public void run() {
            long device = 0;
            ShortBuffer samples = null;
            try {
                device = inputDevice == null || inputDevice.isBlank()
                    ? ALC11.alcCaptureOpenDevice((ByteBuffer) null, 48_000, AL10.AL_FORMAT_STEREO16, 9_600)
                    : ALC11.alcCaptureOpenDevice(inputDevice, 48_000, AL10.AL_FORMAT_STEREO16, 9_600);
                if (device == 0) throw new IllegalStateException("OpenAL ne peut pas ouvrir cette entrée");
                WapiticraftTools.LOGGER.info("Capture guitare OpenAL ouverte (entrée {})",
                    inputDevice == null || inputDevice.isBlank() ? "par défaut" : inputDevice);
                samples = MemoryUtil.memAllocShort(1_920);
                ALC11.alcCaptureStart(device);
                lastSampleNanos = System.nanoTime();
                byte[] frame = new byte[GuitarAudioPayload.FRAME_BYTES];
                long windowStarted = System.nanoTime();
                long capturedFrames = 0;
                long transmittedFrames = 0;
                int inputPeak = 0;
                while (running) {
                    int[] available = new int[1];
                    ALC10.alcGetIntegerv(device, ALC11.ALC_CAPTURE_SAMPLES, available);
                    if (available[0] >= 960) {
                        samples.clear();
                        ALC11.alcCaptureSamples(device, samples, 960);
                        // ALC capture writes into the direct buffer without advancing its Java position.
                        samples.position(0);
                        samples.limit(1_920);
                        int framePeak = 0;
                        double sumSquares = 0.0;
                        for (int i = 0; i < 1_920; i++) {
                            short sample = samples.get();
                            framePeak = Math.max(framePeak, Math.abs((int) sample));
                            sumSquares += (double) sample * sample;
                            frame[i * 2] = (byte) sample;
                            frame[i * 2 + 1] = (byte) (sample >>> 8);
                        }
                        lastSampleNanos = System.nanoTime();
                        lastActivityNanos = lastSampleNanos;
                        inputRms = (float) Math.sqrt(sumSquares / 1_920.0) / 32768.0F;
                        capturedFrames++;
                        inputPeak = Math.max(inputPeak, framePeak);
                        GuitarAudioRecorder activeRecorder = recorder;
                        if (activeRecorder != null) activeRecorder.accept(frame);
                        StudioTarget target = amplifier;
                        if (running && transmitting && target != null) {
                            OUTGOING.add(new OutgoingFrame(target, frame.clone()));
                            transmittedFrames++;
                            while (OUTGOING.size() > 5) OUTGOING.poll();
                        }
                        if (lastSampleNanos - windowStarted >= 10_000_000_000L) {
                            WapiticraftTools.LOGGER.info(
                                "Capture guitare sur 10 s : {} trames capturées, {} proposées au réseau, pic entrée={}",
                                capturedFrames, transmittedFrames, inputPeak);
                            windowStarted = lastSampleNanos;
                            capturedFrames = 0;
                            transmittedFrames = 0;
                            inputPeak = 0;
                        }
                    } else {
                        Thread.sleep(2);
                    }
                }
            } catch (InterruptedException exception) {
                if (running) Thread.currentThread().interrupt();
            } catch (Exception exception) {
                if (!running) return;
                WapiticraftTools.LOGGER.warn("Capture de l’entrée guitare impossible", exception);
                Minecraft.getInstance().execute(() -> {
                    if (Minecraft.getInstance().player != null) {
                        Minecraft.getInstance().player.displayClientMessage(
                            Component.translatable("message.wapiticraft_tools.guitar_input_unavailable"), true);
                    }
                });
            } finally {
                if (device != 0) {
                    ALC11.alcCaptureStop(device);
                    ALC11.alcCaptureCloseDevice(device);
                }
                if (samples != null) MemoryUtil.memFree(samples);
                running = false;
            }
        }

        private void stopCapture() {
            running = false;
            interrupt();
        }

        private boolean isStalled(long now) {
            return lastSampleNanos != 0 && now - lastSampleNanos > 3_000_000_000L;
        }
    }

    private static List<String> availableInputs() {
        ArrayList<String> result = new ArrayList<>();
        result.add(null); // Default capture device, following the same OpenAL backend as the game.
        try {
            long devices = ALC10.nalcGetString(0, ALC11.ALC_CAPTURE_DEVICE_SPECIFIER);
            if (devices == 0) return result;
            long cursor = devices;
            while (true) {
                int length = 0;
                while (MemoryUtil.memGetByte(cursor + length) != 0) length++;
                if (length == 0) break;
                result.add(MemoryUtil.memUTF8(cursor, length));
                cursor += length + 1;
            }
        } catch (RuntimeException | UnsatisfiedLinkError exception) {
            WapiticraftTools.LOGGER.warn("OpenAL n’a pas pu énumérer les entrées de capture : {}", exception.getMessage());
        }
        return result;
    }

    private static final class InputScreen extends Screen {
        private final Screen parent;
        private List<String> inputs;
        private int selected;
        private net.minecraft.client.gui.components.Button deviceButton;

        private InputScreen(Screen parent) {
            super(Component.translatable("screen.wapiticraft_tools.guitar_audio.title"));
            this.parent = parent;
        }

        @Override
        protected void init() {
            inputs = availableInputs();
            String saved = SETTINGS.get(INPUT_KEY, "");
            selected = 0;
            for (int i = 0; i < inputs.size(); i++) {
                if (!saved.isEmpty() && inputs.get(i) != null && inputs.get(i).equals(saved)) selected = i;
            }
            int center = width / 2;
            deviceButton = addRenderableWidget(net.minecraft.client.gui.components.Button.builder(deviceLabel(), button -> {
                selected = Math.floorMod(selected + 1, inputs.size());
                button.setMessage(deviceLabel());
            }).bounds(center - 150, height / 2 + 5, 300, 24).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.translatable("screen.wapiticraft_tools.common.save"), button -> {
                SETTINGS.put(INPUT_KEY, selected == 0 ? "" : inputs.get(selected));
                stopCapture();
                minecraft.setScreen(parent);
            }).bounds(center - 100, height / 2 + 42, 200, 24).build());
        }

        @Override
        public void render(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            renderBackground(graphics, mouseX, mouseY, partialTick);
            graphics.drawCenteredString(font, title, width / 2, height / 2 - 52, 0xFFD15C);
            graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.guitar_audio.voice_chat_note"),
                width / 2, height / 2 - 34, 0xB8D4B4);
            super.render(graphics, mouseX, mouseY, partialTick);
        }

        private void refreshNarration() {
            if (deviceButton != null) deviceButton.setMessage(deviceLabel());
        }

        private Component deviceLabel() {
            if (inputs == null || inputs.isEmpty()) return Component.translatable("screen.wapiticraft_tools.guitar_audio.no_inputs");
            return Component.translatable("screen.wapiticraft_tools.guitar_audio.input", selected == 0
                ? Component.translatable("screen.wapiticraft_tools.guitar_audio.default_input") : inputs.get(selected));
        }

        @Override
        public void onClose() {
            minecraft.setScreen(parent);
        }
    }
}
