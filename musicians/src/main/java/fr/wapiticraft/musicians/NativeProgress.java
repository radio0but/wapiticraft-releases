package fr.wapiticraft.musicians;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Bridges only confirmed gameplay events to vanilla player advancements. */
final class NativeProgress {
    private NativeProgress() {}

    static void award(ServerPlayer player, String path) {
        if (player == null || player instanceof FakePlayer || player.isSpectator()) return;
        var holder = player.serverLevel().getServer().getAdvancements()
            .get(ResourceLocation.fromNamespaceAndPath("wapiticraft_musicians", path));
        if (holder != null) player.getAdvancements().award(holder, "done");
    }

    static boolean done(ServerPlayer player, String path) {
        var holder = player.serverLevel().getServer().getAdvancements()
            .get(ResourceLocation.fromNamespaceAndPath("wapiticraft_musicians", path));
        return holder != null && player.getAdvancements().getOrStartProgress(holder).isDone();
    }
}
