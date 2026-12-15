package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client request to load the project saved at a nearby terminal. */
public record MasterSequencerLoadPayload(StudioTarget target) implements CustomPacketPayload {
    public static final Type<MasterSequencerLoadPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "master_sequencer_load"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MasterSequencerLoadPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> StudioTarget.STREAM_CODEC.encode(buffer, payload.target()),
            buffer -> new MasterSequencerLoadPayload(StudioTarget.STREAM_CODEC.decode(buffer)));

    public MasterSequencerLoadPayload {
        if (target == null) throw new IllegalArgumentException("Terminal target is required");
    }

    public MasterSequencerLoadPayload(BlockPos terminal) { this(StudioTarget.world(terminal)); }
    public BlockPos terminal() { return target.position(); }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
