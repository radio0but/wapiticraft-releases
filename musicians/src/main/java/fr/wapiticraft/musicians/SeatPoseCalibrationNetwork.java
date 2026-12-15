package fr.wapiticraft.musicians;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Server-authoritative operator gate for the client-only seat pose preview. */
public final class SeatPoseCalibrationNetwork {
    private SeatPoseCalibrationNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
            .playToServer(Request.TYPE, Request.CODEC,
                (payload, context) -> context.enqueueWork(() -> handle(context.player(), payload.requestId())))
            .playToClient(Reply.TYPE, Reply.CODEC, (payload, context) -> context.enqueueWork(() -> {
                if (FMLEnvironment.dist == Dist.CLIENT)
                    fr.wapiticraft.musicians.client.SeatPoseTunerKey.receive(payload.requestId(), payload.allowed());
            }));
    }

    private static void handle(net.minecraft.world.entity.player.Player player, int requestId) {
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        PacketDistributor.sendToPlayer(serverPlayer, new Reply(requestId, serverPlayer.hasPermissions(2)));
    }

    public record Request(int requestId) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
                Musicians.ID, "seat_pose_calibration_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
                (buffer, value) -> buffer.writeInt(value.requestId()), buffer -> new Request(buffer.readInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Reply(int requestId, boolean allowed) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
                Musicians.ID, "seat_pose_calibration_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.of(
                (buffer, value) -> { buffer.writeInt(value.requestId()); buffer.writeBoolean(value.allowed()); },
                buffer -> new Reply(buffer.readInt(), buffer.readBoolean()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
