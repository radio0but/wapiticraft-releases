package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.regex.Pattern;

/** One bounded chunk of a content-addressed WAV upload to a master sequencer terminal. */
public record MasterSequencerAudioChunkPayload(StudioTarget target, String assetId, int totalLength,
                                               int chunkIndex, int chunkCount, byte[] chunkBytes)
    implements CustomPacketPayload {
    public static final int CHUNK_BYTES = 256 * 1024;
    public static final int MAX_FILE_BYTES = 64 * 1024 * 1024;
    public static final int MAX_CHUNKS = MAX_FILE_BYTES / CHUNK_BYTES;
    private static final Pattern SHA256_ID = Pattern.compile("[0-9a-f]{64}");
    public static final Type<MasterSequencerAudioChunkPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "master_audio_chunk"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MasterSequencerAudioChunkPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
                StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
                buffer.writeUtf(payload.assetId(), 64);
                buffer.writeVarInt(payload.totalLength());
                buffer.writeVarInt(payload.chunkIndex());
                buffer.writeVarInt(payload.chunkCount());
                buffer.writeByteArray(payload.chunkBytes());
            },
            buffer -> new MasterSequencerAudioChunkPayload(StudioTarget.STREAM_CODEC.decode(buffer), buffer.readUtf(64),
                buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readByteArray(CHUNK_BYTES)));

    public MasterSequencerAudioChunkPayload {
        if (target == null) throw new IllegalArgumentException("Terminal target is required");
        if (assetId == null || !SHA256_ID.matcher(assetId).matches())
            throw new IllegalArgumentException("Audio asset ID must be a lowercase SHA-256 hex digest");
        if (totalLength < 1 || totalLength > MAX_FILE_BYTES)
            throw new IllegalArgumentException("WAV file must be at most 64 MiB");
        int requiredChunks = (totalLength + CHUNK_BYTES - 1) / CHUNK_BYTES;
        if (chunkCount != requiredChunks || chunkIndex < 0 || chunkIndex >= chunkCount)
            throw new IllegalArgumentException("Invalid WAV chunk order or count");
        chunkBytes = chunkBytes == null ? new byte[0] : chunkBytes.clone();
        int expectedLength = Math.min(CHUNK_BYTES, totalLength - chunkIndex * CHUNK_BYTES);
        if (chunkBytes.length != expectedLength)
            throw new IllegalArgumentException("WAV chunk has an unexpected length");
    }

    public MasterSequencerAudioChunkPayload(BlockPos terminal, String assetId, int totalLength,
                                            int chunkIndex, int chunkCount, byte[] chunkBytes) {
        this(StudioTarget.world(terminal), assetId, totalLength, chunkIndex, chunkCount, chunkBytes);
    }
    public BlockPos terminal() { return target.position(); }

    @Override
    public byte[] chunkBytes() { return chunkBytes.clone(); }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
