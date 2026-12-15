package fr.wapiticraft.tools;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Microphone recording and local playback; recording survives closing the screen. */
public final class MicrophoneLooperScreen extends Screen {
    private final Screen parent;
    private final StudioTarget microphone;
    private final boolean worldOutput;
    private EditBox name;
    private String status = UiText.string("screen.wapiticraft_tools.microphone.status.ready");
    private String fileName = "enregistrement";

    public MicrophoneLooperScreen(Screen parent, StudioTarget microphone, boolean worldOutput) {
        super(Component.translatable("screen.wapiticraft_tools.microphone.title"));
        this.parent = parent;
        this.microphone = microphone;
        this.worldOutput = worldOutput;
        if (worldOutput) status = UiText.string("screen.wapiticraft_tools.microphone.status.world_output");
    }

    private void status(String value) { status = value; }

    @Override protected void init() {
        int left = Math.max(10, width / 2 - 150), w = Math.min(300, width - 20), top = Math.max(36, height / 2 - 85);
        name = new EditBox(font, left, top, w, 20, Component.translatable("screen.wapiticraft_tools.microphone.wav_name"));
        name.setMaxLength(64); name.setValue(fileName); name.setResponder(value -> fileName = value);
        addRenderableWidget(name);
        int half = (w - 4) / 2;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.microphone.record"), b -> MicrophoneLooper.startRecording(name.getValue(), this::status)).bounds(left, top + 25, half, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.microphone.stop_recording"), b -> { MicrophoneLooper.stopRecording(); status(UiText.string("screen.wapiticraft_tools.microphone.finalizing")); }).bounds(left + half + 4, top + 25, half, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.play"), b -> MicrophoneLooper.play(this::status)).bounds(left, top + 50, half, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.stop_playback"), b -> { MicrophoneLooper.stopPlayback(); status(UiText.string("screen.wapiticraft_tools.microphone.status.stopped")); }).bounds(left + half + 4, top + 50, half, 20).build());
        addRenderableWidget(Button.builder(Component.translatable(MicrophoneLooper.loopEnabled() ? "screen.wapiticraft_tools.common.loop_on" : "screen.wapiticraft_tools.common.loop_off"), b -> {
            MicrophoneLooper.setLoop(!MicrophoneLooper.loopEnabled()); b.setMessage(Component.translatable(MicrophoneLooper.loopEnabled() ? "screen.wapiticraft_tools.common.loop_on" : "screen.wapiticraft_tools.common.loop_off"));
        }).bounds(left, top + 75, half, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.microphone.open_wav"), b -> minecraft.setScreen(new Picker(this))).bounds(left + half + 4, top + 75, half, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.close"), b -> onClose()).bounds(left, top + 100, w, 20).build());
    }

    @Override public void onClose() {
        MicrophoneLooper.stopPlayback();
        if (worldOutput && microphone != null) GuitarAudioClient.setMicrophoneStream(microphone, false);
        minecraft.setScreen(parent);
    }
    @Override public void render(GuiGraphics graphics, int x, int y, float partial) {
        renderBackground(graphics, x, y, partial);
        graphics.fill(0, 0, width, height, 0xDD202820);
        graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.microphone.title"), width / 2, 12, 0xFFFFDC6E);
        graphics.drawCenteredString(font, Component.translatable(MicrophoneLooper.isRecording() ? "screen.wapiticraft_tools.microphone.recording" : "screen.wapiticraft_tools.microphone.folder"), width / 2, 25, 0xFFB4D2B4);
        super.render(graphics, x, y, partial);
        graphics.drawCenteredString(font, status, width / 2, height - 18, 0xFFFFFFFF);
    }

    private static final class Picker extends Screen {
        private final MicrophoneLooperScreen parent;
        private List<Path> files = List.of();
        private int page;
        Picker(MicrophoneLooperScreen parent) { super(Component.translatable("screen.wapiticraft_tools.microphone.open_wav")); this.parent = parent; }
        @Override protected void init() {
            try {
                Files.createDirectories(MicrophoneLooper.wavDirectory());
                try (var entries = Files.list(MicrophoneLooper.wavDirectory())) {
                    files = entries.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".wav"))
                        .sorted(Comparator.comparing(p -> p.getFileName().toString(), String.CASE_INSENSITIVE_ORDER)).toList();
                }
            } catch (Exception error) { parent.status("Dossier WAV inaccessible : " + error.getMessage()); }
            int left = Math.max(10, width / 2 - 150), w = Math.min(300, width - 20);
            int count = Math.max(1, Math.min(6, (height - 80) / 24));
            int maxPage = Math.max(0, (files.size() - 1) / count); page = Math.min(page, maxPage);
            int start = page * count;
            for (int i = start; i < Math.min(files.size(), start + count); i++) {
                Path file = files.get(i);
                addRenderableWidget(Button.builder(Component.literal(file.getFileName().toString()), b -> {
                    MicrophoneLooper.select(file, parent::status); minecraft.setScreen(parent);
                }).bounds(left, 34 + (i - start) * 24, w, 20).build());
            }
            int y = height - 30;
            addRenderableWidget(Button.builder(Component.literal("‹"), b -> { page = Math.max(0, page - 1); rebuildWidgets(); }).bounds(left, y, 40, 20).build());
            addRenderableWidget(Button.builder(Component.literal((page + 1) + "/" + (maxPage + 1)), b -> {}).bounds(left + 44, y, 48, 20).build());
            addRenderableWidget(Button.builder(Component.literal("›"), b -> { page = Math.min(maxPage, page + 1); rebuildWidgets(); }).bounds(left + 96, y, 40, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.back"), b -> onClose()).bounds(left + 140, y, Math.max(40, w - 140), 20).build());
        }
        @Override public void onClose() { minecraft.setScreen(parent); }
        @Override public void render(GuiGraphics graphics, int x, int y, float partial) {
            renderBackground(graphics, x, y, partial); graphics.fill(0, 0, width, height, 0xEE202820);
            graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.microphone.open_wav"), width / 2, 12, 0xFFFFDC6E);
            if (files.isEmpty()) graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.microphone.no_wav_files"), width / 2, height / 2, 0xFFFFFFFF);
            super.render(graphics, x, y, partial);
        }
    }
}
