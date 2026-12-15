package fr.wapiticraft.settlers;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;

/** The player, Create and residents withdraw from this same server-side inventory. */
public final class ShopDisplay extends BlockEntity {
    public static final int STOCK_SLOTS = 9;

    private final ItemStackHandler stock = new ItemStackHandler(STOCK_SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            if (!(level instanceof ServerLevel server)) return false;
            var shop = ShopDirectory.get(server).at(server, worldPosition);
            return shop == null || shop.category().accepts(stack);
        }
        @Override protected void onContentsChanged(int slot) { syncStock(); }
    };

    private final IItemHandler in = new Port(true, false);

    ShopDisplay(BlockPos pos, BlockState state) { super(Settlers.SHOP_DISPLAY_ENTITY.get(), pos, state); }

    @Override public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server) ShopDirectory.get(server).register(worldPosition, true);
    }

    @Override public void setRemoved() {
        if (level instanceof ServerLevel server) ShopDirectory.get(server).forget(worldPosition, true);
        super.setRemoved();
    }

    IItemHandlerModifiable inventory() { return stock; }

    void syncStock() {
        setChanged();
        if (level instanceof ServerLevel server) {
            server.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /** Show a few distinct products without crowding the physical shelf. */
    public List<ItemStack> visibleItems() {
        var items = new ArrayList<ItemStack>(3);
        for (int slot = 0; slot < STOCK_SLOTS && items.size() < 3; slot++) {
            var stack = stock.getStackInSlot(slot);
            if (!stack.isEmpty() && items.stream().noneMatch(item -> ItemStack.isSameItemSameComponents(item, stack)))
                items.add(stack.copy());
        }
        return items;
    }

    private int matchingSlot(Predicate<ItemStack> wanted) {
        for (int slot = 0; slot < STOCK_SLOTS; slot++) {
            var stack = stock.getStackInSlot(slot);
            if (!stack.isEmpty() && wanted.test(stack)) return slot;
        }
        return -1;
    }

    boolean stocks(Predicate<ItemStack> wanted) { return matchingSlot(wanted) >= 0; }

    ItemStack peekMatching(Predicate<ItemStack> wanted) {
        int slot=matchingSlot(wanted);
        return slot<0?ItemStack.EMPTY:stock.getStackInSlot(slot).copyWithCount(1);
    }

    ItemStack takeMatching(Predicate<ItemStack> wanted) {
        int slot = matchingSlot(wanted);
        return slot < 0 ? ItemStack.EMPTY : stock.extractItem(slot, 1, false);
    }

    ItemStack preferred(Predicate<ItemStack> wanted,java.util.function.ToIntFunction<ItemStack> score,boolean take) {
        int best=-1, rank=Integer.MIN_VALUE;
        for(int slot=0;slot<STOCK_SLOTS;slot++){
            var stack=stock.getStackInSlot(slot);
            if(stack.isEmpty()||!wanted.test(stack))continue;
            int value=score.applyAsInt(stack);
            if(value>rank){best=slot;rank=value;}
        }
        return best<0?ItemStack.EMPTY:take?stock.extractItem(best,1,false):stock.getStackInSlot(best).copyWithCount(1);
    }

    int portions(Predicate<ItemStack> wanted){
        int count=0;
        for(int slot=0;slot<STOCK_SLOTS;slot++){
            var stack=stock.getStackInSlot(slot);
            if(!stack.isEmpty()&&wanted.test(stack))count+=stack.getCount();
        }
        return count;
    }

    List<ItemStack> drainStock() {
        var items = new ArrayList<ItemStack>(STOCK_SLOTS);
        for (int slot = 0; slot < STOCK_SLOTS; slot++) {
            var stack = stock.extractItem(slot, Integer.MAX_VALUE, false);
            if (!stack.isEmpty()) items.add(stack);
        }
        return items;
    }

    IItemHandler allows(Direction side) {
        if (side == Direction.UP) return in;
        // An upward Create Chute uses the same bottom face as gravity extraction.
        if (side == Direction.DOWN) return stock;
        if (side == getBlockState().getValue(ShopBlock.FACING)) return null;
        return stock;
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider provider) {
        super.loadAdditional(tag, provider);
        // V1 saved an ItemStackHandler with "Size:1". NeoForge otherwise uses that
        // value to resize the current handler, leaving migrated shelves single-slot.
        var encodedStock = tag.getCompound("Stock").copy();
        encodedStock.putInt("Size", STOCK_SLOTS);
        stock.deserializeNBT(provider, encodedStock);
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider provider) {
        super.saveAdditional(tag, provider);
        tag.put("Stock", stock.serializeNBT(provider));
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider provider) { return saveWithoutMetadata(provider); }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    private final class Port implements IItemHandler {
        final boolean insert, extract;
        Port(boolean insert, boolean extract) { this.insert = insert; this.extract = extract; }
        @Override public int getSlots() { return stock.getSlots(); }
        @Override public ItemStack getStackInSlot(int slot) { return stock.getStackInSlot(slot); }
        @Override public int getSlotLimit(int slot) { return stock.getSlotLimit(slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return insert && stock.isItemValid(slot, stack); }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return insert ? stock.insertItem(slot, stack, simulate) : stack;
        }
        @Override public ItemStack extractItem(int slot, int count, boolean simulate) {
            return extract ? stock.extractItem(slot, count, simulate) : ItemStack.EMPTY;
        }
    }
}
