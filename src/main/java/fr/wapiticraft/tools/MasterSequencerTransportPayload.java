package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client request to start or stop playback on a nearby master sequencer terminal. */
public record MasterSequencerTransportPayload(StudioTarget target, boolean start) implements CustomPacketPayload {
    public static final Type<MasterSequencerTransportPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "master_sequencer_transport"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MasterSequencerTransportPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
                StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
                buffer.writeBoolean(payload.start());
            }, buffer -> new MasterSequencerTransportPayload(StudioTarget.STREAM_CODEC.decode(buffer), buffer.readBoolean()));

    public MasterSequencerTransportPayload {
        if (target == null) throw new IllegalArgumentException("Terminal target is required");
    }

    public MasterSequencerTransportPayload(BlockPos terminal, boolean start) { this(StudioTarget.world(terminal), start); }
    public BlockPos terminal() { return target.position(); }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
