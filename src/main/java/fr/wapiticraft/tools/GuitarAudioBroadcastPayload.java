package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server relay frame for one spatial guitar audio source. */
public record GuitarAudioBroadcastPayload(StudioTarget target, byte[] pcm) implements CustomPacketPayload {
    public static final Type<GuitarAudioBroadcastPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "guitar_audio_broadcast"));
    public static final StreamCodec<RegistryFriendlyByteBuf, GuitarAudioBroadcastPayload> STREAM_CODEC = StreamCodec.of(
        (buffer, payload) -> {
            StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
            buffer.writeByteArray(payload.pcm());
        },
        buffer -> new GuitarAudioBroadcastPayload(StudioTarget.STREAM_CODEC.decode(buffer),
            buffer.readByteArray(GuitarAudioPayload.FRAME_BYTES)));

    public GuitarAudioBroadcastPayload {
        if (target == null || pcm == null || pcm.length != GuitarAudioPayload.FRAME_BYTES) {
            throw new IllegalArgumentException("A guitar audio frame must contain exactly 20 ms of PCM audio");
        }
        pcm = pcm.clone();
    }

    public GuitarAudioBroadcastPayload(BlockPos amplifier, byte[] pcm) {
        this(StudioTarget.world(amplifier), pcm);
    }
    public BlockPos amplifier() { return target.position(); }

    @Override
    public byte[] pcm() {
        return pcm.clone();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
