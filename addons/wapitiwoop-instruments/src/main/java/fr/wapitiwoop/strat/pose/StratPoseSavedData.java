package fr.wapitiwoop.strat.pose;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/** Persists administrator-approved animation calibration in the world save. */
public final class StratPoseSavedData extends SavedData {
    private static final Factory<StratPoseSavedData> FACTORY = new Factory<>(StratPoseSavedData::new,
        StratPoseSavedData::load, null);
    private final Map<ResourceLocation, StratPoseConfig> configs = new HashMap<>();

    private StratPoseSavedData() {}

    public static StratPoseSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "wapiti_strat_poses");
    }

    public StratPoseConfig config(ResourceLocation instrument) {
        return configs.computeIfAbsent(instrument, id -> InstrumentPoseProfiles.get(id)
            .map(InstrumentPoseProfile::defaults).orElseGet(StratPoseConfig::defaults)).copy();
    }

    public void config(ResourceLocation instrument, StratPoseConfig value) {
        configs.put(instrument, value.copy());
        setDirty();
    }

    /** Migrates the pre-profile single-configuration save without losing Strat calibration. */
    private static StratPoseSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        StratPoseSavedData data = new StratPoseSavedData();
        CompoundTag profiles = tag.getCompound("poseProfiles");
        for (String key : profiles.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(key);
            if (id != null && profiles.contains(key, CompoundTag.TAG_COMPOUND))
                data.configs.put(id, StratPoseConfig.load(profiles.getCompound(key)));
        }
        if (data.configs.isEmpty() && tag.contains("poseConfig", CompoundTag.TAG_COMPOUND))
            data.configs.put(InstrumentPoseProfiles.defaultId(), StratPoseConfig.load(tag.getCompound("poseConfig")));
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag profiles = new CompoundTag();
        configs.forEach((id, config) -> profiles.put(id.toString(), config.save()));
        tag.put("poseProfiles", profiles);
        return tag;
    }
}
