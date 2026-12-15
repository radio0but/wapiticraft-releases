package fr.wapiticraft.tools;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Picker for MIDI and locally recorded WAV assets used by the master arrangement. */
public final class MasterSequencerFileScreen extends Screen {
    private static final int PAGE_SIZE = 8;
    private final Screen parent;
    private final Consumer<Path> onSelect;
    private final List<Path> files;
    private int page;
    private String status = "";
    private boolean busy;

    public MasterSequencerFileScreen(Screen parent, Path midiDirectory, Path audioDirectory,
                                    Consumer<Path> onSelect) {
        this(parent, midiDirectory, List.of(audioDirectory), onSelect);
    }

    public MasterSequencerFileScreen(Screen parent, Path midiDirectory, List<Path> audioDirectories,
                                    Consumer<Path> onSelect) {
        super(Component.translatable("screen.wapiticraft_tools.master_sequencer.import_clip"));
        this.parent = Objects.requireNonNull(parent, "parent");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.files = listFiles(midiDirectory, audioDirectories);
    }

    public void setStatus(String message) {
        status = Objects.requireNonNullElse(message, "");
    }

    public void setBusy(String message) {
        busy = true;
            status = Objects.requireNonNullElse(message, UiText.string("screen.wapiticraft_tools.master_sequencer.importing"));
        rebuildWidgets();
    }

    private static List<Path> listFiles(Path midiDirectory, List<Path> audioDirectories) {
        java.util.ArrayList<Path> files = new java.util.ArrayList<>();
        addFiles(files, midiDirectory, name -> name.endsWith(".mid") || name.endsWith(".midi"));
        audioDirectories.forEach(directory -> addFiles(files, directory, name -> name.endsWith(".wav")));
        return files.stream().distinct()
            .sorted(Comparator.comparing(path -> path.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
            .toList();
    }

    private static void addFiles(List<Path> output, Path directory,
                                 java.util.function.Predicate<String> acceptedExtension) {
        try (Stream<Path> entries = Files.list(directory)) {
            entries.filter(Files::isRegularFile)
                .filter(path -> acceptedExtension.test(path.getFileName().toString().toLowerCase(Locale.ROOT)))
                .map(path -> path.toAbsolutePath().normalize())
                .forEach(output::add);
        } catch (IOException | SecurityException ignored) {
            // Empty/unavailable recording and MIDI folders simply contribute no files.
        }
    }

    @Override
    protected void init() {
        clearWidgets();
        int left = Math.max(12, width / 2 - 150);
        int top = 42;
        if (busy) {
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.cancel_import"),
                    button -> MasterSequencerAudioUploadClient.cancel())
                .bounds(left, Math.max(top, height - 42), 300, 20).build());
            return;
        }
        int start = page * PAGE_SIZE;
        int end = Math.min(files.size(), start + PAGE_SIZE);
        for (int index = start; index < end; index++) {
            Path path = files.get(index);
            String suffix = UiText.string(path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".wav")
                ? "screen.wapiticraft_tools.master_sequencer.audio_prefix" : path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".drm.mid")
                ? "screen.wapiticraft_tools.master_sequencer.drum_prefix" : "screen.wapiticraft_tools.master_sequencer.midi_prefix");
            addRenderableWidget(Button.builder(Component.literal(suffix + path.getFileName()),
                    button -> onSelect.accept(path))
                .bounds(left, top + (index - start) * 24, 300, 20).build());
        }

        int footer = Math.max(top + PAGE_SIZE * 24, height - 36);
        addRenderableWidget(Button.builder(Component.literal("‹"), button -> {
                page = Math.max(0, page - 1);
                rebuildWidgets();
            }).bounds(left, footer, 26, 20).build());
        addRenderableWidget(Button.builder(Component.literal((page + 1) + "/"
                    + Math.max(1, (files.size() + PAGE_SIZE - 1) / PAGE_SIZE)), button -> {})
            .bounds(left + 30, footer, 50, 20).build());
        addRenderableWidget(Button.builder(Component.literal("›"), button -> {
                page = Math.min(Math.max(0, (files.size() - 1) / PAGE_SIZE), page + 1);
                rebuildWidgets();
            }).bounds(left + 84, footer, 26, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.back"), button -> minecraft.setScreen(parent))
            .bounds(left + 116, footer, 90, 20).build());
    }

    @Override
    public void onClose() {
        if (busy) return;
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(0, 0, width, height, 0xEE202820);
        graphics.fill(8, 8, width - 8, height - 8, 0xFF303A30);
        graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.master_sequencer.add_clip"), width / 2, 14, 0xFFFFDC6E);
        graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.master_sequencer.folder_info"), width / 2, 28,
            0xFFB4D2B4);
        if (!status.isEmpty()) graphics.drawCenteredString(font, status, width / 2, height - 14, 0xFFFFFFFF);
        if (files.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.master_sequencer.no_files"), width / 2,
                height / 2, 0xFFFFFFFF);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }
}
