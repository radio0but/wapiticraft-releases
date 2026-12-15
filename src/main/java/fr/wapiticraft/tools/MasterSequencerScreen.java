package fr.wapiticraft.tools;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * First arrangement view for the master sequencer. It edits project structure and clip placement;
 * audio/MIDI playback and creating/importing clips remain application callbacks.
 */
public final class MasterSequencerScreen extends Screen {
    private static final int DEFAULT_LABEL_WIDTH = 118;
    private static final int TRACK_HEIGHT = 42;
    private static final int[] BAR_WIDTHS = {48, 64, 80, 104, 128};
    private static final int MIN_TOP = 8;
    private final Screen parent;
    private final BlockPos terminalPos;
    private final Callbacks callbacks;
    private MasterSequencerProject project;
    private int scrollBar;
    private int scrollTrack;
    private int selectedTrackIndex;
    private int zoomIndex = 2;
    private String status = UiText.string("screen.wapiticraft_tools.master_sequencer.status.ready");
    private EditBox tempoBox;
    private EditBox barsBox;
    private EditBox trackNameBox;
    private Button loopButton;
    private Button zoomLabel;
    private Button muteButton;
    private Button volumeButton;
    private int gridX;
    private int gridY;
    private int gridBottom;
    private int visibleTracks;
    private String draggingClipId;
    private DragMode dragMode = DragMode.MOVE;
    private int dragStartTick;
    private int dragDurationTicks;
    private String dragTrackId;
    private int dragDeltaX;
    private int playheadTick;
    private boolean playbackActive;
    private boolean loading;
    private boolean connectionsKnown;
    private int linkedPianos, linkedMicrophones, linkedAmplifiers, linkedDrumOutputs;
    private int labelWidth = DEFAULT_LABEL_WIDTH;

    public MasterSequencerScreen(Screen parent, BlockPos terminalPos,
                                 MasterSequencerProject initialProject, Callbacks callbacks) {
        super(Component.translatable("screen.wapiticraft_tools.master_sequencer.title"));
        this.parent = parent;
        this.terminalPos = Objects.requireNonNull(terminalPos, "terminalPos").immutable();
        this.project = Objects.requireNonNull(initialProject, "initialProject");
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
    }

    @Override
    protected void init() {
        clearWidgets();
        int y = MIN_TOP + 26;
        if (width < 570) {
            initCompactControls(y);
        } else {
            initWideControls(y);
        }

        int transportY = height - 30;
        int controlsX = Math.max(8, width / 2 - 142);
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.play"), button -> requestPlay())
            .bounds(controlsX, transportY, 68, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.stop"), button -> callbacks.onStop().run())
            .bounds(controlsX + 72, transportY, 56, 20).build());
        addRenderableWidget(Button.builder(Component.translatable(callbacks.isRecording().getAsBoolean() ? "screen.wapiticraft_tools.master_sequencer.stop_recording" : "screen.wapiticraft_tools.master_sequencer.record_wav"), button -> {
            callbacks.onRecordToggle().run();
            button.setMessage(Component.translatable(callbacks.isRecording().getAsBoolean() ? "screen.wapiticraft_tools.master_sequencer.stop_recording" : "screen.wapiticraft_tools.master_sequencer.record_wav"));
        }).bounds(controlsX + 132, transportY, 68, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.close"), button -> onClose())
            .bounds(controlsX + 204, transportY, 68, 20).build());
        updateLayout();
    }

    private void initWideControls(int y) {
        addRenderableWidget(Button.builder(Component.literal("− BPM"), button -> adjustTempo(-1))
            .bounds(10, y, 48, 20).build());
        tempoBox = addRenderableWidget(new EditBox(font, 62, y + 1, 48, 18, Component.translatable("screen.wapiticraft_tools.common.tempo")));
        tempoBox.setMaxLength(3);
        tempoBox.setFilter(value -> value.isEmpty() || value.chars().allMatch(Character::isDigit));
        tempoBox.setValue(Integer.toString(project.tempoBpm()));
        addRenderableWidget(Button.builder(Component.literal("+ BPM"), button -> adjustTempo(1))
            .bounds(114, y, 48, 20).build());
        int measureX = 174;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.measures_minus"), button -> adjustBars(-1))
            .bounds(measureX, y, 68, 20).build());
        barsBox = addRenderableWidget(new EditBox(font, measureX + 72, y + 1, 42, 18, Component.translatable("screen.wapiticraft_tools.common.measures")));
        barsBox.setMaxLength(4);
        barsBox.setFilter(value -> value.isEmpty() || value.chars().allMatch(Character::isDigit));
        barsBox.setValue(Integer.toString(project.bars()));
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.measures_plus"), button -> adjustBars(1))
            .bounds(measureX + 118, y, 68, 20).build());
        loopButton = addRenderableWidget(Button.builder(loopLabel(), button -> toggleLoop())
            .bounds(measureX + 196, y, 80, 20).build());

