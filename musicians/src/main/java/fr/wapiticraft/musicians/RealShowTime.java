package fr.wapiticraft.musicians;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

record RealShowTime(long epochMillis, ZoneId zone) {
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm XXX", Locale.ROOT);

    static RealShowTime parse(String local, String zoneName) {
        ZoneId zone = ZoneId.of(zoneName.trim());
        LocalDateTime date = LocalDateTime.parse(local.trim().replace(' ', 'T'));
        var offsets = zone.getRules().getValidOffsets(date);
        if (offsets.size() != 1) throw new IllegalArgumentException("Ambiguous or nonexistent local time");
        return new RealShowTime(date.toInstant(offsets.getFirst()).toEpochMilli(), zone);
    }

    String display() {
        return DISPLAY.format(Instant.ofEpochMilli(epochMillis).atZone(zone)) + " [" + zone.getId() + "]";
    }
}
