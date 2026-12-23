package fr.wapiticraft.tools.client;

import fr.wapiticraft.tools.WapiticraftTools;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

@EventBusSubscriber(modid = WapiticraftTools.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class TuningWrenchCreativePlacement {
    private static final ResourceLocation WRENCH = ResourceLocation.fromNamespaceAndPath("tuningwrench", "tunerswrench");
    private static final ResourceLocation ORIGINAL_TAB = ResourceLocation.fromNamespaceAndPath("tuningwrench", "tuningwrenchtab");
    private static final ResourceLocation ORGAN_TAB = ResourceLocation.fromNamespaceAndPath("pipeorgans", "pipe_organs");

    private TuningWrenchCreativePlacement() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void place(BuildCreativeModeTabContentsEvent event) {
        ResourceLocation tab = event.getTabKey().location();
        if (!ORGAN_TAB.equals(tab) && !ORIGINAL_TAB.equals(tab)) return;

        Item wrench = BuiltInRegistries.ITEM.get(WRENCH);
        if (wrench == Items.AIR || !BuiltInRegistries.CREATIVE_MODE_TAB.containsKey(ORGAN_TAB)) return;

        ItemStack stack = wrench.getDefaultInstance();
        if (ORIGINAL_TAB.equals(tab)) {
            event.remove(stack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
            return;
        }

        boolean visible = event.getParentEntries().contains(stack);
        boolean searchable = event.getSearchEntries().contains(stack);
        if (!visible && !searchable) {
            event.accept(stack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
        } else if (!visible) {
            event.accept(stack, CreativeModeTab.TabVisibility.PARENT_TAB_ONLY);
        } else if (!searchable) {
            event.accept(stack, CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY);
        }
    }
}
