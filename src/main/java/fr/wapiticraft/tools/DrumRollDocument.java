package fr.wapiticraft.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Independent one-part drum sequencer. A bar has sixteen steps in 4/4 time. */
public record DrumRollDocument(int tempoBpm, int bars, List<Hit> hits) {
    public static final int STEPS_PER_BAR = 16;
    public static final int MIN_TEMPO_BPM = 20;
    public static final int MAX_TEMPO_BPM = 300;
    public static final int MAX_BARS = 128;

    /** General MIDI percussion pitches, played on MIDI channel 10 (zero-based channel 9). */
    public static final List<Drum> DRUMS = List.of(
        new Drum("kick", 36),
        new Drum("snare", 38),
        new Drum("clap", 39),
        new Drum("closed_hihat", 42),
        new Drum("floor_tom", 45),
        new Drum("open_hihat", 46),
        new Drum("mid_tom", 47),
        new Drum("crash", 49),
        new Drum("high_tom", 50),
        new Drum("ride", 51)
    );

    public DrumRollDocument {
        if (tempoBpm < MIN_TEMPO_BPM || tempoBpm > MAX_TEMPO_BPM) {
            throw new IllegalArgumentException("Tempo must be between " + MIN_TEMPO_BPM + " and " + MAX_TEMPO_BPM + " BPM");
        }
        if (bars < 1 || bars > MAX_BARS) {
            throw new IllegalArgumentException("Bars must be between 1 and " + MAX_BARS);
        }
        hits = List.copyOf(Objects.requireNonNull(hits, "hits"));
        for (Hit hit : hits) {
            if (hit.bar() >= bars || hit.drumIndex() >= DRUMS.size()) {
                throw new IllegalArgumentException("Drum hit is outside the document");
            }
        }
    }

    public static DrumRollDocument empty() {
        return new DrumRollDocument(120, 4, List.of());
    }

    public boolean hasHit(int bar, int step, int drumIndex) {
        return hits.stream().anyMatch(hit -> hit.bar() == bar && hit.step() == step && hit.drumIndex() == drumIndex);
    }

    public DrumRollDocument toggle(int bar, int step, int drumIndex) {
        if (bar < 0 || bar >= bars || step < 0 || step >= STEPS_PER_BAR
            || drumIndex < 0 || drumIndex >= DRUMS.size()) {
            return this;
        }
        List<Hit> updated = new ArrayList<>(hits);
        if (!updated.removeIf(hit -> hit.bar() == bar && hit.step() == step && hit.drumIndex() == drumIndex)) {
            updated.add(new Hit(bar, step, drumIndex, 100));
        }
        return new DrumRollDocument(tempoBpm, bars, updated);
    }

    public DrumRollDocument withTempo(int value) {
        return new DrumRollDocument(value, bars, hits);
    }

    public DrumRollDocument withBars(int value) {
        List<Hit> bounded = hits.stream().filter(hit -> hit.bar() < value).toList();
        return new DrumRollDocument(tempoBpm, value, bounded);
    }

    public record Drum(String name, int midiPitch) {
        public Drum {
            name = Objects.requireNonNull(name, "name");
            if (midiPitch < 0 || midiPitch > 127) throw new IllegalArgumentException("Invalid MIDI drum pitch");
        }
    }

    public record Hit(int bar, int step, int drumIndex, int velocity) {
        public Hit {
            if (bar < 0) throw new IllegalArgumentException("Bar cannot be negative");
            if (step < 0 || step >= STEPS_PER_BAR) throw new IllegalArgumentException("Invalid sixteenth-note step");
            if (drumIndex < 0 || drumIndex >= DRUMS.size()) throw new IllegalArgumentException("Invalid drum lane");
            if (velocity < 1 || velocity > 127) throw new IllegalArgumentException("Invalid drum velocity");
        }
    }
}
