package fr.wapiticraft.musicians;

import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.core.component.DataComponents;

/** Blank or authored paper contract; identity metadata is managed by ContractIdentity. */
public final class PerformanceContractItem extends Item {
    public PerformanceContractItem(Properties properties) {
        super(properties);
    }

    @Override
    public net.minecraft.world.InteractionResultHolder<ItemStack> use(Level level,
            net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        var identity = ContractIdentity.canonicalId(held);
        if (identity.isEmpty()) return net.minecraft.world.InteractionResultHolder.pass(held);
        if (player instanceof net.minecraft.server.level.ServerPlayer reader) {
            ContractDocument.open(reader, held, identity.get());
        }
        return net.minecraft.world.InteractionResultHolder.sidedSuccess(held, level.isClientSide);
    }

    @Override
    public Component getName(ItemStack stack) {
        if (ContractIdentity.canonicalId(stack).isPresent() && !ContractIdentity.isCopy(stack)) {
            return Component.translatable("item.wapiticraft_musicians.performance_contract.original");
        }
        return super.getName(stack);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity holder, int slot, boolean selected) {
        super.inventoryTick(stack, level, holder, slot, selected);
        if (!(level instanceof ServerLevel serverLevel) || holder.tickCount % 20 != 0) return;
        boolean active = ContractIdentity.canonicalId(stack)
                .flatMap(id -> ScheduledShowData.get(serverLevel).findByContract(id))
                .filter(show -> show.status() == ScheduledShowData.Status.SCHEDULED)
                .isPresent();
        if (active != Boolean.TRUE.equals(stack.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE))) {
            if (active) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            else stack.remove(DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
        }
    }

    /** A dated paper duplicate. Its printed time is a snapshot and explicitly directs players to the bureau. */
    public static ItemStack datedCopy(ItemStack original, long scheduledOverworldTick) {
        ItemStack copy = ContractIdentity.copyContract(original);
        long day = Math.floorDiv(scheduledOverworldTick, ConcertClock.TICKS_PER_DAY);
        int tickOfDay = (int) Math.floorMod(scheduledOverworldTick, ConcertClock.TICKS_PER_DAY);
        ConcertClock.TimeOfDay time = ConcertClock.tickOfDayToHourMinute(tickOfDay);
        int hour = time.hour();
        int minute = time.minute();
        copy.set(DataComponents.CUSTOM_NAME,
                Component.translatable("item.wapiticraft_musicians.performance_contract.copy"));
        copy.set(DataComponents.LORE, new ItemLore(List.of(
                Component.translatable("item.wapiticraft_musicians.performance_contract.copy_schedule",
                        Long.toString(day), twoDigits(hour), twoDigits(minute)),
                Component.translatable("item.wapiticraft_musicians.performance_contract.copy_may_be_outdated"))));
        return copy;
    }

    static ItemStack realCopy(ItemStack original, RealShowTime date) {
        ItemStack copy = ContractIdentity.copyContract(original);
        copy.set(DataComponents.CUSTOM_NAME, Component.translatable("item.wapiticraft_musicians.performance_contract.copy"));
        copy.set(DataComponents.LORE, new ItemLore(List.of(
                Component.translatable(ContractDocument.KEY + "real_date", date.display()),
                Component.translatable("item.wapiticraft_musicians.performance_contract.copy_may_be_outdated"))));
        return copy;
    }

    static List<ItemStack> createTwoDatedCopies(ItemStack original, long scheduledOverworldTick) {
        return List.of(datedCopy(original, scheduledOverworldTick), datedCopy(original, scheduledOverworldTick));
    }

    private static String twoDigits(int value) {
        return String.format(java.util.Locale.ROOT, "%02d", value);
    }
}
