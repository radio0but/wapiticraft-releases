package fr.wapitiwoop.strat.pose;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Objects;
import java.util.function.Supplier;

/** Public registration contract for a guitar using Wapiti-Strat's shared poses and tuner. */
public record InstrumentPoseProfile(ResourceLocation id, Supplier<? extends Item> item, Component displayName,
                                    Supplier<StratPoseConfig> defaultConfig) {
    public InstrumentPoseProfile {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(defaultConfig, "defaultConfig");
    }

    public boolean matches(ItemStack stack) { return !stack.isEmpty() && stack.is(item.get()); }
    public StratPoseConfig defaults() { return defaultConfig.get().copy(); }
}
