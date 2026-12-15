package fr.wapiticraft.tools;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.file.Path;

/** Client-side bridge between the server-owned rug pattern and the reusable Drum Roll editor. */
public final class DrumMatClientBridge {
    private DrumMatClientBridge() {}

    public static void open(DrumMatStatePayload state) {
        Minecraft minecraft = Minecraft.getInstance();
        Screen parent = minecraft.screen;
        DrumRollScreen[] current = new DrumRollScreen[1];
        DrumRollScreen screen = new DrumRollScreen(parent, state.pattern(),
            new DrumRollScreen.Callbacks(
                (sequence, loop) -> send(current[0], state.target(), DrumMatControlPayload.Action.PLAY, loop),
                (sequence, loop) -> send(current[0], state.target(), DrumMatControlPayload.Action.UPDATE_PLAYBACK, loop),
                () -> send(current[0], state.target(), DrumMatControlPayload.Action.STOP, false),
                (name, document) -> export(current[0], name, document),
                editor -> ClientSoundKit.openDrumMidiPicker(editor),
                document -> send(state.target(), DrumMatControlPayload.Action.SET_PATTERN, false, document),
                () -> { /* The server keeps world playback running after the editor closes. */ }
            ));
        current[0] = screen;
        screen.setAvailableDrums(state.drumIndices());
        screen.setWorldPlaybackState(state.playing(), state.loop(), state.tickPosition());
        screen.setStatus(UiText.string(state.playing()
            ? "screen.wapiticraft_tools.drum_roll.status.world_playback"
            : "screen.wapiticraft_tools.drum_roll.status.pattern_saved"));
        minecraft.setScreen(screen);
    }

    private static void send(DrumRollScreen screen, StudioTarget target, DrumMatControlPayload.Action action,
                             boolean loop) {
        if (screen == null) return;
        send(target, action, loop, screen.document());
    }

    private static void send(StudioTarget target, DrumMatControlPayload.Action action, boolean loop,
                             DrumRollDocument pattern) {
        DrumMatControlPayload payload = action == DrumMatControlPayload.Action.STOP
            ? new DrumMatControlPayload(target, action, false, 120, 1, java.util.List.of())
            : DrumMatControlPayload.forPattern(target, action, loop, pattern);
        PacketDistributor.sendToServer(payload);
    }

    private static void export(DrumRollScreen screen, String requestedName, DrumRollDocument document) {
        if (screen == null) return;
        String baseName = requestedName == null ? "" : requestedName.trim();
        baseName = baseName.replaceFirst("(?i)\\.drm\\.mid$", "")
            .replaceFirst("(?i)\\.(mid|midi)$", "")
            .replaceAll("[^\\p{L}\\p{N} _.-]", "_")
            .replaceAll("^\\.+", "").trim();
        if (baseName.isEmpty()) baseName = "batterie";
        Path directory = Minecraft.getInstance().gameDirectory.toPath().resolve("midi_files")
            .toAbsolutePath().normalize();
        Path destination = directory.resolve(baseName + ".drm.mid").normalize();
        if (!directory.equals(destination.getParent())) {
            screen.setStatus(UiText.string("screen.wapiticraft_tools.common.invalid_filename"));
            return;
        }
        try {
            DrumRollMidi.write(document, destination);
            screen.setStatus(UiText.string("screen.wapiticraft_tools.drum_roll.status.pattern_exported", destination.getFileName().toString()));
        } catch (IOException | javax.sound.midi.InvalidMidiDataException | RuntimeException exception) {
            screen.setStatus(UiText.string("screen.wapiticraft_tools.drum_roll.status.export_failed", exception.getMessage()));
            WapiticraftTools.LOGGER.error("Échec de l’export du pattern du tapis vers {}", destination, exception);
        }
    }

}
