package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Best-effort cancellation of an in-progress audio upload. */
public record MasterSequencerAudioAbortPayload(StudioTarget target, String assetId) implements CustomPacketPayload {
    public static final Type<MasterSequencerAudioAbortPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "master_audio_abort"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MasterSequencerAudioAbortPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
                StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
                buffer.writeUtf(payload.assetId(), 64);
            },
            buffer -> new MasterSequencerAudioAbortPayload(StudioTarget.STREAM_CODEC.decode(buffer), buffer.readUtf(64)));

    public MasterSequencerAudioAbortPayload {
        if (target == null) throw new IllegalArgumentException("Terminal target is required");
        if (assetId == null || !assetId.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Invalid audio asset ID");
    }

    public MasterSequencerAudioAbortPayload(BlockPos terminal, String assetId) {
        this(StudioTarget.world(terminal), assetId);
    }
    public BlockPos terminal() { return target.position(); }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
