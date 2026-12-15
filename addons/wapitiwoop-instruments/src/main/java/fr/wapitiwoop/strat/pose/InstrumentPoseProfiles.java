package fr.wapitiwoop.strat.pose;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Registry for band guitars that use the common Wapiti-Strat animation/tuner behaviour. */
public final class InstrumentPoseProfiles {
    private static final Map<ResourceLocation, InstrumentPoseProfile> PROFILES = new LinkedHashMap<>();
    private InstrumentPoseProfiles() {}

    public static synchronized void register(InstrumentPoseProfile profile) {
        if (PROFILES.putIfAbsent(profile.id(), profile) != null)
            throw new IllegalStateException("Duplicate instrument pose profile: " + profile.id());
    }

    public static synchronized Optional<InstrumentPoseProfile> get(ResourceLocation id) {
        return Optional.ofNullable(PROFILES.get(id));
    }

    public static StratPoseConfig defaults(ResourceLocation id) {
        return get(id).map(InstrumentPoseProfile::defaults).orElseGet(StratPoseConfig::defaults);
    }

    public static synchronized Optional<InstrumentPoseProfile> find(ItemStack stack) {
        return PROFILES.values().stream().filter(profile -> profile.matches(stack)).findFirst();
    }

    public static synchronized Collection<InstrumentPoseProfile> all() { return java.util.List.copyOf(PROFILES.values()); }

    public static ResourceLocation defaultId() { return fr.wapitiwoop.strat.WapitiStrat.ID; }
}
