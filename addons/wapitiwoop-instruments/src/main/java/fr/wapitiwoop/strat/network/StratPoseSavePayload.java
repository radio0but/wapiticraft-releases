package fr.wapitiwoop.strat.network;

import fr.wapitiwoop.strat.WapitiStrat;
import fr.wapitiwoop.strat.pose.StratPoseConfig;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record StratPoseSavePayload(ResourceLocation instrument, StratPoseConfig config) implements CustomPacketPayload {
    public static final Type<StratPoseSavePayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapitiStrat.MOD_ID, "pose_save"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StratPoseSavePayload> STREAM_CODEC = StreamCodec.of(
        (buffer, payload) -> { buffer.writeResourceLocation(payload.instrument()); payload.config().encode(buffer); },
        buffer -> new StratPoseSavePayload(buffer.readResourceLocation(), StratPoseConfig.decode(buffer)));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
