package fr.wapiticraft.musicians;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

/** Server-owned editable username pool for Skin Render profiles. */
public final class CommunitySkinUsernameConfig {
    public static final int MAX_USERNAMES = 256;
    private static final Logger LOGGER = LogUtils.getLogger();
    private static volatile List<String> usernames;
    private static volatile MusicianDifficulty difficulty = MusicianDifficulty.NORMAL;

    private CommunitySkinUsernameConfig() {}

    public static List<String> snapshot() {
        ensureLoaded();
        return usernames;
    }

    public static MusicianDifficulty difficulty() {
        ensureLoaded();
        return difficulty;
    }

    /** Reads the configured difficulty for diagnostics without initializing or persisting defaults. */
    static MusicianDifficulty difficultyReadOnly() {
        if (usernames != null) return difficulty;
        Path file = configFile();
        if (!Files.isRegularFile(file)) return MusicianDifficulty.NORMAL;
        try {
            if (Files.size(file) > 16_384) return MusicianDifficulty.NORMAL;
            var parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) return MusicianDifficulty.NORMAL;
            var saved = parsed.getAsJsonObject().get("difficulty");
            if (saved == null || !saved.isJsonPrimitive() || !saved.getAsJsonPrimitive().isString())
                return MusicianDifficulty.NORMAL;
            return MusicianDifficulty.valueOf(saved.getAsString());
        } catch (Exception ignored) {
            return MusicianDifficulty.NORMAL;
        }
    }

    public static synchronized Result setDifficulty(MusicianDifficulty updated) {
        ensureLoaded();
        if (updated == null) return Result.SAVE_FAILED;
        return persist(usernames, updated) ? Result.DIFFICULTY_UPDATED : Result.SAVE_FAILED;
    }

    public static synchronized Result add(String rawUsername) {
        ensureLoaded();
        if (!valid(rawUsername)) return Result.INVALID_USERNAME;
        if (containsIgnoreCase(usernames, rawUsername)) return Result.DUPLICATE_USERNAME;
        if (usernames.size() >= MAX_USERNAMES) return Result.LIST_FULL;
        List<String> updated = new ArrayList<>(usernames);
        updated.add(rawUsername);
        return persist(updated) ? Result.UPDATED : Result.SAVE_FAILED;
    }

    public static synchronized Result remove(String rawUsername) {
        ensureLoaded();
        if (!valid(rawUsername)) return Result.INVALID_USERNAME;
        List<String> updated = new ArrayList<>(usernames);
        boolean removed = updated.removeIf(username -> username.equalsIgnoreCase(rawUsername));
        if (!removed) return Result.USERNAME_NOT_FOUND;
        if (updated.isEmpty()) updated.addAll(builtInUsernames());
        return persist(updated) ? Result.UPDATED : Result.SAVE_FAILED;
    }

    private static void ensureLoaded() {
        if (usernames != null) return;
        synchronized (CommunitySkinUsernameConfig.class) {
            if (usernames != null) return;
            List<String> builtIn = builtInUsernames();
            Path file = configFile();
            if (!Files.isRegularFile(file)) {
                usernames = builtIn;
                persist(usernames);
                return;
            }
            try {
                if (Files.size(file) > 16_384) throw new IOException("username settings exceed 16 KiB");
                var parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
                if (!parsed.isJsonObject()) throw new IOException("username settings must be a JSON object");
                var values = parsed.getAsJsonObject().get("usernames");
                if (values == null || !values.isJsonArray()) throw new IOException("username settings have no usernames array");
                List<String> loaded = sanitize(values.getAsJsonArray());
                if (loaded.isEmpty()) loaded = builtIn;
                usernames = List.copyOf(loaded);
                var savedDifficulty = parsed.getAsJsonObject().get("difficulty");
                if (savedDifficulty != null && savedDifficulty.isJsonPrimitive()
                        && savedDifficulty.getAsJsonPrimitive().isString()) {
                    try {
                        difficulty = MusicianDifficulty.valueOf(savedDifficulty.getAsString());
                    } catch (IllegalArgumentException invalid) {
                        LOGGER.warn("Unknown Musicians difficulty in config; using NORMAL");
                        difficulty = MusicianDifficulty.NORMAL;
                    }
                }
            } catch (Exception failure) {
                LOGGER.warn("Could not load Skin Render username settings; using the bundled username bank: {}", failure.getMessage());
                usernames = builtIn;
                persist(usernames, difficulty);
            }
        }
    }

    private static List<String> builtInUsernames() {
        List<String> builtIn = CommunitySkinCatalog.skinRenderUsernamesForTest();
        return builtIn.isEmpty() ? List.of() : List.copyOf(builtIn.subList(0, Math.min(builtIn.size(), MAX_USERNAMES)));
    }

    private static List<String> sanitize(JsonArray values) {
        LinkedHashMap<String, String> unique = new LinkedHashMap<>();
        for (var value : values) {
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) continue;
            String name = value.getAsString();
            if (valid(name)) unique.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
            if (unique.size() >= MAX_USERNAMES) break;
        }
        return List.copyOf(unique.values());
    }

    private static boolean valid(String username) {
        return username != null && username.matches("[A-Za-z0-9_]{1,16}");
    }

    private static boolean containsIgnoreCase(List<String> values, String candidate) {
        return values.stream().anyMatch(value -> value.equalsIgnoreCase(candidate));
    }

    private static boolean persist(List<String> updated) {
        return persist(updated, difficulty);
    }

    private static boolean persist(List<String> updated, MusicianDifficulty updatedDifficulty) {
        Path file = configFile();
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        JsonObject root = new JsonObject();
        JsonArray names = new JsonArray();
        updated.forEach(names::add);
        root.add("usernames", names);
        root.addProperty("difficulty", updatedDifficulty.name());
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(temporary, root.toString() + System.lineSeparator(), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            usernames = List.copyOf(updated);
            difficulty = updatedDifficulty;
            return true;
        } catch (IOException failure) {
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
            LOGGER.warn("Could not save Skin Render username settings: {}", failure.getMessage());
            return false;
        }
    }

    private static Path configFile() {
        return FMLPaths.CONFIGDIR.get().resolve("wapiticraft_musicians/skinrender_usernames.json");
    }

    public enum Result {
        UPDATED("screen.wapiticraft_musicians.config.updated"),
        DIFFICULTY_UPDATED("screen.wapiticraft_musicians.config.difficulty_updated"),
        INVALID_USERNAME("screen.wapiticraft_musicians.config.invalid_username"),
        DUPLICATE_USERNAME("screen.wapiticraft_musicians.config.duplicate_username"),
        USERNAME_NOT_FOUND("screen.wapiticraft_musicians.config.username_not_found"),
        LIST_FULL("screen.wapiticraft_musicians.config.list_full"),
        SAVE_FAILED("screen.wapiticraft_musicians.config.save_failed");

        private final String statusKey;
        Result(String statusKey) { this.statusKey = statusKey; }
        public String statusKey() { return statusKey; }
    }
}
