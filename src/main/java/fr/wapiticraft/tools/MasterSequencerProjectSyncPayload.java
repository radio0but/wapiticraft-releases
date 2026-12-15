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

/** Bounded server-to-client project snapshot for opening or refreshing the master editor. */
public record MasterSequencerProjectSyncPayload(StudioTarget target, byte[] encodedProject,
                                                int pianoCount, int microphoneCount,
                                                int amplifierCount, int drumOutputCount)
    implements CustomPacketPayload {
    public static final Type<MasterSequencerProjectSyncPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "master_sequencer_project"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MasterSequencerProjectSyncPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
                StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
                buffer.writeByteArray(payload.encodedProject());
                buffer.writeVarInt(payload.pianoCount());
                buffer.writeVarInt(payload.microphoneCount());
                buffer.writeVarInt(payload.amplifierCount());
                buffer.writeVarInt(payload.drumOutputCount());
            }, buffer -> new MasterSequencerProjectSyncPayload(StudioTarget.STREAM_CODEC.decode(buffer),
                buffer.readByteArray(MasterSequencerSavePayload.MAX_PROJECT_BYTES), buffer.readVarInt(),
                buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt()));

    public MasterSequencerProjectSyncPayload {
        if (target == null) throw new IllegalArgumentException("Terminal target is required");
        encodedProject = encodedProject == null ? new byte[0] : encodedProject.clone();
        if (encodedProject.length > MasterSequencerSavePayload.MAX_PROJECT_BYTES)
            throw new IllegalArgumentException("Project snapshot exceeds 512 KiB");
        if (pianoCount < 0 || microphoneCount < 0 || amplifierCount < 0 || drumOutputCount < 0
            || pianoCount > 128 || microphoneCount > 128 || amplifierCount > 128 || drumOutputCount > 128)
            throw new IllegalArgumentException("Invalid linked instrument count");
    }

    public MasterSequencerProjectSyncPayload(BlockPos terminal, byte[] encodedProject, int pianoCount,
                                               int microphoneCount, int amplifierCount, int drumOutputCount) {
        this(StudioTarget.world(terminal), encodedProject, pianoCount, microphoneCount, amplifierCount, drumOutputCount);
    }
    public BlockPos terminal() { return target.position(); }

    public MasterSequencerProjectSyncPayload(BlockPos terminal, byte[] encodedProject) {
        this(StudioTarget.world(terminal), encodedProject, 0, 0, 0, 0);
    }

    public static MasterSequencerProjectSyncPayload of(BlockPos terminal, MasterSequencerProject project,
                                                       int pianoCount, int microphoneCount,
                                                       int amplifierCount, int drumOutputCount) {
        return of(StudioTarget.world(terminal), project, pianoCount, microphoneCount, amplifierCount, drumOutputCount);
    }

    public static MasterSequencerProjectSyncPayload of(StudioTarget target, MasterSequencerProject project,
                                                       int pianoCount, int microphoneCount,
                                                       int amplifierCount, int drumOutputCount) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream output = new DataOutputStream(bytes)) {
                NbtIo.write(MasterSequencerProjectNbtCodec.encode(project), output);
            }
            return new MasterSequencerProjectSyncPayload(target, bytes.toByteArray(), pianoCount,
                microphoneCount, amplifierCount, drumOutputCount);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to encode master project snapshot", exception);
        }
    }

    public static MasterSequencerProjectSyncPayload of(BlockPos terminal, MasterSequencerProject project) {
        return of(terminal, project, 0, 0, 0, 0);
    }

    public static MasterSequencerProjectSyncPayload of(StudioTarget target, MasterSequencerProject project) {
        return of(target, project, 0, 0, 0, 0);
    }

    public MasterSequencerProject decodeProject() throws IOException {
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(encodedProject))) {
            CompoundTag tag = NbtIo.read(input, NbtAccounter.create(MasterSequencerSavePayload.MAX_PROJECT_BYTES));
            if (input.available() != 0) throw new IOException("Trailing bytes after master project snapshot");
            return MasterSequencerProjectNbtCodec.decode(tag);
        }
    }

    @Override public byte[] encodedProject() { return encodedProject.clone(); }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
