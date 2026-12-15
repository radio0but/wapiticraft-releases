package fr.wapiticraft.tools;

import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Bounded, streaming WAV writer for the client's live guitar capture. */
final class GuitarAudioRecorder {
    private static final int SAMPLE_RATE = 48_000;
    private static final int CHANNELS = 2;
    private static final int BITS_PER_SAMPLE = 16;
    private static final int MAX_QUEUE_FRAMES = 150; // 3 seconds, bounded memory under disk stalls.
    private static final int FRAME_BYTES = GuitarAudioPayload.FRAME_BYTES;

    interface Completion {
        void finished(String message, Path path, Throwable failure);
    }

    private final Path destination;
    private final long maxFrames;
    private final Completion completion;
    private final ArrayBlockingQueue<byte[]> frames = new ArrayBlockingQueue<>(MAX_QUEUE_FRAMES);
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private final AtomicLong acceptedFrames = new AtomicLong();
    private final Thread writer;
    private volatile String stopMessage = "message.wapiticraft_tools.guitar.recording_stopped";
    private volatile Throwable failure;

    GuitarAudioRecorder(Path destination, int maxSeconds, Completion completion) {
        this.destination = destination;
        this.maxFrames = Math.max(1, (long) maxSeconds * 50L);
        this.completion = completion;
        this.writer = new Thread(this::writeWav, "Wapiticraft guitar WAV writer");
        this.writer.setDaemon(true);
    }

    Path destination() {
        return destination;
    }

    boolean isRecording() {
        return accepting.get();
    }

    void start() {
        writer.start();
    }

    void accept(byte[] pcm) {
        if (!accepting.get()) return;
        if (pcm.length != FRAME_BYTES) {
            stop("message.wapiticraft_tools.guitar.recording_invalid_format");
            return;
        }
        long count = acceptedFrames.get();
        if (count >= maxFrames) {
            finishAtLimit();
            return;
        }
        if (!frames.offer(pcm.clone())) {
            failure = new IOException("Le disque n’a pas suivi le flux audio; l’enregistrement a été arrêté.");
            stopMessage = failure.getMessage();
            accepting.set(false);
            return;
        }
        if (acceptedFrames.incrementAndGet() >= maxFrames) finishAtLimit();
    }

    void stop(String message) {
        stopMessage = message;
        accepting.set(false);
    }

    void awaitFinished(long timeout, TimeUnit unit) throws InterruptedException {
        writer.join(unit.toMillis(timeout));
    }

    private void finishAtLimit() {
        stopMessage = "message.wapiticraft_tools.guitar.recording_max_duration";
        accepting.set(false);
    }

    private void writeWav() {
        Throwable writeFailure = null;
        long dataBytes = 0;
        try (RandomAccessFile file = new RandomAccessFile(destination.toFile(), "rw")) {
            file.setLength(0);
            writeHeader(file, 0);
            while (accepting.get() || !frames.isEmpty()) {
                byte[] frame = frames.poll(100, TimeUnit.MILLISECONDS);
                if (frame == null) continue;
                file.write(frame);
                dataBytes += frame.length;
            }
            file.seek(0);
            writeHeader(file, dataBytes);
            file.getFD().sync();
        } catch (Throwable exception) {
            writeFailure = exception;
            accepting.set(false);
            WapiticraftTools.LOGGER.error("Écriture du WAV guitare impossible vers {}", destination, exception);
        }
        Throwable finalFailure = writeFailure != null ? writeFailure : failure;
        String finalMessage = finalFailure == null ? stopMessage
            : "Enregistrement arrêté avec une erreur; le WAV partiel a été conservé si possible.";
        try {
            Minecraft.getInstance().execute(() -> completion.finished(finalMessage, destination, finalFailure));
        } catch (RuntimeException exception) {
            WapiticraftTools.LOGGER.debug("Le client ferme avant l’affichage du résultat d’enregistrement", exception);
        }
    }

    private static void writeHeader(RandomAccessFile file, long dataBytes) throws IOException {
        long riffSize = 36L + dataBytes;
        file.write("RIFF".getBytes(StandardCharsets.US_ASCII));
        writeLeInt(file, (int) Math.min(0xffff_ffffL, riffSize));
        file.write("WAVE".getBytes(StandardCharsets.US_ASCII));
        file.write("fmt ".getBytes(StandardCharsets.US_ASCII));
        writeLeInt(file, 16);
        writeLeShort(file, 1); // PCM
        writeLeShort(file, CHANNELS);
        writeLeInt(file, SAMPLE_RATE);
        writeLeInt(file, SAMPLE_RATE * CHANNELS * BITS_PER_SAMPLE / 8);
        writeLeShort(file, CHANNELS * BITS_PER_SAMPLE / 8);
        writeLeShort(file, BITS_PER_SAMPLE);
        file.write("data".getBytes(StandardCharsets.US_ASCII));
        writeLeInt(file, (int) Math.min(0xffff_ffffL, dataBytes));
    }

    private static void writeLeInt(RandomAccessFile file, int value) throws IOException {
        file.write(value & 0xff);
        file.write((value >>> 8) & 0xff);
        file.write((value >>> 16) & 0xff);
        file.write((value >>> 24) & 0xff);
    }

    private static void writeLeShort(RandomAccessFile file, int value) throws IOException {
        file.write(value & 0xff);
        file.write((value >>> 8) & 0xff);
    }
}
