package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server response identifying whether the computer or standalone microphone owns the device. */
public record MicrophoneAccessResultPayload(StudioTarget target, boolean computerLinked,
                                            boolean speakerAvailable) implements CustomPacketPayload {
    public static final Type<MicrophoneAccessResultPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "microphone_access_result"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MicrophoneAccessResultPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
            StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
            buffer.writeBoolean(payload.computerLinked());
            buffer.writeBoolean(payload.speakerAvailable());
        }, buffer -> new MicrophoneAccessResultPayload(StudioTarget.STREAM_CODEC.decode(buffer), buffer.readBoolean(),
            buffer.readBoolean()));

    public MicrophoneAccessResultPayload {
        if (target == null) throw new IllegalArgumentException("Microphone target is required");
    }

    public MicrophoneAccessResultPayload(BlockPos microphone, boolean computerLinked, boolean speakerAvailable) {
        this(StudioTarget.world(microphone), computerLinked, speakerAvailable);
    }
    public BlockPos microphone() { return target.position(); }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
