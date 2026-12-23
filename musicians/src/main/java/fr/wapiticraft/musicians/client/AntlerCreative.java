package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.MusicianRegistry;
import fr.wapiticraft.musicians.mixin.CreativeTabCacheAccessor;
import fr.wapiticraft.musicians.mixin.ClientProgressAccessor;
import fr.wapiticraft.tools.ModRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

public final class AntlerCreative {
    public static final ResourceLocation SUCCESS = ResourceLocation.parse("wapiticraft_musicians:secret_encore");
    private AntlerCreative() {}
    public static void addUnlockedItem(BuildCreativeModeTabContentsEvent event) {
        if (event.getTab() != ModRegistry.WAPITICRAFT_TAB.get()) return;
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) return;
        var advancements = connection.getAdvancements();
        var holder = advancements.get(SUCCESS);
        var progress = holder == null ? null : ((ClientProgressAccessor) advancements).wapiti$progress().get(holder);
        if (progress != null && progress.isDone()) event.accept(MusicianRegistry.ANTLER_BEANIE.get());
    }
    public static void refresh() { CreativeTabCacheAccessor.wapiti$setParameters(null); }
}
