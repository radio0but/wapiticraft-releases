package fr.wapiticraft.tools;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * Client-side piano-roll editor UI. Playback and MIDI writing are supplied by callbacks.
 */
public final class PianoRollScreen extends Screen {
    private static final int TICKS_PER_BEAT = 480;
    private static final int MIN_PITCH = 36;
    private static final int MAX_PITCH = 83;
    private static final int KEY_WIDTH = 30;
    private static final int ROW_HEIGHT = 8;
    private int gridTop = 80;
    private static final int GRID_BOTTOM_MARGIN = 86;
    private static final int BEAT_WIDTH = 26;
    private static final int[] SNAP_TICKS = {120, 240, 480, 960};
    private static final String[] SNAP_LABELS = {"1/16", "1/8", "1/4", "1/2"};

    private final Screen parent;
    private final PianoRollCallbacks callbacks;
    private List<PianoRollDocument.Note> notes = new ArrayList<>();
    private final List<PianoRollDocument.Track> tracks = new ArrayList<>();
    private final int tempoBpm;
    private final int initialTempoMicrosPerQuarter;
    private int bars;
    private int snapIndex = 1;
    private int scrollBeat;
    private int scrollPitch;
    private int selectedNote = -1;
    private int selectedTrack;
    private int activeNote = -1;
    private int dragMode;
    private int dragOriginTick;
    private int dragOriginPitch;
    private int dragOriginalStart;
    private int dragOriginalDuration;
    private int dragOriginalPitch;
    private boolean playing;
    private boolean loopEnabled;
    private String status = UiText.string("screen.wapiticraft_tools.piano_roll.status.ready");
    private EditBox fileNameBox;
    private EditBox tempoBox;
    private EditBox barsBox;
    private Button snapButton;
    private Button playButton;
    private Button stopButton;
    private Button loopButton;
    private Button trackLabelButton;
    private Button instrumentLabelButton;
    private Button programLabelButton;

    public PianoRollScreen(Screen parent, PianoRollDocument initialDocument, String initialFileName,
                           PianoRollCallbacks callbacks) {
        super(Component.translatable("screen.wapiticraft_tools.piano_roll.title"));
        this.parent = parent;
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.tempoBpm = clamp(initialDocument.tempoBpm(), PianoRollDocument.MIN_TEMPO_BPM,
            PianoRollDocument.MAX_TEMPO_BPM);
        this.initialTempoMicrosPerQuarter = initialDocument.tempoMicrosPerQuarter();
        this.bars = clamp(initialDocument.bars(), 1, PianoRollDocument.MAX_BARS);
        this.tracks.addAll(initialDocument.tracks());
        this.notes.addAll(this.tracks.get(0).notes());
        trimNotesToBars(this.bars);
        this.initialFileName = initialFileName == null ? "composition" : initialFileName;
    }

    private final String initialFileName;

