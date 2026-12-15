package fr.wapiticraft.musicians.client;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.List;
import java.util.TreeSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class ShowMediaScreen extends Screen {
    private static final String KEY = "screen.wapiticraft_musicians.contract_bureau.";
    private static final int PAGE_SIZE = 5;
    private final ContractBureauScreen bureau;
    private final List<String> files;
    private int page;

    private ShowMediaScreen(ContractBureauScreen bureau, List<String> files) {
        super(Component.translatable(KEY + "media_list"));
        this.bureau = bureau;
        this.files = files;
    }

    static void open(ContractBureauScreen bureau) {
        var minecraft = Minecraft.getInstance();
        var names = new TreeSet<String>();
        for (String directory : List.of("midi_files", "wav")) {
            try (var files = Files.list(minecraft.gameDirectory.toPath().resolve(directory))) {
                files.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                        .map(path -> path.getFileName().toString())
                        .filter(fr.wapiticraft.musicians.ShowMediaName::valid)
                        .forEach(names::add);
            } catch (java.io.IOException unavailable) {
                // A media directory may not exist yet.
            }
        }
        minecraft.setScreen(new ShowMediaScreen(bureau, List.copyOf(names)));
    }

    @Override protected void init() {
        int x = (width - 240) / 2;
        int y = (height - 162) / 2;
        for (int row = 0; row < PAGE_SIZE; row++) {
            int index = page * PAGE_SIZE + row;
            if (index >= files.size()) break;
            String file = files.get(index);
            addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(file, 220)), button -> {
                onClose();
                bureau.chooseMedia(file);
            }).bounds(x, y + 34 + row * 19, 240, 18).build());
        }
        addRenderableWidget(Button.builder(Component.literal("‹"), button -> page(-1))
                .bounds(x, y + 135, 35, 18).build()).active = page > 0;
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds(x + 72, y + 135, 96, 18).build());
        addRenderableWidget(Button.builder(Component.literal("›"), button -> page(1))
                .bounds(x + 205, y + 135, 35, 18).build()).active = (page + 1) * PAGE_SIZE < files.size();
    }

    private void page(int step) {
        int next = Math.max(0, Math.min(page + step, (files.size() - 1) / PAGE_SIZE));
        if (next != page) {
            page = next;
            rebuildWidgets();
        }
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical != 0) page(vertical > 0 ? -1 : 1);
        return true;
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        int y = (height - 162) / 2;
        graphics.drawCenteredString(font, title, width / 2, y + 5, 0xFFFFFF);
        graphics.drawCenteredString(font, Component.translatable(KEY + "media_server"), width / 2, y + 19, 0xCCCCCC);
        if (files.isEmpty()) graphics.drawCenteredString(font, Component.translatable(KEY + "media_empty"),
                width / 2, y + 62, 0xFFFFFF);
    }

    @Override public void onClose() { Minecraft.getInstance().setScreen(bureau); }

    @Override public boolean isPauseScreen() { return false; }
}
