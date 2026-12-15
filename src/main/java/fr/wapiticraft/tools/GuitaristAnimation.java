package fr.wapiticraft.tools;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Replicates only the amp-link state and measured guitar-input activity for cosmetic poses. */
public final class GuitaristAnimation {
    private static final double SYNC_RADIUS = 64.0;
    private static final int ACTIVITY_SYNC_TICKS = 2;
    private static final Set<UUID> CONNECTED = ConcurrentHashMap.newKeySet();
    private static final ConcurrentHashMap<UUID, Integer> LAST_ACTIVITY_TICK = new ConcurrentHashMap<>();

    private GuitaristAnimation() {}

    public static void register(IEventBus modBus) {
        modBus.addListener(GuitaristAnimation::registerPayloads);
        NeoForge.EVENT_BUS.addListener(GuitaristAnimation::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(GuitaristAnimation::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(GuitaristAnimation::onStartTracking);
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(GuitaristAnimationPayload.TYPE, GuitaristAnimationPayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> {
                if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
                    GuitaristAnimationClient.receive(payload);
            }));
    }

    public static void onInstrumentLinked(ServerPlayer player, boolean connected) {
        if (connected) CONNECTED.add(player.getUUID());
        else CONNECTED.remove(player.getUUID());
        LAST_ACTIVITY_TICK.remove(player.getUUID());
        broadcast(player, new GuitaristAnimationPayload(player.getUUID(), connected, 0.0F));
    }

    public static void onPlayerUnlinked(ServerPlayer player) { onInstrumentLinked(player, false); }

    /** Called only after the incoming audio frame has passed guitar, amp, and distance validation. */
    public static void onAudioFrame(ServerPlayer player, byte[] pcm) {
        if (!CONNECTED.contains(player.getUUID()) || pcm == null || pcm.length < 2) return;
        int tick = player.tickCount;
        Integer previous = LAST_ACTIVITY_TICK.put(player.getUUID(), tick);
        if (previous != null && tick - previous < ACTIVITY_SYNC_TICKS) return;

        double sum = 0.0;
        int samples = pcm.length / 2;
        for (int index = 0; index + 1 < pcm.length; index += 2) {
            int sample = (short) ((pcm[index] & 0xff) | (pcm[index + 1] << 8));
            sum += (double) sample * sample;
        }
        float rms = samples == 0 ? 0.0F : (float) Math.sqrt(sum / samples) / 32768.0F;
        // Keep quiet but non-silent strings visible; actual silence still settles at position 1.
        float activity = rms < 0.00025F ? 0.0F : Math.min(1.0F, rms);
        broadcast(player, new GuitaristAnimationPayload(player.getUUID(), true, activity));
    }

    private static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer joining)) return;
        for (ServerPlayer musician : joining.serverLevel().getServer().getPlayerList().getPlayers()) {
            if (musician == joining || !CONNECTED.contains(musician.getUUID())
                || musician.serverLevel() != joining.serverLevel()
                || musician.distanceToSqr(joining) > SYNC_RADIUS * SYNC_RADIUS) continue;
            PacketDistributor.sendToPlayer(joining, new GuitaristAnimationPayload(musician.getUUID(), true, 0.0F));
        }
    }

    private static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) onPlayerUnlinked(player);
    }

    private static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer tracker)
            || !(event.getTarget() instanceof ServerPlayer musician)
            || !CONNECTED.contains(musician.getUUID())
            || tracker.serverLevel() != musician.serverLevel()
            || tracker.distanceToSqr(musician) > SYNC_RADIUS * SYNC_RADIUS) return;
        PacketDistributor.sendToPlayer(tracker, new GuitaristAnimationPayload(musician.getUUID(), true, 0.0F));
    }

    private static void broadcast(ServerPlayer player, GuitaristAnimationPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
        PacketDistributor.sendToPlayersNear(player.serverLevel(), null, player.getX(), player.getY(), player.getZ(),
            SYNC_RADIUS, payload);
    }
}
