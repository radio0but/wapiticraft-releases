package fr.wapiticraft.musicians;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntUnaryOperator;
import java.util.random.RandomGenerator;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;

/** Server-only MCSkinGen library client. The API key never enters a synced field or packet. */
public final class CommunitySkinCatalog {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String API = "https://mcskingen.com/api/v1";
    private static final String SKIN_RENDER = "https://skinrender.dev";
    private static final String SKIN_RENDER_POOL = "/data/wapiticraft_musicians/skinrender_usernames.json";
    private static final String USER_AGENT = "WapiticraftMusicians/0.1.0 (Minecraft mod; public skin library)";
    private static final List<String> ALLOWED_LICENSES = List.of("CC0", "CC-BY-4.0");
    private static final int PAGE_SIZE = 50;
    private static final int MAX_PAGES_PER_LICENSE = 2;
    private static final int MAX_PNG_BYTES = 900_000;
    private static final int MAX_INHERITED_ATTRIBUTIONS = 8;
    private static final int MAX_REQUESTS_PER_MINUTE = 50;
    private static final int MAX_REQUESTS_PER_DAY = 4_800;
    private static final long CATALOG_TTL_NANOS = Duration.ofMinutes(5).toNanos();
    private static final long SERVER_CACHE_TTL_MILLIS = Duration.ofHours(1).toMillis();
    private static final long SKIN_RENDER_PROFILE_TTL_MILLIS = Duration.ofMinutes(15).toMillis();
    private static final int MAX_SKIN_RENDER_CANDIDATES = 12;
    private static final Object LOCK = new Object();
    private static final Object SELECTION_LOCK = new Object();
    private static final Deque<String> RECENT_PUBLICATIONS = new ArrayDeque<>();
    private static final Deque<String> RECENT_PLAYER_TEXTURES = new ArrayDeque<>();
    private static final int MAX_RECENT_PLAYER_TEXTURES = 8;
    private static final Set<String> RESERVED_PLAYER_TEXTURES = new LinkedHashSet<>();
    private static final int MAX_RECENT_PUBLICATIONS = 300;
    private static final ExecutorService IO = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "Wapiticraft-MCSkinGen");
        thread.setDaemon(true);
        return thread;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private static final Map<String, CachedPage> HTTP_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, CachedPlayerProfile> PLAYER_PROFILE_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, CompletableFuture<byte[]>> PENDING_ASSETS = new ConcurrentHashMap<>();
    private static final Deque<Long> REQUESTS_MINUTE = new ArrayDeque<>();
    private static final Deque<Long> REQUESTS_DAY = new ArrayDeque<>();
    private static final Object RATE_LOCK = new Object();
    private static long retryAfterMillis;
    private static volatile CatalogPool cached = new CatalogPool(List.of(), 0);
    private static volatile long cachedUntil;
    private static CompletableFuture<CatalogPool> loading;

    private CommunitySkinCatalog() {}

    /** Public releases use only bundled, redistributable skins. */
    public static boolean externalSkinsEnabled() { return false; }

    private static final List<String> SKIN_RENDER_USERNAMES = loadSkinRenderUsernames();

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        // Dedicated server declares the outbound type without loading any client texture class.
        event.registrar("1").playToClient(SkinTexture.TYPE, SkinTexture.CODEC, (payload, context) -> {});
    }

    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!externalSkinsEnabled()) return;
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getTarget() instanceof MusicianEntity musician)
                || !(musician.level() instanceof ServerLevel)) return;
        Skin skin = musician.skinRecord();
        if (skin != null) {
            download(skin).whenComplete((png, failure) -> {
                if (failure != null || png == null) return;
                player.serverLevel().getServer().execute(() -> {
                    if (player.isAlive() && musician.isAlive() && player.level() == musician.level())
                        PacketDistributor.sendToPlayer(player, new SkinTexture(skin.id(), png));
                });
            });
        }
    }

    /** Invoked on the server thread. Catalog and file I/O are always asynchronous. */
    public static void assignAsync(MusicianEntity musician) {
        if (!externalSkinsEnabled() || Boolean.getBoolean("wapiticraft_musicians.disableSkinNetwork")) return;
        if (!(musician.level() instanceof ServerLevel level) || level.isClientSide) return;
        UUID entityId = musician.getUUID();
        ResourceKey<Level> dimension = level.dimension();
        var server = level.getServer();
        List<String> configuredUsernames = CommunitySkinUsernameConfig.snapshot();
        List<String> candidateNames = rotatedPlayerNames(configuredUsernames,
                level.getRandom().nextInt(Math.max(1, configuredUsernames.size())));
        Set<String> activeHashes = new LinkedHashSet<>();
        for (ServerLevel activeLevel : server.getAllLevels()) {
            for (Entity entity : activeLevel.getAllEntities()) {
                if (entity instanceof MusicianEntity activeMusician && !activeMusician.isRecruited()
                        && activeMusician.getSkinProvider().equals("skinrender")
                        && activeMusician.getSkinSourceHash().matches("(?i)[a-f0-9]{64}"))
                    activeHashes.add(activeMusician.getSkinSourceHash().toLowerCase(Locale.ROOT));
            }
        }
        CompletableFuture.supplyAsync(() -> findPlayerSkin(candidateNames, activeHashes), IO).whenComplete((assignment, failure) -> {
            if (failure != null || assignment == null) {
                if (failure != null) LOGGER.warn("Skin Render username pool failed; keeping bundled skin fallback: {}", safeFailure(failure));
                return;
            }
            server.execute(() -> {
                ServerLevel currentLevel = server.getLevel(dimension);
                Entity entity = currentLevel == null ? null : currentLevel.getEntity(entityId);
                if (!(entity instanceof MusicianEntity current) || !current.isAlive()) {
                    if (assignment.reservationHeld()) releasePlayerTexture(assignment.profile().skinHash());
                    return;
                }
                current.applyCommunitySkin(assignment.skin());
                rememberPlayerTexture(assignment.profile().skinHash(), assignment.reservationHeld());
                PacketDistributor.sendToPlayersTrackingEntity(current, new SkinTexture(assignment.skin().id(), assignment.png()));
                LOGGER.debug("Assigned Skin Render profile {} / texture {} to musician {}",
                        assignment.profile().username(), assignment.profile().skinHash(), entityId);
            });
        });
    }

    /** Runs profile preflight and raw skin download off-thread; invalid/default profiles are skipped. */
    private static PlayerSkinAssignment findPlayerSkin(List<String> names, Set<String> activeHashes) {
        int checked = 0;
        PlayerSkinProfile repeatCandidate = null;
        for (String username : names) {
            if (checked++ >= MAX_SKIN_RENDER_CANDIDATES) break;
            try {
                PlayerSkinProfile profile = playerProfile(username);
                if (profile == null) continue;
                boolean reservationHeld = reservePlayerTexture(profile.skinHash(), activeHashes);
                if (!reservationHeld) {
                    if (repeatCandidate == null) repeatCandidate = profile;
                    continue;
                }
                byte[] png;
                try {
                    png = downloadSkinRender(profile);
                } catch (Exception failure) {
                    releasePlayerTexture(profile.skinHash());
                    LOGGER.warn("Skin Render texture {} for {} failed validation/download: {}",
                            profile.skinHash(), profile.username(), safeFailure(failure));
                    continue;
                }
                String id = UUID.nameUUIDFromBytes((profile.uuid() + ":" + profile.skinHash())
                        .getBytes(StandardCharsets.UTF_8)).toString();
                return playerSkinAssignment(profile, id, png, true);
            } catch (Exception failure) {
                LOGGER.debug("Skin Render profile {} rejected; trying next candidate: {}", username, safeFailure(failure));
            }
        }
        if (repeatCandidate != null) {
            try {
                byte[] png = downloadSkinRender(repeatCandidate);
                String id = UUID.nameUUIDFromBytes((repeatCandidate.uuid() + ":" + repeatCandidate.skinHash())
                        .getBytes(StandardCharsets.UTF_8)).toString();
                LOGGER.info("Skin Render visitor pool exhausted its non-duplicate choices; reusing valid profile {}",
                        repeatCandidate.username());
                return playerSkinAssignment(repeatCandidate, id, png, false);
            } catch (Exception failure) {
                LOGGER.debug("Skin Render reusable profile {} failed validation/download: {}",
                        repeatCandidate.username(), safeFailure(failure));
            }
        }
        LOGGER.warn("Skin Render found no usable unique profile among {} bounded username candidates; keeping bundled skin fallback",
                Math.min(names.size(), MAX_SKIN_RENDER_CANDIDATES));
        return null;
    }

    private static PlayerSkinAssignment playerSkinAssignment(PlayerSkinProfile profile, String id, byte[] png,
                                                               boolean reservationHeld) {
        Skin skin = new Skin(id, profile.uuid(), png.length, sha256(png), "Minecraft player skin",
                profile.model(), "", profile.username(), SKIN_RENDER + "/skins/" + profile.username().toLowerCase(Locale.ROOT) + "/",
                List.of(), "skinrender", profile.skinHash());
        return new PlayerSkinAssignment(profile, skin, png, reservationHeld);
    }

    private static PlayerSkinProfile playerProfile(String username) throws IOException, InterruptedException {
        long now = System.currentTimeMillis();
        CachedPlayerProfile cachedProfile = PLAYER_PROFILE_CACHE.get(username.toLowerCase(Locale.ROOT));
        if (cachedProfile != null && cachedProfile.expiresAtMillis() > now) {
            if (cachedProfile.profile() == null) throw new IOException("profile is in temporary failure cooldown");
            return cachedProfile.profile();
        }
        URI uri = URI.create(SKIN_RENDER + "/api/profile/" + username);
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8))
                .header("User-Agent", USER_AGENT).header("Accept", "application/json").GET().build();
        reserveRequest();
        HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() == 429) recordRetryAfter(response);
            if (response.statusCode() != 200) throw new IOException("Skin Render profile returned HTTP " + response.statusCode());
            if (!response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT).startsWith("application/json"))
                throw new IOException("Skin Render profile did not return JSON");
            byte[] json = body.readNBytes(65_537);
            if (json.length > 65_536) throw new IOException("Skin Render profile exceeded response bound");
            PlayerSkinProfile profile = parsePlayerProfile(username, new String(json, StandardCharsets.UTF_8));
            PLAYER_PROFILE_CACHE.put(username.toLowerCase(Locale.ROOT),
                    new CachedPlayerProfile(profile, now + SKIN_RENDER_PROFILE_TTL_MILLIS));
            return profile;
        } catch (IOException | RuntimeException failure) {
            PLAYER_PROFILE_CACHE.put(username.toLowerCase(Locale.ROOT),
                    new CachedPlayerProfile(null, now + Duration.ofSeconds(30).toMillis()));
            throw failure;
        }
    }

    static PlayerSkinProfile parsePlayerProfile(String requestedUsername, String json) throws IOException {
        if (requestedUsername == null || !requestedUsername.matches("[A-Za-z0-9_]{1,16}"))
            throw new IOException("invalid username in Skin Render bank");
        JsonElement parsed = JsonParser.parseString(json);
        if (!parsed.isJsonObject()) throw new IOException("Skin Render profile is not an object");
        JsonObject profile = parsed.getAsJsonObject();
        String uuidValue = string(profile, "uuid");
        String uuid = normalizeUuid(uuidValue);
        String username = string(profile, "name");
        String model = string(profile, "model").toLowerCase(Locale.ROOT);
        String hash = string(profile, "skinHash").toLowerCase(Locale.ROOT);
        String textureUrl = string(profile, "skinUrl");
        if (uuid.isBlank() || !username.matches("[A-Za-z0-9_]{1,16}") || !username.equalsIgnoreCase(requestedUsername)
                || !(model.equals("classic") || model.equals("slim")) || !hash.matches("[a-f0-9]{64}")
                || !textureUrl.equals("https://textures.minecraft.net/texture/" + hash))
            throw new IOException("Skin Render profile missing a real UUID, username, model, or texture hash");
        return new PlayerSkinProfile(uuid, username, model, hash);
    }

    private static String normalizeUuid(String value) {
        if (value == null) return "";
        String raw = value.toLowerCase(Locale.ROOT);
        if (raw.matches("[0-9a-f]{32}")) return raw.substring(0, 8) + "-" + raw.substring(8, 12) + "-"
                + raw.substring(12, 16) + "-" + raw.substring(16, 20) + "-" + raw.substring(20);
        return SkinIdentity.isPublicationId(raw) ? raw : "";
    }

    static List<String> parseSkinRenderUsernames(String json) {
        JsonElement parsed = JsonParser.parseString(json);
        if (!parsed.isJsonObject()) return List.of();
        JsonElement names = parsed.getAsJsonObject().get("usernames");
        if (names == null || !names.isJsonArray()) return List.of();
        LinkedHashMap<String, String> unique = new LinkedHashMap<>();
        for (JsonElement element : names.getAsJsonArray()) {
            if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                String name = element.getAsString();
                if (name.matches("[A-Za-z0-9_]{1,16}")) unique.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
                if (unique.size() >= 256) break;
            }
        }
        return List.copyOf(unique.values());
    }

    static List<String> skinRenderUsernamesForTest() { return SKIN_RENDER_USERNAMES; }

    private static List<String> loadSkinRenderUsernames() {
        try (InputStream stream = CommunitySkinCatalog.class.getResourceAsStream(SKIN_RENDER_POOL)) {
            if (stream == null) throw new IllegalStateException("Missing Skin Render username bank: " + SKIN_RENDER_POOL);
            return parseSkinRenderUsernames(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    private static List<String> rotatedPlayerNames(List<String> usernames, int start) {
        if (usernames.isEmpty()) return List.of();
        List<String> result = new ArrayList<>(usernames);
        Collections.rotate(result, -Math.floorMod(start, result.size()));
        return result;
    }

    private static byte[] downloadSkinRender(PlayerSkinProfile profile) throws IOException, InterruptedException {
        return downloadSkinRender(profile.uuid(), profile.skinHash(), "", -1);
    }

    private static byte[] downloadSkinRender(Skin skin) throws IOException, InterruptedException {
        return downloadSkinRender(skin.assetId(), skin.sourceHash(), skin.sha256(), skin.byteSize());
    }

    private static byte[] downloadSkinRender(String profileUuid, String skinHash, String expectedSha256, int expectedSize) throws IOException, InterruptedException {
        Path path = serverCachePath(profileUuid + "-" + skinHash);
        if (Files.isRegularFile(path) && Files.size(path) <= MAX_PNG_BYTES) {
            byte[] cachedBytes = Files.readAllBytes(path);
            boolean valid = expectedSha256 == null || expectedSha256.isBlank()
                    ? validPng(cachedBytes, sha256(cachedBytes), cachedBytes.length)
                    : validPng(cachedBytes, expectedSha256, expectedSize);
            if (valid) return cachedBytes;
            Files.deleteIfExists(path);
        }
        URI uri = skinRenderTextureUri(skinHash);
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(12))
                .header("User-Agent", USER_AGENT).header("Accept", "image/png").GET().build();
        reserveRequest();
        HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() == 429) recordRetryAfter(response);
            if (response.statusCode() != 200) throw new IOException("Skin Render PNG returned HTTP " + response.statusCode());
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            String fallback = response.headers().firstValue("X-Skin-Fallback").orElse("");
            if (!isUsableSkinRenderImageResponse(response.statusCode(), contentType, fallback)
                    && !fallback.isBlank())
                throw new IOException("Skin Render returned a default skin instead of the requested profile");
            if (!isUsableSkinRenderImageResponse(response.statusCode(), contentType, fallback))
                throw new IOException("Skin Render response was not PNG");
            byte[] png = body.readNBytes(MAX_PNG_BYTES + 1);
            if (png.length > MAX_PNG_BYTES || !validPng(png, sha256(png), png.length)
                    || (expectedSha256 != null && !expectedSha256.isBlank() && !validPng(png, expectedSha256, expectedSize)))
                throw new IOException("Skin Render image failed 64x64 PNG validation");
            Files.createDirectories(path.getParent());
            Files.write(path, png);
            trimServerCache(path.getParent());
            return png;
        }
    }

    private static URI skinRenderTextureUri(String textureHash) {
        if (textureHash == null || !textureHash.matches("(?i)[a-f0-9]{64}"))
            throw new IllegalArgumentException("invalid Skin Render texture hash");
        // Skin Render treats the literal colon as part of this route segment;
        // percent-encoding it as %3A returns HTTP 400 from the live endpoint.
        return URI.create(SKIN_RENDER + "/render/texture:" + textureHash.toLowerCase(Locale.ROOT)
                + "/skin?size=64&default=none");
    }

    static String skinRenderTexturePathForTest(String textureHash) { return skinRenderTextureUri(textureHash).toString(); }

    static boolean isUsableSkinRenderImageResponse(int status, String contentType, String fallbackHeader) {
        return status == 200 && contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("image/png")
                && (fallbackHeader == null || fallbackHeader.isBlank());
    }

    static boolean reservePlayerTexture(String hash, Set<String> activeHashes) {
        synchronized (SELECTION_LOCK) {
            if (activeHashes.contains(hash) || RECENT_PLAYER_TEXTURES.contains(hash) || !RESERVED_PLAYER_TEXTURES.add(hash)) return false;
            return true;
        }
    }

    static void releasePlayerTexture(String hash) {
        synchronized (SELECTION_LOCK) { RESERVED_PLAYER_TEXTURES.remove(hash); }
    }

    static void rememberPlayerTexture(String hash) { rememberPlayerTexture(hash, true); }

    private static void rememberPlayerTexture(String hash, boolean reservationHeld) {
        synchronized (SELECTION_LOCK) {
            if (reservationHeld) RESERVED_PLAYER_TEXTURES.remove(hash);
            RECENT_PLAYER_TEXTURES.addLast(hash);
            while (RECENT_PLAYER_TEXTURES.size() > MAX_RECENT_PLAYER_TEXTURES) RECENT_PLAYER_TEXTURES.removeFirst();
        }
    }

    private static CompletableFuture<CatalogPool> catalog() {
        synchronized (LOCK) {
            long now = System.nanoTime();
            if (now < cachedUntil) return CompletableFuture.completedFuture(cached);
            if (loading != null) return loading;
            loading = CompletableFuture.supplyAsync(CommunitySkinCatalog::fetchCatalog, IO);
            CompletableFuture<CatalogPool> result = loading;
            result.whenComplete((pool, failure) -> {
                synchronized (LOCK) {
                    if (failure == null && pool != null) {
                        cached = pool;
                        cachedUntil = System.nanoTime() + (pool.skins().isEmpty()
                                ? Duration.ofSeconds(30).toNanos() : CATALOG_TTL_NANOS);
                    } else {
                        cached = new CatalogPool(List.of(), 0);
                        cachedUntil = System.nanoTime() + Duration.ofSeconds(30).toNanos();
                    }
                    loading = null;
                }
            });
            return result;
        }
    }

    private static CatalogPool fetchCatalog() {
        String key = readServerKey();
        if (key.isEmpty()) {
            LOGGER.warn("MCSkinGen API key missing. Add a read-only key to config/wapiticraft_musicians/mcskingen.key on the server.");
            return new CatalogPool(List.of(), 0);
        }
        LinkedHashMap<String, Skin> skins = new LinkedHashMap<>();
        int requests = 0;
        for (String license : ALLOWED_LICENSES) {
            String cursor = null;
            for (int pageNumber = 0; pageNumber < MAX_PAGES_PER_LICENSE; pageNumber++) {
                try {
                    Page page = fetchPage(key, license, cursor);
                    requests++;
                    for (Skin skin : page.skins()) skins.putIfAbsent(skin.id(), skin);
                    cursor = page.nextCursor();
                    if (cursor == null || cursor.isBlank()) break;
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    LOGGER.warn("MCSkinGen catalogue request interrupted; retaining {} available skins", skins.size());
                    break;
                } catch (Exception exception) {
                    LOGGER.warn("MCSkinGen {} catalogue page failed; retaining {} available skins: {}",
                            license, skins.size(), safeFailure(exception));
                    break;
                }
            }
        }
        List<Skin> selected = List.copyOf(skins.values());
        LOGGER.info("MCSkinGen catalogue pool: {} eligible skins from {} bounded requests", selected.size(), requests);
        return new CatalogPool(selected, requests);
    }

    private static Page fetchPage(String key, String license, String cursor) throws IOException, InterruptedException {
        String query = "license=" + url(license) + "&limit=" + PAGE_SIZE;
        if (cursor != null && !cursor.isBlank()) query += "&cursor=" + url(cursor);
        URI uri = URI.create(API + "/library/skins?" + query);
        String cacheKey = uri.toString();
        CachedPage previous = HTTP_CACHE.get(cacheKey);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + key).header("User-Agent", USER_AGENT)
                .header("Accept", "application/json").GET();
        if (previous != null && !previous.etag().isBlank()) builder.header("If-None-Match", previous.etag());
        reserveRequest();
        HttpResponse<InputStream> response = HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() == 304 && previous != null) return previous.page();
            if (response.statusCode() == 429) { recordRetryAfter(response); throw new IOException("MCSkinGen rate limit returned HTTP 429"); }
            if (response.statusCode() != 200) throw new IOException("MCSkinGen list returned HTTP " + response.statusCode());
            if (!response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT).startsWith("application/json"))
                throw new IOException("MCSkinGen list did not return JSON");
            byte[] json = body.readNBytes(2_000_001);
            if (json.length > 2_000_000) throw new IOException("MCSkinGen list exceeded the response bound");
            Page page = parsePage(new String(json, StandardCharsets.UTF_8));
            HTTP_CACHE.put(cacheKey, new CachedPage(response.headers().firstValue("ETag").orElse(""), page));
            return page;
        }
    }

    private static CompletableFuture<byte[]> download(Skin skin) {
        String pendingKey = skin.provider() + ":" + skin.assetId() + ":" + skin.sourceHash();
        return PENDING_ASSETS.computeIfAbsent(pendingKey, ignored -> CompletableFuture.supplyAsync(() -> {
            try {
                if (skin.provider().equals("skinrender")) return downloadSkinRender(skin);
                Path path = serverCachePath(skin.assetId());
                if (Files.isRegularFile(path) && Files.size(path) <= MAX_PNG_BYTES
                        && System.currentTimeMillis() - Files.getLastModifiedTime(path).toMillis() < SERVER_CACHE_TTL_MILLIS) {
                    byte[] cachedBytes = Files.readAllBytes(path);
                    if (validPng(cachedBytes, skin.sha256(), skin.byteSize())) return cachedBytes;
                    Files.deleteIfExists(path);
                }
                String key = readServerKey();
                if (key.isEmpty()) throw new IOException("server API key unavailable");
                URI uri = URI.create(API + "/assets/" + skin.assetId());
                HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15))
                        .header("Authorization", "Bearer " + key).header("User-Agent", USER_AGENT)
                        .header("Accept", "image/png").GET().build();
                reserveRequest();
                HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
                try (InputStream body = response.body()) {
                    if (response.statusCode() == 429) { recordRetryAfter(response); throw new IOException("MCSkinGen rate limit returned HTTP 429"); }
                    if (response.statusCode() != 200) {
                        String retry = response.headers().firstValue("Retry-After").orElse("");
                        throw new IOException("MCSkinGen asset returned HTTP " + response.statusCode()
                                + (retry.isBlank() ? "" : " (Retry-After " + retry + ")"));
                    }
                    if (!response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT).startsWith("image/png"))
                        throw new IOException("MCSkinGen asset was not PNG");
                    byte[] bytes = body.readNBytes(MAX_PNG_BYTES + 1);
                    if (bytes.length > MAX_PNG_BYTES || !validPng(bytes, skin.sha256(), skin.byteSize()))
                        throw new IOException("MCSkinGen asset failed byte-size, SHA-256, or 64x64 validation");
                    Files.createDirectories(path.getParent());
                    Files.write(path, bytes);
                    trimServerCache(path.getParent());
                    return bytes;
                }
            } catch (Exception exception) {
                throw new java.util.concurrent.CompletionException(exception);
            }
        }, IO).whenComplete((bytes, error) -> PENDING_ASSETS.remove(pendingKey)));
    }

    /** Sends an already cached texture to a newly tracking player; never performs HTTP on that thread. */
    private static String readServerKey() {
        Path keyPath = FMLPaths.CONFIGDIR.get().resolve("wapiticraft_musicians/mcskingen.key");
        try {
            if (!Files.isRegularFile(keyPath) || Files.size(keyPath) > 4096) return "";
            String value = Files.readString(keyPath, StandardCharsets.UTF_8).trim();
            return value.matches("[A-Za-z0-9._-]{20,512}") ? value : "";
        } catch (IOException exception) {
            LOGGER.warn("Could not read the server-only MCSkinGen key file (value is never logged)");
            return "";
        }
    }

    private static Path serverCachePath(String assetId) {
        return FMLPaths.GAMEDIR.get().resolve("cache/wapiticraft_musicians/mcskingen/" + assetId + ".png");
    }

    private static void reserveRequest() throws IOException {
        synchronized (RATE_LOCK) {
            long now = System.currentTimeMillis();
            while (!REQUESTS_MINUTE.isEmpty() && now - REQUESTS_MINUTE.peekFirst() >= 60_000L) REQUESTS_MINUTE.removeFirst();
            while (!REQUESTS_DAY.isEmpty() && now - REQUESTS_DAY.peekFirst() >= Duration.ofDays(1).toMillis()) REQUESTS_DAY.removeFirst();
            if (now < retryAfterMillis) throw new IOException("MCSkinGen Retry-After cooldown is active");
            if (REQUESTS_MINUTE.size() >= MAX_REQUESTS_PER_MINUTE || REQUESTS_DAY.size() >= MAX_REQUESTS_PER_DAY)
                throw new IOException("MCSkinGen local request budget reached");
            REQUESTS_MINUTE.addLast(now);
            REQUESTS_DAY.addLast(now);
        }
    }

    private static void recordRetryAfter(HttpResponse<?> response) {
        long seconds = response.headers().firstValue("Retry-After").flatMap(value -> {
            try { return java.util.Optional.of(Math.max(1L, Long.parseLong(value))); }
            catch (NumberFormatException ignored) { return java.util.Optional.empty(); }
        }).orElse(60L);
        synchronized (RATE_LOCK) { retryAfterMillis = Math.max(retryAfterMillis, System.currentTimeMillis() + seconds * 1000L); }
    }

    private static void trimServerCache(Path folder) {
        try (var files = Files.list(folder)) {
            List<Path> pngs = files.filter(file -> file.getFileName().toString().endsWith(".png"))
                    .sorted(java.util.Comparator.comparingLong(CommunitySkinCatalog::modified)).toList();
            long bytes = 0;
            for (Path png : pngs) bytes += Files.size(png);
            int count = pngs.size();
            for (Path png : pngs) {
                if (count <= 128 && bytes <= 32L * 1024 * 1024) break;
                long size = Files.size(png);
                Files.deleteIfExists(png);
                count--;
                bytes -= size;
            }
        } catch (IOException ignored) {}
    }

    private static long modified(Path path) {
        try { return Files.getLastModifiedTime(path).toMillis(); }
        catch (IOException ignored) { return 0; }
    }

    private static boolean validPng(byte[] png, String expectedSha256, int expectedSize) {
        if (png == null || png.length < 1 || png.length > MAX_PNG_BYTES || png.length != expectedSize
                || !SkinPngValidator.isMinecraft64x64(png) || !sha256(png).equalsIgnoreCase(expectedSha256)) return false;
        try {
            java.awt.image.BufferedImage decoded = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
            return decoded != null && decoded.getWidth() == 64 && decoded.getHeight() == 64;
        } catch (IOException invalidPng) { return false; }
    }

    static boolean validPngForTest(byte[] png, String expectedSha256, int expectedSize) {
        return validPng(png, expectedSha256, expectedSize);
    }
    static String sha256ForTest(byte[] bytes) { return sha256(bytes); }

    private static String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static String url(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }

    private static String safeFailure(Throwable failure) {
        if (failure == null) return "unknown failure";
        Throwable cause = failure instanceof java.util.concurrent.CompletionException && failure.getCause() != null
                ? failure.getCause() : failure;
        return cause.getClass().getSimpleName() + ": " + cause.getMessage();
    }

    static Page parsePage(String json) {
        JsonElement parsed = JsonParser.parseString(json);
        if (!parsed.isJsonObject()) return new Page(List.of(), null);
        JsonObject data = object(parsed.getAsJsonObject(), "data");
        JsonElement itemsValue = data == null ? null : data.get("items");
        if (itemsValue == null || !itemsValue.isJsonArray()) return new Page(List.of(), null);
        List<Skin> skins = new ArrayList<>();
        for (JsonElement element : itemsValue.getAsJsonArray()) {
            Skin skin = parseSkin(element);
            if (skin != null) skins.add(skin);
        }
        String cursor = string(data, "nextCursor");
        return new Page(List.copyOf(skins), cursor.isBlank() || cursor.length() > 1024 || cursor.equalsIgnoreCase("null") ? null : cursor);
    }

    private static Skin parseSkin(JsonElement element) {
        if (element == null || !element.isJsonObject()) return null;
        JsonObject item = element.getAsJsonObject();
        String id = string(item, "id");
        String type = string(item, "type");
        String license = string(item, "license");
        String model = string(item, "model");
        String sourceUrl = string(item, "sourceUrl");
        JsonObject author = object(item, "author");
        String authorName = string(author, "name");
        if (!SkinIdentity.isPublicationId(id) || !type.equals("skin") || !ALLOWED_LICENSES.contains(license)
                || !(model.equals("classic") || model.equals("slim")) || authorName.isBlank() || authorName.length() > 128
                || string(item, "title").length() > 128 || sourceUrl.length() > 1024
                || !isHttps(sourceUrl)) return null;
        JsonElement assetsValue = item.get("assets");
        if (assetsValue == null || !assetsValue.isJsonArray()) return null;
        Asset chosen = null;
        for (JsonElement assetElement : assetsValue.getAsJsonArray()) {
            if (!assetElement.isJsonObject()) continue;
            JsonObject asset = assetElement.getAsJsonObject();
            String assetId = string(asset, "id");
            String kind = string(asset, "kind");
            String mime = string(asset, "mime");
            int byteSize = integer(asset, "byteSize");
            String hash = string(asset, "sha256");
            JsonObject metadata = object(asset, "metadata");
            String target = string(metadata, "target");
            if (SkinIdentity.isPublicationId(assetId) && kind.equals("skin") && mime.equals("image/png")
                    && (target.isBlank() || target.equals("java")) && byteSize > 0 && byteSize <= MAX_PNG_BYTES
                    && hash.matches("[a-fA-F0-9]{64}")) {
                chosen = new Asset(assetId, byteSize, hash.toLowerCase(Locale.ROOT));
                break;
            }
        }
        if (chosen == null) return null;
        List<Attribution> attributions = new ArrayList<>();
        JsonElement attributionValue = item.get("attributions");
        if (attributionValue == null || !attributionValue.isJsonArray()) return null;
        {
            for (JsonElement attribution : attributionValue.getAsJsonArray()) {
                if (!attribution.isJsonObject()) return null;
                JsonObject credited = attribution.getAsJsonObject();
                String creditedAuthor = string(credited, "author");
                String creditedLicense = string(credited, "license");
                String creditedSource = string(credited, "sourceUrl");
                if (!ALLOWED_LICENSES.contains(creditedLicense) || creditedAuthor.isBlank() || creditedAuthor.length() > 128
                        || creditedSource.length() > 1024 || !isHttps(creditedSource)) return null;
                if (attributions.size() >= MAX_INHERITED_ATTRIBUTIONS) return null;
                attributions.add(new Attribution(creditedAuthor, creditedLicense, creditedSource));
            }
        }
        if (encodeAttributions(attributions).length() > 4096) return null;
        return new Skin(id, chosen.id(), chosen.byteSize(), chosen.sha256(), string(item, "title"), model,
                license, authorName, sourceUrl, List.copyOf(attributions));
    }

    static String encodeAttributions(List<Attribution> attributions) {
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        for (Attribution value : attributions) {
            JsonObject item = new JsonObject();
            item.addProperty("author", value.author());
            item.addProperty("license", value.license());
            item.addProperty("sourceUrl", value.sourceUrl());
            array.add(item);
        }
        return array.toString();
    }

    static Skin chooseSkin(List<Skin> skins, Deque<String> recent, IntUnaryOperator boundedRandom) {
        if (skins.isEmpty()) return null;
        Set<String> seen = new LinkedHashSet<>(recent);
        List<Skin> available = skins.stream().filter(skin -> !seen.contains(skin.id())).toList();
        if (available.isEmpty()) {
            String previous = recent.peekLast();
            while (available.isEmpty() && !recent.isEmpty()) {
                String oldest = recent.removeFirst();
                if (!oldest.equals(previous)) seen.remove(oldest);
                if (!oldest.equals(previous)) available = skins.stream().filter(skin -> !seen.contains(skin.id())).toList();
            }
            available = skins.size() > 1 ? skins.stream().filter(skin -> !seen.contains(skin.id())).toList() : skins;
        }
        Skin choice = available.get(boundedRandom.applyAsInt(available.size()));
        recent.addLast(choice.id());
        while (recent.size() > MAX_RECENT_PUBLICATIONS) recent.removeFirst();
        return choice;
    }

    public static boolean isPublicationId(String id) { return SkinIdentity.isPublicationId(id); }

    private static boolean isHttps(String value) {
        try { return "https".equalsIgnoreCase(URI.create(value).getScheme()) && URI.create(value).getHost() != null; }
        catch (RuntimeException invalid) { return false; }
    }

    private static JsonObject object(JsonObject object, String key) {
        if (object == null) return null;
        JsonElement value = object.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }
    private static String string(JsonObject object, String key) {
        if (object == null) return "";
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }
    private static int integer(JsonObject object, String key) {
        if (object == null) return -1;
        try { return object.has(key) ? object.get(key).getAsInt() : -1; }
        catch (RuntimeException ignored) { return -1; }
    }

    private record CachedPage(String etag, Page page) {}
    private record CatalogPool(List<Skin> skins, int requests) {}
    record Page(List<Skin> skins, String nextCursor) {}
    private record Asset(String id, int byteSize, String sha256) {}
    public record Attribution(String author, String license, String sourceUrl) {}
    public record Skin(String id, String assetId, int byteSize, String sha256, String name, String model,
                       String license, String author, String sourceUrl, List<Attribution> attributions,
                       String provider, String sourceHash) {
        public Skin(String id, String assetId, int byteSize, String sha256, String name, String model,
                    String license, String author, String sourceUrl, List<Attribution> attributions) {
            this(id, assetId, byteSize, sha256, name, model, license, author, sourceUrl, attributions, "mcskingen", "");
        }
        public Skin(String id, String assetId, int byteSize, String sha256, String name, String model,
                    String license, String author, String sourceUrl, List<Attribution> attributions, String provider) {
            this(id, assetId, byteSize, sha256, name, model, license, author, sourceUrl, attributions, provider, "");
        }
    }
    record PlayerSkinProfile(String uuid, String username, String model, String skinHash) {}
    private record PlayerSkinAssignment(PlayerSkinProfile profile, Skin skin, byte[] png, boolean reservationHeld) {}
    private record CachedPlayerProfile(PlayerSkinProfile profile, long expiresAtMillis) {}

    public record SkinTexture(String publicationId, byte[] png) implements CustomPacketPayload {
        private static final int MAX_PACKET_PNG = 900_000;
        public static final Type<SkinTexture> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID, "community_skin_texture"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SkinTexture> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeUtf(value.publicationId(), 36);
            if (value.png().length > MAX_PACKET_PNG) throw new IllegalArgumentException("Skin texture exceeds packet bound");
            buf.writeVarInt(value.png().length);
            buf.writeBytes(value.png());
        }, buf -> {
            String id = buf.readUtf(36);
            int size = buf.readVarInt();
            if (!SkinIdentity.isPublicationId(id) || size < 1 || size > MAX_PACKET_PNG)
                throw new IllegalArgumentException("Invalid community skin texture payload");
            byte[] image = new byte[size];
            buf.readBytes(image);
            return new SkinTexture(id, image);
        });
        public SkinTexture {
            if (!SkinIdentity.isPublicationId(publicationId) || png == null || png.length < 1 || png.length > MAX_PACKET_PNG)
                throw new IllegalArgumentException("Invalid community skin texture");
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
