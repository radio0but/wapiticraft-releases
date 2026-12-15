package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** A nearby player's request to play or stop a MIDI file at one speaker. */
public record MusicSpeakerPayload(StudioTarget target, boolean stop, boolean setVolume, float volume, byte[] midiData) implements CustomPacketPayload {
    public static final int MAX_MIDI_BYTES = 512 * 1024;
    public static final Type<MusicSpeakerPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "music_speaker"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MusicSpeakerPayload> STREAM_CODEC = StreamCodec.of(
        (buffer, payload) -> {
            StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
            buffer.writeBoolean(payload.stop());
            buffer.writeBoolean(payload.setVolume());
            buffer.writeFloat(payload.volume());
            buffer.writeByteArray(payload.midiData());
        },
        buffer -> new MusicSpeakerPayload(StudioTarget.STREAM_CODEC.decode(buffer), buffer.readBoolean(), buffer.readBoolean(), buffer.readFloat(),
            buffer.readByteArray(MAX_MIDI_BYTES)));

    public MusicSpeakerPayload {
        if (target == null) throw new IllegalArgumentException("Speaker target is required");
        midiData = midiData == null ? new byte[0] : midiData.clone();
        if (!Float.isFinite(volume) || volume < 0.0F || volume > 1.0F) {
            throw new IllegalArgumentException("Volume must be between 0 and 1");
        }
        if (midiData.length > MAX_MIDI_BYTES) throw new IllegalArgumentException("MIDI upload is too large");
        if (stop && setVolume) throw new IllegalArgumentException("Request cannot stop and set volume at once");
        if ((stop || setVolume) && midiData.length != 0) throw new IllegalArgumentException("Control request cannot include MIDI data");
    }

    public MusicSpeakerPayload(BlockPos speaker, boolean stop, boolean setVolume, float volume, byte[] midiData) {
        this(StudioTarget.world(speaker), stop, setVolume, volume, midiData);
    }

    /** Compatibility accessor for stationary-world callers. Mobile callers must retain target(). */
    public BlockPos speaker() { return target.position(); }

    @Override
    public byte[] midiData() {
        return midiData.clone();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
