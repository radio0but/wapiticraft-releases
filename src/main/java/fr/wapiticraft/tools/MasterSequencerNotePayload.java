package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Starts or releases one MIDI voice at a world position on all nearby clients. */
public record MasterSequencerNotePayload(StudioTarget positionTarget, StudioTarget ownerTarget, String voiceId, boolean start,
                                         String soundId, float volume, float pitch)
    implements CustomPacketPayload {
    public static final Type<MasterSequencerNotePayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "master_sequencer_note"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MasterSequencerNotePayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
            StudioTarget.STREAM_CODEC.encode(buffer, payload.positionTarget());
            StudioTarget.STREAM_CODEC.encode(buffer, payload.ownerTarget());
            buffer.writeUtf(payload.voiceId(), 128);
            buffer.writeBoolean(payload.start());
            buffer.writeUtf(payload.soundId(), 256);
            buffer.writeFloat(payload.volume());
            buffer.writeFloat(payload.pitch());
        }, buffer -> new MasterSequencerNotePayload(StudioTarget.STREAM_CODEC.decode(buffer),
            StudioTarget.STREAM_CODEC.decode(buffer), buffer.readUtf(128),
            buffer.readBoolean(), buffer.readUtf(256), buffer.readFloat(), buffer.readFloat()));

    public MasterSequencerNotePayload {
        if (positionTarget == null || ownerTarget == null || voiceId == null || soundId == null)
            throw new IllegalArgumentException("MIDI voice fields are required");
        if (voiceId.length() > 128 || soundId.length() > 256
            || !Float.isFinite(volume) || volume < 0 || volume > 1
            || !Float.isFinite(pitch) || pitch < 0.25F || pitch > 4.0F)
            throw new IllegalArgumentException("Invalid MIDI voice parameters");
    }

    public MasterSequencerNotePayload(BlockPos position, BlockPos owner, String voiceId, boolean start,
                                      String soundId, float volume, float pitch) {
        this(StudioTarget.world(position), StudioTarget.world(owner), voiceId, start, soundId, volume, pitch);
    }
    public BlockPos position() { return positionTarget.position(); }
    public BlockPos owner() { return ownerTarget.position(); }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
