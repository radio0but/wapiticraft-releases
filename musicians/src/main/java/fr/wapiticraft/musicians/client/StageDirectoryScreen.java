package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.ContractBureauNetwork;
import fr.wapiticraft.musicians.StageDirectory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class StageDirectoryScreen extends Screen {
    private static final int PAGE_SIZE = 5;
    private final StageDirectory.View view;
    private final ContractBureauScreen bureau;
    private int page;
    private EditBox name;

    private StageDirectoryScreen(StageDirectory.View view, ContractBureauScreen bureau) {
        super(Component.translatable(StageDirectory.KEY + (view.choosing() ? "choose" : "title")));
        this.view = view;
        this.bureau = bureau;
    }

    public static void open(StageDirectory.View view) {
        var minecraft = Minecraft.getInstance();
        var bureau = minecraft.screen instanceof ContractBureauScreen current ? current : null;
        if (view.choosing() && bureau == null) return;
        minecraft.setScreen(new StageDirectoryScreen(view, bureau));
    }

    @Override protected void init() {
        int x = (width - 240) / 2;
        int y = (height - 174) / 2;
        if (!view.choosing()) {
            name = addRenderableWidget(new EditBox(font, x, y + 22, 152, 18,
                    Component.translatable(StageDirectory.KEY + "name")));
            name.setMaxLength(40);
            name.setValue(view.name());
            name.setHint(Component.translatable(StageDirectory.KEY + "name"));
            addRenderableWidget(Button.builder(Component.translatable("gui.done"), button ->
                    PacketDistributor.sendToServer(new ContractBureauNetwork.Request(
                            ContractBureauNetwork.Action.NAME_STAGE, view.pos(), 0, 0, 0, 0,
                            0, null, "", name.getValue())))
                    .bounds(x + 156, y + 22, 84, 18).build());
        }
        for (int row = 0; view.choosing() && row < PAGE_SIZE; row++) {
            int index = page * PAGE_SIZE + row;
            if (index >= view.rows().size()) break;
            var entry = view.rows().get(index);
            var label = Component.literal(font.plainSubstrByWidth(entry.text().getString(), 220));
            addRenderableWidget(Button.builder(label, button -> {
                onClose();
                bureau.linkNamedStage(entry.pos());
            }).bounds(x, y + 44 + row * 19, 240, 18).build());
        }
        addRenderableWidget(Button.builder(Component.literal("‹"), button -> turn(-1))
                .bounds(x, y + 145, 35, 18).build()).active = page > 0;
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds(x + 72, y + 145, 96, 18).build());
        addRenderableWidget(Button.builder(Component.literal("›"), button -> turn(1))
                .bounds(x + 205, y + 145, 35, 18).build()).active = (page + 1) * PAGE_SIZE < view.rows().size();
    }

    private void turn(int step) {
        int next = Math.max(0, Math.min(page + step, (view.rows().size() - 1) / PAGE_SIZE));
        if (next != page) {
            page = next;
            rebuildWidgets();
        }
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical != 0) turn(vertical > 0 ? -1 : 1);
        return true;
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        int y = (height - 174) / 2;
        graphics.drawCenteredString(font, title, width / 2, y + 4, 0xFFFFFF);
        if (view.choosing() && view.rows().isEmpty())
            graphics.drawCenteredString(font, Component.translatable(StageDirectory.KEY + "none"),
                    width / 2, y + 65, 0xFFFFFF);
        if (!view.choosing()) {
            for (int row = 0; row < PAGE_SIZE; row++) {
                int index = page * PAGE_SIZE + row;
                if (index >= view.rows().size()) break;
                graphics.drawString(font, view.rows().get(index).text(), (width - 240) / 2, y + 50 + row * 17,
                        0xFFFFFF);
            }
        }
    }

    @Override public void onClose() { Minecraft.getInstance().setScreen(bureau); }

    @Override public boolean isPauseScreen() { return false; }
}
