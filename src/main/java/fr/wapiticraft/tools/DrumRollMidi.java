package fr.wapiticraft.tools;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiFileFormat;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Converts an independent drum-roll pattern into a standard MIDI percussion track. */
public final class DrumRollMidi {
    private static final int MIDI_FORMAT_0 = 0;
    private static final int CHANNEL_10 = 9;
    private static final int TICKS_PER_STEP = PianoRollDocument.TICKS_PER_QUARTER / 4;

    private DrumRollMidi() {}

    public static Sequence createSequence(DrumRollDocument document) throws InvalidMidiDataException {
        Objects.requireNonNull(document, "document");
        Sequence sequence = new Sequence(Sequence.PPQ, PianoRollDocument.TICKS_PER_QUARTER);
        Track track = sequence.createTrack();

        MetaMessage name = new MetaMessage();
        byte[] nameBytes = "Wapiticraft Drum Roll".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        name.setMessage(0x03, nameBytes, nameBytes.length);
        track.add(new MidiEvent(name, 0));

        int microsPerQuarter = 60_000_000 / document.tempoBpm();
        MetaMessage tempo = new MetaMessage();
        tempo.setMessage(0x51, new byte[] {
            (byte) (microsPerQuarter >>> 16), (byte) (microsPerQuarter >>> 8), (byte) microsPerQuarter
        }, 3);
        track.add(new MidiEvent(tempo, 0));

        for (DrumRollDocument.Hit hit : document.hits()) {
            int pitch = DrumRollDocument.DRUMS.get(hit.drumIndex()).midiPitch();
            long startTick = ((long) hit.bar() * DrumRollDocument.STEPS_PER_BAR + hit.step()) * TICKS_PER_STEP;
            ShortMessage noteOn = new ShortMessage();
            noteOn.setMessage(ShortMessage.NOTE_ON, CHANNEL_10, pitch, hit.velocity());
            track.add(new MidiEvent(noteOn, startTick));

            ShortMessage noteOff = new ShortMessage();
            noteOff.setMessage(ShortMessage.NOTE_OFF, CHANNEL_10, pitch, 0);
            track.add(new MidiEvent(noteOff, startTick + TICKS_PER_STEP));
        }
        // Keep the loop length equal to the complete pattern, even when the final hit is early.
        MetaMessage endOfTrack = new MetaMessage();
        endOfTrack.setMessage(0x2F, new byte[0], 0);
        track.add(new MidiEvent(endOfTrack,
            (long) document.bars() * DrumRollDocument.STEPS_PER_BAR * TICKS_PER_STEP));
        return sequence;
    }

