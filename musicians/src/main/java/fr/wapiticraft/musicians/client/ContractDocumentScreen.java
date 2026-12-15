package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.ContractDocument;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class ContractDocumentScreen extends Screen {
    private static final int WIDTH = 192;
    private static final int HEIGHT = 234;
    private static final int INK = 0xff372e29;
    private final ContractDocument document;
    private final Screen previous;

    private ContractDocumentScreen(ContractDocument document) {
        super(Component.translatable(ContractDocument.KEY + "title"));
        this.document = document;
        this.previous = Minecraft.getInstance().screen instanceof ContractBureauScreen bureau ? bureau : null;
    }

    public static void open(ContractDocument document) {
        Minecraft.getInstance().setScreen(new ContractDocumentScreen(document));
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(previous);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        float scale = Math.min(1f, Math.min((width - 8f) / WIDTH, (height - 8f) / HEIGHT));
        graphics.pose().pushPose();
        graphics.pose().translate((width - WIDTH * scale) / 2f, (height - HEIGHT * scale) / 2f, 0);
        graphics.pose().scale(scale, scale, 1f);
        graphics.fill(2, 3, WIDTH + 2, HEIGHT + 3, 0x66000000);
        graphics.fill(0, 0, WIDTH, HEIGHT, 0xffbfab87);
        graphics.fill(1, 1, WIDTH - 1, HEIGHT - 1, 0xfffff4d9);
        graphics.drawString(font, title, (WIDTH - font.width(title)) / 2, 20, INK, false);
        graphics.fill(16, 35, WIDTH - 16, 36, 0xffab8150);
        int y = paragraph(graphics, document.edition(), 45);
        y = paragraph(graphics, Component.translatable(ContractDocument.KEY + "terms"), y + 10);
        y = paragraph(graphics, document.date(), y + 10);
        paragraph(graphics, document.status(), y + 6);
        graphics.fill(16, HEIGHT - 32, WIDTH - 16, HEIGHT - 31, 0xffab8150);
        paragraph(graphics, Component.translatable(ContractDocument.KEY + "issuer"), HEIGHT - 24);
        graphics.pose().popPose();
    }

    private int paragraph(GuiGraphics graphics, Component text, int y) {
        for (var line : font.split(text, WIDTH - 32)) {
            graphics.drawString(font, line, 16, y, INK, false);
            y += font.lineHeight + 1;
        }
        return y;
    }
}
