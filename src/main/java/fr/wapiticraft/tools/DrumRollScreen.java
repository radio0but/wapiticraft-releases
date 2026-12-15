package fr.wapiticraft.tools;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import javax.sound.midi.Sequence;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** A stand-alone 16-step drum sequencer with its own pattern state and MIDI export. */
public final class DrumRollScreen extends Screen {
    private static final int GRID_LABEL_WIDTH = 132;
    // Positions are in Minecraft GUI units. These track the reference layout at GUI scale 2.
    private static final int GRID_TOP = 106;
    private static final int BOTTOM_MARGIN = 90;
    private final Screen parent;
    private final Callbacks callbacks;
    private DrumRollDocument document;
    private List<Integer> availableDrumIndices = java.util.stream.IntStream
        .range(0, DrumRollDocument.DRUMS.size()).boxed().toList();
    private int currentBar;
    private int firstDrumRow;
    private boolean playing;
    private boolean loopEnabled;
    private boolean worldPlayback;
    private long playbackAnchorNanos;
    private long playbackAnchorTick;
    private String status = UiText.string("screen.wapiticraft_tools.drum_roll.status.ready");
    private EditBox fileNameBox;
    private Button playButton;
    private Button stopButton;
    private Button loopButton;
    private Button tempoButton;
    private Button barButton;
    private Button clearButton;

    public DrumRollScreen(Screen parent, Callbacks callbacks) {
        this(parent, DrumRollDocument.empty(), callbacks);
    }

    public DrumRollScreen(Screen parent, DrumRollDocument initialDocument, Callbacks callbacks) {
        super(Component.translatable("screen.wapiticraft_tools.drum_roll.title"));
        this.parent = parent;
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.document = Objects.requireNonNull(initialDocument, "initialDocument");
    }

