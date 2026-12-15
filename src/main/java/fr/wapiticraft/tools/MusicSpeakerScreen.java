package fr.wapiticraft.tools;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Local file chooser and transport controls for a world MIDI speaker. */
public final class MusicSpeakerScreen extends Screen {
    private static final Map<StudioTarget, Integer> VOLUME_BY_SPEAKER = new HashMap<>();
    private final BlockPos speaker;
    private final StudioTarget target;
    private int volumePercent;
    private Button volumeButton;

    public MusicSpeakerScreen(BlockPos speaker) {
        this(StudioTarget.world(speaker));
    }

    public MusicSpeakerScreen(StudioTarget target) {
        super(Component.translatable("screen.wapiticraft_tools.music_speaker"));
        this.target = target;
        this.speaker = target.position();
        this.volumePercent = VOLUME_BY_SPEAKER.getOrDefault(target, 100);
    }

    @Override
    protected void init() {
        int center = width / 2;
        int buttonWidth = Math.min(260, width - 32);
        int left = center - buttonWidth / 2;
        int y = height / 2 - 18;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.music_speaker.choose_midi"), button -> openMidiPicker())
            .bounds(left, y, buttonWidth, 20).build());
        int volumeWidth = Math.min(72, (width - 48) / 3);
        int volumeLeft = center - (volumeWidth * 3 + 8) / 2;
        addRenderableWidget(Button.builder(Component.literal("−"), button -> adjustVolume(-10))
            .bounds(volumeLeft, y + 28, volumeWidth, 20).build());
        volumeButton = Button.builder(volumeLabel(), button -> {})
            .bounds(volumeLeft + volumeWidth + 4, y + 28, volumeWidth + 8, 20).build();
        addRenderableWidget(volumeButton);
        addRenderableWidget(Button.builder(Component.literal("+"), button -> adjustVolume(10))
            .bounds(volumeLeft + volumeWidth * 2 + 12, y + 28, volumeWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.stop_playback"), button -> stopPlayback())
            .bounds(left, y + 56, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.close"), button -> onClose())
            .bounds(left, y + 82, buttonWidth, 20).build());
    }

    private Component volumeLabel() {
        return Component.translatable("screen.wapiticraft_tools.music_speaker.volume", volumePercent);
    }

    private void adjustVolume(int amount) {
        volumePercent = Math.max(0, Math.min(100, volumePercent + amount));
        VOLUME_BY_SPEAKER.put(target, volumePercent);
        if (volumeButton != null) volumeButton.setMessage(volumeLabel());
        PacketDistributor.sendToServer(new MusicSpeakerPayload(target, false, true,
            volumePercent / 100.0F, new byte[0]));
    }

    private void openMidiPicker() {
        Minecraft minecraft = Minecraft.getInstance();
        Path directory = minecraft.gameDirectory.toPath().resolve("midi_files").toAbsolutePath().normalize();
        minecraft.setScreen(new PianoRollFileScreen(this, directory, this::upload));
    }

    private void upload(Path file) {
        Minecraft minecraft = Minecraft.getInstance();
        try {
            long size = Files.size(file);
            if (size <= 0 || size > MusicSpeakerPayload.MAX_MIDI_BYTES) {
                minecraft.gui.setOverlayMessage(Component.translatable("message.wapiticraft_tools.midi_size_invalid"), false);
                minecraft.setScreen(this);
                return;
            }
            byte[] midi = Files.readAllBytes(file);
            CustomPacketPayload payload = new MusicSpeakerPayload(target, false, false, volumePercent / 100.0F, midi);
            PacketDistributor.sendToServer(payload);
            minecraft.setScreen(this);
        } catch (IOException | RuntimeException exception) {
            minecraft.gui.setOverlayMessage(Component.translatable("message.wapiticraft_tools.midi_read_failed", exception.getMessage()), false);
            WapiticraftTools.LOGGER.error("Échec de l’envoi du MIDI vers le haut-parleur depuis {}", file, exception);
            minecraft.setScreen(this);
        }
    }

    private void stopPlayback() {
        PacketDistributor.sendToServer(new MusicSpeakerPayload(target, true, false, volumePercent / 100.0F, new byte[0]));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        super.render(graphics, mouseX, mouseY, partialTick);
    }
}
