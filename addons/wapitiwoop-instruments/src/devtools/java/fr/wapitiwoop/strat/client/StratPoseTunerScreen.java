package fr.wapitiwoop.strat.client;

import fr.wapitiwoop.strat.WapitiStrat;
import fr.wapitiwoop.strat.network.StratPoseSavePayload;
import fr.wapitiwoop.strat.pose.StratPoseConfig;
import fr.wapitiwoop.strat.pose.StratPoseSettings;
import fr.wapitiwoop.strat.pose.InstrumentPoseProfile;
import fr.wapitiwoop.strat.pose.InstrumentPoseProfiles;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

/** Compact in-game administrator editor for instrument transforms and four synchronized performance poses. */
public final class StratPoseTunerScreen extends Screen {
    private static final int UI_WIDTH = 400, UI_HEIGHT = 200;
    private static final int PAGE_GUITAR = 0, PAGE_STATES = 1;
    private int page = PAGE_STATES;
    private int state = StratPoseConfig.CONNECTED;
    private ResourceLocation instrument = InstrumentPoseProfiles.defaultId();
    private int stateView; // 0 = body pose, 1 = guitar transform
    private int component;
    private int guitarSection;
    private boolean authorized;
    private boolean dirty;
    private StratPoseConfig draft = StratPoseConfig.defaults();
    private StratPoseConfig serverConfig = StratPoseConfig.defaults();
    private String status = "";
    private int editingRow = -1;
    private String editBuffer = "";
    private boolean editingStep;
    private boolean stepEditStarted;
    private String stepEditBuffer = "";

    public StratPoseTunerScreen() { this(InstrumentPoseProfiles.defaultId()); }

    public StratPoseTunerScreen(ResourceLocation instrument) {
        super(Component.translatable("screen.wapiti_strat.pose_tuner"));
        this.instrument = InstrumentPoseProfiles.get(instrument).isPresent() ? instrument : InstrumentPoseProfiles.defaultId();
        this.draft = StratPoseSettings.get(this.instrument);
        this.serverConfig = this.draft.copy();
        StratArmAnimation.setCalibrationActive(true);
        ArmPoseCalibration.preview = true;
        ArmPoseCalibration.captureStartingPose = false;
        ArmPoseCalibration.initialized = true;
        loadCalibrationValues();
        status = text("screen.wapiti_strat.pose.waiting_server");
    }

    private float uiScale() {
        return Math.min(1.0F, Math.min((width / 3.0F) / UI_WIDTH, (height / 2.0F) / UI_HEIGHT));
    }
    private int panelLeft() { return 6; }
    private int panelTop() { return height - 6 - Math.round(UI_HEIGHT * uiScale()); }

    void openForAdmin(ResourceLocation instrument, StratPoseConfig config) {
        this.instrument = instrument;
        authorized = true;
        draft = config.copy(); serverConfig = config.copy(); StratPoseSettings.set(instrument, config);
        dirty = false;
        loadCalibrationValues();
        status = text("screen.wapiti_strat.pose.server_loaded");
    }

    void receiveWorldConfig(ResourceLocation instrument, StratPoseConfig config) {
        if (!this.instrument.equals(instrument)) { StratPoseSettings.set(instrument, config); return; }
        if (dirty) return;
        serverConfig = config.copy();
        draft = config.copy();
        StratPoseSettings.set(instrument, config);
        loadCalibrationValues();
    }

    void saveAccepted(ResourceLocation instrument, StratPoseConfig config) {
        if (!this.instrument.equals(instrument)) return;
        draft = config.copy(); serverConfig = config.copy(); StratPoseSettings.set(instrument, config); dirty = false; loadCalibrationValues();
        status = text("screen.wapiti_strat.pose.saved");
    }

    void saveRejected(ResourceLocation instrument, StratPoseConfig config) {
        if (!this.instrument.equals(instrument)) return;
        draft = config.copy(); serverConfig = config.copy(); StratPoseSettings.set(instrument, config); dirty = false; loadCalibrationValues();
        status = text("screen.wapiti_strat.pose.save_denied");
    }

    static float[] previewGuitarTransform() { return active().draft.guitarTransform(active().state); }
    static ResourceLocation previewInstrument() { return active().instrument; }
    private static StratPoseTunerScreen active() {
        return (StratPoseTunerScreen) Minecraft.getInstance().screen;
    }

