package fr.wapiticraft.musicians;

import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.core.component.DataComponents;

/**
 * Canonical identity carried by an original show contract and every copy of it.
 * Callers must validate that the stack is a contract item before writing identity data.
 */
public final class ContractIdentity {
    private static final String ROOT = "WapiticraftShowContract";
    private static final String CONTRACT_ID = "ContractId";
    private static final String IS_COPY = "IsCopy";

    private ContractIdentity() {}

    /** Assigns an identity once to a newly issued original; copied-but-unidentified items cannot mint shows. */
    public static UUID getOrCreateOriginal(ItemStack stack) {
        if (stack == null || stack.isEmpty()) throw new IllegalArgumentException("Contract stack must not be empty");
        Optional<UUID> existing = canonicalId(stack);
        if (existing.isPresent()) return existing.get();
        CompoundTag data = read(stack);
        if (data.getBoolean(IS_COPY))
            throw new IllegalStateException("An unbound contract copy cannot create a show identity");
        UUID id = UUID.randomUUID();
        data.putUUID(CONTRACT_ID, id);
        data.putBoolean(IS_COPY, false);
        write(stack, data);
        return id;
    }

    /** Read-only identity lookup. A contract copy returns the original's canonical id. */
    public static Optional<UUID> canonicalId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return Optional.empty();
        CompoundTag data = read(stack);
        return data.hasUUID(CONTRACT_ID) ? Optional.of(data.getUUID(CONTRACT_ID)) : Optional.empty();
    }

    public static boolean isCopy(ItemStack stack) {
        return stack != null && !stack.isEmpty() && read(stack).getBoolean(IS_COPY);
    }

    /** Creates a one-item copy with the same canonical id, so it can never schedule another show. */
    public static ItemStack copyContract(ItemStack source) {
        UUID canonicalId = canonicalId(source)
                .orElseThrow(() -> new IllegalArgumentException("Only an identified original contract can be copied"));
        ItemStack copy = source.copyWithCount(1);
        CompoundTag data = read(copy);
        data.putUUID(CONTRACT_ID, canonicalId);
        data.putBoolean(IS_COPY, true);
        write(copy, data);
        return copy;
    }

    private static CompoundTag read(ItemStack stack) {
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag itemData = customData == null ? new CompoundTag() : customData.copyTag();
        return itemData.contains(ROOT, Tag.TAG_COMPOUND)
                ? itemData.getCompound(ROOT).copy() : new CompoundTag();
    }

    private static void write(ItemStack stack, CompoundTag contractData) {
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag itemData = customData == null ? new CompoundTag() : customData.copyTag();
        itemData.put(ROOT, contractData.copy());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(itemData));
    }
}
