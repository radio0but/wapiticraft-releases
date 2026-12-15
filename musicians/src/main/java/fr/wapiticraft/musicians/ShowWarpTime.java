package fr.wapiticraft.musicians;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;

public final class ShowWarpTime {
    static final long NANOS_PER_DAY_TICK = 3_600_000_000L;
    private static final Map<ServerLevel, Lease> ACTIVE = new WeakHashMap<>();

    private record Lease(UUID contract, long startNanos, long appliedTicks) {}

    private ShowWarpTime() {}

    static void begin(ServerLevel level, UUID contract) {
        var data = ScheduledShowData.get(level);
        if (data.hasWarpTime(contract) && started(data, contract)) {
            current(level);
            ACTIVE.putIfAbsent(level, new Lease(contract, System.nanoTime(), 0L));
        }
    }

    private static boolean started(ScheduledShowData data, UUID contract) {
        return data.findByContract(contract).filter(show -> show.status() == ScheduledShowData.Status.STARTED)
                .isPresent();
    }

    private static Lease current(ServerLevel level) {
        var lease = ACTIVE.get(level);
        if (lease == null) return null;
        var data = ScheduledShowData.get(level);
        if (started(data, lease.contract())) {
            var show = data.findByContract(lease.contract()).orElseThrow();
            if (!data.isLive(lease.contract())
                    || level.getServer().getPlayerList().getPlayer(show.ownerId()) != null) return lease;
            data.failPlayback(lease.contract());
        }
        ACTIVE.remove(level);
        return null;
    }

    public static boolean active(ServerLevel level) { return current(level) != null; }

    /** Negative means vanilla should advance its own clock. */
    public static long takeAdvance(ServerLevel level) {
        var lease = current(level);
        if (lease == null) return -1L;
        long elapsedTicks = ticksSince(lease.startNanos(), System.nanoTime());
        ACTIVE.put(level, new Lease(lease.contract(), lease.startNanos(), elapsedTicks));
        return elapsedTicks - lease.appliedTicks();
    }

    static long ticksSince(long start, long now) {
        return Math.max(0L, now - start) / NANOS_PER_DAY_TICK;
    }
}