    private void loadCalibrationValues() {
        loadArm(ArmPoseCalibration.LEFT, StratPoseConfig.LEFT_X);
        loadArm(ArmPoseCalibration.RIGHT, StratPoseConfig.RIGHT_X);
        loadArm(ArmPoseCalibration.HEAD, StratPoseConfig.HEAD_X);
    }

    private void loadArm(ArmPoseCalibration.Arm arm, int base) {
        arm.x = draft.get(state, base); arm.y = draft.get(state, base + 1); arm.z = draft.get(state, base + 2);
    }

    private float scale() { return uiScale(); }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        float scale = scale();
        int left = panelLeft(), top = panelTop();
        double ux = (mouseX - left) / scale, uy = (mouseY - top) / scale;
        graphics.pose().pushPose();
        graphics.pose().translate(left, top, 0);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.fill(0, 0, UI_WIDTH, UI_HEIGHT, 0xE6111712);
        graphics.renderOutline(0, 0, UI_WIDTH, UI_HEIGHT, 0xFFD6AA3B);
        drawText(graphics, title.getString(), 8, 5, 220, 0xFFFFCC57, true);
        renderInstrumentSelector(graphics, ux, uy);
        button(graphics, 7, 18, 190, 17, text("screen.wapiti_strat.pose.page_object"), page == PAGE_GUITAR, ux, uy);
        button(graphics, 203, 18, 190, 17, text("screen.wapiti_strat.pose.page_states"), page == PAGE_STATES, ux, uy);
        if (page == PAGE_GUITAR) renderGuitarPage(graphics, ux, uy);
        else renderStatesPage(graphics, ux, uy);
        drawText(graphics, status, 8, 163, UI_WIDTH - 16, 0xFFB8C8B5, false);
        button(graphics, 7, 178, 94, 16, text("screen.wapiti_strat.pose.copy_short"), false, ux, uy);
        button(graphics, 105, 178, 94, 16, text("screen.wapiti_strat.pose.reset_short"), false, ux, uy);
        button(graphics, 203, 178, 94, 16, text("screen.wapiti_strat.pose.save"), false, ux, uy);
        button(graphics, 301, 178, 92, 16, text("screen.wapiti_strat.pose.close"), false, ux, uy);
        graphics.pose().popPose();
    }

    private void renderInstrumentSelector(GuiGraphics graphics, double mx, double my) {
        var profiles = InstrumentPoseProfiles.all();
        if (profiles.size() <= 1) return;
        InstrumentPoseProfile profile = InstrumentPoseProfiles.get(instrument).orElse(profiles.iterator().next());
        drawText(graphics, profile.displayName().getString(), 235, 5, 118, 0xFFFFCC57, false);
        button(graphics, 356, 3, 17, 16, "<", false, mx, my);
        button(graphics, 376, 3, 17, 16, ">", false, mx, my);
    }

    private void changeInstrument(int direction) {
        var profiles = java.util.List.copyOf(InstrumentPoseProfiles.all());
        if (profiles.size() <= 1) return;
        if (dirty) { status = text("screen.wapiti_strat.pose.save_before_switch"); return; }
        int current = 0;
        for (int i = 0; i < profiles.size(); i++) if (profiles.get(i).id().equals(instrument)) { current = i; break; }
        instrument = profiles.get(Math.floorMod(current + direction, profiles.size())).id();
        draft = StratPoseSettings.get(instrument);
        serverConfig = draft.copy();
        authorized = false;
        loadCalibrationValues();
        status = text("screen.wapiti_strat.pose.waiting_server");
        PacketDistributor.sendToServer(new fr.wapitiwoop.strat.network.StratPoseRequestPayload(instrument));
    }

    private void renderGuitarPage(GuiGraphics graphics, double mx, double my) {
        ArmPoseCalibration.preview = false;
        // Hand-held guitar placement belongs to each performance state on the POSES page.
        // This page is deliberately limited to the two non-performance item contexts.
        if (StratPoseTuning.mode == 0) StratPoseTuning.mode = 1;
        String[] modes = {"screen.wapiti_strat.pose.mode_icon", "screen.wapiti_strat.pose.mode_stand"};
        int[] contextModes = {1, 2};
        for (int i = 0; i < modes.length; i++) button(graphics, 7 + i * 196, 40, 190, 16,
            text(modes[i]), StratPoseTuning.mode == contextModes[i], mx, my);
        String[] sections = {"screen.wapiti_strat.pose.section_position", "screen.wapiti_strat.pose.section_rotation", "screen.wapiti_strat.pose.section_scale"};
        for (int i = 0; i < 3; i++) button(graphics, 7 + i * 131, 59, 126, 16, text(sections[i]), guitarSection == i, mx, my);
        for (int row = 0; row < 3; row++) {
            if (guitarSection == 2 && row > 0) continue;
            int y = 82 + row * 22;
            drawText(graphics, guitarSection == 2 ? "SCALE" : new String[]{"X", "Y", "Z"}[row], 9, y + 4, 56, 0xFFFFFFFF, false);
            drawControlRow(graphics, y, globalGuitarValue(row), guitarSection == 2 ? "x" : guitarSection == 0 ? "px" : "°", row, mx, my);
        }
        drawStepPicker(graphics, 82, mx, my);
        drawText(graphics, text("screen.wapiti_strat.pose.step_help"), 262, 104, 134, 0xFFB8C8B5, true);
    }

    private void renderStatesPage(GuiGraphics graphics, double mx, double my) {
        ArmPoseCalibration.preview = true;
        String[] states = {"screen.wapiti_strat.pose.state_idle", "screen.wapiti_strat.pose.state_connected",
            "screen.wapiti_strat.pose.state_playing_1", "screen.wapiti_strat.pose.state_playing_2"};
        for (int i = 0; i < states.length; i++) button(graphics, 7 + i * 97, 40, 93, 16, text(states[i]), state == i, mx, my);
        button(graphics, 7, 59, 190, 16, text("screen.wapiti_strat.pose.view_pose"), stateView == 0, mx, my);
        button(graphics, 203, 59, 190, 16, text("screen.wapiti_strat.pose.view_guitar"), stateView == 1, mx, my);

        if (stateView == 1) {
            String[] sections = {"screen.wapiti_strat.pose.section_position", "screen.wapiti_strat.pose.section_rotation", "screen.wapiti_strat.pose.section_scale"};
            int sectionWidth = 126;
            int sectionSpacing = 131;
            for (int i = 0; i < 3; i++) button(graphics, 7 + i * sectionSpacing, 79, sectionWidth, 16,
                text(sections[i]), guitarSection == i, mx, my);
        } else {
            String[] parts = {"screen.wapiti_strat.pose.part_left", "screen.wapiti_strat.pose.part_right", "screen.wapiti_strat.pose.part_head"};
            int partWidth = 126;
            int partSpacing = 131;
            for (int i = 0; i < 3; i++) button(graphics, 7 + i * partSpacing, 79, partWidth, 16,
                text(parts[i]), component == i, mx, my);
        }

        for (int row = 0; row < 3; row++) {
            if (stateView == 1 && guitarSection == 2 && row > 0) continue;
            int y = 101 + row * 21;
            int index = configIndex(row);
            String label = stateView == 1
                ? guitarSection == 2 ? "SCALE" : new String[]{"X", "Y", "Z"}[row]
                : new String[]{"ROT X", "ROT Y", "ROT Z"}[row];
            drawText(graphics, label, 9, y + 4, 56, 0xFFFFFFFF, false);
            String unit = stateView == 0 || guitarSection == 1 ? "°" : guitarSection == 0 ? "px" : "x";
            drawControlRow(graphics, y, draft.get(state, index), unit, row, mx, my);
        }
        drawStepPicker(graphics, 101, mx, my);
        drawText(graphics, text("screen.wapiti_strat.pose.step_help"), 262, 123, 134, 0xFFB8C8B5, true);
    }

    private void drawStepPicker(GuiGraphics graphics, int y, double mx, double my) {
        int category = stepCategory();
        String unit = category == 0 ? "px" : category == 2 ? "x" : "°";
        String value = editingStep ? stepEditBuffer + unit : "STEP " + fmtStep(StratPoseTuning.step(category)) + unit;
        button(graphics, 262, y, 20, 18, "−", false, mx, my);
        button(graphics, 285, y, 88, 18, value, false, mx, my);
        button(graphics, 376, y, 20, 18, "+", false, mx, my);
    }

    private int stepCategory() {
        if (page == PAGE_GUITAR) return guitarSection;
        return stateView == 1 ? guitarSection : 1;
    }

    private int configIndex(int row) {
        if (stateView == 0 && component == 0) return StratPoseConfig.LEFT_X + row;
        if (stateView == 0 && component == 1) return StratPoseConfig.RIGHT_X + row;
        if (stateView == 0 && component == 2) return StratPoseConfig.HEAD_X + row;
        if (guitarSection == 0) return StratPoseConfig.GUITAR_X + row;
        if (guitarSection == 1) return StratPoseConfig.GUITAR_RX + row;
        return StratPoseConfig.GUITAR_SCALE;
    }

    private int contextValueIndex(int row) {
        // Context transforms are stored as [rotX, rotY, rotZ, posX, posY, posZ, scale],
        // unlike animation poses where guitar values begin at GUITAR_RX (index 9).
        return guitarSection == 0 ? 3 + row
            : guitarSection == 1 ? row : StratPoseConfig.CONTEXT_VALUE_COUNT - 1;
    }
    private float globalGuitarValue(int row) { return draft.getContext(StratPoseTuning.mode, contextValueIndex(row)); }

    private void drawControlRow(GuiGraphics graphics, int y, float value, String unit, int row, double mx, double my) {
        button(graphics, 86, y, 22, 18, "−", false, mx, my);
        String shown = editingRow == row ? editBuffer : String.format(Locale.ROOT,
            (unit.equals("x") ? "%.3f%s" : "%.2f%s"), value, unit);
        button(graphics, 112, y, 116, 18, shown, false, mx, my);
        button(graphics, 232, y, 22, 18, "+", false, mx, my);
    }

    private void button(GuiGraphics graphics, int x, int y, int w, int h, String label, boolean active, double mx, double my) {
        boolean hovered = mx >= x && mx < x + w && my >= y && my < y + h;
        int fill = active ? 0xFF625A3B : hovered ? 0xFF555B52 : 0xFF3B403A;
        graphics.fill(x, y, x + w, y + h, fill);
        graphics.renderOutline(x, y, w, h, active ? 0xFFFFCC57 : 0xFF91998C);
        drawText(graphics, label, x + 2, y + Math.max(2, (h - 9) / 2), w - 4, 0xFFFFFFFF, true);
    }

    private void drawText(GuiGraphics graphics, String value, int x, int y, int maxWidth, int color, boolean centered) {
        String clipped = font.plainSubstrByWidth(value, Math.max(1, maxWidth));
        if (centered) graphics.drawCenteredString(font, clipped, x + maxWidth / 2, y, color);
        else graphics.drawString(font, clipped, x, y, color, false);
    }

    private int currentRowY(int row) { return page == PAGE_STATES ? 101 + row * 21 : 82 + row * 22; }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        float scale = uiScale();
        double x = (mouseX - panelLeft()) / scale, y = (mouseY - panelTop()) / scale;
        if (button != 0 && button != 1) return super.mouseClicked(mouseX, mouseY, button);
        if (!authorized) {
            if (hit(x, y, 301, 178, 92, 16)) onClose();
            return true;
        }
        if (editingStep && !hit(x, y, 285, page == PAGE_GUITAR ? 82 : 101, 88, 18)) commitStep();
        if (editingRow >= 0) commitEdit();
        if (hit(x, y, 356, 3, 17, 16) && InstrumentPoseProfiles.all().size() > 1) { changeInstrument(-1); return true; }
        if (hit(x, y, 376, 3, 17, 16) && InstrumentPoseProfiles.all().size() > 1) { changeInstrument(1); return true; }
        if (hit(x, y, 7, 18, 190, 17)) { page = PAGE_GUITAR; ArmPoseCalibration.preview = false; editingRow = -1; return true; }
        if (hit(x, y, 203, 18, 190, 17)) { page = PAGE_STATES; ArmPoseCalibration.preview = true; loadCalibrationValues(); editingRow = -1; return true; }
        if (page == PAGE_GUITAR) {
            if (hit(x, y, 7, 40, 190, 16)) { StratPoseTuning.mode = 1; return true; }
            if (hit(x, y, 203, 40, 190, 16)) { StratPoseTuning.mode = 2; return true; }
            for (int i = 0; i < 3; i++) if (hit(x, y, 7 + i * 131, 59, 126, 16)) { guitarSection = i; return true; }
        } else {
            for (int i = 0; i < 4; i++) if (hit(x, y, 7 + i * 97, 40, 93, 16)) { state = i; loadCalibrationValues(); return true; }
            if (hit(x, y, 7, 59, 190, 16)) { stateView = 0; return true; }
            if (hit(x, y, 203, 59, 190, 16)) { stateView = 1; return true; }
            if (stateView == 1) {
                int sectionWidth = 126;
                int sectionSpacing = 131;
                for (int i = 0; i < 3; i++) if (hit(x, y, 7 + i * sectionSpacing, 79, sectionWidth, 16)) {
                    guitarSection = i; return true;
                }
            } else {
                int partWidth = 126;
                int partSpacing = 131;
                for (int i = 0; i < 3; i++) if (hit(x, y, 7 + i * partSpacing, 79, partWidth, 16)) {
                    component = i; loadCalibrationValues(); return true;
                }
            }
        }
        int stepY = page == PAGE_GUITAR ? 82 : 101;
        if (hit(x, y, 262, stepY, 20, 18)) { editingRow = -1; editingStep = false; StratPoseTuning.cycleStep(stepCategory(), -1); return true; }
        if (hit(x, y, 376, stepY, 20, 18)) { editingRow = -1; editingStep = false; StratPoseTuning.cycleStep(stepCategory(), 1); return true; }
        if (hit(x, y, 285, stepY, 88, 18)) {
            editingRow = -1; editingStep = true; stepEditStarted = false;
            stepEditBuffer = fmtStep(StratPoseTuning.step(stepCategory())); return true;
        }
        for (int row = 0; row < 3; row++) {
            if ((page == PAGE_GUITAR && guitarSection == 2 && row > 0)
                || (page == PAGE_STATES && stateView == 1 && guitarSection == 2 && row > 0)) continue;
            int ry = currentRowY(row);
            if (hit(x, y, 86, ry, 22, 18)) { adjust(row, -1); return true; }
            if (hit(x, y, 232, ry, 22, 18)) { adjust(row, 1); return true; }
            if (hit(x, y, 112, ry, 116, 18)) {
                if (button == 1) cycleStep(-1); else { editingStep = false; editingRow = row; editBuffer = fmt(currentValue(row)); }
                return true;
            }
        }
        if (hit(x, y, 7, 178, 94, 16)) { copyValues(); return true; }
        if (hit(x, y, 105, 178, 94, 16)) { resetSelected(); return true; }
        if (hit(x, y, 203, 178, 94, 16)) { saveToServer(); return true; }
        if (hit(x, y, 301, 178, 92, 16)) { onClose(); return true; }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void adjust(int row, int direction) {
        if (page == PAGE_GUITAR) {
            int index = contextValueIndex(row);
            float step = guitarSection == 0 ? StratPoseTuning.positionStep() : guitarSection == 1 ? StratPoseTuning.rotationStep() : StratPoseTuning.scaleStep();
            float min = guitarSection == 0 ? -64.0F : guitarSection == 2 ? .25F : -360.0F;
            float max = guitarSection == 0 ? 64.0F : guitarSection == 2 ? 8.0F : 360.0F;
            draft.setContext(StratPoseTuning.mode, index, clamp(draft.getContext(StratPoseTuning.mode, index) + direction * step, min, max));
            dirty = true; StratPoseSettings.set(instrument, draft); status = text("screen.wapiti_strat.pose.unsaved");
            return;
        }
        int index = configIndex(row);
        float step = stateView == 1 && guitarSection == 0 ? StratPoseTuning.positionStep()
            : stateView == 1 && guitarSection == 2 ? StratPoseTuning.scaleStep() : StratPoseTuning.rotationStep();
        float min = stateView == 1 && guitarSection == 0 ? -64.0F : stateView == 1 && guitarSection == 2 ? 0.25F : -360.0F;
        float max = stateView == 1 && guitarSection == 0 ? 64.0F : stateView == 1 && guitarSection == 2 ? 8.0F : 360.0F;
        draft.set(state, index, clamp(draft.get(state, index) + direction * step, min, max));
        dirty = true; StratPoseSettings.set(instrument, draft); status = text("screen.wapiti_strat.pose.unsaved");
        loadCalibrationValues();
    }

    private float currentValue(int row) {
        if (page == PAGE_STATES) return draft.get(state, configIndex(row));
        return globalGuitarValue(row);
    }

    private void cycleStep(int direction) { StratPoseTuning.cycleStep(stepCategory(), direction); }

    private void resetSelected() {
        if (page == PAGE_GUITAR) {
            StratPoseConfig defaults = InstrumentPoseProfiles.defaults(instrument);
            for (int i = 0; i < StratPoseConfig.CONTEXT_VALUE_COUNT; i++) draft.setContext(StratPoseTuning.mode, i, defaults.getContext(StratPoseTuning.mode, i));
            dirty = true; StratPoseSettings.set(instrument, draft);
        }
        else {
            int base = stateView == 0
                ? component == 0 ? StratPoseConfig.LEFT_X : component == 1 ? StratPoseConfig.RIGHT_X : StratPoseConfig.HEAD_X
                : -1;
            if (base >= 0) {
                StratPoseConfig defaults = InstrumentPoseProfiles.defaults(instrument);
                for (int axis = 0; axis < 3; axis++) draft.set(state, base + axis, defaults.get(state, base + axis));
            } else if (guitarSection == 2) draft.set(state, StratPoseConfig.GUITAR_SCALE,
                InstrumentPoseProfiles.defaults(instrument).get(state, StratPoseConfig.GUITAR_SCALE));
            else {
                StratPoseConfig defaults = InstrumentPoseProfiles.defaults(instrument);
                int start = guitarSection == 0 ? StratPoseConfig.GUITAR_X : StratPoseConfig.GUITAR_RX;
                for (int axis = 0; axis < 3; axis++) draft.set(state, start + axis, defaults.get(state, start + axis));
            }
            dirty = true; StratPoseSettings.set(instrument, draft);
            loadCalibrationValues();
        }
        status = text("screen.wapiti_strat.pose.reset_done");
    }

    private void copyValues() {
        String value;
        if (page == PAGE_STATES) {
            String[] names = {"Idle", "Connected", "Playing Pos1", "Playing Pos2"};
            if (stateView == 1) {
                value = String.format(Locale.ROOT, "%s guitar rotation=[%.2f, %.2f, %.2f], translation=[%.2f, %.2f, %.2f], scale=%.3f",
                    names[state], draft.get(state, StratPoseConfig.GUITAR_RX), draft.get(state, StratPoseConfig.GUITAR_RY),
                    draft.get(state, StratPoseConfig.GUITAR_RZ), draft.get(state, StratPoseConfig.GUITAR_X),
                    draft.get(state, StratPoseConfig.GUITAR_Y), draft.get(state, StratPoseConfig.GUITAR_Z), draft.get(state, StratPoseConfig.GUITAR_SCALE));
            } else value = names[state] + " " + ArmPoseCalibration.values();
        } else {
            String context = switch (StratPoseTuning.mode) { case 1 -> "gui"; case 2 -> "fixed"; default -> "thirdperson"; };
            value = String.format(Locale.ROOT, "%s rotation=[%.2f, %.2f, %.2f], translation=[%.2f, %.2f, %.2f], scale=%.3f",
                context, draft.getContext(StratPoseTuning.mode, 0), draft.getContext(StratPoseTuning.mode, 1), draft.getContext(StratPoseTuning.mode, 2),
                draft.getContext(StratPoseTuning.mode, 3), draft.getContext(StratPoseTuning.mode, 4), draft.getContext(StratPoseTuning.mode, 5), draft.getContext(StratPoseTuning.mode, 6));
        }
        Minecraft.getInstance().keyboardHandler.setClipboard(value);
        status = text("screen.wapiti_strat.pose.copied");
    }

    private void saveToServer() {
        if (!authorized) { status = text("screen.wapiti_strat.pose.admin_only"); return; }
        if (!draft.isValid()) { status = text("screen.wapiti_strat.pose.invalid"); return; }
        PacketDistributor.sendToServer(new StratPoseSavePayload(instrument, draft.copy()));
        status = text("screen.wapiti_strat.pose.saving");
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (editingStep) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) { commitStep(); return true; }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) { editingStep = false; return true; }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                if (!stepEditStarted) { stepEditBuffer = ""; stepEditStarted = true; }
                else if (!stepEditBuffer.isEmpty()) stepEditBuffer = stepEditBuffer.substring(0, stepEditBuffer.length() - 1);
                return true;
            }
            return true;
        }
        if (editingRow >= 0) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) { commitEdit(); return true; }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) { editingRow = -1; return true; }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !editBuffer.isEmpty()) { editBuffer = editBuffer.substring(0, editBuffer.length() - 1); return true; }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
    @Override public boolean charTyped(char c, int modifiers) {
        if (editingStep) {
            if ((c >= '0' && c <= '9') || c == '.' || c == ',') {
                if (!stepEditStarted) { stepEditBuffer = ""; stepEditStarted = true; }
                if (stepEditBuffer.length() < 12) stepEditBuffer += c == ',' ? '.' : c;
            }
            return true;
        }
        if (editingRow < 0) return super.charTyped(c, modifiers);
        if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.') if (editBuffer.length() < 12) editBuffer += c;
        return true;
    }

    private void commitStep() {
        try {
            float value = Float.parseFloat(stepEditBuffer);
            int category = stepCategory();
            float max = category == 0 ? 64.0F : category == 2 ? 7.75F : 360.0F;
            if (Float.isFinite(value) && value >= 0.01F && value <= max) StratPoseTuning.setCustomStep(category, value);
        } catch (NumberFormatException ignored) { }
        editingStep = false;
    }
    private void commitEdit() {
        try {
            float entered = Float.parseFloat(editBuffer);
            if (page == PAGE_GUITAR) {
                int index = contextValueIndex(editingRow);
                float min = guitarSection == 0 ? -64 : guitarSection == 2 ? .25F : -360;
                float max = guitarSection == 0 ? 64 : guitarSection == 2 ? 8 : 360;
                draft.setContext(StratPoseTuning.mode, index, clamp(entered, min, max)); dirty = true; StratPoseSettings.set(instrument, draft);
            } else {
                int index = configIndex(editingRow);
                float min = stateView == 1 && guitarSection == 0 ? -64 : stateView == 1 && guitarSection == 2 ? .25F : -360;
                float max = stateView == 1 && guitarSection == 0 ? 64 : stateView == 1 && guitarSection == 2 ? 8 : 360;
                draft.set(state, index, clamp(entered, min, max)); dirty = true; loadCalibrationValues(); StratPoseSettings.set(instrument, draft);
            }
        } catch (NumberFormatException ignored) { }
        editingRow = -1;
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        float scale = uiScale(); double x = (mouseX - panelLeft()) / scale, y = (mouseY - panelTop()) / scale;
        int stepY = page == PAGE_GUITAR ? 82 : 101;
        if (hit(x, y, 262, stepY, 134, 18)) { cycleStep(scrollY > 0 ? 1 : -1); return true; }
        for (int row = 0; row < 3; row++) {
            if ((page == PAGE_GUITAR && guitarSection == 2 && row > 0) || (page == PAGE_STATES && stateView == 1 && guitarSection == 2 && row > 0)) continue;
            int ry = currentRowY(row);
            if (hit(x, y, 86, ry, 168, 18)) { adjust(row, scrollY > 0 ? 1 : -1); return true; }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private String text(String key) { return Component.translatable(key).getString(); }
    private String text(String key, String arg) { return Component.translatable(key, arg).getString(); }
    private static String fmt(float value) { return String.format(Locale.ROOT, "%.2f", value); }
    private static String fmtStep(float value) {
        String formatted = String.format(Locale.ROOT, "%.4f", value);
        return formatted.replaceAll("0+$", "").replaceAll("\\.$", "");
    }
    private static boolean hit(double x, double y, int bx, int by, int bw, int bh) { return x >= bx && x < bx + bw && y >= by && y < by + bh; }
    private static float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }

    @Override public void onClose() { if (dirty) StratPoseSettings.set(instrument, serverConfig); ArmPoseCalibration.preview = false; StratArmAnimation.setCalibrationActive(false); super.onClose(); }
    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }
    @Override public boolean isPauseScreen() { return false; }
}
