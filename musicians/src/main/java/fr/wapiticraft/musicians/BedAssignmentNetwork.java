package fr.wapiticraft.musicians;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server-authoritative request and snapshot transport for the musician bed screen. */
public final class BedAssignmentNetwork {
    private BedAssignmentNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
            .playToServer(Request.TYPE, Request.CODEC, (payload, context) -> context.enqueueWork(() -> handle(context, payload)))
            .playToClient(Snapshot.TYPE, Snapshot.CODEC, (payload, context) -> context.enqueueWork(() -> {
                if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
                    fr.wapiticraft.musicians.client.BedAssignmentScreen.open(payload);
            }));
    }

    public static void open(ServerPlayer player, ServerLevel level, BlockPos bed, String status) {
        BlockPos head = MusicianNeeds.canonicalBed(level, bed);
        String key = MusicianNeeds.bedKey(level, head);
        UUID occupant = MusicianNeeds.BedClaims.get(level).owner(key);
        List<Candidate> candidates = new ArrayList<>();
        var members = GroupRegistry.membersForOwner(level, player.getUUID());
        for (MusicianEntity musician : level.getEntitiesOfClass(MusicianEntity.class,
                player.getBoundingBox().inflate(64), m -> m.isRecruited() && members.contains(m.getUUID()))) {
            candidates.add(new Candidate(musician.getUUID(), musician.getName().getString()));
        }
        candidates.sort(java.util.Comparator.comparing(Candidate::name, String.CASE_INSENSITIVE_ORDER));
        boolean occupiedOther = occupant != null && !members.contains(occupant);
        UUID visibleOccupant = occupiedOther ? null : occupant;
        // The NPC's name is visible to visitors, but only the owning band's
        // members can edit the claim or receive the editable assignment UUID.
        String occupantName = occupant == null ? "" : MusicianNeeds.BedClaims.get(level).ownerName(key);
        if (occupant != null) {
            Entity entity = level.getEntity(occupant);
            if (entity instanceof MusicianEntity musician) {
                occupantName = musician.getName().getString();
                MusicianNeeds.BedClaims.get(level).updateOwnerName(key, occupant, occupantName);
            }
        }
        if (status.isEmpty()) status = physicalStatus(level,head);
        PacketDistributor.sendToPlayer(player, new Snapshot(head, visibleOccupant, occupantName, occupiedOther, candidates, status));
    }

    static String physicalStatus(ServerLevel level,BlockPos head) {
        var state=level.getBlockState(head);
        boolean sleeping=state.getBlock() instanceof MusicianBedBlock
            && state.getValue(MusicianBedBlock.PART)==net.minecraft.world.level.block.state.properties.BedPart.HEAD
            && state.getValue(MusicianBedBlock.OCCUPIED);
        return "screen.wapiticraft_musicians.bed."+(sleeping?"sleeping_now":"empty_now");
    }

    private static void handle(IPayloadContext context, Request request) {
        if (!(context.player() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) return;
        BlockPos bed = request.bed();
        if (player.distanceToSqr(bed.getX() + .5, bed.getY() + .5, bed.getZ() + .5) > 64
                || !level.hasChunkAt(bed) || !MusicianNeeds.isSupportedBed(level.getBlockState(bed))) return;
        bed = MusicianNeeds.canonicalBed(level, bed);
        if (request.action() == Action.OPEN) { open(player, level, bed, ""); return; }
        if (request.action() == Action.CLOSE) return;

        var claims = MusicianNeeds.BedClaims.get(level);
        String key = MusicianNeeds.bedKey(level, bed);
        UUID current = claims.owner(key);
        String status = "";
        if (request.action() == Action.CLEAR) {
            if (current == null || !GroupRegistry.membersForOwner(level, player.getUUID()).contains(current)) {
                status = "screen.wapiticraft_musicians.bed.error_not_yours";
            } else {
                Entity oldEntity = level.getEntity(current);
                if (oldEntity instanceof MusicianEntity musician) MusicianNeeds.clearBed(musician);
                claims.release(current);
                status = "screen.wapiticraft_musicians.bed.cleared";
            }
            open(player, level, bed, status);
            return;
        }

        UUID selected = request.musician();
        if (selected == null || !GroupRegistry.membersForOwner(level, player.getUUID()).contains(selected)) {
            status = "screen.wapiticraft_musicians.bed.error_not_yours";
        } else {
            Entity entity = level.getEntity(selected);
            if (!(entity instanceof MusicianEntity musician) || !musician.isRecruited()) {
                status = "screen.wapiticraft_musicians.bed.error_unavailable";
            } else if (current != null && !current.equals(selected)
                    && !GroupRegistry.membersForOwner(level, player.getUUID()).contains(current)) {
                status = "screen.wapiticraft_musicians.bed.error_occupied";
            } else {
                if (current != null && !current.equals(selected)) {
                    Entity old = level.getEntity(current);
                    if (old instanceof MusicianEntity previous) MusicianNeeds.clearBed(previous);
                    claims.release(current);
                }
                if (!claims.claim(key, selected, musician.getName().getString())) {
                    status = "screen.wapiticraft_musicians.bed.error_occupied";
                    open(player, level, bed, status);
                    return;
                }
                MusicianNeeds.setBed(musician, level, bed);
                status = "screen.wapiticraft_musicians.bed.assigned";
            }
        }
        open(player, level, bed, status);
    }

    public enum Action { OPEN, ASSIGN, CLEAR, CLOSE }
    public record Candidate(UUID id, String name) {}

    public record Request(Action action, BlockPos bed, UUID musician) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID, "bed_assignment_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarInt(value.action.ordinal()); buf.writeBlockPos(value.bed); buf.writeBoolean(value.musician != null);
            if (value.musician != null) buf.writeUUID(value.musician);
        }, buf -> {
            int action = buf.readVarInt(); if (action < 0 || action >= Action.values().length) throw new IllegalArgumentException("Invalid bed action");
            return new Request(Action.values()[action], buf.readBlockPos(), buf.readBoolean() ? buf.readUUID() : null);
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Snapshot(BlockPos bed, UUID occupant, String occupantName, boolean occupiedOther, List<Candidate> candidates, String status) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID, "bed_assignment_snapshot"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeBlockPos(value.bed); buf.writeBoolean(value.occupant != null); if (value.occupant != null) buf.writeUUID(value.occupant);
            buf.writeUtf(value.occupantName, 64); buf.writeBoolean(value.occupiedOther); buf.writeUtf(value.status, 128); buf.writeVarInt(Math.min(value.candidates.size(), 64));
            for (int i = 0; i < Math.min(value.candidates.size(), 64); i++) { Candidate c = value.candidates.get(i); buf.writeUUID(c.id); buf.writeUtf(c.name, 64); }
        }, buf -> {
            BlockPos bed = buf.readBlockPos(); UUID occupant = buf.readBoolean() ? buf.readUUID() : null;
            String name = buf.readUtf(64); boolean occupiedOther = buf.readBoolean(); String status = buf.readUtf(128); int size = buf.readVarInt();
            if (size < 0 || size > 64) throw new IllegalArgumentException("Invalid bed candidate count");
            List<Candidate> candidates = new ArrayList<>(size); for (int i = 0; i < size; i++) candidates.add(new Candidate(buf.readUUID(), buf.readUtf(64)));
            return new Snapshot(bed, occupant, name, occupiedOther, List.copyOf(candidates), status);
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
