package fr.wapiticraft.musicians.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import fr.wapiticraft.musicians.SkinIdentity;
import fr.wapiticraft.musicians.SkinPngValidator;
import fr.wapiticraft.musicians.SkinTextureCacheState;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

/** Client-only disk/dynamic texture cache. It never reads credentials or performs HTTP. */
public final class CommunitySkinTextureCache {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_PNG_BYTES = 900_000;
    private static final int MAX_CACHED_SKINS = 128;
    private static final long MAX_CACHE_BYTES = 16L * 1024L * 1024L;
    private static final long WARN_COOLDOWN_MILLIS = Duration.ofMinutes(1).toMillis();
    private static final ExecutorService IO = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "Wapiticraft-Community-Skins");
        thread.setDaemon(true);
        return thread;
    });
    private static final SkinTextureCacheState STATE = new SkinTextureCacheState();
    private static final ConcurrentHashMap<String, ResourceLocation> LOADED = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Long> LAST_WARNING = new ConcurrentHashMap<>();

    private CommunitySkinTextureCache() {}

    public static boolean isLoaded(String id) { return LOADED.containsKey(id); }

    public static ResourceLocation textureOrFallback(String id, String name, String license,
                                                       String author, String creditUrl, String sourceUrl,
                                                       ResourceLocation fallback) {
        if (!SkinIdentity.isPublicationId(id)) return fallback;
        ResourceLocation ready = LOADED.get(id);
        if (ready != null) return ready;
        queueDiskLoad(id);
        return fallback;
    }

    /** Called only by a server-validated custom payload; no provider credential is sent. */
    public static void accept(String publicationId, byte[] png) {
        if (!SkinIdentity.isPublicationId(publicationId) || png == null || png.length < 1
                || png.length > MAX_PNG_BYTES || !SkinPngValidator.isMinecraft64x64(png)) {
            warnOnce(String.valueOf(publicationId), new IOException("invalid server-supplied 64x64 PNG payload"));
            return;
        }
        if (LOADED.containsKey(publicationId)) return;
        byte[] copy = png.clone();
        byte[] ready = STATE.offerPayload(publicationId, copy);
        if (ready != null) IO.execute(() -> decodeAndRegister(publicationId, ready, true));
    }

    private static void queueDiskLoad(String publicationId) {
        if (LOADED.containsKey(publicationId) || !STATE.begin(publicationId)) return;
        IO.execute(() -> {
            boolean handedOff = false;
            try {
                Path path = cachePath(publicationId);
                if (!Files.isRegularFile(path)) return;
                if (Files.size(path) > MAX_PNG_BYTES) { Files.deleteIfExists(path); return; }
                byte[] png = Files.readAllBytes(path);
                if (!SkinPngValidator.isMinecraft64x64(png)) { Files.deleteIfExists(path); return; }
                decodeAndRegister(publicationId, png, false);
                handedOff = true;
            } catch (Exception exception) {
                warnOnce(publicationId, exception);
            } finally {
                if (!handedOff) finishPending(publicationId);
            }
        });
    }

    private static void decodeAndRegister(String id, byte[] png, boolean persist) {
        NativeImage image = null;
        try {
            if (persist) {
                Path folder = cachePath(id).getParent();
                Files.createDirectories(folder);
                Files.write(cachePath(id), png);
                trimCache(folder);
            }
            image = NativeImage.read(png);
            if (image.getWidth() != 64 || image.getHeight() != 64) throw new IOException("decoded skin is not 64x64");
            NativeImage upload = image;
            image = null;
            Minecraft.getInstance().execute(() -> {
                try {
                    ResourceLocation location = textureLocation(id);
                    Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(upload));
                    LOADED.put(id, location);
                    STATE.markLoaded(id);
                } catch (RuntimeException exception) {
                    upload.close();
                    warnOnce(id, exception);
                    finishPending(id);
                }
            });
        } catch (Exception exception) {
            if (image != null) image.close();
            warnOnce(id, exception);
            finishPending(id);
        }
    }

    private static void finishPending(String id) {
        byte[] waiting = STATE.finish(id);
        if (waiting != null) IO.execute(() -> decodeAndRegister(id, waiting, true));
    }

    private static Path cachePath(String id) {
        return FMLPaths.GAMEDIR.get().resolve("cache/wapiticraft_musicians/mcskingen/" + id + ".png");
    }

    private static ResourceLocation textureLocation(String id) {
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(id.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            return ResourceLocation.fromNamespaceAndPath("wapiticraft_musicians", "dynamic/mcskingen/" + hash);
        } catch (Exception impossible) { throw new IllegalStateException(impossible); }
    }

    private static void trimCache(Path folder) {
        try (var files = Files.list(folder)) {
            var pngs = files.filter(path -> path.getFileName().toString().endsWith(".png"))
                    .sorted(Comparator.comparingLong(CommunitySkinTextureCache::modified)).toList();
            long bytes = 0;
            for (Path png : pngs) bytes += Files.size(png);
            int count = pngs.size();
            for (Path png : pngs) {
                if (count <= MAX_CACHED_SKINS && bytes <= MAX_CACHE_BYTES) break;
                long size = Files.size(png);
                Files.deleteIfExists(png);
                bytes -= size;
                count--;
            }
        } catch (IOException ignored) {}
    }

    private static long modified(Path path) {
        try { return Files.getLastModifiedTime(path).toMillis(); }
        catch (IOException ignored) { return 0; }
    }

    private static void warnOnce(String id, Throwable failure) {
        long now = System.currentTimeMillis();
        LAST_WARNING.compute(id, (key, previous) -> {
            if (previous == null || now - previous >= WARN_COOLDOWN_MILLIS) {
                LOGGER.warn("Could not load community skin texture {}: {}", id, failure.toString());
                return now;
            }
            return previous;
        });
    }
}
