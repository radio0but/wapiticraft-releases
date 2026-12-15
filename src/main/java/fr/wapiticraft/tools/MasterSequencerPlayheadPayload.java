package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server clock snapshot for the master sequencer UI. */
public record MasterSequencerPlayheadPayload(StudioTarget target, int tick, boolean playing)
    implements CustomPacketPayload {
    public static final Type<MasterSequencerPlayheadPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "master_playhead"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MasterSequencerPlayheadPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
                StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
                buffer.writeVarInt(payload.tick());
                buffer.writeBoolean(payload.playing());
            }, buffer -> new MasterSequencerPlayheadPayload(StudioTarget.STREAM_CODEC.decode(buffer), buffer.readVarInt(), buffer.readBoolean()));

    public MasterSequencerPlayheadPayload {
        if (target == null) throw new IllegalArgumentException("Terminal target is required");
        if (tick < 0 || tick > MasterSequencerProject.MAX_BARS * MasterSequencerProject.TICKS_PER_BAR)
            throw new IllegalArgumentException("Invalid playhead position");
    }

    public MasterSequencerPlayheadPayload(BlockPos terminal, int tick, boolean playing) {
        this(StudioTarget.world(terminal), tick, playing);
    }
    public BlockPos terminal() { return target.position(); }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
