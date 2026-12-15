package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** One mixed 20 ms PCM frame from the master arrangement. */
public record MasterSequencerAudioFramePayload(StudioTarget target, byte[] pcm) implements CustomPacketPayload {
    public static final Type<MasterSequencerAudioFramePayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "master_audio_frame"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MasterSequencerAudioFramePayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
                StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
                buffer.writeByteArray(payload.pcm());
            }, buffer -> new MasterSequencerAudioFramePayload(StudioTarget.STREAM_CODEC.decode(buffer),
                buffer.readByteArray(GuitarAudioPayload.FRAME_BYTES)));

    public MasterSequencerAudioFramePayload {
        if (target == null || pcm == null || pcm.length != GuitarAudioPayload.FRAME_BYTES)
            throw new IllegalArgumentException("Master audio frame must contain 20 ms of stereo PCM");
        pcm = pcm.clone();
    }

    public MasterSequencerAudioFramePayload(BlockPos terminal, byte[] pcm) {
        this(StudioTarget.world(terminal), pcm);
    }
    public BlockPos terminal() { return target.position(); }

    @Override public byte[] pcm() { return pcm.clone(); }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
