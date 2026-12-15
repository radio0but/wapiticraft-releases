package fr.wapiticraft.tools;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.function.Consumer;

/** Paces a WAV upload over client ticks and reports when the final chunk has been queued. */
@EventBusSubscriber(modid = WapiticraftTools.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public final class MasterSequencerAudioUploadClient {
    private static final int MAX_CHUNKS_PER_TICK = 4;
    private static UploadJob active;

    private MasterSequencerAudioUploadClient() {}

    /** Starts a paced upload; completion fires after the final chunk is sent or the upload is cancelled. */
    public static void start(BlockPos terminal, byte[] wavBytes, Consumer<UploadResult> complete) {
        start(StudioTarget.world(terminal), wavBytes, complete);
    }

    /** Starts an upload addressed to a fixed or moving Wapiti Computer. */
    public static void start(StudioTarget terminal, byte[] wavBytes, Consumer<UploadResult> complete) {
        Objects.requireNonNull(complete, "complete");
        if (terminal == null || wavBytes == null || wavBytes.length < 1
            || wavBytes.length > MasterSequencerAudioChunkPayload.MAX_FILE_BYTES) {
            complete.accept(new UploadResult(false, null, "Le WAV doit contenir de 1 à 64 Mio."));
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) {
            byte[] copy = wavBytes.clone();
            minecraft.execute(() -> start(terminal, copy, complete));
            return;
        }
        if (active != null) {
            complete.accept(new UploadResult(false, null, "Un import audio est déjà en cours."));
            return;
        }
        ClientPacketListener connection = minecraft.getConnection();
        ClientLevel level = minecraft.level;
        if (connection == null || level == null) {
            complete.accept(new UploadResult(false, null, "Connecte-toi à un monde avant d’importer un WAV."));
            return;
        }
        String assetId = sha256(wavBytes);
        int chunks = (wavBytes.length + MasterSequencerAudioChunkPayload.CHUNK_BYTES - 1)
            / MasterSequencerAudioChunkPayload.CHUNK_BYTES;
        active = new UploadJob(terminal, assetId, wavBytes, chunks, connection, level, complete);
    }

    /** Cancels the active queue. The server removes its partial file on the abort packet or session timeout. */
    public static void cancel() {
        cancelActive("Import audio annulé.", true);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        UploadJob job = active;
        if (job == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() != job.connection || minecraft.level != job.level) {
            cancelActive("Import audio annulé après le changement de monde ou la déconnexion.", true);
            return;
        }
        for (int sent = 0; sent < MAX_CHUNKS_PER_TICK && job.nextChunk < job.chunkCount; sent++) {
            int start = job.nextChunk * MasterSequencerAudioChunkPayload.CHUNK_BYTES;
            int end = Math.min(job.wavBytes.length, start + MasterSequencerAudioChunkPayload.CHUNK_BYTES);
            byte[] chunk = Arrays.copyOfRange(job.wavBytes, start, end);
            PacketDistributor.sendToServer(new MasterSequencerAudioChunkPayload(job.terminal, job.assetId,
                job.wavBytes.length, job.nextChunk, job.chunkCount, chunk));
            job.nextChunk++;
        }
        if (job.nextChunk == job.chunkCount) {
            active = null;
            complete(job, new UploadResult(true, job.assetId, "Tous les chunks WAV ont été envoyés."));
        }
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void cancelActive(String message, boolean notifyServer) {
        UploadJob job = active;
        if (job == null) return;
        active = null;
        Minecraft minecraft = Minecraft.getInstance();
        if (notifyServer && minecraft.getConnection() == job.connection) {
            PacketDistributor.sendToServer(new MasterSequencerAudioAbortPayload(job.terminal, job.assetId));
        }
        complete(job, new UploadResult(false, job.assetId, message));
    }

    private static void complete(UploadJob job, UploadResult result) {
        try { job.complete.accept(result); }
        catch (RuntimeException exception) {
            WapiticraftTools.LOGGER.error("WAV upload completion callback failed", exception);
        }
    }

    public record UploadResult(boolean success, String assetId, String message) {}

    private static final class UploadJob {
        private final StudioTarget terminal;
        private final String assetId;
        private final byte[] wavBytes;
        private final int chunkCount;
        private final ClientPacketListener connection;
        private final ClientLevel level;
        private final Consumer<UploadResult> complete;
        private int nextChunk;

        private UploadJob(StudioTarget terminal, String assetId, byte[] wavBytes, int chunkCount,
                          ClientPacketListener connection, ClientLevel level, Consumer<UploadResult> complete) {
            this.terminal = terminal;
            this.assetId = assetId;
            this.wavBytes = wavBytes;
            this.chunkCount = chunkCount;
            this.connection = connection;
            this.level = level;
            this.complete = complete;
        }
    }
}