    @Override
    protected void init() {
        String currentFileName = fileNameBox == null ? "batterie" : fileNameBox.getValue();
        clearWidgets();
        int y = 46;
        int totalWidth = 348;
        int x = Math.max(8, (width - totalWidth) / 2);
        addRenderableWidget(Button.builder(Component.literal("− BPM"), button -> changeTempo(-5))
            .bounds(x, y, 54, 20).build());
        x += 58;
        tempoButton = addRenderableWidget(Button.builder(tempoLabel(), button -> {})
            .bounds(x, y, 80, 20).build());
        x += 84;
        addRenderableWidget(Button.builder(Component.literal("+ BPM"), button -> changeTempo(5))
            .bounds(x, y, 54, 20).build());
        x += 66;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.measures_minus"), button -> changeBars(-1))
            .bounds(x, y, 68, 20).build());
        x += 72;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.measures_plus"), button -> changeBars(1))
            .bounds(x, y, 68, 20).build());

        int navY = 72;
        int navX = Math.max(8, (width - 328) / 2);
        addRenderableWidget(Button.builder(Component.literal("‹"), button -> selectBar(currentBar - 1))
            .bounds(navX, navY, 24, 20).build());
        barButton = addRenderableWidget(Button.builder(barLabel(), button -> {})
            .bounds(navX + 28, navY, 168, 20).build());
        addRenderableWidget(Button.builder(Component.literal("›"), button -> selectBar(currentBar + 1))
            .bounds(navX + 200, navY, 24, 20).build());
        loopButton = addRenderableWidget(Button.builder(loopLabel(), button -> toggleLoop())
            .bounds(navX + 232, navY, 96, 20).build());

        fileNameBox = addRenderableWidget(new EditBox(font, 12, height - 64, Math.max(80, width - 24), 20,
            Component.translatable("screen.wapiticraft_tools.common.midi_name")));
        fileNameBox.setMaxLength(64);
        fileNameBox.setValue(currentFileName);
        fileNameBox.setTextShadow(false);
        fileNameBox.setFilter(value -> value.matches("[\\p{L}\\p{N} _.-]*"));

        int bottomY = height - 38;
        int gap = 4;
        int playWidth = 56;
        int stopWidth = 50;
        int openWidth = 74;
        int exportWidth = 78;
        int clearWidth = 52;
        int closeWidth = 54;
        int actionsWidth = playWidth + stopWidth + openWidth + exportWidth + clearWidth + closeWidth + gap * 5;
        int actionX = Math.max(4, (width - actionsWidth) / 2);
        playButton = addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.play"), button -> play())
            .bounds(actionX, bottomY, playWidth, 20).build());
        stopButton = addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.stop"), button -> stop())
            .bounds(actionX + playWidth + gap, bottomY, stopWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.open"), button -> callbacks.onOpen().accept(this))
            .bounds(actionX + playWidth + stopWidth + gap * 2, bottomY, openWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.drum_roll.export_drm"), button -> export())
            .bounds(actionX + playWidth + stopWidth + openWidth + gap * 3, bottomY, exportWidth, 20).build());
        clearButton = addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.drum_roll.clear"), button -> clear())
            .bounds(actionX + playWidth + stopWidth + openWidth + exportWidth + gap * 4, bottomY,
                clearWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.close"), button -> onClose())
            .bounds(actionX + playWidth + stopWidth + openWidth + exportWidth + clearWidth + gap * 5,
                bottomY, closeWidth, 20).build());
        refreshPlaybackButtons();
    }

    private Component tempoLabel() {
        return Component.translatable("screen.wapiticraft_tools.common.tempo_value", document.tempoBpm());
    }

    private Component barLabel() {
        return Component.translatable("screen.wapiticraft_tools.drum_roll.bar_value", currentBar + 1, document.bars());
    }

    private Component loopLabel() {
        return Component.translatable(loopEnabled ? "screen.wapiticraft_tools.common.loop_on" : "screen.wapiticraft_tools.common.loop_off");
    }

    private void toggleLoop() {
        long tick = currentPlaybackTick();
        loopEnabled = !loopEnabled;
        if (playing) setPlaybackClock(tick);
        loopButton.setMessage(loopLabel());
        status = UiText.string(loopEnabled ? "screen.wapiticraft_tools.drum_roll.status.loop_enabled" : "screen.wapiticraft_tools.drum_roll.status.loop_disabled");
        restartPlaybackIfActive();
    }

    private void changeTempo(int delta) {
        long tick = currentPlaybackTick();
        int tempo = Math.max(DrumRollDocument.MIN_TEMPO_BPM,
            Math.min(DrumRollDocument.MAX_TEMPO_BPM, document.tempoBpm() + delta));
        document = document.withTempo(tempo);
        if (playing) setPlaybackClock(tick);
        callbacks.onDocumentChanged().accept(document);
        status = UiText.string("screen.wapiticraft_tools.drum_roll.status.tempo", tempo);
        tempoButton.setMessage(tempoLabel());
        updatePlaybackIfActive();
    }

    private void changeBars(int delta) {
        long tick = currentPlaybackTick();
        int bars = Math.max(1, Math.min(DrumRollDocument.MAX_BARS, document.bars() + delta));
        document = document.withBars(bars);
        if (playing) {
            long length = (long) document.bars() * PianoRollDocument.TICKS_PER_BAR;
            setPlaybackClock(loopEnabled ? tick % length : Math.min(tick, length));
        }
        callbacks.onDocumentChanged().accept(document);
        currentBar = Math.min(currentBar, bars - 1);
        firstDrumRow = Math.min(firstDrumRow, maxFirstDrumRow());
        status = UiText.string("screen.wapiticraft_tools.drum_roll.status.length", bars);
        init();
        updatePlaybackIfActive();
    }

    private void selectBar(int bar) {
        currentBar = Math.max(0, Math.min(document.bars() - 1, bar));
        barButton.setMessage(barLabel());
    }

    private void play() {
        if (document.hits().isEmpty()) {
            status = UiText.string("screen.wapiticraft_tools.drum_roll.status.no_hits");
            return;
        }
        try {
            Sequence sequence = DrumRollMidi.createSequence(document);
            worldPlayback = false;
            callbacks.onPlay().accept(sequence, loopEnabled);
            playing = true;
            setPlaybackClock(0);
            refreshPlaybackButtons();
            status = (loopEnabled ? "Lecture en boucle" : "Lecture en cours")
                + " — " + document.hits().size() + " coups.";
        } catch (javax.sound.midi.InvalidMidiDataException | RuntimeException exception) {
            status = UiText.string("screen.wapiticraft_tools.drum_roll.status.read_failed", exception.getMessage());
        }
    }

    private void clear() {
        document = new DrumRollDocument(document.tempoBpm(), document.bars(), java.util.List.of());
        callbacks.onDocumentChanged().accept(document);
        if (playing) callbacks.onStop().run();
        playing = false;
        playbackAnchorNanos = 0;
        playbackAnchorTick = 0;
        refreshPlaybackButtons();
        status = UiText.string("screen.wapiticraft_tools.drum_roll.status.cleared");
    }

    private void stop() {
        if (playing) callbacks.onStop().run();
        playing = false;
        worldPlayback = false;
        playbackAnchorTick = 0;
        playbackAnchorNanos = 0;
        refreshPlaybackButtons();
        status = UiText.string("screen.wapiticraft_tools.drum_roll.status.stopped");
    }

    private void refreshPlaybackButtons() {
        if (playButton != null) playButton.active = !playing;
        if (stopButton != null) stopButton.active = playing;
        if (loopButton != null) loopButton.active = true;
    }

    private void updatePlaybackIfActive() {
        if (!playing) return;
        long tick = currentPlaybackTick();
        try {
            Sequence sequence = DrumRollMidi.createSequence(document);
            callbacks.onLiveUpdate().accept(sequence, loopEnabled);
            if (tick >= 0) setPlaybackClock(tick);
            status = UiText.string("screen.wapiticraft_tools.drum_roll.status.updated", document.hits().size());
        } catch (javax.sound.midi.InvalidMidiDataException | RuntimeException exception) {
            status = UiText.string("screen.wapiticraft_tools.drum_roll.status.update_failed", exception.getMessage());
        }
    }

    private void restartPlaybackIfActive() {
        if (!playing) return;
        long tick = currentPlaybackTick();
        try {
            callbacks.onLiveUpdate().accept(DrumRollMidi.createSequence(document), loopEnabled);
            setPlaybackClock(tick);
        } catch (javax.sound.midi.InvalidMidiDataException | RuntimeException exception) {
            status = UiText.string("screen.wapiticraft_tools.drum_roll.status.change_failed", exception.getMessage());
        }
    }

    private void export() {
        String name = fileNameBox.getValue().trim();
        if (name.isEmpty()) {
            status = UiText.string("screen.wapiticraft_tools.drum_roll.status.enter_filename");
            return;
        }
        name = name.replaceFirst("(?i)\\.drm\\.mid$", "")
            .replaceFirst("(?i)\\.(mid|midi)$", "");
        if (name.isBlank()) name = "batterie";
        name += ".drm.mid";
        status = UiText.string("screen.wapiticraft_tools.drum_roll.status.export_requested", name);
        callbacks.onExport().accept(name, document);
    }

    private int gridLeft() {
        return 16 + GRID_LABEL_WIDTH;
    }

    private int gridRight() {
        return width - 20;
    }

    private int gridBottom() {
        return Math.max(GRID_TOP + Math.max(1, availableDrumIndices.size()), height - BOTTOM_MARGIN);
    }

    private int rowHeight() {
        if (availableDrumIndices.isEmpty()) return 12;
        return Math.max(12, (gridBottom() - GRID_TOP) / availableDrumIndices.size());
    }

    private int visibleDrumRows() {
        if (availableDrumIndices.isEmpty()) return 0;
        return Math.max(1, Math.min(availableDrumIndices.size(),
            (gridBottom() - GRID_TOP) / rowHeight()));
    }

    private int maxFirstDrumRow() {
        return Math.max(0, availableDrumIndices.size() - visibleDrumRows());
    }

    private int stepWidth() {
        return Math.max(1, (gridRight() - gridLeft()) / DrumRollDocument.STEPS_PER_BAR);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(0, 0, width, height, 0xEE202820);
        graphics.fill(8, 8, width - 8, height - 8, 0xFF303A30);
        graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.drum_roll.title"), width / 2, 18, 0xFFFFDC6E);

        long playbackTick = currentPlaybackTick();
        if (playing && !loopEnabled
            && playbackTick >= (long) document.bars() * PianoRollDocument.TICKS_PER_BAR) {
            // The sequencer has naturally reached its end; do not send a redundant world STOP.
            playing = false;
            playbackAnchorNanos = 0;
            playbackAnchorTick = 0;
            refreshPlaybackButtons();
            playbackTick = -1;
        }
        if (playbackTick >= 0) {
            int playbackBar = (int) (playbackTick / PianoRollDocument.TICKS_PER_BAR);
            if (loopEnabled && document.bars() > 0) playbackBar %= document.bars();
            if (playbackBar < document.bars() && playbackBar != currentBar) {
                currentBar = playbackBar;
                barButton.setMessage(barLabel());
            }
        }

        int left = gridLeft();
        int right = gridRight();
        int bottom = gridBottom();
        int rowHeight = rowHeight();
        int visibleRows = visibleDrumRows();
        firstDrumRow = Math.min(firstDrumRow, maxFirstDrumRow());
        int stepWidth = stepWidth();
        graphics.fill(16, GRID_TOP, left, bottom, 0xFF171B17);
        graphics.fill(left, GRID_TOP, right, bottom, 0xFF202620);
        if (availableDrumIndices.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.drum_roll.no_drums_on_mat"),
                (left + right) / 2, GRID_TOP + Math.max(0, (bottom - GRID_TOP) / 2 - 4), 0xFFFFFFFF);
        }

        for (int step = 0; step < DrumRollDocument.STEPS_PER_BAR; step++) {
            int x = left + step * stepWidth;
            int stepRight = step == DrumRollDocument.STEPS_PER_BAR - 1 ? right : x + stepWidth;
            boolean beat = step % 4 == 0;
            int columnColor = beat ? 0xFF303A30 : 0xFF272E27;
            graphics.fill(x, GRID_TOP, stepRight, bottom, columnColor);
            graphics.fill(x, GRID_TOP, x + (beat ? 2 : 1), bottom, beat ? 0xFFB4D2B4 : 0xFF596359);
            if (beat) graphics.drawCenteredString(font, Integer.toString(step / 4 + 1),
                x + (stepRight - x) / 2, GRID_TOP - 12, 0xFFFFDC6E);
        }

        for (int visibleRow = 0; visibleRow < visibleRows; visibleRow++) {
            int row = firstDrumRow + visibleRow;
            int drumIndex = availableDrumIndices.get(row);
            int y = GRID_TOP + visibleRow * rowHeight;
            int rowBottom = Math.min(bottom, y + rowHeight);
            graphics.fill(16, y, left, rowBottom, row % 2 == 0 ? 0xFFE2E2D8 : 0xFFC8CCC3);
            graphics.drawString(font, Component.translatable("screen.wapiticraft_tools.drum_roll.instrument." + DrumRollDocument.DRUMS.get(drumIndex).name()).getString(), 21,
                y + Math.max(2, (rowHeight - 8) / 2), 0xFF202020, false);
            graphics.fill(left, rowBottom - 1, right, rowBottom, 0xFF171D17);
            for (int step = 0; step < DrumRollDocument.STEPS_PER_BAR; step++) {
                if (!document.hasHit(currentBar, step, drumIndex)) continue;
                int x = left + step * stepWidth + 2;
                int stepRight = step == DrumRollDocument.STEPS_PER_BAR - 1 ? right : left + (step + 1) * stepWidth;
                int inset = Math.min(2, Math.max(0, (stepRight - x) / 4));
                graphics.fill(x + inset, y + 3, stepRight - inset, Math.max(y + 4, rowBottom - 3), 0xFF84B889);
                graphics.fill(x + inset, y + 3, stepRight - inset, y + 4, 0xFFFFFFFF);
            }
        }

        if (playbackTick >= 0 && currentBar < document.bars()) {
            long tickInBar = playbackTick % PianoRollDocument.TICKS_PER_BAR;
            double stepPosition = tickInBar / (double) (PianoRollDocument.TICKS_PER_BAR / DrumRollDocument.STEPS_PER_BAR);
            int playheadX = left + (int) Math.round(stepPosition * stepWidth);
            if (playheadX >= left && playheadX < right) {
                graphics.fill(playheadX - 1, GRID_TOP, playheadX + 3, bottom, 0xAA4A3210);
                graphics.fill(playheadX, GRID_TOP, playheadX + 2, bottom, 0xFFFFD75E);
            }
        }

        if (visibleRows < availableDrumIndices.size()) {
            int trackX = right + 5;
            int trackRight = width - 12;
            graphics.fill(trackX, GRID_TOP, trackRight, bottom, 0xFF171D17);
            int thumbHeight = Math.max(8, (bottom - GRID_TOP) * visibleRows / availableDrumIndices.size());
            int thumbTravel = bottom - GRID_TOP - thumbHeight;
            int thumbY = GRID_TOP + (maxFirstDrumRow() == 0 ? 0 : thumbTravel * firstDrumRow / maxFirstDrumRow());
            graphics.fill(trackX, thumbY, trackRight, thumbY + thumbHeight, 0xFFB4D2B4);
        }

        graphics.drawString(font, Component.translatable("screen.wapiticraft_tools.drum_roll.controls"), 16,
            bottom + 5, 0xFFB4D2B4);
        graphics.drawString(font, status, 16, bottom + 18, 0xFFFFFFFF);
        for (Renderable renderable : renderables) renderable.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int left = gridLeft();
        int right = gridRight();
        int bottom = gridBottom();
        if (mouseX < left || mouseX >= right || mouseY < GRID_TOP || mouseY >= bottom) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (availableDrumIndices.isEmpty()) return true;
        int step = Math.min(DrumRollDocument.STEPS_PER_BAR - 1, (int) ((mouseX - left) / stepWidth()));
        int visibleRow = firstDrumRow + (int) ((mouseY - GRID_TOP) / rowHeight());
        if (visibleRow >= availableDrumIndices.size()) return true;
        int drumIndex = availableDrumIndices.get(visibleRow);
        if (button == 0) {
            document = document.toggle(currentBar, step, drumIndex);
            callbacks.onDocumentChanged().accept(document);
            status = UiText.string("screen.wapiticraft_tools.drum_roll.status.hit_toggled", Component.translatable("screen.wapiticraft_tools.drum_roll.instrument." + DrumRollDocument.DRUMS.get(drumIndex).name()).getString(), step / 4 + 1, step % 4 + 1);
            updatePlaybackIfActive();
            return true;
        }
        if (button == 1) {
            if (document.hasHit(currentBar, step, drumIndex)) {
                document = document.toggle(currentBar, step, drumIndex);
                callbacks.onDocumentChanged().accept(document);
                updatePlaybackIfActive();
            }
            status = UiText.string("screen.wapiticraft_tools.drum_roll.status.hit_removed");
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (mouseX >= 16 && mouseX < width - 12 && mouseY >= GRID_TOP && mouseY < gridBottom()) {
            if (hasShiftDown() || deltaX != 0) {
                double direction = deltaX != 0 ? deltaX : -deltaY;
                if (direction != 0) selectBar(currentBar + (int) Math.signum(direction));
            } else if (deltaY != 0) {
                firstDrumRow = Math.max(0, Math.min(maxFirstDrumRow(),
                    firstDrumRow - (int) Math.signum(deltaY)));
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    @Override
    public void onClose() {
        if (playing) callbacks.onClose().run();
        playing = false;
        playbackAnchorNanos = 0;
        minecraft.setScreen(parent);
    }

    private long currentPlaybackTick() {
        if (!playing || playbackAnchorNanos == 0) return -1;
        if (!worldPlayback) {
            long sequencerTick = PianoRollPreview.currentTickPosition();
            if (sequencerTick >= 0) return sequencerTick;
            // The MIDI sequencer starts asynchronously; don't advance the cursor ahead of its notes.
            return playbackAnchorTick;
        }
        long elapsedNanos = Math.max(0, System.nanoTime() - playbackAnchorNanos);
        double ticksPerSecond = PianoRollDocument.TICKS_PER_QUARTER * document.tempoBpm() / 60.0;
        long tick = playbackAnchorTick + (long) (elapsedNanos * ticksPerSecond / 1_000_000_000.0);
        long patternLength = (long) document.bars() * PianoRollDocument.TICKS_PER_BAR;
        return loopEnabled ? tick % patternLength : Math.min(tick, patternLength);
    }

    private void setPlaybackClock(long tick) {
        if (!playing) return;
        playbackAnchorTick = Math.max(0, tick);
        playbackAnchorNanos = System.nanoTime();
    }

    public void setStatus(String message) {
        status = Objects.requireNonNull(message, "message");
    }

    public DrumRollDocument document() {
        return document;
    }

    public boolean loopEnabled() {
        return loopEnabled;
    }

    /** Synchronize the UI playhead and Stop control with an external world-backed sequencer. */
    public void setWorldPlaybackState(boolean value, boolean loop) {
        long position = playing ? Math.max(0, currentPlaybackTick()) : 0;
        setWorldPlaybackState(value, loop, position);
    }

    /** Synchronize UI state to a server sequencer position, expressed in PPQ=480 MIDI ticks. */
    public void setWorldPlaybackState(boolean value, boolean loop, long tickPosition) {
        worldPlayback = value;
        loopEnabled = loop;
        if (loopButton != null) loopButton.setMessage(loopLabel());
        boolean wasPlaying = playing;
        playing = value;
        if (playing && (!wasPlaying || tickPosition >= 0)) setPlaybackClock(Math.max(0, tickPosition));
        if (!playing) {
            playbackAnchorNanos = 0;
            playbackAnchorTick = 0;
        }
        refreshPlaybackButtons();
    }

    /** Replace the visible/editable pattern and notify a world-backed editor immediately. */
    public void setDocument(DrumRollDocument value) {
        document = Objects.requireNonNull(value, "document");
        currentBar = Math.min(currentBar, document.bars() - 1);
        firstDrumRow = Math.min(firstDrumRow, maxFirstDrumRow());
        if (tempoButton != null) tempoButton.setMessage(tempoLabel());
        if (barButton != null) barButton.setMessage(barLabel());
        callbacks.onDocumentChanged().accept(document);
        updatePlaybackIfActive();
    }

    /** Limit the visible/editable lanes to drum pieces on a world drum mat, preserving MIDI lane indices. */
    public void setAvailableDrums(Collection<Integer> drumIndices) {
        Objects.requireNonNull(drumIndices, "drumIndices");
        availableDrumIndices = drumIndices.stream()
            .filter(Objects::nonNull)
            .filter(index -> index >= 0 && index < DrumRollDocument.DRUMS.size())
            .distinct()
            .sorted()
            .toList();
        firstDrumRow = Math.min(firstDrumRow, maxFirstDrumRow());
    }

    /** Restore an imported document, including a useful filename and status line. */
    public void loadDocument(DrumRollDocument value, String fileName, String message) {
        setDocument(value);
        String baseName = Objects.requireNonNullElse(fileName, "batterie");
        if (baseName.toLowerCase(java.util.Locale.ROOT).endsWith(".drm.mid")) {
            baseName = baseName.substring(0, baseName.length() - ".drm.mid".length());
        }
        if (fileNameBox != null) fileNameBox.setValue(baseName);
        setStatus(message);
    }

    public record Callbacks(BiConsumer<Sequence, Boolean> onPlay, BiConsumer<Sequence, Boolean> onLiveUpdate,
                            Runnable onStop,
                            BiConsumer<String, DrumRollDocument> onExport,
                            Consumer<DrumRollScreen> onOpen,
                            Consumer<DrumRollDocument> onDocumentChanged,
                            Runnable onClose) {
        public Callbacks {
            Objects.requireNonNull(onPlay, "onPlay");
            Objects.requireNonNull(onLiveUpdate, "onLiveUpdate");
            Objects.requireNonNull(onStop, "onStop");
            Objects.requireNonNull(onExport, "onExport");
            Objects.requireNonNull(onOpen, "onOpen");
            Objects.requireNonNull(onDocumentChanged, "onDocumentChanged");
            Objects.requireNonNull(onClose, "onClose");
        }
    }
}
