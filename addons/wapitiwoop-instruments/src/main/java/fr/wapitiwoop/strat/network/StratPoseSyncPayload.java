package fr.wapitiwoop.strat.network;

import fr.wapitiwoop.strat.WapitiStrat;
import fr.wapitiwoop.strat.pose.StratPoseConfig;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server-to-client settings sync. response: 0=world sync, 1=open result, 2=save result. */
public record StratPoseSyncPayload(ResourceLocation instrument, StratPoseConfig config, int response, boolean accepted) implements CustomPacketPayload {
    public static final Type<StratPoseSyncPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapitiStrat.MOD_ID, "pose_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StratPoseSyncPayload> STREAM_CODEC = StreamCodec.of(
        (buffer, payload) -> {
            buffer.writeResourceLocation(payload.instrument());
            payload.config().encode(buffer);
            buffer.writeByte(payload.response());
            buffer.writeBoolean(payload.accepted());
        }, buffer -> new StratPoseSyncPayload(buffer.readResourceLocation(), StratPoseConfig.decode(buffer), buffer.readUnsignedByte(), buffer.readBoolean()));
    public StratPoseSyncPayload {
        if (instrument == null || config == null || response < 0 || response > 2) throw new IllegalArgumentException("Invalid pose sync payload");
        config = config.copy();
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
