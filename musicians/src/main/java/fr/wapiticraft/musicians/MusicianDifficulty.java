package fr.wapiticraft.musicians;

/** Musicians' hunger/famine rules, independent of the world's difficulty. */
public enum MusicianDifficulty {
    PEACEFUL,
    EASY,
    NORMAL,
    HARD;

    public int hungerIntervalTicks(int profileIntervalTicks) {
        int base = Math.max(1, profileIntervalTicks);
        return switch (this) {
            case PEACEFUL, NORMAL -> base;
            case EASY -> Math.multiplyExact(base, 2);
            case HARD -> Math.max(1, base / 2);
        };
    }
}
