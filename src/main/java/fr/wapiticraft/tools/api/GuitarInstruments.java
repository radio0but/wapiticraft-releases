package fr.wapiticraft.tools.api;

import fr.wapiticraft.tools.ModRegistry;
import net.minecraft.world.item.ItemStack;

/** Shared compatibility helpers for guitar instrument addons. */
public final class GuitarInstruments {
    private GuitarInstruments() {
    }

    /**
     * Returns whether the stack is accepted by the Toolkit's guitar stand,
     * amplifier, and live-audio path.
     */
    public static boolean isGuitar(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && (stack.getItem() instanceof GuitarInstrument || stack.is(ModRegistry.ELECTRIC_GUITAR.get()));
    }
}
