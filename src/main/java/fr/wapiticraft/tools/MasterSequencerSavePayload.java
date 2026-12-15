package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/** Client request to persist a complete master-sequencer project at a nearby terminal. */
public record MasterSequencerSavePayload(StudioTarget target, byte[] encodedProject) implements CustomPacketPayload {
    /** Bounds the uncompressed NBT representation before the server parses it. */
    public static final int MAX_PROJECT_BYTES = 512 * 1024;
    public static final Type<MasterSequencerSavePayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "master_sequencer_save"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MasterSequencerSavePayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
                StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
                buffer.writeByteArray(payload.encodedProject());
            },
            buffer -> new MasterSequencerSavePayload(StudioTarget.STREAM_CODEC.decode(buffer),
                buffer.readByteArray(MAX_PROJECT_BYTES)));

    public MasterSequencerSavePayload {
        if (target == null) throw new IllegalArgumentException("Terminal target is required");
        encodedProject = encodedProject == null ? new byte[0] : encodedProject.clone();
        if (encodedProject.length > MAX_PROJECT_BYTES)
            throw new IllegalArgumentException("Project payload exceeds 512 KiB");
    }

    public MasterSequencerSavePayload(BlockPos terminal, byte[] encodedProject) {
        this(StudioTarget.world(terminal), encodedProject);
    }
    public BlockPos terminal() { return target.position(); }

    /** Creates the request the editor should send with {@code PacketDistributor.sendToServer(...)}. */
    public static MasterSequencerSavePayload of(BlockPos terminal, MasterSequencerProject project) {
        return of(StudioTarget.world(terminal), project);
    }

    public static MasterSequencerSavePayload of(StudioTarget target, MasterSequencerProject project) {
        if (project == null) throw new IllegalArgumentException("Project is required");
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream output = new DataOutputStream(bytes)) {
                NbtIo.write(MasterSequencerProjectNbtCodec.encode(project), output);
            }
            return new MasterSequencerSavePayload(target, bytes.toByteArray());
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to encode master project", exception);
        }
    }

    /** Decodes and validates the bounded NBT body. Call from the server payload handler. */
    public MasterSequencerProject decodeProject() throws IOException {
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(encodedProject))) {
            CompoundTag tag = NbtIo.read(input, NbtAccounter.create(MAX_PROJECT_BYTES));
            if (input.available() != 0) throw new IOException("Trailing bytes after master project");
            return MasterSequencerProjectNbtCodec.decode(tag);
        }
    }

    @Override
    public byte[] encodedProject() {
        return encodedProject.clone();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
