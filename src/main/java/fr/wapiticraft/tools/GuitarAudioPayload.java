package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** One short PCM frame from the dedicated guitar input. */
public record GuitarAudioPayload(StudioTarget target, byte[] pcm) implements CustomPacketPayload {
    public static final int FRAME_BYTES = 3_840; // 20 ms, 48 kHz, stereo, signed 16-bit PCM
    public static final Type<GuitarAudioPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "guitar_audio"));
    public static final StreamCodec<RegistryFriendlyByteBuf, GuitarAudioPayload> STREAM_CODEC = StreamCodec.of(
        (buffer, payload) -> {
            StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
            buffer.writeByteArray(payload.pcm());
        },
        buffer -> new GuitarAudioPayload(StudioTarget.STREAM_CODEC.decode(buffer), buffer.readByteArray(FRAME_BYTES)));

    public GuitarAudioPayload {
        if (target == null || pcm == null || pcm.length != FRAME_BYTES) {
            throw new IllegalArgumentException("A guitar audio frame must contain exactly 20 ms of PCM audio");
        }
        pcm = pcm.clone();
    }

    public GuitarAudioPayload(BlockPos amplifier, byte[] pcm) { this(StudioTarget.world(amplifier), pcm); }
    /** Compatibility accessor for stationary-world callers. */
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
