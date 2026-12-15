package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import fr.wapiticraft.tools.api.GuitarInstruments;

import java.util.UUID;

/** Preserves the complete instrument stack while it is displayed on a stand. */
public final class InstrumentStorageBlockEntity extends BlockEntity {
    private ItemStack instrument = ItemStack.EMPTY;
    /** A transient lease prevents players or another NPC from racing a guitar transfer. */
    private UUID reservationOwner;
    private ReservationKind reservationKind;

    private enum ReservationKind { TAKE, STORE }

    public InstrumentStorageBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.INSTRUMENT_STORAGE_ENTITY.get(), pos, state);
    }

    /** Old worlds may contain a stand placed before stands had a block entity. */
    public static InstrumentStorageBlockEntity getOrCreate(net.minecraft.world.level.Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof InstrumentStorageBlockEntity storage) return storage;
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof GuitarStandBlock) && !(state.getBlock() instanceof DrumStandBlock)) return null;
        InstrumentStorageBlockEntity storage = new InstrumentStorageBlockEntity(pos, state);
        level.setBlockEntity(storage);
        return storage;
    }

    public void setInstrument(ItemStack stack) {
        if (hasInstrumentReservation()) return;
        instrument = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    /** Returns a copy so callers cannot mutate the stored stack outside a commit. */
    public ItemStack instrument() { return instrument.copy(); }

    public boolean hasInstrumentReservation() { return reservationOwner != null; }

    boolean reserveForTake(UUID owner) {
        if (!validReservationOwner(owner) || instrument.isEmpty() || !GuitarInstruments.isGuitar(instrument)) return false;
        return reserve(owner, ReservationKind.TAKE);
    }

    boolean reserveForStore(UUID owner) {
        if (!validReservationOwner(owner) || !instrument.isEmpty()) return false;
        return reserve(owner, ReservationKind.STORE);
    }

    private boolean validReservationOwner(UUID owner) {
        return owner != null && level != null && !level.isClientSide;
    }

    private boolean reserve(UUID owner, ReservationKind kind) {
        if (reservationOwner != null) return reservationOwner.equals(owner) && reservationKind == kind;
        reservationOwner = owner;
        reservationKind = kind;
        return true;
    }

    boolean canTakeReserved(UUID owner) {
        return ownsReservation(owner, ReservationKind.TAKE) && !instrument.isEmpty() && GuitarInstruments.isGuitar(instrument);
    }

    boolean canStoreReserved(UUID owner, ItemStack stack) {
        return ownsReservation(owner, ReservationKind.STORE) && stack != null && !stack.isEmpty()
            && stack.getCount() == 1 && GuitarInstruments.isGuitar(stack) && instrument.isEmpty();
    }

    ItemStack takeReserved(UUID owner) {
        if (!canTakeReserved(owner)) return ItemStack.EMPTY;
        ItemStack result = instrument.copy();
        instrument = ItemStack.EMPTY;
        clearReservation();
        setChanged();
        return result;
    }

    boolean storeReserved(UUID owner, ItemStack stack) {
        if (!canStoreReserved(owner, stack)) return false;
        instrument = stack.copy();
        clearReservation();
        setChanged();
        return true;
    }

    void restoreFailedCommit(UUID owner, boolean wasTake, ItemStack previous) {
        instrument = previous == null || previous.isEmpty() ? ItemStack.EMPTY : previous.copy();
        reservationOwner = owner;
        reservationKind = wasTake ? ReservationKind.TAKE : ReservationKind.STORE;
        setChanged();
    }

    private boolean ownsReservation(UUID owner, ReservationKind kind) {
        return validReservationOwner(owner) && owner.equals(reservationOwner) && reservationKind == kind;
    }

    void releaseReservation(UUID owner) {
        if (owner != null && owner.equals(reservationOwner)) clearReservation();
    }

    private void clearReservation() {
        reservationOwner = null;
        reservationKind = null;
    }

    void syncInstrumentUpdate() {
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    public ItemStack takeInstrument() {
        if (hasInstrumentReservation()) return ItemStack.EMPTY;
        ItemStack result = instrument.copy();
        instrument = ItemStack.EMPTY;
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        return result;
    }

    /** Removes the item when the stand itself is destroyed, invalidating any outstanding lease. */
    ItemStack takeInstrumentForBreak() {
        ItemStack result = instrument.copy();
        instrument = ItemStack.EMPTY;
        clearReservation();
        setChanged();
        return result;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(net.minecraft.network.Connection connection,
                             net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket packet,
                             HolderLookup.Provider registries) {
        super.onDataPacket(connection, packet, registries);
        if (level != null && level.isClientSide) {
            BlockState state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!instrument.isEmpty()) tag.put("Instrument", instrument.save(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        instrument = tag.contains("Instrument") ? ItemStack.parseOptional(registries, tag.getCompound("Instrument")) : ItemStack.EMPTY;
    }
}
