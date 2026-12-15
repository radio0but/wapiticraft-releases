package fr.wapiticraft.tools;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;

/** Shared local microphone capture and a single locally monitored WAV loop. */
public final class MicrophoneLooper {
    private static Path activeRecording;
    private static Path lastRecording;
    private static Clip clip;
    private static StudioTarget activeMicrophone;
    private static boolean loop = true;
    private static long playbackGeneration;

    private MicrophoneLooper() {}

    public static Path wavDirectory() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("wav").toAbsolutePath().normalize();
    }

    public static void open(Screen parent, BlockPos microphone, boolean worldOutput) {
        open(parent, microphone == null ? null : StudioTarget.world(microphone), worldOutput);
    }

    public static void open(Screen parent, StudioTarget microphone, boolean worldOutput) {
        activeMicrophone = microphone;
        if (worldOutput && activeMicrophone != null) GuitarAudioClient.setMicrophoneStream(activeMicrophone, true);
        Minecraft.getInstance().setScreen(new MicrophoneLooperScreen(parent, microphone, worldOutput));
    }

    public static synchronized boolean isRecording() { return activeRecording != null; }
    public static synchronized Path lastRecording() { return lastRecording; }
    public static synchronized boolean loopEnabled() { return loop; }
    public static synchronized void setLoop(boolean value) {
        loop = value;
        if (clip != null && clip.isRunning()) clip.loop(loop ? Clip.LOOP_CONTINUOUSLY : 0);
    }

    /** Starts recording the selected guitar input; completion is reported on the Minecraft thread. */
    public static synchronized boolean startRecording(String name, Consumer<String> status) {
        return startRecording(name, status, path -> {}, error -> {});
    }

    public static synchronized boolean startRecording(String name, Consumer<String> status,
                                                        Consumer<Path> completed, Consumer<Throwable> failed) {
        Objects.requireNonNull(status, "status");
        if (activeRecording != null) { status.accept(UiText.string("screen.wapiticraft_tools.microphone.status.already_recording")); return false; }
        String clean = name == null ? "" : name.trim();
        if (!clean.matches("[\\p{L}\\p{N} _.-]{1,64}") || clean.equals(".") || clean.equals("..")) {
            status.accept(UiText.string("screen.wapiticraft_tools.microphone.status.invalid_name")); return false;
        }
        clean = clean.replaceFirst("(?i)\\.wav$", "");
        if (clean.isBlank()) { status.accept(UiText.string("screen.wapiticraft_tools.microphone.status.empty_name")); return false; }
        try {
            Files.createDirectories(wavDirectory());
            Path path = wavDirectory().resolve(clean + ".wav");
            if (Files.exists(path)) { status.accept(UiText.string("screen.wapiticraft_tools.microphone.status.file_exists")); return false; }
            if (!GuitarAudioClient.startSharedRecording(path, 300, (message, saved, failure) -> {
                synchronized (MicrophoneLooper.class) {
                    activeRecording = null;
                    if (failure == null) lastRecording = saved;
                }
                Minecraft.getInstance().execute(() -> {
                    status.accept(failure == null
                        ? UiText.string("screen.wapiticraft_tools.microphone.status.recording_saved", saved.getFileName().toString())
                        : UiText.string("screen.wapiticraft_tools.microphone.status.recording_failed"));
                    if (failure == null) completed.accept(saved); else failed.accept(failure);
                });
            })) {
                status.accept(UiText.string("screen.wapiticraft_tools.microphone.status.input_unavailable")); return false;
            }
            activeRecording = path;
            status.accept(UiText.string("screen.wapiticraft_tools.microphone.status.recording"));
            return true;
        } catch (Exception error) {
            status.accept(UiText.string("screen.wapiticraft_tools.microphone.status.prepare_failed", error.getMessage()));
            return false;
        }
    }

    public static synchronized void stopRecording() {
        if (activeRecording != null) GuitarAudioClient.stopSharedRecording(activeRecording);
    }

    public static synchronized boolean select(Path file, Consumer<String> status) {
        try {
            Path selected = file.toAbsolutePath().normalize();
            if (!selected.getParent().equals(wavDirectory()) || !Files.isRegularFile(selected)) throw new IllegalArgumentException("File not found in wav folder.");
            if (Files.size(selected) > MasterSequencerAudioChunkPayload.MAX_FILE_BYTES)
                throw new IllegalArgumentException("WAV exceeds the 64 MiB limit.");
            WavPcmValidator.validate(selected);
            lastRecording = selected;
            status.accept(UiText.string("screen.wapiticraft_tools.microphone.status.selected", selected.getFileName().toString()));
            return true;
        } catch (Exception error) { status.accept(UiText.string("screen.wapiticraft_tools.microphone.status.unreadable", error.getMessage())); return false; }
    }

    /** Clip loops in the audio device rather than the Minecraft tick loop. */
    public static synchronized void play(Consumer<String> status) {
        stopPlayback();
        Path selected = lastRecording;
        if (selected == null) { status.accept(UiText.string("screen.wapiticraft_tools.microphone.status.open_first")); return; }
        boolean worldStream = GuitarAudioClient.streamWavToWorld(selected, activeMicrophone, loop);
        long generation = ++playbackGeneration;
        Thread worker = new Thread(() -> {
            try (AudioInputStream input = AudioSystem.getAudioInputStream(selected.toFile())) {
                AudioFormat format = new AudioFormat(48_000, 16, 2, true, false);
                try (AudioInputStream pcm = AudioSystem.getAudioInputStream(format, input)) {
                    Clip opened = AudioSystem.getClip();
                    try {
                        opened.open(pcm);
                        synchronized (MicrophoneLooper.class) {
                            if (generation != playbackGeneration) { opened.close(); return; }
                            clip = opened;
                            opened.loop(loop ? Clip.LOOP_CONTINUOUSLY : 0);
                            opened.start();
                        }
                    } catch (Exception error) { opened.close(); throw error; }
                }
                Minecraft.getInstance().execute(() -> status.accept(UiText.string(worldStream
                    ? "screen.wapiticraft_tools.microphone.status.playing_world"
                    : "screen.wapiticraft_tools.microphone.status.playing_local", selected.getFileName().toString())));
            } catch (Exception error) {
                Minecraft.getInstance().execute(() -> status.accept(UiText.string(
                    "screen.wapiticraft_tools.microphone.status.playback_failed", error.getMessage())));
            }
        }, "Wapiticraft microphone loop playback");
        worker.setDaemon(true);
        worker.start();
    }

    public static synchronized void stopPlayback() {
        playbackGeneration++;
        GuitarAudioClient.stopWavStream();
        if (clip != null) { clip.stop(); clip.close(); clip = null; }
    }
}
