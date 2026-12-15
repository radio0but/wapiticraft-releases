package fr.wapiticraft.musicians;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.items.IItemHandler;

public final class FridgeBlockEntity extends BaseContainerBlockEntity {
    private final IItemHandler itemHandler = new InvWrapper(this);
    public IItemHandler itemHandler() { return itemHandler; }
    private NonNullList<ItemStack> items = NonNullList.withSize(27, ItemStack.EMPTY);
    public FridgeBlockEntity(BlockPos pos, BlockState state) { super(MusicianRegistry.FRIDGE_ENTITY.get(), pos, state); }
    @Override public int getContainerSize() { return 27; }
    @Override protected Component getDefaultName() { return Component.translatable("container.wapiticraft_musicians.fridge"); }
    @Override protected NonNullList<ItemStack> getItems() { return items; }
    @Override protected void setItems(NonNullList<ItemStack> items) { this.items = items; }
    @Override public boolean canPlaceItem(int slot, ItemStack stack) { return stack.has(DataComponents.FOOD); }
    @Override protected AbstractContainerMenu createMenu(int id, Inventory inventory) { return new FridgeMenu(id, inventory, this); }
    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider provider) { super.saveAdditional(tag, provider); ContainerHelper.saveAllItems(tag, items, provider); }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider provider) { super.loadAdditional(tag, provider); items = NonNullList.withSize(27, ItemStack.EMPTY); ContainerHelper.loadAllItems(tag, items, provider); }
}
