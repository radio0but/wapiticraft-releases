package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** Server-side chunk assembly, validation and atomic storage for master-sequencer WAV assets. */
public final class MasterSequencerAudioUploadService {
    public static final long MAX_STORED_BYTES = 512L * 1024 * 1024;
    public static final int MAX_STORED_ASSETS = 128;
    private static final int MAX_ACTIVE_UPLOADS = 4;
    private static final long MAX_ACTIVE_BYTES = 128L * 1024 * 1024;
    private static final long SESSION_TIMEOUT_MILLIS = 120_000L;
    private static final Pattern SAFE_ASSET_ID = Pattern.compile("[0-9a-f]{64}");
    private static final Map<UUID, UploadSession> ACTIVE = new HashMap<>();

    private MasterSequencerAudioUploadService() {}

    public static void handle(ServerPlayer player, MasterSequencerAudioChunkPayload payload) {
        cleanupExpired();
        if (!validateTerminal(player, payload.target())) return;
        if (!SAFE_ASSET_ID.matcher(payload.assetId()).matches()) {
            reply(player, "message.wapiticraft_tools.audio_upload.invalid_id");
            return;
        }

        UploadSession session = ACTIVE.get(player.getUUID());
        if (session == null) {
            if (payload.chunkIndex() != 0) {
                reply(player, "message.wapiticraft_tools.audio_upload.chunk_out_of_order");
                return;
            }
            session = begin(player, payload);
            if (session == null) return;
        }
        if (!session.matches(player, payload)) {
            discard(player.getUUID(), session);
            reply(player, "message.wapiticraft_tools.audio_upload.inconsistent");
            return;
        }
        if (payload.chunkIndex() != session.nextChunkIndex) {
            discard(player.getUUID(), session);
            reply(player, "message.wapiticraft_tools.audio_upload.chunk_out_of_order");
            return;
        }

        byte[] chunk = payload.chunkBytes();
        try {
            writeFully(session.channel, chunk);
            session.digest.update(chunk);
            session.receivedBytes += chunk.length;
            session.nextChunkIndex++;
            session.lastActivityMillis = System.currentTimeMillis();
            if (session.nextChunkIndex == session.chunkCount) finish(player, session);
        } catch (IOException | RuntimeException exception) {
            discard(player.getUUID(), session);
            WapiticraftTools.LOGGER.warn("WAV asset upload failed for {}: {}", player.getGameProfile().getName(), exception.getMessage());
            reply(player, "message.wapiticraft_tools.audio_upload.write_failed");
        }
    }

