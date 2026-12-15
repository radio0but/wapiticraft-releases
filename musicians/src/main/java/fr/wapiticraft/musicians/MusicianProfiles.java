package fr.wapiticraft.musicians;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/** Server-authoritative profile catalogue and persistent per-musician identity/skills. */
public final class MusicianProfiles {
    private static final String PROFILE_KEY = "WapiticraftProfileId";
    private static final String SKILLS_KEY = "WapiticraftMusicianSkills";
    private static final String PROFILE_RESOURCE = "/data/wapiticraft_musicians/musician_profiles.json";
    private static final Map<String, MusicianProfile> PROFILES = loadProfiles();

    private MusicianProfiles() {}

    /** Assign once when a visitor is created. Existing entity data is never rerolled. */
    public static MusicianProfile assignIfMissing(MusicianEntity musician) {
        CompoundTag data = musician.getPersistentData();
        String existing = data.getString(PROFILE_KEY);
        if (PROFILES.containsKey(existing)) {
            ensureSkills(musician, PROFILES.get(existing));
            return PROFILES.get(existing);
        }

        // Migrate the five prototype personalities without changing their identity.
        String legacy = data.getString("WapiticraftPersonality");
        String selected = PROFILES.containsKey(legacy) ? legacy
                : PROFILES.keySet().stream().skip(musician.getRandom().nextInt(PROFILES.size())).findFirst().orElseThrow();
        data.putString(PROFILE_KEY, selected);
        MusicianProfile profile = PROFILES.get(selected);
        ensureSkills(musician, profile);
        return profile;
    }

    public static MusicianProfile profile(MusicianEntity musician) {
        String id = musician.getPersistentData().getString(PROFILE_KEY);
        MusicianProfile profile = PROFILES.get(id);
        return profile != null ? profile : assignIfMissing(musician);
    }

    public static String profileId(MusicianEntity musician) { return profile(musician).id(); }
    public static Component biography(MusicianEntity musician) { return Component.translatable(profile(musician).biographyKey()); }
    public static int skill(MusicianEntity musician, MusicalSkill skill) {
        ensureSkills(musician, profile(musician));
        return musician.getPersistentData().getCompound(SKILLS_KEY).getInt(skill.id());
    }
    public static int hungerIntervalTicks(MusicianEntity musician) { return profile(musician).hungerIntervalTicks(); }
    public static Map<String, MusicianProfile> all() { return PROFILES; }

    /** Future practice API can use this after server-side validation. */
    public static void setSkill(MusicianEntity musician, MusicalSkill skill, int value) {
        ensureSkills(musician, profile(musician));
        musician.getPersistentData().getCompound(SKILLS_KEY).putInt(skill.id(), Math.max(0, Math.min(100, value)));
    }

    private static void ensureSkills(MusicianEntity musician, MusicianProfile profile) {
        CompoundTag data = musician.getPersistentData();
        CompoundTag skills = data.getCompound(SKILLS_KEY);
        if (skills.contains("bass", net.minecraft.nbt.Tag.TAG_ANY_NUMERIC)) {
            if (!skills.contains("singing")) {
                skills.putInt("singing", Math.max(0, Math.min(100, skills.getInt("bass"))));
            }
            skills.remove("bass");
        }
        for (MusicalSkill skill : MusicalSkill.values()) {
            if (!skills.contains(skill.id())) skills.putInt(skill.id(), profile.initialSkill(skill));
        }
        data.put(SKILLS_KEY, skills);
    }

    private static Map<String, MusicianProfile> loadProfiles() {
        try (InputStream stream = MusicianProfiles.class.getResourceAsStream(PROFILE_RESOURCE)) {
            if (stream == null) throw new IllegalStateException("Missing bundled musician profile catalogue: " + PROFILE_RESOURCE);
            JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject entries = root.getAsJsonObject("profiles");
            Map<String, MusicianProfile> profiles = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : entries.entrySet()) {
                JsonObject profile = entry.getValue().getAsJsonObject();
                EnumMap<MusicalSkill, Integer> skills = new EnumMap<>(MusicalSkill.class);
                JsonObject skillJson = profile.getAsJsonObject("skills");
                for (MusicalSkill skill : MusicalSkill.values()) {
                    int value = skillJson.get(skill.id()).getAsInt();
                    if (value < 0 || value > 100) throw new IllegalStateException("Skill outside 0..100 for profile " + entry.getKey());
                    skills.put(skill, value);
                }
                int hungerInterval = profile.get("hunger_interval_ticks").getAsInt();
                if (hungerInterval < 600 || hungerInterval > 7200) throw new IllegalStateException("Invalid food habit interval for " + entry.getKey());
                String id = entry.getKey();
                MusicianProfile loaded = new MusicianProfile(id,
                        "profile.wapiticraft_musicians." + id + ".biography",
                        profile.get("dialogue_set").getAsString(), hungerInterval, skills);
                if (profiles.put(id, loaded) != null) throw new IllegalStateException("Duplicate musician profile id: " + id);
            }
            if (profiles.size() != 20) throw new IllegalStateException("Expected 20 musician profiles, found " + profiles.size());
            return Map.copyOf(profiles);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
