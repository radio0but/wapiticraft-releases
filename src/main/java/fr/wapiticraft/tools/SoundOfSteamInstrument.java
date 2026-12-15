package fr.wapiticraft.tools;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/** Catalog and navigation helpers for Sound of Steam pipe-organ registers. */
public final class SoundOfSteamInstrument {
    public static final String DEFAULT_REGISTER_ID = "diapason";
    private static final List<Register> REGISTERS = List.of(
        new Register("bassoon", "Bassoon"),
        new Register("chamade", "Chamade"),
        new Register("diapason", "Diapason"),
        new Register("english-horn", "English Horn"),
        new Register("gamba", "Gamba"),
        new Register("gedeckt", "Gedeckt"),
        new Register("haunted-whistle", "Haunted Whistle"),
        new Register("hohlflute", "Hohlflute"),
        new Register("krummhorn", "Krummhorn"),
        new Register("nasard", "Nasard"),
        new Register("oktav", "Oktav"),
        new Register("open-wood", "Open Wood"),
        new Register("piccolo", "Piccolo"),
        new Register("posaune", "Posaune"),
        new Register("prestant", "Prestant"),
        new Register("rohrflote", "Rohrflote"),
        new Register("subbass", "Subbass"),
        new Register("tierce", "Tierce"),
        new Register("trompette", "Trompette"),
        new Register("untersatz", "Untersatz"),
        new Register("viola", "Viola"),
        new Register("vox-celeste", "Vox Celeste"),
        new Register("vox-humana", "Vox Humana")
    );

    private SoundOfSteamInstrument() {}

    /** Returns the immutable register catalog in its stable display order. */
    public static List<Register> registers() {
        return REGISTERS;
    }

    /** Finds a register by its stable kebab-case ID, ignoring case and surrounding whitespace. */
    public static Optional<Register> findById(String id) {
        if (id == null || id.isBlank()) return Optional.empty();
        String normalizedId = id.trim().toLowerCase(Locale.ROOT);
        return REGISTERS.stream().filter(register -> register.id().equals(normalizedId)).findFirst();
    }

    /** Searches IDs and readable names; an empty query returns the full catalog. */
    public static List<Register> search(String query) {
        String normalizedQuery = normalize(query);
        if (normalizedQuery.isEmpty()) return REGISTERS;
        return REGISTERS.stream()
            .filter(register -> normalize(register.id()).contains(normalizedQuery)
                || normalize(register.displayName()).contains(normalizedQuery))
            .toList();
    }

    /** Returns the following register, wrapping from the last one to the first. */
    public static Register next(Register register) {
        return rotate(register, 1);
    }

    /** Returns the preceding register, wrapping from the first one to the last. */
    public static Register previous(Register register) {
        return rotate(register, -1);
    }

    /** Rotates by any signed number of register positions, wrapping around the catalog. */
    public static Register rotate(Register register, int positions) {
        Objects.requireNonNull(register, "register");
        int index = REGISTERS.indexOf(register);
        if (index < 0) throw new IllegalArgumentException("Register is not in the Sound of Steam catalog");
        return REGISTERS.get(Math.floorMod(index + positions, REGISTERS.size()));
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) return "";
        return Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT);
    }

    /** Stable identifier and English display label for one Sound of Steam register. */
    public record Register(String id, String displayName) {
        public Register {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(displayName, "displayName");
            if (id.isBlank() || displayName.isBlank()) {
                throw new IllegalArgumentException("Register ID and display name must not be blank");
            }
        }
    }
}
