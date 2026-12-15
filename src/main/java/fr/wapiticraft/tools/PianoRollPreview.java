package fr.wapiticraft.tools;

import javax.sound.midi.MidiSystem;
import javax.sound.midi.Receiver;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Synthesizer;
import javax.sound.midi.Sequencer;
import javax.sound.midi.Sequence;
import javax.sound.midi.MidiUnavailableException;
import javax.sound.midi.InvalidMidiDataException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/** Plays piano-roll MIDI previews on a background thread using the system Java Sound synth. */
public final class PianoRollPreview {
    private static final int END_OF_TRACK = 0x2F;
    private static final AtomicLong REQUEST_ID = new AtomicLong();
    private static final AtomicReference<Playback> ACTIVE = new AtomicReference<>();
    private static final ExecutorService AUDIO_THREAD = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Wapiticraft-MIDI-preview");
        thread.setDaemon(true);
        return thread;
    });

    private PianoRollPreview() {}

    /** Starts a preview without blocking Minecraft's client thread. Replaces any current preview. */
    public static void play(PianoRollDocument document) {
        play(document, false);
    }

    /** Starts a piano-roll preview, optionally looping the full arrangement. */
    public static void play(PianoRollDocument document, boolean loop) {
        if (document == null) {
            stop();
            return;
        }

        long request = REQUEST_ID.incrementAndGet();
        stopActivePlayback();
        AUDIO_THREAD.execute(() -> {
            try {
                startPlayback(PianoRollMidi.createSequence(document), loop, request);
            } catch (InvalidMidiDataException | RuntimeException exception) {
                unavailable("Impossible de préparer l’aperçu MIDI.", exception);
            }
        });
    }

    /** Returns the active sequencer position in ticks, or -1 when playback is stopped. */
    public static long currentTickPosition() {
        Playback playback = ACTIVE.get();
        if (playback == null || playback.closed.get()) return -1;
        try {
            return playback.sequencer.isRunning() ? playback.sequencer.getTickPosition() : -1;
        } catch (RuntimeException ignored) {
            return -1;
        }
    }

    /** Starts preview playback for another independent MIDI editor. */
    public static void playSequence(Sequence sequence) {
        playSequence(sequence, false);
    }

    /** Starts MIDI playback, optionally looping until stop() is called. */
    public static void playSequence(Sequence sequence, boolean loop) {
        if (sequence == null) {
            stop();
            return;
        }
        long request = REQUEST_ID.incrementAndGet();
        stopActivePlayback();
        AUDIO_THREAD.execute(() -> startPlayback(sequence, loop, request));
    }

    /** Replaces the active looping pattern while retaining its current position in the loop. */
    public static void updateLoopingSequence(Sequence sequence) {
        updateSequence(sequence, true);
    }

    /** Replaces the active preview while retaining its musical position and selected loop mode. */
    public static void updateSequence(Sequence sequence, boolean loop) {
        if (sequence == null) return;
        long request = REQUEST_ID.get();
        AUDIO_THREAD.execute(() -> {
            if (request != REQUEST_ID.get()) return;
            Playback playback = ACTIVE.get();
            if (playback == null || playback.closed.get()) {
                startPlayback(sequence, loop, request);
                return;
            }

            try {
                Sequencer sequencer = playback.sequencer;
                long position = sequencer.getTickPosition();
                boolean wasRunning = sequencer.isRunning();
                sequencer.stop();
                silence(playback.receiver);
                sequencer.setSequence(sequence);
                long length = Math.max(1, sequence.getTickLength());
                sequencer.setLoopCount(loop ? Sequencer.LOOP_CONTINUOUSLY : 0);
                long retainedPosition = loop ? position % length : Math.min(position, length);
                sequencer.setTickPosition(retainedPosition);
                if (wasRunning && retainedPosition < length) sequencer.start();
            } catch (InvalidMidiDataException | RuntimeException exception) {
                unavailable("Impossible d’actualiser le rythme en boucle.", exception);
            }
        });
    }

    /** Stops the current preview and releases the audio resources. */
    public static void stop() {
        REQUEST_ID.incrementAndGet();
        stopActivePlayback();
    }

    private static void startPlayback(Sequence sequence, boolean loop, long request) {
        if (request != REQUEST_ID.get()) return;

        Synthesizer synthesizer = null;
        Sequencer sequencer = null;
        Receiver receiver = null;
        Playback playback = null;
        boolean started = false;
        try {
            if (sequence == null || sequence.getTracks().length == 0) return;

            sequencer = MidiSystem.getSequencer(false);
            if (sequencer == null) {
                unavailable("Java Sound n’a fourni aucun séquenceur MIDI.", null);
                return;
            }
            sequencer.open();

            synthesizer = MidiSystem.getSynthesizer();
            synthesizer.open();
            receiver = synthesizer.getReceiver();
            sequencer.setSequence(sequence);
            sequencer.setLoopCount(loop ? Sequencer.LOOP_CONTINUOUSLY : 0);
            sequencer.getTransmitter().setReceiver(receiver);
            playback = new Playback(sequencer, synthesizer, receiver);
            Playback playbackForListener = playback;
            sequencer.addMetaEventListener(meta -> {
                if (meta.getType() == END_OF_TRACK && !loop) {
                    AUDIO_THREAD.execute(() -> finishPlayback(playbackForListener));
                }
            });

            if (request != REQUEST_ID.get()) {
                closePlayback(playback);
                return;
            }
            ACTIVE.set(playback);
            // Catch a stop or replacement request racing with installation of ACTIVE.
            if (request != REQUEST_ID.get()) {
                if (ACTIVE.compareAndSet(playback, null)) closePlayback(playback);
                return;
            }
            sequencer.start();
            started = true;
        } catch (MidiUnavailableException | InvalidMidiDataException | IllegalArgumentException exception) {
            unavailable("L’aperçu MIDI est indisponible sur cette sortie audio.", exception);
        } catch (RuntimeException exception) {
            unavailable("Impossible de démarrer l’aperçu MIDI.", exception);
        } finally {
            if (!started) {
                if (playback != null) {
                    ACTIVE.compareAndSet(playback, null);
                    closePlayback(playback);
                } else {
                    closePartialResources(sequencer, receiver, synthesizer);
                }
            }
        }
    }

    private static void stopActivePlayback() {
        Playback playback = ACTIVE.getAndSet(null);
        if (playback == null) return;

        try {
            playback.sequencer.stop();
        } catch (RuntimeException ignored) {
            // The device may already have disconnected or closed.
        }
        silence(playback.receiver);
        AUDIO_THREAD.execute(() -> closePlayback(playback));
    }

    private static void finishPlayback(Playback playback) {
        if (!ACTIVE.compareAndSet(playback, null)) return;
        silence(playback.receiver);
        closePlayback(playback);
    }

    private static void silence(Receiver receiver) {
        if (receiver == null) return;
        for (int channel = 0; channel < 16; channel++) {
            sendController(receiver, channel, 120); // All Sound Off
            sendController(receiver, channel, 123); // All Notes Off
        }
    }

    private static void sendController(Receiver receiver, int channel, int controller) {
        try {
            receiver.send(new ShortMessage(ShortMessage.CONTROL_CHANGE, channel, controller, 0), -1);
        } catch (InvalidMidiDataException | RuntimeException ignored) {
            // Best effort: device teardown must still proceed.
        }
    }

    private static void closePlayback(Playback playback) {
        if (playback == null || !playback.closed.compareAndSet(false, true)) return;
        try {
            playback.sequencer.stop();
        } catch (RuntimeException ignored) {
        }
        silence(playback.receiver);
        try {
            playback.sequencer.close();
        } catch (RuntimeException ignored) {
        }
        try {
            playback.receiver.close();
        } catch (RuntimeException ignored) {
        }
        try {
            playback.synthesizer.close();
        } catch (RuntimeException ignored) {
        }
    }

    private static void closePartialResources(Sequencer sequencer, Receiver receiver, Synthesizer synthesizer) {
        if (receiver != null) {
            silence(receiver);
            try {
                receiver.close();
            } catch (RuntimeException ignored) {
            }
        }
        if (sequencer != null) {
            try {
                sequencer.stop();
            } catch (RuntimeException ignored) {
            }
            try {
                sequencer.close();
            } catch (RuntimeException ignored) {
            }
        }
        if (synthesizer != null) {
            try {
                synthesizer.close();
            } catch (RuntimeException ignored) {
            }
        }
    }

    private static void unavailable(String message, Exception cause) {
        if (cause == null) {
            WapiticraftTools.LOGGER.warn(message);
        } else {
            WapiticraftTools.LOGGER.warn(message, cause);
        }
    }

    private static final class Playback {
        private final Sequencer sequencer;
        private final Synthesizer synthesizer;
        private final Receiver receiver;
        private final java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();

        private Playback(Sequencer sequencer, Synthesizer synthesizer, Receiver receiver) {
            this.sequencer = sequencer;
            this.synthesizer = synthesizer;
            this.receiver = receiver;
        }
    }
}
