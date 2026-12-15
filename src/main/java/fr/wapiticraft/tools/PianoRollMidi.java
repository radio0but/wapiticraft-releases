package fr.wapiticraft.tools;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.MidiFileFormat;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;

/** Reads and writes standard multi-track MIDI files for the piano roll. */
public final class PianoRollMidi {
    private static final int MIDI_FORMAT_1 = 1;
    private static final int MICROSECONDS_PER_MINUTE = 60_000_000;
    private static final int DEFAULT_MICROS_PER_QUARTER = 500_000;
    private static final String SOUND_OF_STEAM_MARKER = "WAPITICRAFT_SOS=";

    private PianoRollMidi() {}

    /** Builds a format-1 sequence, with a separate MIDI track for each editable channel. */
    public static Sequence createSequence(PianoRollDocument document) throws InvalidMidiDataException {
        Objects.requireNonNull(document, "document");
        Sequence sequence = new Sequence(Sequence.PPQ, PianoRollDocument.TICKS_PER_QUARTER);
        Track tempoTrack = sequence.createTrack();

        int microsPerQuarter = document.tempoMicrosPerQuarter();
        MetaMessage tempo = new MetaMessage();
        tempo.setMessage(0x51, new byte[] {
            (byte) (microsPerQuarter >>> 16),
            (byte) (microsPerQuarter >>> 8),
            (byte) microsPerQuarter
        }, 3);
        tempoTrack.add(new MidiEvent(tempo, 0));

        for (PianoRollDocument.Track channel : document.tracks()) {
            Track track = sequence.createTrack();
            MetaMessage name = new MetaMessage();
            byte[] nameBytes = channel.name().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            name.setMessage(0x03, nameBytes, nameBytes.length);
            track.add(new MidiEvent(name, 0));
            if (!channel.soundOfSteamInstrument().isBlank()) {
                MetaMessage marker = new MetaMessage();
                byte[] markerBytes = (SOUND_OF_STEAM_MARKER + channel.channel() + ":" + channel.soundOfSteamInstrument())
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                marker.setMessage(0x01, markerBytes, markerBytes.length);
                track.add(new MidiEvent(marker, 0));
            }
            ShortMessage programChange = new ShortMessage();
            programChange.setMessage(ShortMessage.PROGRAM_CHANGE, channel.channel(), channel.program(), 0);
            track.add(new MidiEvent(programChange, 0));

            for (PianoRollDocument.Note note : channel.notes()) {
                ShortMessage noteOn = new ShortMessage();
                noteOn.setMessage(ShortMessage.NOTE_ON, channel.channel(), note.pitch(), note.velocity());
                track.add(new MidiEvent(noteOn, note.startTick()));

                ShortMessage noteOff = new ShortMessage();
                noteOff.setMessage(ShortMessage.NOTE_OFF, channel.channel(), note.pitch(), 0);
                track.add(new MidiEvent(noteOff, (long) note.startTick() + note.durationTicks()));
            }
        }
        MetaMessage endOfTrack = new MetaMessage();
        endOfTrack.setMessage(0x2F, new byte[0], 0);
        tempoTrack.add(new MidiEvent(endOfTrack,
            (long) document.bars() * PianoRollDocument.TICKS_PER_BAR));
        return sequence;
    }

    /** Reads MIDI type 0/1 files and combines events by channel, retaining track names and programs. */
    public static ImportResult read(Path source) throws IOException, InvalidMidiDataException {
        Objects.requireNonNull(source, "source");
        MidiFileFormat format = MidiSystem.getMidiFileFormat(source.toFile());
        if (format.getType() != 0 && format.getType() != 1) {
            throw new InvalidMidiDataException("Seuls les fichiers MIDI de type 0 ou 1 sont pris en charge.");
        }
        Sequence sequence = MidiSystem.getSequence(source.toFile());
        return fromSequence(sequence);
    }

