package fr.wapiticraft.tools;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Requests the server-owned pattern and playback state for a stationary or moving drum mat. */
public record DrumMatOpenRequestPayload(StudioTarget target) implements CustomPacketPayload {
    public static final Type<DrumMatOpenRequestPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "drum_mat_open"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DrumMatOpenRequestPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> StudioTarget.STREAM_CODEC.encode(buffer, payload.target()),
            buffer -> new DrumMatOpenRequestPayload(StudioTarget.STREAM_CODEC.decode(buffer)));

    public DrumMatOpenRequestPayload {
        if (target == null) throw new IllegalArgumentException("Drum target is required");
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
