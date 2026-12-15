package fr.wapitiwoop.strat;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import fr.wapitiwoop.strat.network.StratPoseNetwork;
import fr.wapitiwoop.strat.pose.InstrumentPoseProfile;
import fr.wapitiwoop.strat.pose.InstrumentPoseProfiles;
import fr.wapitiwoop.strat.pose.StratPoseConfig;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.function.Supplier;

@Mod(WapitiStrat.MOD_ID)
public final class WapitiStrat {
    public static final String MOD_ID = "wapiti_strat";
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "wapiti_strat");
    public static final ResourceLocation SOLID_GRETSH_ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "wapiti_solid_gretsh");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final Supplier<Item> WAPITI_STRAT = ITEMS.register("wapiti_strat",
        () -> new WapitiStratItem(new Item.Properties().stacksTo(1)));
    public static final Supplier<Item> WAPITI_SOLID_GRETSH = ITEMS.register("wapiti_solid_gretsh",
        () -> new WapitiStratItem(new Item.Properties().stacksTo(1)));
    private static final ResourceKey<CreativeModeTab> WAPITICRAFT_TAB = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
        ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "collection"));

    public WapitiStrat(IEventBus modBus) {
        ITEMS.register(modBus);
        InstrumentPoseProfiles.register(new InstrumentPoseProfile(ID, WAPITI_STRAT,
            Component.translatable("item.wapiti_strat.wapiti_strat"), StratPoseConfig::defaults));
        // The Gretsch shares the Strat's hand positions, not its support calibration.
        InstrumentPoseProfiles.register(new InstrumentPoseProfile(SOLID_GRETSH_ID, WAPITI_SOLID_GRETSH,
            Component.translatable("item.wapiti_strat.wapiti_solid_gretsh"), WapitiStrat::solidGretshDefaults));
        modBus.addListener(this::addToWapiticraftTab);
        modBus.addListener(StratPoseNetwork::register);
        NeoForge.EVENT_BUS.addListener(StratPoseNetwork::onPlayerLogin);
    }

    private static StratPoseConfig solidGretshDefaults() {
        var profile = StratPoseConfig.defaults();
        // Marc-André's test-world calibration: rotation, offset, and then uniform scale.
        float[] stand = {2F, 180F, 0F, -1.1700002F, 1.68000031F, -1.27000022F, 2.29000044F};
        for (int i = 0; i < stand.length; i++)
            profile.setContext(StratPoseConfig.CONTEXT_STAND, i, stand[i]);
        return profile;
    }

    private void addToWapiticraftTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(WAPITICRAFT_TAB)) {
            event.accept(new ItemStack(WAPITI_STRAT.get()));
            event.accept(new ItemStack(WAPITI_SOLID_GRETSH.get()));
        }
    }
}