        int trackY = y + 24;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.add_track"), button -> addTrack())
            .bounds(10, trackY, 68, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.remove_track"), button -> removeSelectedTrack())
            .bounds(82, trackY, 68, 20).build());
        trackNameBox = addRenderableWidget(new EditBox(font, 160, trackY + 1, 124, 18, Component.translatable("screen.wapiticraft_tools.master_sequencer.track_name")));
        trackNameBox.setMaxLength(MasterSequencerProject.MAX_NAME_LENGTH);
        trackNameBox.setFilter(value -> value.matches("[\\p{L}\\p{N} _.-]*"));
        trackNameBox.setValue(selectedTrack() == null ? "" : selectedTrack().name());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.rename"), button -> renameSelectedTrack())
            .bounds(288, trackY, 82, 20).build());
        muteButton = addRenderableWidget(Button.builder(Component.literal(muteLabel()), button -> toggleSelectedMute())
            .bounds(374, trackY, 78, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.volume_minus"), button -> adjustSelectedVolume(-10))
            .bounds(246, y + 48, 50, 20).build());
        volumeButton = addRenderableWidget(Button.builder(Component.literal(volumeLabel()), button -> {})
            .bounds(300, y + 48, 82, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.volume_plus"), button -> adjustSelectedVolume(10))
            .bounds(386, y + 48, 50, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.zoom_minus"), button -> changeZoom(-1))
            .bounds(10, y + 48, 58, 20).build());
        zoomLabel = addRenderableWidget(Button.builder(zoomText(), button -> {})
            .bounds(72, y + 48, 98, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.zoom_plus"), button -> changeZoom(1))
            .bounds(174, y + 48, 58, 20).build());
    }

    private void initCompactControls(int y) {
        int x = 10;
        int gap = 4;
        addRenderableWidget(Button.builder(Component.literal("− BPM"), button -> adjustTempo(-1))
            .bounds(x, y, 42, 20).build());
        x += 42 + gap;
        tempoBox = addRenderableWidget(new EditBox(font, x, y + 1, 44, 18, Component.translatable("screen.wapiticraft_tools.common.tempo")));
        tempoBox.setMaxLength(3);
        tempoBox.setFilter(value -> value.isEmpty() || value.chars().allMatch(Character::isDigit));
        tempoBox.setValue(Integer.toString(project.tempoBpm()));
        x += 44 + gap;
        addRenderableWidget(Button.builder(Component.literal("+ BPM"), button -> adjustTempo(1))
            .bounds(x, y, 42, 20).build());
        x += 42 + gap;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.measures_minus"), button -> adjustBars(-1))
            .bounds(x, y, 58, 20).build());
        x += 58 + gap;
        barsBox = addRenderableWidget(new EditBox(font, x, y + 1, 36, 18, Component.translatable("screen.wapiticraft_tools.common.measures")));
        barsBox.setMaxLength(4);
        barsBox.setFilter(value -> value.isEmpty() || value.chars().allMatch(Character::isDigit));
        barsBox.setValue(Integer.toString(project.bars()));
        x += 36 + gap;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.common.measures_plus"), button -> adjustBars(1))
            .bounds(x, y, 58, 20).build());

        int trackY = y + 24;
        x = 10;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.add_track"), button -> addTrack())
            .bounds(x, trackY, 48, 20).build());
        x += 48 + gap;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.remove_track"), button -> removeSelectedTrack())
            .bounds(x, trackY, 48, 20).build());
        x += 48 + gap;
        trackNameBox = addRenderableWidget(new EditBox(font, x, trackY + 1, 110, 18, Component.translatable("screen.wapiticraft_tools.master_sequencer.track_name")));
        trackNameBox.setMaxLength(MasterSequencerProject.MAX_NAME_LENGTH);
        trackNameBox.setFilter(value -> value.matches("[\\p{L}\\p{N} _.-]*"));
        trackNameBox.setValue(selectedTrack() == null ? "" : selectedTrack().name());
        x += 110 + gap;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.rename_short"), button -> renameSelectedTrack())
            .bounds(x, trackY, 64, 20).build());
        x += 64 + gap;
        muteButton = addRenderableWidget(Button.builder(Component.literal(muteLabel()), button -> toggleSelectedMute())
            .bounds(x, trackY, 60, 20).build());

        int extraY = y + 48;
        x = 10;
        loopButton = addRenderableWidget(Button.builder(loopLabel(), button -> toggleLoop())
            .bounds(x, extraY, 66, 20).build());
        x += 66 + gap;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.zoom_minus"), button -> changeZoom(-1))
            .bounds(x, extraY, 48, 20).build());
        x += 48 + gap;
        zoomLabel = addRenderableWidget(Button.builder(zoomText(), button -> {})
            .bounds(x, extraY, 60, 20).build());
        x += 60 + gap;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.zoom_plus"), button -> changeZoom(1))
            .bounds(x, extraY, 48, 20).build());
        x += 48 + gap;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.volume_minus"), button -> adjustSelectedVolume(-10))
            .bounds(x, extraY, 42, 20).build());
        x += 42 + gap;
        volumeButton = addRenderableWidget(Button.builder(Component.literal(volumeLabel()), button -> {})
            .bounds(x, extraY, 58, 20).build());
        x += 58 + gap;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_tools.master_sequencer.volume_plus"), button -> adjustSelectedVolume(10))
            .bounds(x, extraY, 42, 20).build());
    }

    private void updateLayout() {
        boolean compact = width < 570;
        labelWidth = compact ? clamp(width / 4 - 10, 64, DEFAULT_LABEL_WIDTH) : DEFAULT_LABEL_WIDTH;
        gridX = labelWidth + 8;
        gridY = compact ? 132 : 126;
        gridBottom = Math.max(gridY + TRACK_HEIGHT, height - 72);
        visibleTracks = Math.max(1, (gridBottom - gridY) / TRACK_HEIGHT);
        scrollTrack = clamp(scrollTrack, 0, Math.max(0, project.tracks().size() - visibleTracks));
        int maxVisibleBars = Math.max(1, (width - gridX - 10) / barWidth());
        scrollBar = clamp(scrollBar, 0, Math.max(0, project.bars() - maxVisibleBars));
    }

    private int barWidth() { return BAR_WIDTHS[zoomIndex]; }

    private void adjustTempo(int amount) {
        int value = clamp(readInt(tempoBox, project.tempoBpm()) + amount,
            MasterSequencerProject.MIN_TEMPO_BPM, MasterSequencerProject.MAX_TEMPO_BPM);
        tempoBox.setValue(Integer.toString(value));
        updateProject(project.withTempo(value), "Tempo : " + value + " BPM.");
    }

    private void adjustBars(int amount) {
        int value = clamp(readInt(barsBox, project.bars()) + amount, 1, MasterSequencerProject.MAX_BARS);
        barsBox.setValue(Integer.toString(value));
        updateProject(project.withBars(value), "Longueur : " + value + " mesure(s).");
        updateLayout();
    }

    private void toggleLoop() {
        boolean enabled = !project.loopEnabled();
        project = project.withLoopEnabled(enabled);
        loopButton.setMessage(loopLabel());
        publish(UiText.string(enabled ? "screen.wapiticraft_tools.master_sequencer.status.loop_enabled" : "screen.wapiticraft_tools.master_sequencer.status.loop_disabled"));
    }

    private Component loopLabel() { return Component.translatable(project.loopEnabled() ? "screen.wapiticraft_tools.common.loop_on" : "screen.wapiticraft_tools.common.loop_off"); }

    private void changeZoom(int amount) {
        zoomIndex = clamp(zoomIndex + amount, 0, BAR_WIDTHS.length - 1);
        zoomLabel.setMessage(zoomText());
        updateLayout();
    }

    private Component zoomText() { return Component.translatable("screen.wapiticraft_tools.master_sequencer.pixels_per_bar", barWidth()); }

    private void addTrack() {
        if (project.tracks().size() >= MasterSequencerProject.MAX_TRACKS) {
            status = UiText.string("screen.wapiticraft_tools.master_sequencer.status.max_tracks");
            return;
        }
        List<MasterSequencerProject.Track> tracks = new ArrayList<>(project.tracks());
        int next = tracks.size() + 1;
        String id;
        do { id = "track-" + next++; } while (containsProjectId(tracks, id));
        tracks.add(new MasterSequencerProject.Track(id, "Piste " + (tracks.size() + 1), false, 100, List.of()));
        updateProject(project.withTracks(tracks), UiText.string("screen.wapiticraft_tools.master_sequencer.status.track_added"));
        scrollTrack = Math.max(0, tracks.size() - visibleTracks);
        selectedTrackIndex = tracks.size() - 1;
        trackNameBox.setValue(selectedTrack().name());
    }

    private void removeSelectedTrack() {
        MasterSequencerProject.Track selected = selectedTrack();
        if (selected == null) return;
        List<MasterSequencerProject.Track> tracks = new ArrayList<>(project.tracks());
        tracks.remove(selected);
        updateProject(project.withTracks(tracks), UiText.string("screen.wapiticraft_tools.master_sequencer.status.track_removed"));
        scrollTrack = clamp(scrollTrack, 0, Math.max(0, tracks.size() - visibleTracks));
        selectedTrackIndex = clamp(selectedTrackIndex, 0, Math.max(0, tracks.size() - 1));
        trackNameBox.setValue(selectedTrack() == null ? "" : selectedTrack().name());
    }

    private void renameSelectedTrack() {
        MasterSequencerProject.Track selected = selectedTrack();
        if (selected == null) return;
        String name = trackNameBox.getValue().trim();
        try {
            replaceTrack(selected.id(), selected.withName(name));
            status = UiText.string("screen.wapiticraft_tools.master_sequencer.status.renamed", name);
            publish(status);
        } catch (IllegalArgumentException exception) {
            status = UiText.string("screen.wapiticraft_tools.master_sequencer.status.name_length", MasterSequencerProject.MAX_NAME_LENGTH);
        }
    }

    private void toggleSelectedMute() {
        MasterSequencerProject.Track selected = selectedTrack();
        if (selected == null) return;
        replaceTrack(selected.id(), selected.withMuted(!selected.muted()));
        status = UiText.string(selected.muted() ? "screen.wapiticraft_tools.master_sequencer.status.track_unmuted" : "screen.wapiticraft_tools.master_sequencer.status.track_muted");
        publish(status);
        rebuildControls();
    }

    private String muteLabel() {
        MasterSequencerProject.Track selected = selectedTrack();
        return UiText.string(selected != null && selected.muted()
            ? "screen.wapiticraft_tools.master_sequencer.unmute" : "screen.wapiticraft_tools.master_sequencer.mute");
    }

    private String volumeLabel() {
        MasterSequencerProject.Track selected = selectedTrack();
        return selected == null ? UiText.string("screen.wapiticraft_tools.master_sequencer.volume_none")
            : UiText.string("screen.wapiticraft_tools.master_sequencer.volume", selected.volumePercent());
    }

    private void adjustSelectedVolume(int delta) {
        MasterSequencerProject.Track selected = selectedTrack();
        if (selected == null) return;
        int volume = clamp(selected.volumePercent() + delta, 0, 100);
        replaceTrack(selected.id(), selected.withVolume(volume));
        status = UiText.string("screen.wapiticraft_tools.master_sequencer.status.volume", selected.name(), volume);
        publish(status);
        rebuildControls();
    }

    private void replaceTrack(String trackId, MasterSequencerProject.Track replacement) {
        List<MasterSequencerProject.Track> tracks = new ArrayList<>(project.tracks());
        for (int i = 0; i < tracks.size(); i++) if (tracks.get(i).id().equals(trackId)) tracks.set(i, replacement);
        updateProject(project.withTracks(tracks), status);
    }

    private void updateProject(MasterSequencerProject next, String nextStatus) {
        project = next;
        status = nextStatus;
        publish(status);
        rebuildControls();
        updateLayout();
    }

    private void publish(String message) {
        callbacks.onProjectChanged().accept(project);
        status = message;
    }

    private void rebuildControls() {
        if (loopButton != null) loopButton.setMessage(loopLabel());
        if (trackNameBox != null && selectedTrack() != null && !trackNameBox.isFocused())
            trackNameBox.setValue(selectedTrack().name());
        if (muteButton != null) muteButton.setMessage(Component.literal(muteLabel()));
        if (volumeButton != null) volumeButton.setMessage(Component.literal(volumeLabel()));
    }

    private MasterSequencerProject.Track selectedTrack() {
        if (project.tracks().isEmpty()) return null;
        selectedTrackIndex = clamp(selectedTrackIndex, 0, project.tracks().size() - 1);
        return project.tracks().get(selectedTrackIndex);
    }

    private void requestPlay() {
        commitFields();
        callbacks.onPlay().accept(project);
        status = UiText.string("screen.wapiticraft_tools.master_sequencer.status.play_sent");
    }

    private void commitFields() {
        int tempo = clamp(readInt(tempoBox, project.tempoBpm()), MasterSequencerProject.MIN_TEMPO_BPM,
            MasterSequencerProject.MAX_TEMPO_BPM);
        int bars = clamp(readInt(barsBox, project.bars()), 1, MasterSequencerProject.MAX_BARS);
        tempoBox.setValue(Integer.toString(tempo));
        barsBox.setValue(Integer.toString(bars));
        if (tempo != project.tempoBpm()) project = project.withTempo(tempo);
        if (bars != project.bars()) project = project.withBars(bars);
        publish(UiText.string("screen.wapiticraft_tools.master_sequencer.status.project_updated"));
        updateLayout();
    }

    private void onCreateClipAt(double mouseX, double mouseY) {
        int trackIndex = scrollTrack + (int) ((mouseY - gridY) / TRACK_HEIGHT);
        if (trackIndex < 0 || trackIndex >= project.tracks().size()) return;
        int bar = scrollBar + Math.max(0, (int) ((mouseX - gridX) / barWidth()));
        if (bar >= project.bars()) return;
        MasterSequencerProject.Track track = project.tracks().get(trackIndex);
        if (callbacks.onCreateClip() == null) {
            status = UiText.string("screen.wapiticraft_tools.master_sequencer.status.no_clip_editor");
            return;
        }
        MasterSequencerProject updated = callbacks.onCreateClip().apply(
            new ClipRequest(project, track.id(), bar * MasterSequencerProject.TICKS_PER_BAR));
        if (updated != null) updateProject(updated, UiText.string("screen.wapiticraft_tools.master_sequencer.status.clip_added_simple"));
        else status = UiText.string("screen.wapiticraft_tools.master_sequencer.status.clip_editor_sent");
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(0, 0, width, height, 0xFF202820);
        graphics.fill(6, 6, width - 6, height - 6, 0xFF303A30);
        graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_tools.master_sequencer.title"), width / 2, 8, 0xFFFFDC6E);
        drawConnectionStatus(graphics);
        updateLayout();

        int timelineY = gridY - 18;
        int right = width - 8;
        graphics.fill(6, timelineY - 2, gridX, gridBottom, 0xFF263027);
        graphics.drawString(font, Component.translatable("screen.wapiticraft_tools.master_sequencer.tracks"), 12, timelineY + 4, 0xFFE4E4D8, false);
        for (int bar = scrollBar; bar < project.bars(); bar++) {
            int x = gridX + (bar - scrollBar) * barWidth();
            if (x >= right) break;
            graphics.fill(x, timelineY, Math.min(x + barWidth(), right), gridBottom, (bar % 2 == 0) ? 0xFF29332B : 0xFF252E27);
            graphics.fill(x, timelineY, x + 1, gridBottom, 0xFF556158);
            graphics.drawString(font, "M" + (bar + 1), x + 4, timelineY + 3, 0xFFFFDC6E, false);
        }
        graphics.fill(gridX, timelineY, Math.min(right, gridX + (project.bars() - scrollBar) * barWidth()), timelineY + 1, 0xFF7D897D);

        for (int visible = 0; visible < visibleTracks; visible++) {
            int trackIndex = scrollTrack + visible;
            if (trackIndex >= project.tracks().size()) break;
            MasterSequencerProject.Track track = project.tracks().get(trackIndex);
            int y = gridY + visible * TRACK_HEIGHT;
            graphics.fill(6, y, gridX - 2, y + TRACK_HEIGHT - 1, trackIndex % 2 == 0 ? 0xFFE1E1D7 : 0xFFCACFC7);
            graphics.fill(gridX, y, right, y + TRACK_HEIGHT - 1, trackIndex % 2 == 0 ? 0xFF29332B : 0xFF252E27);
            if (trackIndex == selectedTrackIndex) graphics.fill(6, y, 9, y + TRACK_HEIGHT - 1, 0xFFFFD85B);
            String label = (track.muted() ? "[M] " : "") + track.name();
            graphics.drawString(font, truncate(label, labelWidth - 18), 13, y + 16, 0xFF101410, false);
            graphics.fill(gridX, y + TRACK_HEIGHT - 1, right, y + TRACK_HEIGHT, 0xFF151A16);
            for (int bar = scrollBar; bar <= project.bars(); bar++) {
                int x = gridX + (bar - scrollBar) * barWidth();
                if (x >= right) break;
                graphics.fill(x, y, x + (bar % 4 == 0 ? 2 : 1), y + TRACK_HEIGHT - 1,
                    bar % 4 == 0 ? 0xFFAFCAB2 : 0xFF48534B);
            }
            for (MasterSequencerProject.Clip clip : track.clips()) drawClip(graphics, trackIndex, visible, clip, right);
        }

        if (playbackActive) {
            int x = gridX + (int) ((playheadTick / (double) MasterSequencerProject.TICKS_PER_BAR - scrollBar) * barWidth());
            if (x >= gridX && x < right) graphics.fill(x, timelineY, x + 2, gridBottom, 0xFFFFD84A);
        }

        List<net.minecraft.util.FormattedCharSequence> instructions = font.split(Component.translatable(
            "screen.wapiticraft_tools.master_sequencer.controls"),
            Math.max(40, width - 20));
        for (int i = 0; i < Math.min(2, instructions.size()); i++) {
            graphics.drawString(font, instructions.get(i), 10, gridBottom + 3 + i * 10, 0xFFB6CDB8, false);
        }
        graphics.drawString(font, truncate(status, Math.max(20, width - 20)), 10, height - 43, 0xFFF0F0E8, false);
        for (Renderable renderable : renderables) renderable.render(graphics, mouseX, mouseY, partialTick);
    }

    private void drawConnectionStatus(GuiGraphics graphics) {
        Component[] labels = {
            connectionLabel("piano", linkedPianos), connectionLabel("microphone", linkedMicrophones),
            connectionLabel("amplifier", linkedAmplifiers), connectionLabel("drum", linkedDrumOutputs)
        };
        int[] counts = {linkedPianos, linkedMicrophones, linkedAmplifiers, linkedDrumOutputs};
        int segment = Math.min(116, Math.max(70, (width - 16) / 4));
        int start = width / 2 - segment * 2;
        for (int i = 0; i < labels.length; i++) {
            int color = !connectionsKnown ? 0xFFB6CDB8 : counts[i] > 0 ? 0xFF8FCF93 : 0xFF8B968D;
            graphics.drawCenteredString(font, labels[i], start + i * segment + segment / 2, 22, color);
        }
    }

    private Component connectionLabel(String device, int count) {
        if (!connectionsKnown) return Component.translatable("screen.wapiticraft_tools.master_sequencer.connection.loading", device);
        return Component.translatable("screen.wapiticraft_tools.master_sequencer.connection." + device, count);
    }

    private void drawClip(GuiGraphics graphics, int trackIndex, int visibleRow,
                          MasterSequencerProject.Clip clip, int right) {
        int barTicks = MasterSequencerProject.TICKS_PER_BAR;
        int clipX = gridX + (int) ((clip.startTick() / (double) barTicks - scrollBar) * barWidth());
        int width = Math.max(12, (int) (clip.durationTicks() / (double) barTicks * barWidth()));
        int row = visibleRow;
        int y = gridY + row * TRACK_HEIGHT + 4;
        if (clip.id().equals(draggingClipId)) {
            if (dragMode == DragMode.MOVE) clipX += dragDeltaX;
            else if (dragMode == DragMode.TRIM_LEFT) {
                clipX += dragDeltaX;
                width = Math.max(12, width - dragDeltaX);
            } else width = Math.max(12, width + dragDeltaX);
            int targetTrack = trackIndexAt(mouseYForDrag());
            if (targetTrack >= 0) y = gridY + (targetTrack - scrollTrack) * TRACK_HEIGHT + 4;
        }
        int clipRight = Math.min(right, clipX + width);
        int x = Math.max(gridX, clipX);
        if (clipRight <= x || y >= gridBottom || y + TRACK_HEIGHT - 4 <= gridY) return;
        int color = switch (clip.type()) {
            case MIDI -> 0xFF5384D2;
            case DRUM -> 0xFF5CA46A;
            case AUDIO -> 0xFFBD7CD1;
        };
        graphics.fill(x, y, clipRight, y + TRACK_HEIGHT - 4, color);
        graphics.fill(x, y, clipRight, y + 2, 0xFFE7E7E7);
        graphics.drawString(font, truncate(clip.sourceId(), Math.max(4, clipRight - x - 7)), x + 4, y + 4, 0xFFFFFFFF, false);
        int previewLeft = Math.max(x + 3, clipX + 3);
        int previewRight = Math.min(clipRight - 3, clipX + width - 3);
        int previewTop = y + 16;
        int previewBottom = y + TRACK_HEIGHT - 7;
        if (previewRight > previewLeft && previewBottom > previewTop) {
            switch (clip.type()) {
                case MIDI -> drawMidiPreview(graphics, clip, clipX, width, previewLeft, previewRight, previewTop, previewBottom);
                case DRUM -> drawDrumPreview(graphics, clip, clipX, width, previewLeft, previewRight, previewTop, previewBottom);
                case AUDIO -> drawWaveform(graphics, clip, previewLeft, previewRight, previewTop, previewBottom);
            }
        }
        // Bright caps are visible at every zoom level and indicate the two trim handles.
        graphics.fill(Math.max(x, clipX), y, Math.min(clipRight, clipX + 3), y + TRACK_HEIGHT - 4, 0xFFE7E7E7);
        graphics.fill(Math.max(x, clipX + width - 3), y, clipRight, y + TRACK_HEIGHT - 4, 0xFFE7E7E7);
    }

    private void drawMidiPreview(GuiGraphics graphics, MasterSequencerProject.Clip clip, int clipX, int clipWidth,
                                 int left, int right, int top, int bottom) {
        if (clip.notePreview().isEmpty()) return;
        for (MasterSequencerProject.PreviewNote note : clip.notePreview()) {
            int start = note.startTick() - clip.sourceOffsetTicks();
            int end = start + note.durationTicks();
            if (end <= 0 || start >= clip.durationTicks()) continue;
            int x1 = clipX + (int) (Math.max(0, start) / (double) clip.durationTicks() * clipWidth);
            int x2 = clipX + (int) (Math.min(clip.durationTicks(), end) / (double) clip.durationTicks() * clipWidth);
            int y = bottom - 1 - (note.pitch() * Math.max(1, bottom - top - 2) / 127);
            graphics.fill(Math.max(left, x1), y, Math.min(right, Math.max(x1 + 2, x2)), y + 2, 0xFFF4F6E6);
        }
    }

    private void drawDrumPreview(GuiGraphics graphics, MasterSequencerProject.Clip clip, int clipX, int clipWidth,
                                 int left, int right, int top, int bottom) {
        DrumRollDocument pattern = clip.drumPattern();
        if (pattern == null) return;
        int totalSteps = pattern.bars() * DrumRollDocument.STEPS_PER_BAR;
        for (DrumRollDocument.Hit hit : pattern.hits()) {
            int step = hit.bar() * DrumRollDocument.STEPS_PER_BAR + hit.step();
            int x = clipX + (int) (step / (double) totalSteps * clipWidth);
            int y = top + hit.drumIndex() * Math.max(1, bottom - top) / DrumRollDocument.DRUMS.size();
            graphics.fill(Math.max(left, x - 1), y, Math.min(right, x + 2), Math.min(bottom, y + 3), 0xFFF1F6E5);
        }
    }

    private void drawWaveform(GuiGraphics graphics, MasterSequencerProject.Clip clip,
                              int left, int right, int top, int bottom) {
        List<MasterSequencerProject.WaveformPoint> points = clip.waveformPreview();
        if (points.isEmpty()) return;
        int mid = (top + bottom) / 2;
        int range = Math.max(1, (bottom - top) / 2);
        for (int x = left; x < right; x++) {
            int index = Math.min(points.size() - 1, (x - left) * points.size() / Math.max(1, right - left));
            MasterSequencerProject.WaveformPoint point = points.get(index);
            int y1 = mid - point.maximum() * range / 127;
            int y2 = mid - point.minimum() * range / 127;
            graphics.fill(x, Math.max(top, y1), x + 1, Math.min(bottom, Math.max(y1 + 1, y2)), 0xFFF4E6FF);
        }
    }

    private double mouseYForDrag() { return dragMouseY; }
    private double dragMouseY;

    private int trackIndexAt(double y) {
        int index = scrollTrack + (int) ((y - gridY) / TRACK_HEIGHT);
        return index >= 0 && index < project.tracks().size() ? index : -1;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (loading) return true;
        if (mouseX < gridX && mouseX >= 6 && mouseY >= gridY && mouseY < gridBottom && button == 0) {
            int clickedTrack = trackIndexAt(mouseY);
            if (clickedTrack >= 0) {
                selectedTrackIndex = clickedTrack;
                if (trackNameBox != null && !trackNameBox.isFocused()) trackNameBox.setValue(selectedTrack().name());
                if (muteButton != null) muteButton.setMessage(Component.literal(muteLabel()));
                if (volumeButton != null) volumeButton.setMessage(Component.literal(volumeLabel()));
                return true;
            }
        }
        if (mouseX >= gridX && mouseX < width - 8 && mouseY >= gridY && mouseY < gridBottom) {
            MasterSequencerProject.Clip clip = clipAt(mouseX, mouseY);
            if (clip != null) {
                selectedTrackIndex = trackIndexAt(mouseY);
                if (trackNameBox != null && !trackNameBox.isFocused()) trackNameBox.setValue(selectedTrack().name());
                if (muteButton != null) muteButton.setMessage(Component.literal(muteLabel()));
                if (volumeButton != null) volumeButton.setMessage(Component.literal(volumeLabel()));
                if (button == 1) {
                    removeClip(clip.id());
                    return true;
                }
                if (button == 0) {
                    draggingClipId = clip.id();
                    double clipX = gridX + (clip.startTick() / (double) MasterSequencerProject.TICKS_PER_BAR - scrollBar) * barWidth();
                    double clipRight = clipX + Math.max(12, clip.durationTicks() / (double) MasterSequencerProject.TICKS_PER_BAR * barWidth());
                    dragMode = mouseX - clipX <= 7 ? DragMode.TRIM_LEFT
                        : clipRight - mouseX <= 7 ? DragMode.TRIM_RIGHT : DragMode.MOVE;
                    dragStartTick = clip.startTick();
                    dragDurationTicks = clip.durationTicks();
                    dragTrackId = project.tracks().get(trackIndexAt(mouseY)).id();
                    dragMouseY = mouseY;
                    dragDeltaX = 0;
                    return true;
                }
            } else if (button == 0) {
                onCreateClipAt(mouseX, mouseY);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingClipId != null && button == 0) {
            double anchorTick = dragMode == DragMode.TRIM_RIGHT ? dragStartTick + (double) dragDurationTicks : dragStartTick;
            dragDeltaX = (int) (mouseX - (gridX + (anchorTick / MasterSequencerProject.TICKS_PER_BAR - scrollBar) * barWidth()));
            dragMouseY = mouseY;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (draggingClipId != null && button == 0) {
            MasterSequencerProject.Clip moving = findClip(draggingClipId);
            int destinationIndex = trackIndexAt(mouseY);
            if (moving != null && destinationIndex >= 0 && dragMode != DragMode.MOVE) {
                replaceClipAcrossTracks(moving, trimClip(moving, dragDeltaX), project.tracks().get(destinationIndex));
            } else if (moving != null && destinationIndex >= 0) {
                int deltaTicks = snapTicks(dragDeltaX * MasterSequencerProject.TICKS_PER_BAR / barWidth(),
                    moving.type() == MasterSequencerProject.ClipType.DRUM
                        ? MasterSequencerProject.TICKS_PER_BAR : MasterSequencerProject.TICKS_PER_BAR / 16);
                int start = clamp(dragStartTick + deltaTicks, 0,
                    (int) (project.lengthTicks() - moving.durationTicks()));
                List<MasterSequencerProject.Track> tracks = new ArrayList<>(project.tracks());
                int sourceIndex = -1;
                for (int i = 0; i < tracks.size(); i++) {
                    if (tracks.get(i).id().equals(dragTrackId)) sourceIndex = i;
                }
                if (sourceIndex >= 0) {
                    MasterSequencerProject.Track source = tracks.get(sourceIndex);
                    List<MasterSequencerProject.Clip> sourceClips = new ArrayList<>(source.clips());
                    sourceClips.removeIf(clip -> clip.id().equals(moving.id()));
                    tracks.set(sourceIndex, source.withClips(sourceClips));
                    MasterSequencerProject.Track destination = tracks.get(destinationIndex);
                    List<MasterSequencerProject.Clip> destinationClips = new ArrayList<>(destination.clips());
                    destinationClips.add(new MasterSequencerProject.Clip(moving.id(), moving.type(), moving.sourceId(),
                        start, moving.durationTicks(), moving.drumPattern(), moving.notePreview(),
                        moving.waveformPreview(), moving.sourceOffsetTicks()));
                    tracks.set(destinationIndex, destination.withClips(destinationClips));
                    updateProject(project.withTracks(tracks), UiText.string("screen.wapiticraft_tools.master_sequencer.status.clip_moved"));
                }
            }
            draggingClipId = null;
            dragTrackId = null;
            dragDeltaX = 0;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (loading) return true;
        if (mouseY >= gridY && mouseY < gridBottom) {
            if (hasControlDown()) changeZoom(deltaY > 0 ? 1 : -1);
            else if (hasShiftDown()) scrollBar = clamp(scrollBar + (deltaY > 0 ? -1 : 1), 0,
                Math.max(0, project.bars() - Math.max(1, (width - gridX - 10) / barWidth())));
            else scrollTrack = clamp(scrollTrack + (deltaY > 0 ? -1 : 1), 0,
                Math.max(0, project.tracks().size() - visibleTracks));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (loading && keyCode != 256) return true;
        if (keyCode == 257 && tempoBox != null && tempoBox.isFocused()) {
            commitFields();
            status = UiText.string("screen.wapiticraft_tools.master_sequencer.status.updated_during_playback");
            return true;
        }
        if (keyCode == 257 && trackNameBox != null && trackNameBox.isFocused()) {
            renameSelectedTrack();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private MasterSequencerProject.Clip clipAt(double mouseX, double mouseY) {
        int index = trackIndexAt(mouseY);
        if (index < 0) return null;
        MasterSequencerProject.Track track = project.tracks().get(index);
        for (int i = track.clips().size() - 1; i >= 0; i--) {
            MasterSequencerProject.Clip clip = track.clips().get(i);
            double x = gridX + (clip.startTick() / (double) MasterSequencerProject.TICKS_PER_BAR - scrollBar) * barWidth();
            double w = Math.max(12, clip.durationTicks() / (double) MasterSequencerProject.TICKS_PER_BAR * barWidth());
            int y = gridY + (index - scrollTrack) * TRACK_HEIGHT + 4;
            if (mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + TRACK_HEIGHT - 4) return clip;
        }
        return null;
    }

    private MasterSequencerProject.Clip trimClip(MasterSequencerProject.Clip clip, int deltaPixels) {
        int unit = clip.type() == MasterSequencerProject.ClipType.DRUM
            ? MasterSequencerProject.TICKS_PER_BAR : MasterSequencerProject.TICKS_PER_BAR / 16;
        int delta = snapTicks(deltaPixels * MasterSequencerProject.TICKS_PER_BAR / barWidth(), unit);
        int start = clip.startTick();
        int duration = clip.durationTicks();
        if (dragMode == DragMode.TRIM_RIGHT) {
            duration = clamp(duration + delta, unit, (int) (project.lengthTicks() - start));
        } else {
            int minimumDelta = clip.type() == MasterSequencerProject.ClipType.DRUM ? 0 : -clip.sourceOffsetTicks();
            delta = clamp(delta, minimumDelta, duration - unit);
            start += delta;
            duration -= delta;
        }
        if (clip.type() == MasterSequencerProject.ClipType.DRUM) {
            int removedBars = (start - clip.startTick()) / MasterSequencerProject.TICKS_PER_BAR;
            int bars = Math.max(1, duration / MasterSequencerProject.TICKS_PER_BAR);
            List<DrumRollDocument.Hit> hits = clip.drumPattern().hits().stream()
                .filter(hit -> hit.bar() >= removedBars && hit.bar() < removedBars + bars)
                .map(hit -> new DrumRollDocument.Hit(hit.bar() - removedBars, hit.step(), hit.drumIndex(), hit.velocity())).toList();
            return MasterSequencerProject.Clip.drum(clip.id(), clip.sourceId(), start,
                new DrumRollDocument(clip.drumPattern().tempoBpm(), bars, hits));
        }
        int offset = clip.sourceOffsetTicks() + (dragMode == DragMode.TRIM_LEFT ? start - clip.startTick() : 0);
        return new MasterSequencerProject.Clip(clip.id(), clip.type(), clip.sourceId(), start, duration,
            null, clip.notePreview(), clip.waveformPreview(), offset);
    }

    private void replaceClipAcrossTracks(MasterSequencerProject.Clip oldClip,
                                         MasterSequencerProject.Clip replacement,
                                         MasterSequencerProject.Track destination) {
        List<MasterSequencerProject.Track> tracks = new ArrayList<>(project.tracks());
        for (int i = 0; i < tracks.size(); i++) {
            MasterSequencerProject.Track track = tracks.get(i);
            List<MasterSequencerProject.Clip> clips = new ArrayList<>(track.clips());
            clips.removeIf(clip -> clip.id().equals(oldClip.id()));
            if (track.id().equals(destination.id())) clips.add(replacement);
            tracks.set(i, track.withClips(clips));
        }
        updateProject(project.withTracks(tracks), UiText.string("screen.wapiticraft_tools.master_sequencer.status.clip_trimmed"));
    }

    private static int snapTicks(int ticks, int unit) {
        return Math.round(ticks / (float) unit) * unit;
    }

    private MasterSequencerProject.Clip findClip(String id) {
        return project.tracks().stream().flatMap(track -> track.clips().stream())
            .filter(clip -> clip.id().equals(id)).findFirst().orElse(null);
    }

    private void removeClip(String id) {
        List<MasterSequencerProject.Track> tracks = project.tracks().stream().map(track -> track.withClips(
            track.clips().stream().filter(clip -> !clip.id().equals(id)).toList())).toList();
        updateProject(project.withTracks(tracks), UiText.string("screen.wapiticraft_tools.master_sequencer.status.clip_removed"));
    }

    private static boolean containsProjectId(List<MasterSequencerProject.Track> tracks, String id) {
        return tracks.stream().anyMatch(track -> track.id().equals(id)
            || track.clips().stream().anyMatch(clip -> clip.id().equals(id)));
    }

    private static int readInt(EditBox box, int fallback) {
        try { return Integer.parseInt(box.getValue()); }
        catch (NumberFormatException exception) { return fallback; }
    }

    private static int clamp(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }

    private enum DragMode { MOVE, TRIM_LEFT, TRIM_RIGHT }

    private String truncate(String value, int pixelWidth) {
        if (font.width(value) <= pixelWidth) return value;
        String result = value;
        while (!result.isEmpty() && font.width(result + "…") > pixelWidth) result = result.substring(0, result.length() - 1);
        return result.isEmpty() ? "" : result + "…";
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    public MasterSequencerProject project() { return project; }

    public ClipRequest recordingRequest() {
        if (project.tracks().isEmpty()) return null;
        int index = clamp(selectedTrackIndex, 0, project.tracks().size() - 1);
        return new ClipRequest(project, project.tracks().get(index).id(),
            Math.max(0, Math.min(playheadTick, (int) project.lengthTicks())));
    }

    /** Replaces the displayed document after an external editor or asynchronous file picker returns. */
    public void setProject(MasterSequencerProject updatedProject) {
        project = Objects.requireNonNull(updatedProject, "updatedProject");
        selectedTrackIndex = clamp(selectedTrackIndex, 0, Math.max(0, project.tracks().size() - 1));
        if (tempoBox != null) tempoBox.setValue(Integer.toString(project.tempoBpm()));
        if (barsBox != null) barsBox.setValue(Integer.toString(project.bars()));
        updateLayout();
        rebuildControls();
    }

    public void loadProject(BlockPos terminal, MasterSequencerProject loadedProject) {
        if (!terminalPos.equals(terminal)) return;
        loading = false;
        setProject(loadedProject);
        setStatus(UiText.string("screen.wapiticraft_tools.master_sequencer.status.project_loaded"));
    }

    public void setLoading(boolean loading) {
        this.loading = loading;
    }

    public void setConnections(int pianos, int microphones, int amplifiers, int drums) {
        linkedPianos = clamp(pianos, 0, 128);
        linkedMicrophones = clamp(microphones, 0, 128);
        linkedAmplifiers = clamp(amplifiers, 0, 128);
        linkedDrumOutputs = clamp(drums, 0, 128);
        connectionsKnown = true;
    }

    public void setStatus(String message) {
        status = Objects.requireNonNullElse(message, "");
    }

    public void updatePlayhead(BlockPos terminal, int tick, boolean playing) {
        if (!terminalPos.equals(terminal)) return;
        playheadTick = Math.max(0, Math.min(tick, (int) project.lengthTicks()));
        playbackActive = playing;
    }

    public record ClipRequest(MasterSequencerProject project, String trackId, int startTick) {}

    public record Callbacks(Consumer<MasterSequencerProject> onProjectChanged,
                            Function<ClipRequest, MasterSequencerProject> onCreateClip,
                            Consumer<MasterSequencerProject> onPlay, Runnable onStop,
                            Runnable onRecordToggle, java.util.function.BooleanSupplier isRecording) {
        public Callbacks {
            Objects.requireNonNull(onProjectChanged, "onProjectChanged");
            // May remain null until the external MIDI/drum/audio clip picker is wired.
            Objects.requireNonNull(onPlay, "onPlay");
            Objects.requireNonNull(onStop, "onStop");
            Objects.requireNonNull(onRecordToggle, "onRecordToggle");
            Objects.requireNonNull(isRecording, "isRecording");
        }
    }
}
