package fr.wapiticraft.tools;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;

/** Applies a Create-style frequency-card interaction to a fixed or moving studio block. */
public final class StudioTargetFrequencyService {
    private StudioTargetFrequencyService() {}

    public static boolean apply(ServerPlayer player, StudioTarget target, int slot) {
        if (slot < 0 || slot > 1) return false;
        var resolved = StudioTargetAccess.resolve(player, target, state -> FrequencyNetwork.isConfigurable(
            player.serverLevel(), target), 8.0).orElse(null);
        if (resolved == null) return false;

        ItemStack held = player.getMainHandItem();
        String id = held.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        String[] old = FrequencyNetwork.read(player.serverLevel(), target);
        if ((slot == 0 ? old[0] : old[1]).equals(id)) {
            player.displayClientMessage(Component.translatable(id.isEmpty()
                ? "message.wapiticraft_tools.frequency_slot_already_empty"
                : "message.wapiticraft_tools.frequency_slot_same_item", slot + 1), true);
            return true;
        }
        FrequencyNetwork.set(player.serverLevel(), target, slot, id);
        player.displayClientMessage(id.isEmpty()
            ? Component.translatable("message.wapiticraft_tools.frequency_slot_cleared", slot + 1)
            : Component.translatable("message.wapiticraft_tools.frequency_slot_set", slot + 1, held.getHoverName()), true);
        player.serverLevel().playSound(null, resolved.worldCenter().x, resolved.worldCenter().y,
            resolved.worldCenter().z, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS,
            0.25F, id.isEmpty() ? 0.85F : 1.15F);
        return true;
    }
}
