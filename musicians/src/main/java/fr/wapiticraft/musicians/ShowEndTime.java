package fr.wapiticraft.musicians;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

final class ShowEndTime {
    static final String KEY = ContractDocument.KEY + "planned_end";
    private static final Map<MinecraftServer, Map<Path, Duration>> DURATIONS = new WeakHashMap<>();

    private record Duration(long bytes, java.nio.file.attribute.FileTime modified, long millis) {}

    private ShowEndTime() {}

    static Component label(ServerLevel level, ScheduledShowData data, ScheduledShowData.Show show) {
        if (show == null) return Component.empty();
        var id = show.contractId();
        long millis = data.isLive(id) ? data.liveMinutes(id) * 60_000L : sourceMillis(level.getServer(), data.midiFile(id));
        if (millis <= 0) return Component.empty();
        var real = data.realTime(show);
        if (real != null) return Component.translatable(KEY,
                new RealShowTime(real.epochMillis() + millis, real.zone()).display());
        long delta = data.hasWarpTime(id) ? Math.round(millis / 3600.0) : Math.round(millis / 50.0);
        long finish = show.scheduledOverworldTick() + delta;
        var time = ConcertClock.tickOfDayToHourMinute((int) Math.floorMod(finish, ConcertClock.TICKS_PER_DAY));
        return Component.translatable(KEY, Component.translatable(ContractDocument.KEY + "date",
                Long.toString(Math.floorDiv(finish, ConcertClock.TICKS_PER_DAY)),
                String.format(java.util.Locale.ROOT, "%02d:%02d", time.hour(), time.minute())));
    }

    private static long sourceMillis(MinecraftServer server, String name) {
        Path path = ShowMidiPlayback.file(server, name);
        if (path == null) return 0;
        try {
            var attributes = Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes.class,
                    java.nio.file.LinkOption.NOFOLLOW_LINKS);
            var durations = DURATIONS.computeIfAbsent(server, ignored -> new HashMap<>());
            var known = durations.get(path);
            if (known != null && known.bytes() == attributes.size()
                    && known.modified().equals(attributes.lastModifiedTime())) return known.millis();
            long millis;
            try (var input = new java.io.BufferedInputStream(Files.newInputStream(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))) {
                if (ShowMidiPlayback.wave(name)) {
                    var format = javax.sound.sampled.AudioSystem.getAudioFileFormat(input);
                    millis = format.getFrameLength() > 0 && format.getFormat().getFrameRate() > 0
                            ? Math.round(1000.0 * format.getFrameLength() / format.getFormat().getFrameRate()) : 0;
                } else {
                    millis = javax.sound.midi.MidiSystem.getSequence(input).getMicrosecondLength() / 1000;
                }
            } catch (javax.sound.sampled.UnsupportedAudioFileException | javax.sound.midi.InvalidMidiDataException
                    | java.io.IOException | IllegalArgumentException invalid) {
                millis = 0;
            }
            if (durations.size() >= 256) durations.clear();
            durations.put(path, new Duration(attributes.size(), attributes.lastModifiedTime(), millis));
            return millis;
        } catch (java.io.IOException unavailable) {
            return 0;
        }
    }
}
