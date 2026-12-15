package fr.wapiticraft.tools;

import net.minecraft.network.chat.Component;

/** Small bridge for dynamic status fields that are stored as strings by the existing screens. */
final class UiText {
    private UiText() {}
    static String string(String key, Object... arguments) {
        return Component.translatable(key, arguments).getString();
    }
}
