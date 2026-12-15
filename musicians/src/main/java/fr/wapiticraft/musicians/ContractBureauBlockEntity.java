package fr.wapiticraft.musicians;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** The document on the desk is the item players see and can pick up. */
public final class ContractBureauBlockEntity extends BlockEntity {
    private final java.util.LinkedHashSet<java.util.UUID> archive = new java.util.LinkedHashSet<>();
    private final SimpleContainer document = new SimpleContainer(1);

    public ContractBureauBlockEntity(BlockPos pos, BlockState state) {
        super(MusicianRegistry.CONTRACT_BUREAU_ENTITY.get(), pos, state);
        document.addListener(container -> {
            if (hasOriginal()) ContractIdentity.canonicalId(document()).ifPresent(archive::add);
            setChanged();
        });
    }

    java.util.List<java.util.UUID> archivedContracts() {
        return java.util.List.copyOf(archive);
    }

    private int archiveRevision;

    int archiveRevision() { return archiveRevision; }

    void purgeCancelled(ScheduledShowData shows, java.util.UUID owner) {
        if (archive.removeIf(id -> shows.findByContract(id)
                .filter(show -> show.ownerId().equals(owner) && show.status() == ScheduledShowData.Status.CANCELLED)
                .isPresent())) {
            archiveRevision++;
            setChanged();
        }
    }

    ItemStack removeOriginal() {
        return hasOriginal() ? document.removeItem(0, 1) : ItemStack.EMPTY;
    }

    Container paperInput() {
        return document;
    }

    ItemStack document() {
        return document.getItem(0);
    }

    public static boolean accepts(ItemStack stack) {
        return stack.is(Items.PAPER) || stack.is(MusicianRegistry.PERFORMANCE_CONTRACT.get());
    }

    public static boolean isOriginal(ItemStack stack) {
        return stack.is(MusicianRegistry.PERFORMANCE_CONTRACT.get())
                && !ContractIdentity.isCopy(stack) && ContractIdentity.canonicalId(stack).isPresent();
    }

    public static boolean canAuthor(ItemStack stack) {
        return stack.is(Items.PAPER) || (stack.is(MusicianRegistry.PERFORMANCE_CONTRACT.get())
                && !ContractIdentity.isCopy(stack) && ContractIdentity.canonicalId(stack).isEmpty());
    }

    public boolean hasPaper() {
        return document().is(Items.PAPER);
    }

    public ItemStack original() {
        return hasOriginal() ? document() : ItemStack.EMPTY;
    }

    public boolean hasOriginal() {
        return isOriginal(document());
    }

    public boolean setOriginal(ItemStack stack) {
        if (!isOriginal(stack) || !(document().isEmpty() || canAuthor(document()))) return false;
        document.setItem(0, stack.copyWithCount(1));
        return true;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        var entries = new net.minecraft.nbt.ListTag();
        for (var id : archive) {
            var entry = new CompoundTag();
            entry.putUUID("Id", id);
            entries.add(entry);
        }
        tag.put("ContractArchive", entries);
        if (!document().isEmpty()) tag.put("DeskDocument", document().save(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        archive.clear();
        String key = tag.contains("DeskDocument") ? "DeskDocument"
                : tag.contains("OriginalContract") ? "OriginalContract" : "InputPaper";
        ItemStack input = tag.contains(key)
                ? ItemStack.parse(registries, tag.getCompound(key)).orElse(ItemStack.EMPTY) : ItemStack.EMPTY;
        document.setItem(0, accepts(input) ? input.copyWithCount(1) : ItemStack.EMPTY);
        if (tag.contains("ContractArchive")) archive.clear();
        var entries = tag.getList("ContractArchive", net.minecraft.nbt.Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.getCompound(i);
            if (entry.hasUUID("Id")) archive.add(entry.getUUID("Id"));
        }
    }
}
