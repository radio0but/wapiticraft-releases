package fr.wapiticraft.tools.client.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import fr.wapiticraft.tools.ModRegistry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Presentation only. Vanilla tab/search sets retain their original, real stacks. */
@Mixin(CreativeModeInventoryScreen.class)
abstract class CreativeCollectionScreenMixin {
    @Shadow private static CreativeModeTab selectedTab;
    @Shadow private float scrollOffs;
    @Unique private final Map<Integer, String> wapiti$headers = new HashMap<>();
    @Unique private static final List<String> wapiti$order = List.of(
            "wapiticraft_tools", "wapiticraft_musicians", "wapiticraft_settlers", "wapiti_strat");
    @Unique private static final List<String> wapiti$names = List.of("toolkit", "musicians", "settlers", "wapiti_strat");

    @Unique private CreativeModeInventoryScreen.ItemPickerMenu wapiti$menu() {
        return ((CreativeModeInventoryScreen)(Object)this).getMenu();
    }

    @Inject(method = "selectTab", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/screens/inventory/CreativeModeInventoryScreen$ItemPickerMenu;scrollTo(F)V"))
    private void wapiti$select(CreativeModeTab tab, CallbackInfo ci) {
        wapiti$arrange();
    }

    @Inject(method = "refreshCurrentTabContents", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/screens/inventory/CreativeModeInventoryScreen$ItemPickerMenu;getScrollForRowIndex(I)F"))
    private void wapiti$refresh(java.util.Collection<ItemStack> stacks, CallbackInfo ci) {
        wapiti$arrange();
    }

    @Unique private void wapiti$arrange() {
        wapiti$headers.clear();
        if (selectedTab != ModRegistry.WAPITICRAFT_TAB.get()) return;
        var items = wapiti$menu().items;
        Map<String, List<ItemStack>> groups = new TreeMap<>();
        for (ItemStack item : items) {
            String namespace = BuiltInRegistries.ITEM.getKey(item.getItem()).getNamespace();
            groups.computeIfAbsent(namespace, ignored -> new ArrayList<>()).add(item);
        }
        items.clear();
        for (int i = 0; i < wapiti$order.size(); i++) {
            var group = groups.remove(wapiti$order.get(i));
            if (group == null) continue;
            wapiti$headers.put(items.size() / 9, wapiti$names.get(i));
            for (int cell = 0; cell < 9; cell++) items.add(ItemStack.EMPTY);
            items.addAll(group);
            while (items.size() % 9 != 0) items.add(ItemStack.EMPTY);
        }
        // Preserve other mods' real contributions even when their namespace is unknown.
        groups.values().forEach(items::addAll);
    }

    @Unique private int wapiti$firstRow() {
        int hidden = Math.max(0, (wapiti$menu().items.size() + 8) / 9 - 5);
        return Math.round(scrollOffs * hidden);
    }

    @Inject(method = "slotClicked", at = @At("HEAD"), cancellable = true)
    private void wapiti$ignoreDecoration(Slot slot, int slotId, int button, ClickType type, CallbackInfo ci) {
        if (selectedTab == ModRegistry.WAPITICRAFT_TAB.get() && slot != null && slot.index >= 0
                && slot.index < 45 && !slot.hasItem()) ci.cancel();
    }

    @Inject(method = "renderLabels", at = @At("TAIL"))
    private void wapiti$drawHeaders(GuiGraphics graphics, int mouseX, int mouseY, CallbackInfo ci) {
        if (selectedTab != ModRegistry.WAPITICRAFT_TAB.get()) return;
        var client = Minecraft.getInstance();
        int first = wapiti$firstRow();
        for (int row = 0; row < 5; row++) {
            String name = wapiti$headers.get(first + row);
            if (name == null) continue;
            int x = 9;
            int y = 18 + row * 18;
            graphics.fill(x, y, x + 160, y + 16, 0xff25434a);
            var texture = ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "textures/gui/sections/" + name + ".png");
            if (client.getResourceManager().getResource(texture).isPresent()) {
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                graphics.blit(texture, x, y, 0F, 0F, 160, 16, 160, 16);
            }
            graphics.fill(x + 2, y + 2, x + 106, y + 14, 0xc018292c);
            graphics.drawString(client.font, Component.translatable("wapiticraft_tools.section." + name),
                    x + 4, y + 4, 0xffffffff, false);
        }
    }
}
