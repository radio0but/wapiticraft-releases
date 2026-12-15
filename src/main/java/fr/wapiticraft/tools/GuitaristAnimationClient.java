package fr.wapiticraft.tools;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Client-side replicated amp connection and smoothed input level, exposed to instrument addons. */
public final class GuitaristAnimationClient {
    private static final ConcurrentHashMap<UUID, ClientState> STATES = new ConcurrentHashMap<>();

    private GuitaristAnimationClient() {}

    public static void receive(GuitaristAnimationPayload payload) {
        long now = System.nanoTime();
        STATES.compute(payload.player(), (id, old) -> {
            if (!payload.connected()) return null;
            float current = old == null ? 0.0F : old.activity(now);
            return new ClientState(current, payload.activity(), now);
        });
    }

    public static boolean connected(UUID player) { return STATES.containsKey(player); }

    /** Immediately clear this client's local display after the musician unplugs their instrument. */
    public static void clear(UUID player) { STATES.remove(player); }

    /** Prevent cosmetic connection state leaking when switching worlds or servers. */
    public static void clearAll() { STATES.clear(); }

    public static float activity(UUID player, long nowNanos) {
        ClientState state = STATES.get(player);
        return state == null ? 0.0F : state.activity(nowNanos);
    }

    private record ClientState(float start, float target, long updatedAtNanos) {
        float activity(long now) {
            long age = Math.max(0L, now - updatedAtNanos);
            float liveTarget = age > 280_000_000L ? 0.0F : target;
            float blend = Math.min(1.0F, age / 80_000_000.0F);
            return start + (liveTarget - start) * blend;
        }
    }
}
