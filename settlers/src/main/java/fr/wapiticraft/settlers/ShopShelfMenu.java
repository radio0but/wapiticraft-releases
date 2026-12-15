package fr.wapiticraft.settlers;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;

/** The synced client slots are mirrors; the server slots share the actual shelf with Create and Settlers. */
public final class ShopShelfMenu extends AbstractContainerMenu {
    public static final int STOCK_SLOTS = ShopDisplay.STOCK_SLOTS;
    public static final int STOCK_X = 8, STOCK_Y = 23, SLOT_STEP = 18;
    private static final int PLAYER_START = STOCK_SLOTS, PLAYER_END = PLAYER_START + 36;
    private final ShopDisplay shelf;

    public ShopShelfMenu(int id, Inventory inventory) { this(id, inventory, null); }

    ShopShelfMenu(int id, Inventory inventory, ShopDisplay shelf) {
        super(Settlers.SHOP_SHELF_MENU.get(),id);
        this.shelf=shelf;
        IItemHandlerModifiable stock = shelf == null ? new ItemStackHandler(STOCK_SLOTS) : shelf.inventory();
        for (int slot = 0; slot < STOCK_SLOTS; slot++) {
            addSlot(new SlotItemHandler(stock, slot, STOCK_X + slot * SLOT_STEP, STOCK_Y) {
                @Override public void setChanged() {
                    // Vanilla sometimes merges by mutating a stack in place.
                    if (shelf != null) shelf.syncStock();
                }
            });
        }
        for (int row=0;row<3;row++)
            for (int column=0;column<9;column++)
                addSlot(new Slot(inventory,9+column+row*9,8+column*18,60+row*18));
        for (int column=0;column<9;column++)
            addSlot(new Slot(inventory,column,8+column*18,118));
    }

    @Override public boolean stillValid(Player player) {
        if (shelf==null) return true;
        var level=shelf.getLevel();
        var pos=shelf.getBlockPos();
        return level!=null && player.level()==level && !shelf.isRemoved()
            && level.hasChunkAt(pos) && level.getBlockEntity(pos)==shelf
            && player.distanceToSqr(Vec3.atCenterOf(pos))<=64.0;
    }

    @Override public ItemStack quickMoveStack(Player player,int index) {
        if (index<0 || index>=slots.size()) return ItemStack.EMPTY;
        var slot=slots.get(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        var stack=slot.getItem();
        var previous=stack.copy();
        if (index < PLAYER_START) {
            if (!moveItemStackTo(stack,PLAYER_START,PLAYER_END,true)) return ItemStack.EMPTY;
        } else {
            // moveItemStackTo can merge into existing stacks without checking mayPlace.
            // All shelf slots have the same category rule, including after a shop sign changes.
            if (!slots.getFirst().mayPlace(stack) || !moveItemStackTo(stack,0,PLAYER_START,false)) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return previous;
    }
}
