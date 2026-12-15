package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Tells nearby clients to immediately stop the master sequencer's streamed PCM source. */
public record MasterSequencerAudioStopPayload(StudioTarget target) implements CustomPacketPayload {
    public static final Type<MasterSequencerAudioStopPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "master_audio_stop"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MasterSequencerAudioStopPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> StudioTarget.STREAM_CODEC.encode(buffer, payload.target()),
            buffer -> new MasterSequencerAudioStopPayload(StudioTarget.STREAM_CODEC.decode(buffer)));

    public MasterSequencerAudioStopPayload {
        if (target == null) throw new IllegalArgumentException("Terminal target is required");
    }

    public MasterSequencerAudioStopPayload(BlockPos terminal) { this(StudioTarget.world(terminal)); }
    public BlockPos terminal() { return target.position(); }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
