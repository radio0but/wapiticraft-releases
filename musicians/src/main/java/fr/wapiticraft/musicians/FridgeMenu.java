package fr.wapiticraft.musicians;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Uses the vanilla chest screen while enforcing the food filter on the server. */
final class FridgeMenu extends ChestMenu {
    FridgeMenu(int id, Inventory player, FridgeBlockEntity fridge) {
        super(MenuType.GENERIC_9x3, id, player, fridge, 3);
        for (int i = 0; i < 27; i++) {
            int slotIndex = i;
            Slot slot = new Slot(fridge, i, 8 + i % 9 * 18, 18 + i / 9 * 18) {
                @Override public boolean mayPlace(ItemStack stack) { return fridge.canPlaceItem(slotIndex, stack); }
            };
            slot.index = i;
            slots.set(i, slot);
        }
    }
}
