package fr.wapitiwoop.strat.network;

import fr.wapitiwoop.strat.pose.StratPoseConfig;
import fr.wapitiwoop.strat.pose.StratPoseSavedData;
import fr.wapitiwoop.strat.pose.InstrumentPoseProfiles;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class StratPoseNetwork {
    private StratPoseNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        // Version 2 adds the instrument registry ID to every calibration payload.
        var registrar = event.registrar("2");
        registrar.playToServer(StratPoseRequestPayload.TYPE, StratPoseRequestPayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> handleRequest((ServerPlayer) context.player(), payload.instrument())));
        registrar.playToServer(StratPoseSavePayload.TYPE, StratPoseSavePayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> handleSave((ServerPlayer) context.player(), payload.instrument(), payload.config())));
        registrar.playToClient(StratPoseSyncPayload.TYPE, StratPoseSyncPayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> {
                if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
                    fr.wapitiwoop.strat.client.StratPoseClient.receive(payload);
            }));
    }

    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        StratPoseSavedData data = StratPoseSavedData.get(player.serverLevel());
        for (var profile : InstrumentPoseProfiles.all()) send(player, profile.id(), data.config(profile.id()), 0, false);
    }

    private static void handleRequest(ServerPlayer player, net.minecraft.resources.ResourceLocation instrument) {
        boolean allowed = player.hasPermissions(2);
        send(player, instrument, StratPoseSavedData.get(player.serverLevel()).config(instrument), 1, allowed);
    }

    private static void handleSave(ServerPlayer player, net.minecraft.resources.ResourceLocation instrument, StratPoseConfig submitted) {
        boolean known = InstrumentPoseProfiles.get(instrument).isPresent();
        boolean accepted = known && player.hasPermissions(2) && submitted != null && submitted.isValid();
        StratPoseConfig config;
        if (accepted) {
            StratPoseSavedData data = StratPoseSavedData.get(player.serverLevel());
            data.config(instrument, submitted);
            config = data.config(instrument);
            StratPoseSyncPayload sync = new StratPoseSyncPayload(instrument, config, 0, false);
            PacketDistributor.sendToAllPlayers(sync);
        } else {
            config = StratPoseSavedData.get(player.serverLevel()).config(instrument);
        }
        send(player, instrument, config, 2, accepted);
    }

    private static void send(ServerPlayer player, net.minecraft.resources.ResourceLocation instrument,
                             StratPoseConfig config, int response, boolean accepted) {
        PacketDistributor.sendToPlayer(player, new StratPoseSyncPayload(instrument, config, response, accepted));
    }
}
