package fr.wapiticraft.musicians;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

/** Server-authoritative settings session and payloads for the visitor username pool. */
public final class MusicianConfigNetwork {
    private static final Set<UUID> OPEN_SESSIONS = ConcurrentHashMap.newKeySet();
    private MusicianConfigNetwork() {}

    public static void onServerStarted(net.neoforged.neoforge.event.server.ServerStartedEvent event) {
        if (CommunitySkinCatalog.externalSkinsEnabled()) CommunitySkinUsernameConfig.snapshot();
    }

    public static void registerServer(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
            .playToServer(Request.TYPE, Request.CODEC,
                (payload, context) -> context.enqueueWork(() -> handleRequest(context, payload)))
            .playToClient(Snapshot.TYPE, Snapshot.CODEC, (payload, context) -> {});
    }

    public static int open(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!isOperator(player)) {
            source.sendFailure(net.minecraft.network.chat.Component.translatable(
                "screen.wapiticraft_musicians.config.not_allowed"));
            return 0;
        }
        OPEN_SESSIONS.add(player.getUUID());
        sendSnapshot(player, "");
        return 1;
    }

    public static void onPlayerLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        OPEN_SESSIONS.remove(event.getEntity().getUUID());
    }

    public static void handleRequest(net.neoforged.neoforge.network.handling.IPayloadContext context, Request request) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        if (request.operation() == Operation.CLOSE) {
            OPEN_SESSIONS.remove(player.getUUID());
            return;
        }
        if (!isOperator(player)) {
            OPEN_SESSIONS.remove(player.getUUID());
            PacketDistributor.sendToPlayer(player, new Snapshot(List.of(),
                "screen.wapiticraft_musicians.config.not_allowed", false, CommunitySkinUsernameConfig.difficulty()));
            return;
        }
        if (request.operation() == Operation.OPEN) {
            OPEN_SESSIONS.add(player.getUUID());
            sendSnapshot(player, "");
            return;
        }
        if (!OPEN_SESSIONS.contains(player.getUUID())) {
            PacketDistributor.sendToPlayer(player, new Snapshot(List.of(),
                "screen.wapiticraft_musicians.config.not_allowed", false, CommunitySkinUsernameConfig.difficulty()));
            return;
        }
        if (!CommunitySkinCatalog.externalSkinsEnabled() && request.operation() != Operation.SET_DIFFICULTY) {
            sendSnapshot(player, "");
            return;
        }
        CommunitySkinUsernameConfig.Result result = switch (request.operation()) {
            case ADD -> CommunitySkinUsernameConfig.add(request.username());
            case REMOVE -> CommunitySkinUsernameConfig.remove(request.username());
            case SET_DIFFICULTY -> CommunitySkinUsernameConfig.setDifficulty(request.difficulty());
            case OPEN, CLOSE -> throw new IllegalStateException("handled config operation unexpectedly reached mutation");
        };
        sendSnapshot(player, result.statusKey());
    }

    private static boolean isOperator(ServerPlayer player) {
        return player.serverLevel().getServer().getPlayerList().isOp(player.getGameProfile());
    }

    private static void sendSnapshot(ServerPlayer player, String statusKey) {
        PacketDistributor.sendToPlayer(player,
            new Snapshot(CommunitySkinCatalog.externalSkinsEnabled() ? CommunitySkinUsernameConfig.snapshot() : List.of(), statusKey, isOperator(player), CommunitySkinUsernameConfig.difficulty()));
    }

    public enum Operation { OPEN, ADD, REMOVE, SET_DIFFICULTY, CLOSE }

    public record Request(Operation operation, String username, MusicianDifficulty difficulty) implements CustomPacketPayload {
        public Request {
            java.util.Objects.requireNonNull(operation, "operation");
            java.util.Objects.requireNonNull(username, "username");
            if (operation == Operation.SET_DIFFICULTY && difficulty == null)
                throw new IllegalArgumentException("SET_DIFFICULTY requires a difficulty value");
        }
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            Musicians.ID, "musician_config_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.operation.ordinal());
                buf.writeUtf(value.username, 16);
                buf.writeVarInt(value.difficulty == null ? -1 : value.difficulty.ordinal());
            },
            buf -> {
                int id = buf.readVarInt();
                if (id < 0 || id >= Operation.values().length)
                    throw new io.netty.handler.codec.DecoderException("Invalid musician config operation");
                String username = buf.readUtf(16);
                int difficultyId = buf.readVarInt();
                MusicianDifficulty difficulty = null;
                if (difficultyId >= 0) {
                    if (difficultyId >= MusicianDifficulty.values().length)
                        throw new io.netty.handler.codec.DecoderException("Invalid musician difficulty");
                    difficulty = MusicianDifficulty.values()[difficultyId];
                }
                Operation operation = Operation.values()[id];
                if (operation == Operation.SET_DIFFICULTY && difficulty == null)
                    throw new io.netty.handler.codec.DecoderException("Missing musician difficulty");
                return new Request(operation, username, difficulty);
            });
        public Request(Operation operation, String username) { this(operation, username, null); }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Snapshot(List<String> usernames, String statusKey, boolean editable, MusicianDifficulty difficulty) implements CustomPacketPayload {
        public Snapshot {
            usernames = List.copyOf(usernames);
            java.util.Objects.requireNonNull(statusKey, "statusKey");
            java.util.Objects.requireNonNull(difficulty, "difficulty");
        }
        public static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            Musicians.ID, "musician_config_snapshot"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.of(
            (buf, value) -> {
                if (value.usernames.size() > CommunitySkinUsernameConfig.MAX_USERNAMES)
                    throw new io.netty.handler.codec.EncoderException("Musician config snapshot exceeds username bound");
                buf.writeVarInt(value.usernames.size());
                for (String username : value.usernames) buf.writeUtf(username, 16);
                buf.writeUtf(value.statusKey, 96);
                buf.writeBoolean(value.editable);
                buf.writeVarInt(value.difficulty.ordinal());
            },
            buf -> {
                int count = buf.readVarInt();
                if (count < 0 || count > CommunitySkinUsernameConfig.MAX_USERNAMES)
                    throw new io.netty.handler.codec.DecoderException("Musician config snapshot exceeds username bound");
                java.util.ArrayList<String> usernames = new java.util.ArrayList<>(count);
                for (int i = 0; i < count; i++) usernames.add(buf.readUtf(16));
                String status = buf.readUtf(96);
                boolean editable = buf.readBoolean();
                int difficultyId = buf.readVarInt();
                if (difficultyId < 0 || difficultyId >= MusicianDifficulty.values().length)
                    throw new io.netty.handler.codec.DecoderException("Invalid musician difficulty snapshot");
                return new Snapshot(usernames, status, editable, MusicianDifficulty.values()[difficultyId]);
            });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
