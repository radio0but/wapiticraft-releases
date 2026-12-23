package fr.wapiticraft.musicians;

import java.util.HashMap;
import java.util.UUID;

/** Decisions shared by the encore scheduler and its tests; no client or clock side effects. */
final class SecretShowRules {
    static final int COOLDOWN_DAYS = 7;
    static final int PRE_SHOW_TICKS = 400;
    static final int EXIT_TICKS = 100;
    static final int FIRST_EVENING_TICK = 12000;
    static final int LAST_EVENING_TICK = 12999;
    static final int ROLL_OUT_OF = 10;

    private SecretShowRules() {}

    static boolean canRoll(long dayTime, long lastRollDay, long lastShowDay, long durationMillis,
                           boolean venueReady, boolean ordinaryShowSeen, boolean firstVinyl,
                           boolean playerNearby, boolean trackReady, boolean calendarFree) {
        long day = Math.floorDiv(dayTime, ConcertClock.TICKS_PER_DAY);
        long evening = Math.floorMod(dayTime, ConcertClock.TICKS_PER_DAY);
        return day >= 0 && evening >= FIRST_EVENING_TICK && evening <= LAST_EVENING_TICK
            && day > lastRollDay && (lastShowDay < 0 || day - lastShowDay >= COOLDOWN_DAYS)
            && durationMillis > 0 && durationMillis <= 10 * 60 * 1000
            && venueReady && ordinaryShowSeen && firstVinyl && playerNearby && trackReady && calendarFree;
    }

    static boolean wins(int result) {
        return result == 0;
    }

    static boolean conflicts(BandBookingPlan.Window existing, long fromTick, long toTick,
                             long fromMs, long toMs) {
        long from = existing.clock() == BandBookingPlan.Clock.REAL ? fromMs : fromTick;
        long to = existing.clock() == BandBookingPlan.Clock.REAL ? toMs : toTick;
        return from < existing.end() && existing.start() < to;
    }

    /** Credit real time heard, not the timestamp of the last packet or mere presence at the ending. */
    static final class Attendance {
        private static final long SAMPLE_CAP_MS = 250;
        private record Sample(long total, long previous, boolean listening) {}
        private final HashMap<UUID, Sample> attendees = new HashMap<>();

        void sample(UUID id, long elapsed, boolean listening) {
            attendees.compute(id, (key, old) -> {
                if (old == null) return new Sample(0,elapsed,listening);
                if (elapsed < old.previous) return old;
                long extra = listening && old.listening ? Math.min(SAMPLE_CAP_MS,elapsed-old.previous) : 0;
                return new Sample(old.total+extra,elapsed,listening);
            });
        }

        boolean qualifies(UUID id, long durationMs, boolean presentAtEnd) {
            Sample sample=attendees.get(id);
            return presentAtEnd && durationMs > 0 && sample != null
                && sample.total >= durationMs / 2 + durationMs % 2;
        }
    }
}
