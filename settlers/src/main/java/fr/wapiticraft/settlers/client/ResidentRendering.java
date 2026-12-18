package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.Settlers;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid=Settlers.ID, value=Dist.CLIENT, bus=EventBusSubscriber.Bus.MOD)
public final class ResidentRendering {
    @SubscribeEvent public static void screens(RegisterMenuScreensEvent event) {
        event.register(Settlers.SHOP_SHELF_MENU.get(), ShopShelfScreen::new);
    }

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Settlers.DINING_TOP_DATA.get(), DiningTopRenderer::new);
        event.registerBlockEntityRenderer(Settlers.FAMILY_POSTER_DATA.get(),FamilyPosterRenderer::new);
        event.registerBlockEntityRenderer(Settlers.SHOP_DISPLAY_ENTITY.get(), ShopDisplayRenderer::new);
        event.registerBlockEntityRenderer(Settlers.SHOP_MARKER_ENTITY.get(), ShopMarkerRenderer::new);
        event.registerEntityRenderer(Settlers.RESIDENT.get(), SettlerRenderer::new);
        event.registerEntityRenderer(Settlers.YULE_SINGER.get(), YuleSingerRenderer::new);
    }
}
