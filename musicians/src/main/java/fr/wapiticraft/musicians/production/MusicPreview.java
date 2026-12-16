package fr.wapiticraft.musicians.production;

import fr.wapiticraft.musicians.Musicians;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class MusicPreview {
    public static final int CHUNK = 24 * 1024;
    public static final int MAX_TRACK = 32_000_000;
    private static final Map<MinecraftServer, Map<UUID, Transfer>> SESSIONS = new WeakHashMap<>();
    private static final int MAX_TRANSFERS = 8;
    private MusicPreview() {}
    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID, "music_preview_" + path));
    }
    public record Program(UUID show, BlockPos source, long elapsedMillis, long durationMillis) {
        boolean audible(ServerPlayer player) {
            return source.distToCenterSqr(player.position())<48*48;
        }
    }
    public record Offer(UUID ticket, String hash, String title, int bytes, Program program) implements CustomPacketPayload {
        public static final Type<Offer> TYPE = MusicPreview.type("offer");
        static final StreamCodec<RegistryFriendlyByteBuf, Offer> CODEC = StreamCodec.of((b,p)->{
            b.writeUUID(p.ticket).writeUtf(p.hash,64).writeUtf(p.title,96).writeVarInt(p.bytes);
            b.writeBoolean(p.program!=null);
            if(p.program!=null){
                b.writeUUID(p.program.show()).writeBlockPos(p.program.source());
                b.writeVarLong(p.program.elapsedMillis()).writeVarLong(p.program.durationMillis());
            }
        },b->{
            var ticket=b.readUUID();var hash=b.readUtf(64);var title=b.readUtf(96);int bytes=b.readVarInt();
            var program=b.readBoolean()?new Program(b.readUUID(),b.readBlockPos(),b.readVarLong(),b.readVarLong()):null;
            return new Offer(ticket,hash,title,bytes,program);
        });
        @Override public Type<Offer> type() { return TYPE; }
    }
    public record Request(UUID ticket, int offset) implements CustomPacketPayload {
        public static final Type<Request> TYPE = MusicPreview.type("request");
        static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((b, p) -> {
            b.writeUUID(p.ticket);
            b.writeVarInt(p.offset);
        }, b -> new Request(b.readUUID(), b.readVarInt()));
        @Override public Type<Request> type() { return TYPE; }
    }
    public record Chunk(UUID ticket, int offset, byte[] bytes) implements CustomPacketPayload {
        public static final Type<Chunk> TYPE = MusicPreview.type("chunk");
        static final StreamCodec<RegistryFriendlyByteBuf, Chunk> CODEC = StreamCodec.of((b, p) -> {
            b.writeUUID(p.ticket);
            b.writeVarInt(p.offset);
            b.writeByteArray(p.bytes);
        }, b -> new Chunk(b.readUUID(), b.readVarInt(), b.readByteArray(CHUNK)));
        @Override public Type<Chunk> type() { return TYPE; }
    }
    public record Cancel(UUID ticket) implements CustomPacketPayload {
        public static final Type<Cancel> TYPE = MusicPreview.type("cancel");
        static final StreamCodec<RegistryFriendlyByteBuf, Cancel> CODEC = StreamCodec.of(
            (b, p) -> b.writeUUID(p.ticket), b -> new Cancel(b.readUUID()));
        @Override public Type<Cancel> type() { return TYPE; }
    }
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
            .playToServer(Request.TYPE, Request.CODEC, (p, c) -> c.enqueueWork(() -> {
                if (c.player() instanceof ServerPlayer player) request(player, p);
            }))
            .playToClient(Offer.TYPE, Offer.CODEC, (p, c) -> c.enqueueWork(() -> {
                if (FMLEnvironment.dist == Dist.CLIENT) MusicPreviewClient.offer(p);
            }))
            .playToClient(Chunk.TYPE, Chunk.CODEC, (p, c) -> c.enqueueWork(() -> {
                if (FMLEnvironment.dist == Dist.CLIENT) MusicPreviewClient.chunk(p);
            }))
            .playToClient(Cancel.TYPE, Cancel.CODEC, (p, c) -> c.enqueueWork(() -> {
                if (FMLEnvironment.dist == Dist.CLIENT) MusicPreviewClient.cancel(p);
            }));
    }

    public static boolean start(ServerPlayer player, TrackStore.Track track, Path audio) {
        return open(player,track,audio,null)!=null;
    }

    public static UUID program(ServerPlayer player, TrackStore.Track track, Path audio, Program program) {
        return open(player,track,audio,Objects.requireNonNull(program));
    }
    private static UUID open(ServerPlayer player, TrackStore.Track track, Path audio, Program program) {
        if (track.bytes() <= 0 || track.bytes() > MAX_TRACK || (program==null ? !player.hasPermissions(2) : !program.audible(player))) return null;
        Map<UUID, Transfer> sessions = SESSIONS.computeIfAbsent(player.server, ignored -> new HashMap<>());
        sessions.values().removeIf(Transfer::expired);
        if (sessions.size() >= MAX_TRANSFERS && !sessions.containsKey(player.getUUID())) return null;
        UUID ticket = UUID.randomUUID();
        sessions.put(player.getUUID(), new Transfer(player, ticket, audio, (int)track.bytes(),program));
        PacketDistributor.sendToPlayer(player,new Offer(ticket,track.id(),track.title(),(int)track.bytes(),program));
        return ticket;
    }
    public static void stopProgram(ServerPlayer player,UUID ticket) {
        Map<UUID,Transfer> sessions=SESSIONS.get(player.server);
        var transfer=sessions==null?null:sessions.get(player.getUUID());
        if(transfer!=null&&transfer.ticket.equals(ticket))sessions.remove(player.getUUID());
        if(!player.hasDisconnected())PacketDistributor.sendToPlayer(player,new Cancel(ticket));
    }
    public static void stop(ServerPlayer player) {
        Map<UUID, Transfer> sessions = SESSIONS.get(player.server);
        Transfer transfer = sessions == null ? null : sessions.remove(player.getUUID());
        if (transfer != null) PacketDistributor.sendToPlayer(player, new Cancel(transfer.ticket));
        else PacketDistributor.sendToPlayer(player, new Cancel(Util.NIL_UUID));
    }
    private static void request(ServerPlayer player, Request request) {
        Map<UUID, Transfer> sessions = SESSIONS.get(player.server);
        if (sessions == null) return;
        Transfer transfer = sessions.get(player.getUUID());
        if (transfer == null || transfer.player != player || !transfer.authorized() || transfer.expired() || transfer.inFlight ||
            !transfer.ticket.equals(request.ticket()) || transfer.offset != request.offset() || transfer.offset >= transfer.size)
            return;
        transfer.inFlight = true;
        final int offset = transfer.offset, count = Math.min(transfer.size - offset, CHUNK);
        CompletableFuture.supplyAsync(() -> {
            try (SeekableByteChannel channel = Files.newByteChannel(transfer.audio, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                if (channel.size() != transfer.size) return null;
                ByteBuffer buffer = ByteBuffer.allocate(count);
                channel.position(offset);
                while (buffer.hasRemaining()) if (channel.read(buffer) < 1) return null;
                return buffer.array();
            } catch (IOException e) { return null; }
        }, Util.ioPool()).thenAccept(data -> player.server.execute(() -> {
            if (sessions.get(player.getUUID()) != transfer) return;
            transfer.inFlight = false;
            if (!transfer.authorized() || player.hasDisconnected() || transfer.expired() || data == null) {
                sessions.remove(player.getUUID());
                if (!player.hasDisconnected()) PacketDistributor.sendToPlayer(player, new Cancel(transfer.ticket));
                return;
            }
            transfer.offset += count;
            transfer.last = System.nanoTime();
            if (transfer.offset == transfer.size) sessions.remove(player.getUUID());
            PacketDistributor.sendToPlayer(player, new Chunk(transfer.ticket, offset, data));
        }));
    }
    private static final class Transfer {
        final ServerPlayer player;
        final UUID ticket;
        final Path audio;
        final int size;
        final Program program;
        final net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension;
        long last = System.nanoTime();
        int offset;
        boolean inFlight;
        Transfer(ServerPlayer player, UUID ticket, Path audio, int size,Program program) {
            this.player = player; this.ticket = ticket; this.audio = audio; this.size = size; this.program=program; this.dimension=player.serverLevel().dimension();
        }
        boolean authorized(){return program==null?player.hasPermissions(2):dimension.equals(player.serverLevel().dimension())&&program.audible(player);}
        boolean expired() { return player.hasDisconnected() || System.nanoTime() - last > 30_000_000_000L; }
    }
}