    private static UploadSession begin(ServerPlayer player, MasterSequencerAudioChunkPayload payload) {
        if (ACTIVE.size() >= MAX_ACTIVE_UPLOADS) {
            reply(player, "message.wapiticraft_tools.audio_upload.too_many");
            return null;
        }
        long activeBytes = ACTIVE.values().stream().mapToLong(session -> session.totalLength).sum();
        if (activeBytes + payload.totalLength() > MAX_ACTIVE_BYTES) {
            reply(player, "message.wapiticraft_tools.audio_upload.temp_limit");
            return null;
        }
        MinecraftServer server = player.getServer();
        Path temporary = null;
        try {
            Path directory = storageDirectory(server);
            Files.createDirectories(directory);
            StorageUsage usage = storageUsage(server);
            Path finalPath = assetPath(server, payload.assetId());
            boolean alreadyExists = Files.isRegularFile(finalPath, LinkOption.NOFOLLOW_LINKS);
            if (!alreadyExists && (usage.count >= MAX_STORED_ASSETS
                || usage.bytes + activeBytes + payload.totalLength() > MAX_STORED_BYTES)) {
                reply(player, "message.wapiticraft_tools.audio_upload.quota_full");
                return null;
            }
            temporary = Files.createTempFile(directory, ".wapiticraft-upload-", ".part");
            UploadSession session = new UploadSession(player, payload, temporary);
            ACTIVE.put(player.getUUID(), session);
            return session;
        } catch (IOException | NoSuchAlgorithmException exception) {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); }
                catch (IOException cleanupFailure) { exception.addSuppressed(cleanupFailure); }
            }
            WapiticraftTools.LOGGER.warn("Unable to begin Wapiticraft audio upload: {}", exception.getMessage());
            reply(player, "message.wapiticraft_tools.audio_upload.storage_unavailable");
            return null;
        }
    }

    private static void finish(ServerPlayer player, UploadSession session) throws IOException {
        if (session.receivedBytes != session.totalLength) throw new IOException("Received byte count mismatch");
        session.channel.force(true);
        session.channel.close();
        String digest = HexFormat.of().formatHex(session.digest.digest());
        if (!digest.equals(session.assetId)) throw new IOException("SHA-256 content ID mismatch");
        WavPcmValidator.validate(session.temporaryPath);

        Path destination = assetPath(session.level.getServer(), session.assetId);
        StorageUsage usage = storageUsage(session.level.getServer());
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(destination, LinkOption.NOFOLLOW_LINKS) || Files.size(destination) != session.totalLength)
                throw new IOException("Existing content-addressed asset has an unexpected size");
            discard(player.getUUID(), session);
            reply(player, "message.wapiticraft_tools.audio_upload.already_present", session.assetId);
            return;
        }
        if (usage.count >= MAX_STORED_ASSETS || usage.bytes + session.totalLength > MAX_STORED_BYTES)
            throw new IOException("Persistent audio storage quota exceeded");
        try {
            Files.move(session.temporaryPath, destination, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            throw new IOException("Atomic file replacement is not supported by the world filesystem", exception);
        }
        discard(player.getUUID(), session);
        reply(player, "message.wapiticraft_tools.audio_upload.imported", session.assetId);
    }

    private static boolean validateTerminal(ServerPlayer player, StudioTarget target) {
        if (StudioTargetAccess.resolve(player, target,
            state -> state.is(ModRegistry.WAPITI_COMPUTER.get()), 8.0).isEmpty()) {
            reply(player, "message.wapiticraft_tools.sequencer.missing_or_unloaded");
            return false;
        }
        return true;
    }

    /** Returns an existing, path-safe WAV asset by its SHA-256 content ID. */
    public static Optional<Path> findAssetPath(MinecraftServer server, String assetId) {
        if (server == null || assetId == null || !SAFE_ASSET_ID.matcher(assetId).matches()) return Optional.empty();
        Path base = storageDirectory(server).normalize();
        Path candidate = base.resolve(assetId + ".wav").normalize();
        if (!candidate.startsWith(base) || !Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
        return Optional.of(candidate);
    }

    private static Path assetPath(MinecraftServer server, String assetId) {
        if (!SAFE_ASSET_ID.matcher(assetId).matches()) throw new IllegalArgumentException("Unsafe audio asset ID");
        Path base = storageDirectory(server).normalize();
        Path candidate = base.resolve(assetId + ".wav").normalize();
        if (!candidate.startsWith(base)) throw new IllegalArgumentException("Audio asset path escaped storage directory");
        return candidate;
    }

    private static Path storageDirectory(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve("wapiticraft_audio_assets");
    }

    private static StorageUsage storageUsage(MinecraftServer server) throws IOException {
        Path directory = storageDirectory(server);
        if (!Files.isDirectory(directory)) return new StorageUsage(0, 0);
        int count = 0;
        long bytes = 0;
        try (var entries = Files.list(directory)) {
            for (Path file : entries.toList()) {
                String filename = file.getFileName().toString();
                if (filename.startsWith(".wapiticraft-upload-") && filename.endsWith(".part")) {
                    if (System.currentTimeMillis() - Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS).toMillis()
                        >= SESSION_TIMEOUT_MILLIS) Files.deleteIfExists(file);
                    continue;
                }
                if (!filename.endsWith(".wav") || !SAFE_ASSET_ID.matcher(filename.substring(0, filename.length() - 4)).matches()
                    || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
                count++;
                bytes += Files.size(file);
            }
        }
        return new StorageUsage(count, bytes);
    }

    private static void cleanupExpired() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, UploadSession>> iterator = ACTIVE.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, UploadSession> entry = iterator.next();
            if (now - entry.getValue().lastActivityMillis >= SESSION_TIMEOUT_MILLIS) {
                cleanup(entry.getValue());
                iterator.remove();
            }
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) { cleanupExpired(); }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UploadSession session = ACTIVE.remove(event.getEntity().getUUID());
        if (session != null) cleanup(session);
    }

    public static void abort(ServerPlayer player, MasterSequencerAudioAbortPayload payload) {
        UploadSession session = ACTIVE.get(player.getUUID());
        if (session == null || !session.assetId.equals(payload.assetId())
            || !session.target.equals(payload.target())) return;
        discard(player.getUUID(), session);
        reply(player, "message.wapiticraft_tools.audio_upload.cancelled");
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        ACTIVE.values().forEach(MasterSequencerAudioUploadService::cleanup);
        ACTIVE.clear();
    }

    private static void discard(UUID playerId, UploadSession session) {
        ACTIVE.remove(playerId, session);
        cleanup(session);
    }

    private static void cleanup(UploadSession session) {
        try { if (session.channel.isOpen()) session.channel.close(); }
        catch (IOException exception) { WapiticraftTools.LOGGER.debug("Failed closing partial WAV upload", exception); }
        try { Files.deleteIfExists(session.temporaryPath); }
        catch (IOException exception) { WapiticraftTools.LOGGER.warn("Failed deleting partial WAV upload {}", session.temporaryPath, exception); }
    }

    private static void writeFully(FileChannel channel, byte[] bytes) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) channel.write(buffer);
    }

    private static void reply(ServerPlayer player, String key, Object... arguments) {
        player.displayClientMessage(Component.translatable(key, arguments), true);
    }

    private record StorageUsage(int count, long bytes) {}

    private static final class UploadSession {
        private final UUID playerId;
        private final String assetId;
        private final StudioTarget target;
        private final ServerLevel level;
        private final int totalLength;
        private final int chunkCount;
        private final Path temporaryPath;
        private final FileChannel channel;
        private final MessageDigest digest;
        private int nextChunkIndex;
        private long receivedBytes;
        private long lastActivityMillis = System.currentTimeMillis();

        private UploadSession(ServerPlayer player, MasterSequencerAudioChunkPayload payload, Path temporaryPath)
            throws IOException, NoSuchAlgorithmException {
            this.playerId = player.getUUID();
            this.assetId = payload.assetId();
            this.target = payload.target();
            this.level = player.serverLevel();
            this.totalLength = payload.totalLength();
            this.chunkCount = payload.chunkCount();
            this.temporaryPath = temporaryPath;
            this.digest = MessageDigest.getInstance("SHA-256");
            this.channel = FileChannel.open(temporaryPath, StandardOpenOption.WRITE);
        }

        private boolean matches(ServerPlayer player, MasterSequencerAudioChunkPayload payload) {
            return playerId.equals(player.getUUID()) && level == player.serverLevel()
                && target.equals(payload.target()) && assetId.equals(payload.assetId())
                && totalLength == payload.totalLength() && chunkCount == payload.chunkCount();
        }
    }
}