    @Override
    protected void init() {
        clearWidgets();
        int top = 24;

        int controlX = width >= 380 ? Math.max(8, (width - 366) / 2) : Math.max(12, (width - 286) / 2);
        addRenderableWidget(Button.builder(Component.literal("−"), button -> adjustTempo(-5))
            .bounds(controlX, top, 18, 20).build());
        tempoBox = addRenderableWidget(new EditBox(font, controlX + 20, top + 1, 38, 18, Component.translatable("screen.wapiticraft_tools.common.tempo")));
        tempoBox.setValue(Integer.toString(tempoBpm));
        tempoBox.setMaxLength(3);
        tempoBox.setFilter(value -> value.isEmpty() || value.chars().allMatch(Character::isDigit));
        addRenderableWidget(Button.builder(Component.literal("+"), button -> adjustTempo(5))
            .bounds(controlX + 60, top, 18, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.measures_minus"), button -> adjustBars(-1))
            .bounds(controlX + 82, top, 54, 20).build());
        barsBox = addRenderableWidget(new EditBox(font, controlX + 138, top + 1, 28, 18, Component.translatable("screen.wapiticraft_tools.common.measures")));
        barsBox.setValue(Integer.toString(bars));
        barsBox.setMaxLength(4);
        barsBox.setFilter(value -> value.isEmpty() || value.chars().allMatch(Character::isDigit));
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.measures_plus"), button -> adjustBars(1))
            .bounds(controlX + 168, top, 54, 20).build());
        snapButton = addRenderableWidget(Button.builder(snapLabel(), button -> cycleSnap())
            .bounds(controlX + 224, top, 62, 20).build());
        if (width >= 380) addLoopButton(controlX + 290, top);

        int trackY = top + 23;
        if (width >= 600) {
            gridTop = 80;
            int x = Math.max(8, (width - 576) / 2);
            x = addTrackNavigation(x, trackY);
            x += 8;
            x = addRegisterControls(x, trackY);
            x += 8;
            x = addProgramControls(x, trackY);
            x += 8;
            addAddTrackButton(x, trackY);
        } else if (width >= 320) {
            gridTop = width >= 380 ? 96 : 117;
            int navigationAndRegisterX = Math.max(8, (width - 304) / 2);
            int x = addTrackNavigation(navigationAndRegisterX, trackY) + 8;
            addRegisterControls(x, trackY);

            int programAndAddX = Math.max(8, (width - 264) / 2);
            x = addProgramControls(programAndAddX, trackY + 21) + 8;
            addAddTrackButton(x, trackY + 21);
            if (width < 380) addLoopButton(Math.max(8, (width - 82) / 2), trackY + 42);
        } else {
            gridTop = 138;
            int navigationX = Math.max(8, (width - 130) / 2);
            addTrackNavigation(navigationX, trackY);
            int registerX = Math.max(8, (width - 166) / 2);
            addRegisterControls(registerX, trackY + 21);
            int programAndAddX = Math.max(8, (width - 264) / 2);
            int programX = addProgramControls(programAndAddX, trackY + 42) + 8;
            addAddTrackButton(programX, trackY + 42);
            addLoopButton(Math.max(8, (width - 82) / 2), trackY + 63);
        }

        int nameY = height - 64;
        fileNameBox = addRenderableWidget(new EditBox(font, 12, nameY, Math.max(80, width - 24), 20,
            Component.translatable("screen.wapiticraft_tools.common.midi_name")));
        fileNameBox.setMaxLength(64);
        fileNameBox.setValue(initialFileName);
        fileNameBox.setFilter(value -> value.matches("[\\p{L}\\p{N} _.-]*"));

        int bottomY = height - 40;
        int gap = width < 360 ? 3 : 4;
        int playWidth = width < 360 ? 54 : 62;
        int stopWidth = width < 360 ? 42 : 50;
        int exportWidth = width < 360 ? 76 : 88;
        int openWidth = width < 360 ? 72 : 74;
        int closeWidth = width < 360 ? 48 : 58;
        int actionWidth = playWidth + gap + stopWidth + gap + exportWidth + gap + openWidth + gap + closeWidth;
        int actionX = Math.max(4, (width - actionWidth) / 2);
        playButton = addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.play"), button -> play())
            .bounds(actionX, bottomY, playWidth, 20).build());
        stopButton = addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.stop"), button -> stop())
            .bounds(actionX + playWidth + gap, bottomY, stopWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.piano_roll.export_midi"), button -> export())
            .bounds(actionX + playWidth + gap + stopWidth + gap, bottomY, exportWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.piano_roll.open_midi"), button -> {
                if (playing) stop();
                callbacks.onOpen().run();
            })
            .bounds(actionX + playWidth + gap + stopWidth + gap + exportWidth + gap, bottomY, openWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.close"), button -> onClose())
            .bounds(actionX + playWidth + gap + stopWidth + gap + exportWidth + gap + openWidth + gap, bottomY,
                closeWidth, 20).build());
        refreshPlaybackButtons();
    }

    private int addTrackNavigation(int x, int y) {
        addRenderableWidget(Button.builder(Component.literal("‹"), button -> selectTrack(selectedTrack - 1))
            .bounds(x, y, 18, 18).build());
        x += 21;
        trackLabelButton = addRenderableWidget(Button.builder(trackLabel(), button -> selectTrack(selectedTrack + 1))
            .bounds(x, y, 88, 18).build());
        x += 91;
        addRenderableWidget(Button.builder(Component.literal("›"), button -> selectTrack(selectedTrack + 1))
            .bounds(x, y, 18, 18).build());
        return x + 18;
    }

    private int addRegisterControls(int x, int y) {
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.piano_roll.register_minus"), button -> rotateInstrument(-1))
            .bounds(x, y, 32, 18).build());
        x += 35;
        instrumentLabelButton = addRenderableWidget(Button.builder(instrumentLabel(), button -> rotateInstrument(1))
            .bounds(x, y, 96, 18).build());
        x += 99;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.piano_roll.register_plus"), button -> rotateInstrument(1))
            .bounds(x, y, 32, 18).build());
        return x + 32;
    }

    private int addProgramControls(int x, int y) {
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.piano_roll.program_minus"), button -> rotateProgram(-1))
            .bounds(x, y, 32, 18).build());
        x += 35;
        programLabelButton = addRenderableWidget(Button.builder(programLabel(), button -> rotateProgram(1))
            .bounds(x, y, 138, 18).build());
        x += 141;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.piano_roll.program_plus"), button -> rotateProgram(1))
            .bounds(x, y, 32, 18).build());
        return x + 32;
    }

    private void addAddTrackButton(int x, int y) {
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.piano_roll.add_track"), button -> addTrack())
            .bounds(x, y, 48, 18).build());
    }

    private void adjustTempo(int delta) {
        int value = clamp(parse(tempoBox, tempoBpm), PianoRollDocument.MIN_TEMPO_BPM,
            PianoRollDocument.MAX_TEMPO_BPM);
        value = clamp(value + delta, PianoRollDocument.MIN_TEMPO_BPM, PianoRollDocument.MAX_TEMPO_BPM);
        tempoBox.setValue(Integer.toString(value));
        status = UiText.string("screen.wapiticraft_tools.piano_roll.status.tempo", value);
    }

    private void adjustBars(int delta) {
        int value = clamp(parse(barsBox, bars) + delta, 1, PianoRollDocument.MAX_BARS);
        barsBox.setValue(Integer.toString(value));
        bars = value;
        trimNotesToBars(value);
        status = UiText.string("screen.wapiticraft_tools.piano_roll.status.length", value);
    }

    private void cycleSnap() {
        snapIndex = (snapIndex + 1) % SNAP_TICKS.length;
        snapButton.setMessage(snapLabel());
        status = UiText.string("screen.wapiticraft_tools.piano_roll.status.grid", SNAP_LABELS[snapIndex]);
    }

    private void addLoopButton(int x, int y) {
        loopButton = addRenderableWidget(Button.builder(loopLabel(), button -> toggleLoop())
            .bounds(x, y, 76, 20).build());
    }

    private Component loopLabel() {
        return Component.translatable(loopEnabled ? "screen.wapiticraft_tools.common.loop_on" : "screen.wapiticraft_tools.common.loop_off");
    }

    private void toggleLoop() {
        loopEnabled = !loopEnabled;
        loopButton.setMessage(loopLabel());
        if (playing) callbacks.onPlay().accept(document(), loopEnabled);
        status = UiText.string(loopEnabled ? "screen.wapiticraft_tools.piano_roll.status.loop_on" : "screen.wapiticraft_tools.piano_roll.status.loop_off");
    }

    private Component snapLabel() {
        return Component.translatable("screen.wapiticraft_tools.piano_roll.grid", SNAP_LABELS[snapIndex]);
    }

    private int snapTicks() {
        return SNAP_TICKS[snapIndex];
    }

    private void play() {
        commitBars();
        tempoBox.setValue(Integer.toString(currentTempo()));
        callbacks.onPlay().accept(document(), loopEnabled);
        playing = true;
        refreshPlaybackButtons();
        status = UiText.string(loopEnabled ? "screen.wapiticraft_tools.piano_roll.status.playing_loop" : "screen.wapiticraft_tools.piano_roll.status.playing", tracks.size());
    }

    private void stop() {
        if (playing) callbacks.onStop().run();
        playing = false;
        refreshPlaybackButtons();
        status = UiText.string("screen.wapiticraft_tools.piano_roll.status.stopped");
    }

    private void refreshPlaybackButtons() {
        if (playButton != null) playButton.active = !playing;
        if (stopButton != null) stopButton.active = playing;
        if (loopButton != null) loopButton.active = true;
    }

    private void export() {
        String name = fileNameBox.getValue().trim();
        if (name.isEmpty()) {
            status = UiText.string("screen.wapiticraft_tools.piano_roll.status.enter_filename");
            return;
        }
        String lowerName = name.toLowerCase(java.util.Locale.ROOT);
        if (!lowerName.endsWith(".mid") && !lowerName.endsWith(".midi")) {
            name += ".mid";
        }
        commitBars();
        tempoBox.setValue(Integer.toString(currentTempo()));
        callbacks.onExport().accept(name, document());
        status = UiText.string("screen.wapiticraft_tools.piano_roll.status.export_requested", name);
    }

    private int currentTempo() {
        return clamp(parse(tempoBox, tempoBpm), PianoRollDocument.MIN_TEMPO_BPM,
            PianoRollDocument.MAX_TEMPO_BPM);
    }

    private int currentBars() {
        return clamp(parse(barsBox, bars), 1, PianoRollDocument.MAX_BARS);
    }

    private void commitBars() {
        bars = currentBars();
        trimNotesToBars(bars);
        barsBox.setValue(Integer.toString(bars));
    }

    private void trimNotesToBars(int newBars) {
        int endTick = newBars * PianoRollDocument.TICKS_PER_BAR;
        trimNoteList(notes, endTick);
        for (int index = 0; index < tracks.size(); index++) {
            if (index == selectedTrack) continue;
            PianoRollDocument.Track track = tracks.get(index);
            List<PianoRollDocument.Note> otherNotes = new ArrayList<>(track.notes());
            trimNoteList(otherNotes, endTick);
            tracks.set(index, track.withNotes(otherNotes));
        }
    }

    private void trimNoteList(List<PianoRollDocument.Note> target, int endTick) {
        for (int index = target.size() - 1; index >= 0; index--) {
            PianoRollDocument.Note note = target.get(index);
            if (note.startTick() >= endTick) {
                target.remove(index);
                if (target == notes) {
                    if (selectedNote == index) selectedNote = -1;
                    else if (selectedNote > index) selectedNote--;
                }
            } else if (note.startTick() + note.durationTicks() > endTick) {
                target.set(index, new PianoRollDocument.Note(note.pitch(), note.startTick(),
                    endTick - note.startTick(), note.velocity()));
            }
        }
    }

    private void selectTrack(int requestedIndex) {
        if (tracks.isEmpty()) return;
        saveSelectedTrack();
        selectedTrack = Math.floorMod(requestedIndex, tracks.size());
        notes = new ArrayList<>(tracks.get(selectedTrack).notes());
        selectedNote = -1;
        trackLabelButton.setMessage(trackLabel());
        instrumentLabelButton.setMessage(instrumentLabel());
        programLabelButton.setMessage(programLabel());
        status = UiText.string("screen.wapiticraft_tools.piano_roll.status.track_selected", selectedTrack + 1, tracks.get(selectedTrack).name());
    }

    private void saveSelectedTrack() {
        if (selectedTrack >= 0 && selectedTrack < tracks.size()) {
            tracks.set(selectedTrack, tracks.get(selectedTrack).withNotes(List.copyOf(notes)));
        }
    }

    private void addTrack() {
        if (tracks.size() >= PianoRollDocument.MAX_TRACKS) {
            status = UiText.string("screen.wapiticraft_tools.piano_roll.status.max_tracks");
            return;
        }
        saveSelectedTrack();
        boolean[] channels = new boolean[16];
        tracks.forEach(track -> channels[track.channel()] = true);
        int channel = 0;
        while (channel < 16 && channels[channel]) channel++;
        if (channel == 9 && channel < 15) channel++;
        if (channel >= 16) {
            status = UiText.string("screen.wapiticraft_tools.piano_roll.status.no_channel");
            return;
        }
        tracks.add(new PianoRollDocument.Track("Piste " + (tracks.size() + 1), channel, 0,
            SoundOfSteamInstrument.DEFAULT_REGISTER_ID, List.of()));
        selectTrack(tracks.size() - 1);
        status = UiText.string("screen.wapiticraft_tools.piano_roll.status.track_ready");
    }

    private void rotateInstrument(int direction) {
        PianoRollDocument.Track track = tracks.get(selectedTrack);
        SoundOfSteamInstrument.Register current = SoundOfSteamInstrument.findById(track.soundOfSteamInstrument())
            .orElse(SoundOfSteamInstrument.registers().get(0));
        SoundOfSteamInstrument.Register next = SoundOfSteamInstrument.rotate(current, direction);
        tracks.set(selectedTrack, track.withInstrument(next.id(), track.program()));
        instrumentLabelButton.setMessage(instrumentLabel());
        status = UiText.string("screen.wapiticraft_tools.piano_roll.status.register_selected", next.displayName(), track.program() + 1);
    }

    private void rotateProgram(int direction) {
        PianoRollDocument.Track track = tracks.get(selectedTrack);
        int nextProgram = GeneralMidiProgram.rotate(track.program(), direction);
        tracks.set(selectedTrack, track.withInstrument(track.soundOfSteamInstrument(), nextProgram));
        programLabelButton.setMessage(programLabel());
        status = UiText.string("screen.wapiticraft_tools.piano_roll.status.program_selected", track.channel() + 1, GeneralMidiProgram.name(nextProgram));
    }

    private Component trackLabel() {
        return Component.translatable("screen.wapiticraft_tools.piano_roll.track_label",
            tracks.get(selectedTrack).channel() + 1, selectedTrack + 1, tracks.size());
    }

    private Component instrumentLabel() {
        PianoRollDocument.Track track = tracks.get(selectedTrack);
        String name = SoundOfSteamInstrument.findById(track.soundOfSteamInstrument())
            .map(SoundOfSteamInstrument.Register::displayName).orElse("GM " + (track.program() + 1));
        return Component.literal(name);
    }

    private Component programLabel() {
        int program = tracks.get(selectedTrack).program();
        String name = GeneralMidiProgram.name(program);
        if (name.length() > 16) name = name.substring(0, 15) + "…";
        return Component.literal(String.format(java.util.Locale.ROOT, "GM %03d · %s", program + 1, name));
    }

    private static int parse(EditBox box, int fallback) {
        try {
            return Integer.parseInt(box.getValue());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private PianoRollDocument document() {
        saveSelectedTrack();
        int selectedTempo = currentTempo();
        int microsPerQuarter = selectedTempo == tempoBpm ? initialTempoMicrosPerQuarter
            : 60_000_000 / selectedTempo;
        return new PianoRollDocument(selectedTempo, currentBars(), microsPerQuarter, List.copyOf(tracks));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(0, 0, width, height, 0xEE202820);
        graphics.fill(8, 8, width - 8, height - 8, 0xFF303A30);
        graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.piano_roll.title"), width / 2, 8, 0xFFFFDC6E);

        int gx = 12 + KEY_WIDTH;
        int gy = gridTop;
        int gridRight = width - 12;
        int gridBottom = Math.max(gy + ROW_HEIGHT, height - GRID_BOTTOM_MARGIN);
        int gridWidth = Math.max(1, gridRight - gx);
        int gridHeight = Math.max(1, gridBottom - gy);
        int visibleRows = Math.max(1, gridHeight / ROW_HEIGHT);
        int maxScrollPitch = Math.max(0, (MAX_PITCH - MIN_PITCH + 1) - visibleRows);
        scrollPitch = clamp(scrollPitch, 0, maxScrollPitch);
        int firstPitch = MAX_PITCH - scrollPitch;
        int lastPitch = Math.max(MIN_PITCH, firstPitch - visibleRows + 1);
        int visibleBeats = Math.max(1, gridWidth / BEAT_WIDTH);
        long playbackTick = playing ? PianoRollPreview.currentTickPosition() : -1;
        if (playbackTick >= 0 && loopEnabled) {
            long loopLength = (long) currentBars() * PianoRollDocument.TICKS_PER_BAR;
            if (loopLength > 0) playbackTick %= loopLength;
        }
        if (playbackTick >= 0) {
            int playbackBeat = (int) (playbackTick / TICKS_PER_BEAT);
            if (playbackBeat < scrollBeat || playbackBeat >= scrollBeat + visibleBeats) {
                scrollBeat = clamp(playbackBeat - visibleBeats + 1, 0,
                    Math.max(0, currentBars() * 4 - visibleBeats));
            }
        }

        graphics.fill(12, gy, gx, gridBottom, 0xFF151915);
        graphics.fill(gx, gy, gridRight, gridBottom, 0xFF202620);
        for (int pitch = firstPitch; pitch >= lastPitch; pitch--) {
            int y = gy + (firstPitch - pitch) * ROW_HEIGHT;
            boolean blackKey = isBlackKey(pitch);
            graphics.fill(12, y, gx, y + ROW_HEIGHT, blackKey ? 0xFF404640 : 0xFFE2E2D8);
            graphics.fill(gx, y, gridRight, y + ROW_HEIGHT,
                pitch % 12 == 0 ? 0xFF303A30 : (blackKey ? 0xFF242B24 : 0xFF2A322A));
            graphics.fill(12, y + ROW_HEIGHT - 1, gx, y + ROW_HEIGHT, 0xFF090B09);
            graphics.fill(gx, y + ROW_HEIGHT - 1, gridRight, y + ROW_HEIGHT, 0xFF1A211A);
            if (Math.floorMod(pitch, 12) == 0) {
                graphics.drawString(font, noteName(pitch), 14, y, 0xFF202020);
            }
            if (pitch % 12 == 0) {
                graphics.fill(gx, y, gridRight, y + 1, 0xFF798579);
            }
        }

        for (int beat = scrollBeat; beat < scrollBeat + visibleBeats + 1; beat++) {
            int x = gx + (beat - scrollBeat) * BEAT_WIDTH;
            int barOffset = beat % 4;
            int color = barOffset == 0 ? 0xFFB4D2B4 : 0xFF596359;
            graphics.fill(x, gy, x + (barOffset == 0 ? 2 : 1), gridBottom, color);
            if (barOffset == 0) {
                graphics.drawString(font, Component.translatable("screen.wapiticraft_tools.piano_roll.bar_marker", beat / 4 + 1), x + 3, gy - 10, 0xFFFFDC6E);
            }
            for (int subdivision = 1; subdivision < TICKS_PER_BEAT / snapTicks(); subdivision++) {
                int subdivX = x + BEAT_WIDTH * subdivision / (TICKS_PER_BEAT / snapTicks());
                if (subdivX < gridRight) graphics.fill(subdivX, gy, subdivX + 1, gridBottom, 0x553D483D);
            }
        }

        scrollBeat = clamp(scrollBeat, 0, Math.max(0, currentBars() * 4 - 1));
        for (int index = 0; index < notes.size(); index++) {
            PianoRollDocument.Note note = notes.get(index);
            if (note.pitch() < lastPitch || note.pitch() > firstPitch) continue;
            int x = tickToX(gx, note.startTick());
            int noteWidth = Math.max(4, note.durationTicks() * BEAT_WIDTH / TICKS_PER_BEAT);
            int y = gy + (firstPitch - note.pitch()) * ROW_HEIGHT + 1;
            if (x + noteWidth < gx || x > gridRight) continue;
            int color = index == selectedNote ? 0xFFFFDC6E : 0xFF84B889;
            graphics.fill(Math.max(gx + 1, x), y, Math.min(gridRight - 1, x + noteWidth), y + ROW_HEIGHT - 2, color);
            graphics.fill(Math.max(gx + 1, x), y, Math.min(gridRight - 1, x + noteWidth), y + 1, 0xFFFFFFFF);
        }

        if (playbackTick >= 0) {
            int playheadX = gx + (int) (playbackTick * BEAT_WIDTH / TICKS_PER_BEAT) - scrollBeat * BEAT_WIDTH;
            if (playheadX >= gx && playheadX < gridRight) {
                graphics.fill(playheadX - 1, gy, playheadX + 3, gridBottom, 0xAA4A3210);
                graphics.fill(playheadX, gy, playheadX + 2, gridBottom, 0xFFFFD75E);
            }
        }

        drawStatus(graphics, status, 12, gridBottom + 1, width - 24);
        graphics.drawString(font, Component.translatable("screen.wapiticraft_tools.piano_roll.controls"), 12,
            gridBottom + 12, 0xFFB4D2B4);
        for (Renderable renderable : renderables) renderable.render(graphics, mouseX, mouseY, partialTick);
    }

    private int tickToX(int gridX, int tick) {
        return gridX + tick * BEAT_WIDTH / TICKS_PER_BEAT - scrollBeat * BEAT_WIDTH;
    }

    private int xToTick(double mouseX, int gridX) {
        int raw = (int) Math.floor((mouseX - gridX) / BEAT_WIDTH * TICKS_PER_BEAT
            + scrollBeat * TICKS_PER_BEAT);
        return clamp(snap(raw), 0, Math.max(0, currentBars() * 4 * TICKS_PER_BEAT - snapTicks()));
    }

    private int yToPitch(double mouseY, int gridY) {
        int visibleTop = MAX_PITCH - scrollPitch;
        return clamp(visibleTop - (int) ((mouseY - gridY) / ROW_HEIGHT), MIN_PITCH, MAX_PITCH);
    }

    private int snap(int tick) {
        int unit = snapTicks();
        return Math.max(0, (tick + unit / 2) / unit * unit);
    }

    private int hitNote(double mouseX, double mouseY, int gridX, int gridY, int gridRight) {
        int pitch = yToPitch(mouseY, gridY);
        for (int index = notes.size() - 1; index >= 0; index--) {
            PianoRollDocument.Note note = notes.get(index);
            int x = tickToX(gridX, note.startTick());
            int right = x + Math.max(4, note.durationTicks() * BEAT_WIDTH / TICKS_PER_BEAT);
            int y = gridY + (MAX_PITCH - scrollPitch - note.pitch()) * ROW_HEIGHT;
            if (note.pitch() == pitch && mouseX >= x && mouseX < Math.min(right, gridRight)
                && mouseY >= y && mouseY < y + ROW_HEIGHT) return index;
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int gridX = 12 + KEY_WIDTH;
        int gridY = gridTop;
        int gridRight = width - 12;
        int gridBottom = Math.max(gridY + ROW_HEIGHT, height - GRID_BOTTOM_MARGIN);
        if (mouseX < gridX || mouseX >= gridRight || mouseY < gridY || mouseY >= gridBottom) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int hit = hitNote(mouseX, mouseY, gridX, gridY, gridRight);
        if (button == 1) {
            if (hit >= 0) {
                notes.remove(hit);
                selectedNote = -1;
                status = UiText.string("screen.wapiticraft_tools.piano_roll.status.note_removed");
            }
            return true;
        }
        if (button != 0) return true;
        int tick = xToTick(mouseX, gridX);
        int pitch = yToPitch(mouseY, gridY);
        if (hit >= 0) {
            selectedNote = hit;
            activeNote = hit;
            PianoRollDocument.Note note = notes.get(hit);
            dragOriginalStart = note.startTick();
            dragOriginalDuration = note.durationTicks();
            dragOriginalPitch = note.pitch();
            dragOriginTick = tick;
            dragOriginPitch = pitch;
            int edgeX = tickToX(gridX, note.startTick() + note.durationTicks());
            dragMode = mouseX >= edgeX - 5 ? 3 : 2;
                status = UiText.string("screen.wapiticraft_tools.piano_roll.status.note_selected", noteName(note.pitch()));
        } else {
            notes.add(new PianoRollDocument.Note(pitch, tick, snapTicks(), 96));
            selectedNote = notes.size() - 1;
            activeNote = selectedNote;
            dragMode = 1;
            dragOriginTick = tick;
            dragOriginPitch = pitch;
            dragOriginalStart = tick;
            dragOriginalDuration = snapTicks();
            dragOriginalPitch = pitch;
            status = UiText.string("screen.wapiticraft_tools.piano_roll.status.note_added", noteName(pitch));
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (activeNote < 0 || button != 0 || dragMode == 0) return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        int gridX = 12 + KEY_WIDTH;
        int gridY = gridTop;
        int tick = xToTick(mouseX, gridX);
        int pitch = yToPitch(mouseY, gridY);
        PianoRollDocument.Note original = notes.get(activeNote);
        PianoRollDocument.Note changed;
        if (dragMode == 1) {
            int duration = Math.min(Math.max(snapTicks(), tick - dragOriginTick + snapTicks()),
                currentBars() * PianoRollDocument.TICKS_PER_BAR - dragOriginalStart);
            changed = new PianoRollDocument.Note(dragOriginalPitch, dragOriginalStart, duration, original.velocity());
        } else if (dragMode == 3) {
            int duration = Math.min(Math.max(snapTicks(), snap(tick - dragOriginalStart)),
                currentBars() * PianoRollDocument.TICKS_PER_BAR - original.startTick());
            changed = new PianoRollDocument.Note(original.pitch(), original.startTick(), duration, original.velocity());
        } else {
            int start = clamp(dragOriginalStart + tick - dragOriginTick, 0,
                Math.max(0, currentBars() * 4 * TICKS_PER_BEAT - dragOriginalDuration));
            int movedPitch = clamp(dragOriginalPitch + pitch - dragOriginPitch, MIN_PITCH, MAX_PITCH);
            changed = new PianoRollDocument.Note(movedPitch, snap(start), dragOriginalDuration, original.velocity());
        }
        notes.set(activeNote, changed);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        activeNote = -1;
        dragMode = 0;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (mouseX >= 12 + KEY_WIDTH && mouseY >= gridTop
            && mouseY < Math.max(gridTop + ROW_HEIGHT, height - GRID_BOTTOM_MARGIN)) {
            if (hasShiftDown()) scrollBeat = clamp(scrollBeat - (int) Math.signum(deltaY), 0, Math.max(0, currentBars() * 4 - 1));
            else scrollPitch = clamp(scrollPitch + (int) Math.signum(deltaY), 0, MAX_PITCH - MIN_PITCH);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    @Override
    public void onClose() {
        if (playing) stop();
        minecraft.setScreen(parent);
    }

    /** Allows an export callback to show its completion or error on this screen. */
    public void setStatus(String message) {
        status = Objects.requireNonNull(message, "message");
    }

    private static boolean isBlackKey(int pitch) {
        int note = Math.floorMod(pitch, 12);
        return note == 1 || note == 3 || note == 6 || note == 8 || note == 10;
    }

    private static String noteName(int pitch) {
        String[] names = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
        return names[Math.floorMod(pitch, 12)] + (pitch / 12 - 1);
    }

    private void drawStatus(GuiGraphics graphics, String text, int x, int y, int maxWidth) {
        Component component = Component.literal(text);
        List<net.minecraft.util.FormattedCharSequence> lines = font.split(component, maxWidth);
        if (!lines.isEmpty()) graphics.drawString(font, lines.get(0), x, y, 0xFFFFFFFF);
    }

    public record PianoRollCallbacks(BiConsumer<PianoRollDocument, Boolean> onPlay,
                                     Runnable onStop,
                                     BiConsumer<String, PianoRollDocument> onExport,
                                     Runnable onOpen) {
        public PianoRollCallbacks {
            Objects.requireNonNull(onPlay, "onPlay");
            Objects.requireNonNull(onStop, "onStop");
            Objects.requireNonNull(onExport, "onExport");
            Objects.requireNonNull(onOpen, "onOpen");
        }
    }
}
