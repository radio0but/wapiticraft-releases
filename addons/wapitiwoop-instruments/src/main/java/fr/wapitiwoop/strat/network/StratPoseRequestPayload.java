package fr.wapitiwoop.strat.network;

import fr.wapitiwoop.strat.WapitiStrat;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record StratPoseRequestPayload(ResourceLocation instrument) implements CustomPacketPayload {
    public static final Type<StratPoseRequestPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapitiStrat.MOD_ID, "pose_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StratPoseRequestPayload> STREAM_CODEC = StreamCodec.of(
        (buffer, payload) -> buffer.writeResourceLocation(payload.instrument()),
        buffer -> new StratPoseRequestPayload(buffer.readResourceLocation()));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
