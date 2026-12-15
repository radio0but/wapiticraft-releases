package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Arms or disarms the shared microphone input for a nearby in-world microphone. */
public record MicrophoneStreamControlPayload(StudioTarget target, boolean active) implements CustomPacketPayload {
    public static final Type<MicrophoneStreamControlPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "microphone_stream_control"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MicrophoneStreamControlPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
            StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
            buffer.writeBoolean(payload.active());
        }, buffer -> new MicrophoneStreamControlPayload(StudioTarget.STREAM_CODEC.decode(buffer), buffer.readBoolean()));

    public MicrophoneStreamControlPayload {
        if (target == null) throw new IllegalArgumentException("Microphone target is required");
    }

    public MicrophoneStreamControlPayload(BlockPos microphone, boolean active) {
        this(StudioTarget.world(microphone), active);
    }
    public BlockPos microphone() { return target.position(); }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
