package fr.wapiticraft.tools;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Small in-game picker for MIDI files already present in the instance's midi_files folder. */
public final class PianoRollFileScreen extends Screen {
    private static final int PAGE_SIZE = 8;
    private final Screen parent;
    private final Consumer<Path> onSelect;
    private final List<Path> files;
    private int page;

    public PianoRollFileScreen(Screen parent, Path directory, Consumer<Path> onSelect) {
        super(Component.translatable("screen.wapiticraft_tools.file_picker.open_midi"));
        this.parent = Objects.requireNonNull(parent, "parent");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.files = listMidiFiles(Objects.requireNonNull(directory, "directory"));
    }

    private static List<Path> listMidiFiles(Path directory) {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.filter(Files::isRegularFile)
                .filter(path -> {
                    String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                    return name.endsWith(".mid") || name.endsWith(".midi");
                })
                .sorted((left, right) -> left.getFileName().toString().compareToIgnoreCase(right.getFileName().toString()))
                .toList();
        } catch (IOException | SecurityException ignored) {
            return List.of();
        }
    }

    @Override
    protected void init() {
        clearWidgets();
        int left = Math.max(12, width / 2 - 150);
        int top = 38;
        int start = page * PAGE_SIZE;
        int end = Math.min(files.size(), start + PAGE_SIZE);
        for (int index = start; index < end; index++) {
            Path path = files.get(index);
            addRenderableWidget(Button.builder(Component.literal(path.getFileName().toString()),
                    button -> onSelect.accept(path))
                .bounds(left, top + (index - start) * 24, 300, 20).build());
        }

        int footer = Math.max(top + PAGE_SIZE * 24, height - 36);
        addRenderableWidget(Button.builder(Component.literal("‹"), button -> {
                page = Math.max(0, page - 1);
                rebuildWidgets();
            }).bounds(left, footer, 26, 20).build());
        addRenderableWidget(Button.builder(Component.literal((page + 1) + "/" + Math.max(1, (files.size() + PAGE_SIZE - 1) / PAGE_SIZE)),
                button -> {})
            .bounds(left + 30, footer, 50, 20).build());
        addRenderableWidget(Button.builder(Component.literal("›"), button -> {
                page = Math.min(Math.max(0, (files.size() - 1) / PAGE_SIZE), page + 1);
                rebuildWidgets();
            }).bounds(left + 84, footer, 26, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.back"), button -> minecraft.setScreen(parent))
            .bounds(left + 116, footer, 90, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(0, 0, width, height, 0xEE202820);
        graphics.fill(8, 8, width - 8, height - 8, 0xFF303A30);
        graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.file_picker.open_midi"), width / 2, 14, 0xFFFFDC6E);
        if (files.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.file_picker.no_midi_files"), width / 2, height / 2, 0xFFFFFFFF);
        }
        graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.file_picker.folder_midi"), width / 2, 27, 0xFFB4D2B4);
        super.render(graphics, mouseX, mouseY, partialTick);
    }
}
