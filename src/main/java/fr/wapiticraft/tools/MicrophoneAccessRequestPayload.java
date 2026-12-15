package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client request to open the microphone's own looper if no computer owns its frequency. */
public record MicrophoneAccessRequestPayload(StudioTarget target) implements CustomPacketPayload {
    public static final Type<MicrophoneAccessRequestPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "microphone_access_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MicrophoneAccessRequestPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> StudioTarget.STREAM_CODEC.encode(buffer, payload.target()),
            buffer -> new MicrophoneAccessRequestPayload(StudioTarget.STREAM_CODEC.decode(buffer)));

    public MicrophoneAccessRequestPayload {
        if (target == null) throw new IllegalArgumentException("Microphone target is required");
    }

    public MicrophoneAccessRequestPayload(BlockPos microphone) { this(StudioTarget.world(microphone)); }
    public BlockPos microphone() { return target.position(); }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
