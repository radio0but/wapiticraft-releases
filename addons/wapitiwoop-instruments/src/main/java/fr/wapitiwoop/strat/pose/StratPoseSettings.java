package fr.wapitiwoop.strat.pose;

import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Client-side copy of the world-authoritative pose configuration. */
public final class StratPoseSettings {
    private static final Map<ResourceLocation, StratPoseConfig> CONFIGS = new ConcurrentHashMap<>();
    private StratPoseSettings() {}

    public static StratPoseConfig get(ResourceLocation instrument) {
        return CONFIGS.computeIfAbsent(instrument, id -> InstrumentPoseProfiles.get(id)
            .map(InstrumentPoseProfile::defaults).orElseGet(StratPoseConfig::defaults)).copy();
    }
    public static void set(ResourceLocation instrument, StratPoseConfig config) { CONFIGS.put(instrument, config.copy()); }
    public static Map<ResourceLocation, StratPoseConfig> snapshot() {
        Map<ResourceLocation, StratPoseConfig> copy = new java.util.HashMap<>();
        CONFIGS.forEach((id, config) -> copy.put(id, config.copy()));
        return Map.copyOf(copy);
    }

    /** Compatibility helpers for existing Wapiti-Strat integrations. */
    public static StratPoseConfig get() { return get(InstrumentPoseProfiles.defaultId()); }
    public static void set(StratPoseConfig config) { set(InstrumentPoseProfiles.defaultId(), config); }
}
