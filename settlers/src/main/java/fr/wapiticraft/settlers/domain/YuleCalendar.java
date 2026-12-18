package fr.wapiticraft.settlers.domain;

import java.time.LocalDate;
import java.time.Month;
import java.time.Instant;
import java.time.ZoneId;
import java.util.OptionalInt;

/** Season ID is the year in which the festivities started. Calendar never mutates world time. */
public final class YuleCalendar {
    private YuleCalendar() {}
    public static OptionalInt season(LocalDate date) {
        if (date.getMonth() == Month.DECEMBER && date.getDayOfMonth() >= 20) return OptionalInt.of(date.getYear());
        if (date.getMonth() == Month.JANUARY && date.getDayOfMonth() <= 3) return OptionalInt.of(date.getYear() - 1);
        return OptionalInt.empty();
    }
    public static LocalDate date(Instant now, ZoneId zone, LocalDate simulated) {
        return simulated == null ? now.atZone(zone).toLocalDate() : simulated;
    }
}