    public static void write(DrumRollDocument document, Path destination)
        throws IOException, InvalidMidiDataException {
        Objects.requireNonNull(destination, "destination");
        if (!destination.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".mid")) {
            throw new IllegalArgumentException("MIDI destination must have a .mid extension");
        }
        Path parent = destination.toAbsolutePath().getParent();
        if (parent == null) throw new IOException("MIDI destination has no parent directory");
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, ".wapiticraft-drumroll-", ".mid.tmp");
        try {
            int bytesWritten = MidiSystem.write(createSequence(document), MIDI_FORMAT_0, temporary.toFile());
            if (bytesWritten <= 0) throw new IOException("No MIDI writer is available for format 0");
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /** Reads a standard format-0/1 percussion MIDI and quantizes notes to the Drum Roll's 16th-note grid. */
    public static ImportResult read(Path source) throws IOException, InvalidMidiDataException {
        Objects.requireNonNull(source, "source");
        String fileName = source.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        if (!fileName.endsWith(".drm.mid")) {
            throw new InvalidMidiDataException("Le Drum Roll ouvre uniquement les fichiers .drm.mid.");
        }
        MidiFileFormat fileFormat = MidiSystem.getMidiFileFormat(source.toFile());
        if (fileFormat.getType() != 0 && fileFormat.getType() != 1) {
            throw new InvalidMidiDataException("Seuls les fichiers MIDI de type 0 ou 1 sont pris en charge.");
        }
        Sequence sequence = MidiSystem.getSequence(source.toFile());
        if (sequence.getDivisionType() != Sequence.PPQ || sequence.getResolution() <= 0) {
            throw new InvalidMidiDataException("Seuls les fichiers MIDI PPQ (non SMPTE) sont pris en charge.");
        }

        double tickScale = (double) PianoRollDocument.TICKS_PER_QUARTER / sequence.getResolution();
        long ticksPerStep = PianoRollDocument.TICKS_PER_QUARTER / 4L;
        List<TempoAt> tempos = new ArrayList<>();
        Map<Long, DrumRollDocument.Hit> hits = new HashMap<>();
        long lastTick = 0;
        boolean unsupported = false;
        for (Track track : sequence.getTracks()) {
            for (int i = 0; i < track.size(); i++) {
                MidiEvent event = track.get(i);
                javax.sound.midi.MidiMessage message = event.getMessage();
                if (message instanceof MetaMessage meta) {
                    if (meta.getType() == 0x51 && meta.getData().length == 3) {
                        byte[] data = meta.getData();
                        int micros = ((data[0] & 0xFF) << 16) | ((data[1] & 0xFF) << 8) | (data[2] & 0xFF);
                        if (micros > 0) tempos.add(new TempoAt(event.getTick(), micros));
                    } else if (meta.getType() == 0x2F) {
                        lastTick = Math.max(lastTick, event.getTick());
                    }
                } else if (message instanceof ShortMessage midi) {
                    int command = midi.getCommand();
                    if (command == ShortMessage.NOTE_ON && midi.getData2() > 0) {
                        int drumIndex = drumIndexForPitch(midi.getData1());
                        if (drumIndex < 0) {
                            unsupported = true;
                            continue;
                        }
                        long tick = Math.round(event.getTick() * tickScale);
                        long step = Math.max(0, Math.round((double) tick / ticksPerStep));
                        long maxSteps = (long) DrumRollDocument.MAX_BARS * DrumRollDocument.STEPS_PER_BAR;
                        if (step >= maxSteps) {
                            throw new InvalidMidiDataException("Le MIDI dépasse la longueur maximale de "
                                + DrumRollDocument.MAX_BARS + " mesures.");
                        }
                        int bar = (int) (step / DrumRollDocument.STEPS_PER_BAR);
                        int withinBar = (int) (step % DrumRollDocument.STEPS_PER_BAR);
                        DrumRollDocument.Hit hit = new DrumRollDocument.Hit(bar, withinBar, drumIndex,
                            Math.max(1, Math.min(127, midi.getData2())));
                        hits.put(step * DrumRollDocument.DRUMS.size() + drumIndex, hit);
                        lastTick = Math.max(lastTick, event.getTick());
                    } else if (command != ShortMessage.NOTE_OFF && command != ShortMessage.NOTE_ON
                        && command != ShortMessage.PROGRAM_CHANGE) {
                        unsupported = true;
                    }
                } else {
                    unsupported = true;
                }
            }
        }

        tempos.sort(Comparator.comparingLong(TempoAt::tick));
        int microsPerQuarter = 500_000;
        for (TempoAt tempo : tempos) {
            if (tempo.tick() == 0) {
                microsPerQuarter = tempo.microsPerQuarter();
                break;
            }
        }
        for (TempoAt tempo : tempos) {
            if (tempo.microsPerQuarter() != microsPerQuarter) {
                throw new InvalidMidiDataException("Le Drum Roll ne prend pas encore en charge les changements de tempo au cours du morceau.");
            }
        }
        int bpm = (int) Math.round(60_000_000.0 / microsPerQuarter);
        if (bpm < DrumRollDocument.MIN_TEMPO_BPM || bpm > DrumRollDocument.MAX_TEMPO_BPM) {
            throw new InvalidMidiDataException("Le tempo doit être entre " + DrumRollDocument.MIN_TEMPO_BPM
                + " et " + DrumRollDocument.MAX_TEMPO_BPM + " BPM.");
        }

        long patternSteps = Math.max(1, (long) Math.ceil(lastTick * tickScale / ticksPerStep));
        int bars = Math.max(1, (int) ((patternSteps + DrumRollDocument.STEPS_PER_BAR - 1)
            / DrumRollDocument.STEPS_PER_BAR));
        bars = Math.min(DrumRollDocument.MAX_BARS, bars);
        final int importedBars = bars;
        List<DrumRollDocument.Hit> imported = hits.values().stream()
            .filter(hit -> hit.bar() < importedBars)
            .sorted(Comparator.comparingInt(DrumRollDocument.Hit::bar)
                .thenComparingInt(DrumRollDocument.Hit::step)
                .thenComparingInt(DrumRollDocument.Hit::drumIndex))
            .toList();
        List<String> warnings = unsupported
            ? List.of("Les événements MIDI qui ne correspondent pas aux pistes de batterie du Drum Roll sont ignorés.")
            : List.of();
        return new ImportResult(new DrumRollDocument(bpm, bars, imported), warnings);
    }

    private static int drumIndexForPitch(int pitch) {
        return switch (pitch) {
            case 35, 36 -> 0; // Kick
            case 37, 38, 40 -> 1; // Snare
            case 39, 54, 56, 58 -> 2; // Clap / handclap variants
            case 42, 44 -> 3; // Closed hi-hat
            case 41, 43, 45 -> 4; // Floor tom
            case 46 -> 5; // Open hi-hat
            case 47, 48 -> 6; // Mid tom
            case 49, 52, 55, 57 -> 7; // Crash, Chinese cymbal, splash
            case 50 -> 8; // High tom
            case 51, 53, 59 -> 9; // Ride
            default -> -1;
        };
    }

    public record ImportResult(DrumRollDocument document, List<String> warnings) {
        public ImportResult {
            Objects.requireNonNull(document, "document");
            warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings"));
        }
    }

    private record TempoAt(long tick, int microsPerQuarter) {}
}
