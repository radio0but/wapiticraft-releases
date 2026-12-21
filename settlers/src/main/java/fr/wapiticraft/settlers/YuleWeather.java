package fr.wapiticraft.settlers;

import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Keep gameplay weather clear while the existing client-side Yule flurries are active. */
final class YuleWeather {
    private YuleWeather() {}

    private static boolean suppress(ServerLevel level) {
        return level.dimensionType().hasSkyLight() && YuleSeason.current(level.getServer()).isPresent();
    }

    static void beforeWeather(LevelTickEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !suppress(level)) return;
        level.setWeatherParameters(1, 0, false, false);
        if (level.getRainLevel(1.0F) > 0.0F || level.getThunderLevel(1.0F) > 0.0F) {
            level.setRainLevel(0.0F);
            level.setThunderLevel(0.0F);
            var players = level.getServer().getPlayerList();
            var dimension = level.dimension();
            players.broadcastAll(new ClientboundGameEventPacket(ClientboundGameEventPacket.STOP_RAINING, 0.0F), dimension);
            players.broadcastAll(new ClientboundGameEventPacket(ClientboundGameEventPacket.RAIN_LEVEL_CHANGE, 0.0F), dimension);
            players.broadcastAll(new ClientboundGameEventPacket(ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE, 0.0F), dimension);
        }
    }

    static void afterWeather(LevelTickEvent.Post event) {
        // Vanilla's one-tick clear mode sets rain/thunder counters to 1. Remove those
        // so the first normal tick starts a random delay rather than an instant storm.
        if (event.getLevel() instanceof ServerLevel level && suppress(level)) {
            level.resetWeatherCycle();
        }
    }
}