    public static ImportResult fromSequence(Sequence sequence) throws InvalidMidiDataException {
        Objects.requireNonNull(sequence, "sequence");
        if (sequence.getDivisionType() != Sequence.PPQ || sequence.getResolution() <= 0) {
            throw new InvalidMidiDataException("Seuls les fichiers MIDI PPQ (non SMPTE) sont pris en charge.");
        }

        int[] programs = new int[16];
        boolean[] usedChannels = new boolean[16];
        String[] names = new String[16];
        String[] instruments = new String[16];
        for (int channel = 0; channel < 16; channel++) names[channel] = "Canal " + (channel + 1);
        Map<Integer, Map<Integer, Queue<ActiveNote>>> active = new HashMap<>();
        List<List<PianoRollDocument.Note>> notes = new ArrayList<>(16);
        for (int i = 0; i < 16; i++) notes.add(new ArrayList<>());
        List<TempoEvent> tempoEvents = new ArrayList<>();
        List<ProgramEvent> programEvents = new ArrayList<>();
        boolean discardedEvents = false;
        long lastTick = 0;
        double tickScale = (double) PianoRollDocument.TICKS_PER_QUARTER / sequence.getResolution();
        long maximumSupportedTick = (long) PianoRollDocument.MAX_BARS * PianoRollDocument.TICKS_PER_BAR;

        for (Track midiTrack : sequence.getTracks()) {
            for (int eventIndex = 0; eventIndex < midiTrack.size(); eventIndex++) {
                MidiEvent event = midiTrack.get(eventIndex);
                javax.sound.midi.MidiMessage message = event.getMessage();
                if (message instanceof MetaMessage meta && meta.getType() == 0x51 && meta.getData().length == 3) {
                    byte[] data = meta.getData();
                    int micros = ((data[0] & 0xFF) << 16) | ((data[1] & 0xFF) << 8) | (data[2] & 0xFF);
                    if (micros > 0) tempoEvents.add(new TempoEvent(event.getTick(), micros));
                } else if (message instanceof MetaMessage meta) {
                    if (meta.getType() != 0x03 && meta.getType() != 0x2F
                        && !(meta.getType() == 0x01 && new String(meta.getData(), java.nio.charset.StandardCharsets.UTF_8)
                            .startsWith(SOUND_OF_STEAM_MARKER))) discardedEvents = true;
                    if (meta.getType() == 0x2F) lastTick = Math.max(lastTick, Math.max(0, event.getTick() - 1));
                } else if (message instanceof ShortMessage midi) {
                    if (midi.getCommand() == ShortMessage.PROGRAM_CHANGE) {
                        programEvents.add(new ProgramEvent(event.getTick(), midi.getChannel(), midi.getData1()));
                    } else if (midi.getCommand() != ShortMessage.NOTE_ON && midi.getCommand() != ShortMessage.NOTE_OFF) {
                        discardedEvents = true;
                    }
                } else {
                    discardedEvents = true;
                }
            }
        }
        tempoEvents.sort(Comparator.comparingLong(TempoEvent::tick));
        int tempoMicros = DEFAULT_MICROS_PER_QUARTER;
        for (TempoEvent tempoEvent : tempoEvents) {
            if (tempoEvent.tick() == 0) {
                tempoMicros = tempoEvent.microsPerQuarter();
                break;
            }
        }
        for (TempoEvent tempoEvent : tempoEvents) {
            if (tempoEvent.microsPerQuarter() != tempoMicros) {
                throw new InvalidMidiDataException("Ce MIDI change de tempo en cours de morceau; l’éditeur ne gère pas encore les changements de tempo.");
            }
        }
        programEvents.sort(Comparator.comparingLong(ProgramEvent::tick));
        boolean[] hasProgram = new boolean[16];
        for (ProgramEvent programEvent : programEvents) {
            int channel = programEvent.channel();
            if (!hasProgram[channel]) {
                if (programEvent.tick() > 0 && programEvent.program() != 0) {
                    throw new InvalidMidiDataException("Le canal " + (channel + 1)
                        + " change d’instrument après le début du morceau.");
                }
                programs[channel] = programEvent.program();
                hasProgram[channel] = true;
            } else if (programs[channel] != programEvent.program()) {
                throw new InvalidMidiDataException("Le canal " + (channel + 1)
                    + " change d’instrument au milieu du morceau; sépare ces changements en pistes différentes avant l’import.");
            }
        }

        for (Track midiTrack : sequence.getTracks()) {
            String currentTrackName = "";
            for (int eventIndex = 0; eventIndex < midiTrack.size(); eventIndex++) {
                MidiEvent event = midiTrack.get(eventIndex);
                javax.sound.midi.MidiMessage message = event.getMessage();
                if (message instanceof MetaMessage meta) {
                    if (meta.getType() == 0x03) {
                        currentTrackName = new String(meta.getData(), java.nio.charset.StandardCharsets.UTF_8).trim();
                    } else if (meta.getType() == 0x01) {
                        String marker = new String(meta.getData(), java.nio.charset.StandardCharsets.UTF_8);
                        if (marker.startsWith(SOUND_OF_STEAM_MARKER)) {
                            String value = marker.substring(SOUND_OF_STEAM_MARKER.length()).trim();
                            int separator = value.indexOf(':');
                            if (separator > 0) {
                                try {
                                    int markedChannel = Integer.parseInt(value.substring(0, separator));
                                    if (markedChannel >= 0 && markedChannel < 16) {
                                        SoundOfSteamInstrument.findById(value.substring(separator + 1))
                                            .ifPresent(register -> instruments[markedChannel] = register.id());
                                    }
                                } catch (NumberFormatException ignored) {
                                }
                            }
                        }
                    }
                    continue;
                }
                if (!(message instanceof ShortMessage midi)) continue;
                int channel = midi.getChannel();
                int command = midi.getCommand();
                int pitch = midi.getData1();
                int noteTick = scaleTick(event.getTick(), tickScale);
                if ((command == ShortMessage.NOTE_ON && midi.getData2() > 0 && noteTick >= maximumSupportedTick)
                    || (command == ShortMessage.NOTE_OFF && noteTick > maximumSupportedTick)) {
                    throw new InvalidMidiDataException("Le MIDI dépasse la longueur maximale de "
                        + PianoRollDocument.MAX_BARS + " mesures.");
                }
                if (command == ShortMessage.PROGRAM_CHANGE) {
                    usedChannels[channel] = true;
                    if (names[channel].equals("Canal " + (channel + 1)) && !currentTrackName.isEmpty()) {
                        names[channel] = currentTrackName;
                    }
                } else if (command == ShortMessage.NOTE_ON && midi.getData2() > 0) {
                    usedChannels[channel] = true;
                    lastTick = Math.max(lastTick, event.getTick());
                    if (names[channel].equals("Canal " + (channel + 1)) && !currentTrackName.isEmpty()) {
                        names[channel] = currentTrackName;
                    }
                    Queue<ActiveNote> queue = active.computeIfAbsent(channel, ignored -> new HashMap<>())
                        .computeIfAbsent(pitch, ignored -> new ArrayDeque<>());
                    queue.add(new ActiveNote(scaleTick(event.getTick(), tickScale), midi.getData2()));
                } else if (command == ShortMessage.NOTE_OFF
                    || (command == ShortMessage.NOTE_ON && midi.getData2() == 0)) {
                    lastTick = Math.max(lastTick, event.getTick());
                    Map<Integer, Queue<ActiveNote>> byPitch = active.get(channel);
                    Queue<ActiveNote> queue = byPitch == null ? null : byPitch.get(pitch);
                    if (queue != null && !queue.isEmpty()) {
                        ActiveNote start = queue.remove();
                        int end = scaleTick(event.getTick(), tickScale);
                        notes.get(channel).add(new PianoRollDocument.Note(pitch, start.tick,
                            Math.max(1, end - start.tick), start.velocity));
                    }
                }
            }
        }

        for (int channel = 0; channel < 16; channel++) {
            Map<Integer, Queue<ActiveNote>> byPitch = active.get(channel);
            if (byPitch != null) {
                for (Map.Entry<Integer, Queue<ActiveNote>> entry : byPitch.entrySet()) {
                    if (!entry.getValue().isEmpty()) {
                        throw new InvalidMidiDataException("Le MIDI contient une note sans événement de fin.");
                    }
                }
            }
        }

        int maximumTick = scaleTick(lastTick, tickScale);
        if (maximumTick > maximumSupportedTick) {
            throw new InvalidMidiDataException("Le MIDI dépasse la longueur maximale de "
                + PianoRollDocument.MAX_BARS + " mesures.");
        }
        int bars = Math.max(1, (int) ((maximumTick + (long) PianoRollDocument.TICKS_PER_BAR - 1)
            / PianoRollDocument.TICKS_PER_BAR));
        int maxTick = bars * PianoRollDocument.TICKS_PER_BAR;
        List<PianoRollDocument.Track> result = new ArrayList<>();
        for (int channel = 0; channel < 16 && result.size() < PianoRollDocument.MAX_TRACKS; channel++) {
            if (!usedChannels[channel]) continue;
            List<PianoRollDocument.Note> bounded = notes.get(channel).stream()
                .filter(note -> note.startTick() < maxTick)
                .map(note -> note.startTick() + note.durationTicks() > maxTick
                    ? new PianoRollDocument.Note(note.pitch(), note.startTick(), maxTick - note.startTick(), note.velocity())
                    : note)
                .sorted(Comparator.comparingInt(PianoRollDocument.Note::startTick))
                .toList();
            String instrument = instruments[channel] == null ? "" : instruments[channel];
            result.add(new PianoRollDocument.Track(names[channel], channel, programs[channel], instrument, bounded));
        }
        if (result.isEmpty()) result.add(new PianoRollDocument.Track("Piano", 0, 0,
            SoundOfSteamInstrument.DEFAULT_REGISTER_ID, List.of()));
        double exactBpm = (double) MICROSECONDS_PER_MINUTE / Math.max(1, tempoMicros);
        if (exactBpm < PianoRollDocument.MIN_TEMPO_BPM || exactBpm > PianoRollDocument.MAX_TEMPO_BPM) {
            throw new InvalidMidiDataException("Le tempo doit être entre " + PianoRollDocument.MIN_TEMPO_BPM
                + " et " + PianoRollDocument.MAX_TEMPO_BPM + " BPM pour être édité.");
        }
        int bpm = (int) Math.round(exactBpm);
        List<String> warnings = discardedEvents
            ? List.of("Les contrôleurs, paroles et autres événements MIDI non liés aux notes ne seront pas réexportés.")
            : List.of();
        return new ImportResult(new PianoRollDocument(bpm, bars, tempoMicros, result), warnings);
    }

