package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.regex.Pattern;

/** Client upload of one source MIDI asset for a nearby master sequencer terminal. */
public record MasterSequencerMidiAssetPayload(StudioTarget target, String assetId, byte[] midiData)
    implements CustomPacketPayload {
    public static final int MAX_FILE_BYTES = 512 * 1024;
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    public static final Type<MasterSequencerMidiAssetPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "master_midi_asset"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MasterSequencerMidiAssetPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
                StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
                buffer.writeUtf(payload.assetId(), MasterSequencerProject.MAX_ID_LENGTH);
                buffer.writeByteArray(payload.midiData());
            },
            buffer -> new MasterSequencerMidiAssetPayload(StudioTarget.STREAM_CODEC.decode(buffer),
                buffer.readUtf(MasterSequencerProject.MAX_ID_LENGTH), buffer.readByteArray(MAX_FILE_BYTES)));

    public MasterSequencerMidiAssetPayload {
        if (target == null) throw new IllegalArgumentException("Terminal target is required");
        if (!isSafeAssetId(assetId)) throw new IllegalArgumentException("Unsafe MIDI asset ID");
        midiData = midiData == null ? new byte[0] : midiData.clone();
        if (midiData.length == 0 || midiData.length > MAX_FILE_BYTES)
            throw new IllegalArgumentException("MIDI asset must contain 1–512 KiB");
    }

    public MasterSequencerMidiAssetPayload(BlockPos terminal, String assetId, byte[] midiData) {
        this(StudioTarget.world(terminal), assetId, midiData);
    }
    public BlockPos terminal() { return target.position(); }

    public static boolean isSafeAssetId(String id) {
        return id != null && SAFE_ID.matcher(id).matches();
    }

    /** Create an upload packet and send it with {@code PacketDistributor.sendToServer(payload)}. */
    public static MasterSequencerMidiAssetPayload of(BlockPos terminal, String assetId, byte[] midiData) {
        return of(StudioTarget.world(terminal), assetId, midiData);
    }

    public static MasterSequencerMidiAssetPayload of(StudioTarget target, String assetId, byte[] midiData) {
        return new MasterSequencerMidiAssetPayload(target, assetId, midiData);
    }

    @Override
    public byte[] midiData() {
        return midiData.clone();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
