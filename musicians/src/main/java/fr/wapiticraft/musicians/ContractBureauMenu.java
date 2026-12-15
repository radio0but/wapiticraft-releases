package fr.wapiticraft.musicians;

import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public final class ContractBureauMenu extends AbstractContainerMenu {
    private final @Nullable ContractBureauBlockEntity bureau;

    public ContractBureauMenu(int id, Inventory player) {
        this(id, player, null);
    }

    public ContractBureauMenu(int id, Inventory player, @Nullable ContractBureauBlockEntity bureau) {
        super(MusicianRegistry.BUREAU_MENU.get(), id);
        this.bureau = bureau;
        Container input = bureau == null ? new SimpleContainer(1) : bureau.paperInput();
        addSlot(new Slot(input, 0, 9, 70) {
            @Override public boolean mayPlace(ItemStack stack) {
                return ContractBureauBlockEntity.accepts(stack);
            }
            @Override public int getMaxStackSize() { return 1; }
        });
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(player, 9 + row * 9 + col, 78 + col * 18, 151 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(player, col, 78 + col * 18, 209));
        }
    }

    boolean isAt(BlockPos pos) {
        return bureau != null && bureau.getBlockPos().equals(pos);
    }

    @Override public boolean stillValid(Player player) {
        return bureau == null || Container.stillValidBlockEntity(bureau, player);
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot source = slots.get(index);
        ItemStack stack = source.getItem();
        if (stack.isEmpty()) return ItemStack.EMPTY;
        ItemStack original = stack.copy();
        boolean moved;
        if (index == 0) {
            moved = moveItemStackTo(stack, 1, 37, true);
        } else if (ContractBureauBlockEntity.accepts(stack)) {
            if (getSlot(0).hasItem()) return ItemStack.EMPTY;
            moved = moveItemStackTo(stack, 0, 1, false);
        } else if (index < 28) {
            moved = moveItemStackTo(stack, 28, 37, false);
        } else {
            moved = moveItemStackTo(stack, 1, 28, false);
        }
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) source.setByPlayer(ItemStack.EMPTY);
        else source.setChanged();
        source.onTake(player, stack);
        return original;
    }
}