    private static int scaleTick(long tick, double scale) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, Math.round(tick * scale)));
    }

    private record ActiveNote(int tick, int velocity) {}
    private record TempoEvent(long tick, int microsPerQuarter) {}
    private record ProgramEvent(long tick, int channel, int program) {}

    public record ImportResult(PianoRollDocument document, List<String> warnings) {
        public ImportResult {
            Objects.requireNonNull(document, "document");
            warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings"));
        }
    }

    /** Writes the sequence to a .mid file, replacing an existing destination atomically when supported. */
    public static void write(PianoRollDocument document, Path destination)
        throws IOException, InvalidMidiDataException {
        Objects.requireNonNull(destination, "destination");
        Path absoluteDestination = destination.toAbsolutePath().normalize();
        Path filename = absoluteDestination.getFileName();
        if (filename == null || !filename.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".mid")) {
            throw new IllegalArgumentException("MIDI destination must have a .mid extension");
        }

        Path parent = absoluteDestination.getParent();
        if (parent == null) {
            throw new IOException("MIDI destination has no parent directory");
        }
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, ".wapiticraft-midi-", ".tmp");
        try {
            int bytesWritten = MidiSystem.write(createSequence(document), MIDI_FORMAT_1, temporary.toFile());
            if (bytesWritten <= 0) {
                throw new IOException("No MIDI writer is available for format 1");
            }
            try {
                Files.move(temporary, absoluteDestination,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, absoluteDestination, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
