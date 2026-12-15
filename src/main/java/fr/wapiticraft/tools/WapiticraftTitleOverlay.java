package fr.wapiticraft.tools;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.lang.reflect.Field;

/** Adds Wapiticraft branding to the Minecraft home screen. */
final class WapiticraftTitleOverlay {
    private static final ResourceLocation LOGO = ResourceLocation.fromNamespaceAndPath(
        WapiticraftTools.MOD_ID, "textures/item/wapiticraft_tab_icon.png");

    private WapiticraftTitleOverlay() {}

    static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof TitleScreen title)) return;
        // Always use the Wapiticraft splash instead of Minecraft's random one.
        try {
            Field splashField = TitleScreen.class.getDeclaredField("splash");
            splashField.setAccessible(true);
            Object renderer = splashField.get(title);
            if (renderer != null) {
                var constructor = renderer.getClass().getDeclaredConstructor(String.class);
                constructor.setAccessible(true);
                splashField.set(title, constructor.newInstance("woop woop"));
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Branding is cosmetic; keep the title screen usable if mappings change.
        }
    }

    static void render(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof TitleScreen)) return;

        GuiGraphics graphics = event.getGuiGraphics();
        int x = 10;
        int y = 10;
        int size = 28;
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(size / 64.0F, size / 64.0F, 1.0F);
        graphics.blit(LOGO, 0, 0, 0.0F, 0.0F, 64, 64, 64, 64);
        graphics.pose().popPose();
        graphics.drawString(Minecraft.getInstance().font, Component.literal("WAPITICRAFT"),
            x + size + 5, y + 10, 0xFFFFD36A, true);

    }
}
