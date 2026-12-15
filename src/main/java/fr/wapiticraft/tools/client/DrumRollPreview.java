package fr.wapiticraft.tools.client;

import net.createmod.ponder.api.element.PonderOverlayElement;
import net.createmod.ponder.foundation.PonderScene;
import net.createmod.ponder.foundation.element.PonderElementBase;
import net.createmod.ponder.foundation.ui.PonderUI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

final class DrumRollPreview extends PonderElementBase implements PonderOverlayElement {
    private static final int[] LANES = {0, 2, 1, 2, 0, 2, 1, 2};
    private static final String[] INSTRUMENTS = {"kick", "snare", "closed_hihat"};
    private static final int STEP_TICKS = 6;
    private static final int PROGRAM_TICKS = 64;
    private int start;

    void open(PonderScene scene) {
        start = scene.getCurrentTime();
        setVisible(true);
        scene.addElement(this);
    }

    @Override
    public void render(PonderScene scene, PonderUI ui, GuiGraphics graphics, float partialTick) {
        int elapsed = Math.max(0, scene.getCurrentTime() - start);
        var font = Minecraft.getInstance().font;
        int width = 196;
        int x = (graphics.guiWidth() - width) / 2;
        int y = graphics.guiHeight() - 120;
        int gridX = x + 93;
        int gridY = y + 24;
        graphics.fill(x, y, x + width, y + 82, 0xff191c24);
        graphics.fill(x, y, x + width, y + 2, 0xff8bcfbb);
        graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.drum_roll.title"),
            x + width / 2, y + 8, 0xfff6f4eb);

        boolean playing = elapsed >= PROGRAM_TICKS;
        int playhead = playing ? (elapsed - PROGRAM_TICKS) / STEP_TICKS % LANES.length : -1;
        for (int row = 0; row < INSTRUMENTS.length; row++) {
            graphics.drawString(font, Component.translatable("screen.wapiticraft_tools.drum_roll.instrument."
                + INSTRUMENTS[row]), x + 8, gridY + 2 + row * 12, 0xffd4d7de);
            for (int step = 0; step < LANES.length; step++) {
                int left = gridX + step * 12;
                int top = gridY + row * 12;
                boolean hit = LANES[step] == row && elapsed >= step * STEP_TICKS;
                int color = hit ? 0xff62aa96 : 0xff303544;
                if (step == playhead) color = hit ? 0xfff5c978 : 0xff605441;
                graphics.fill(left, top, left + 10, top + 10, color);
                if (!playing && step == Math.min(elapsed / STEP_TICKS, LANES.length - 1) && hit) {
                    graphics.renderOutline(left, top, 10, 10, 0xfff5c978);
                }
            }
        }

        graphics.fill(x + 76, y + 64, x + 120, y + 78, playing ? 0xff4e7d6b : 0xff373c49);
        graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.common.play"),
            x + width / 2, y + 67, 0xffffffff);
    }
}
