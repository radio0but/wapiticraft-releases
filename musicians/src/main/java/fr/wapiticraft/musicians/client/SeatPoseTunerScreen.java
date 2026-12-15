package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.MusicianEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Locale;
import java.util.UUID;

/** Client-only, temporary pose editor for the exact musician targeted at open time. */
final class SeatPoseTunerScreen extends Screen {
    private static final int PANEL_WIDTH = 440, PANEL_HEIGHT = 326;
    private static final int SEAT_VIEW = 0, LEFT_STICK_VIEW = 1, RIGHT_STICK_VIEW = 2;
    private static final String[] SEAT_AXES = {"axis_x", "axis_y", "axis_z", "axis_yaw"};
    private static final String[] STICK_AXES = {"axis_x", "axis_y", "axis_z", "axis_pitch", "axis_yaw", "axis_roll"};

    private SeatPoseCalibration.Instrument instrument;
    private int view = SEAT_VIEW;
    private UUID target;
    private int targetEntityId = -1;
    private String targetName = "";
    private boolean coarseStep;
    private String statusKey = "";
    private final EditBox[] values = new EditBox[6];
    private Button pianoButton, drumsButton, seatButton, leftStickButton, rightStickButton, stepButton;

    private SeatPoseTunerScreen(Target initialTarget) {
        super(Component.translatable("screen.wapiticraft_musicians.seat_pose.title"));
        instrument = initialTarget.instrument();
        target = initialTarget.musician().getUUID();
        targetEntityId = initialTarget.musician().getId();
        targetName = initialTarget.musician().getName().getString();
        SeatPoseCalibration.activate(instrument, target);
    }

    static SeatPoseTunerScreen forAimedMusician() {
        Target aimed = aimedTarget();
        return aimed == null ? null : new SeatPoseTunerScreen(aimed);
    }

    @Override protected void init() {
        int left = left(), top = top();
        pianoButton = addRenderableWidget(Button.builder(instrumentLabel(SeatPoseCalibration.PIANO),
                        b -> selectInstrument(SeatPoseCalibration.PIANO))
                .bounds(left + 12, top + 28, 132, 20).build());
        drumsButton = addRenderableWidget(Button.builder(instrumentLabel(SeatPoseCalibration.DRUMS),
                        b -> selectInstrument(SeatPoseCalibration.DRUMS))
                .bounds(left + 150, top + 28, 132, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.seat_pose.refresh_target"),
                        b -> refreshTarget()).bounds(left + 292, top + 28, 136, 20).build());

        seatButton = addRenderableWidget(Button.builder(viewLabel(SEAT_VIEW), b -> selectView(SEAT_VIEW))
                .bounds(left + 12, top + 53, 132, 20).build());
        leftStickButton = addRenderableWidget(Button.builder(viewLabel(LEFT_STICK_VIEW), b -> selectView(LEFT_STICK_VIEW))
                .bounds(left + 150, top + 53, 132, 20).build());
        rightStickButton = addRenderableWidget(Button.builder(viewLabel(RIGHT_STICK_VIEW), b -> selectView(RIGHT_STICK_VIEW))
                .bounds(left + 288, top + 53, 140, 20).build());
        addRenderableWidget(Button.builder(stepLabel(), b -> toggleStep())
                .bounds(left + 292, top + 82, 136, 19).build());
        stepButton = (Button) children().get(children().size() - 1);

        for (int axis = 0; axis < values.length; axis++) {
            final int i = axis;
            int rowY = top + 111 + axis * 23;
            addRenderableWidget(Button.builder(Component.literal("−"), b -> adjust(i, -1))
                    .bounds(left + 126, rowY, 24, 18).build());
            EditBox input = new EditBox(font, left + 157, rowY + 1, 210, 16, axisLabel(axis));
            input.setMaxLength(18);
            input.setFilter(v -> v.isEmpty() || v.matches("-?\\d{0,3}(\\.\\d{0,6})?"));
            input.setResponder(v -> updateAxis(i, v));
            values[axis] = addRenderableWidget(input);
            addRenderableWidget(Button.builder(Component.literal("+"), b -> adjust(i, 1))
                    .bounds(left + 374, rowY, 24, 18).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.seat_pose.reset"),
                        b -> resetValues()).bounds(left + 12, top + 292, 112, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.seat_pose.copy"),
                        b -> copyValues()).bounds(left + 132, top + 292, 144, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.seat_pose.done"),
                        b -> onClose()).bounds(left + 340, top + 292, 88, 20).build());
        refreshValues();
        refreshViewButtons();
    }

    private int left() { return (width - PANEL_WIDTH) / 2; }
    private int top() { return (height - PANEL_HEIGHT) / 2; }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = left(), top = top();
        graphics.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xE6121714);
        graphics.renderOutline(left, top, PANEL_WIDTH, PANEL_HEIGHT, 0xFFD6AA3B);
        graphics.drawCenteredString(font, title, width / 2, top + 8, 0xFFFFCC57);
        Component targetLabel = target == null
                ? Component.translatable("screen.wapiticraft_musicians.seat_pose.no_target",
                    Component.translatable("screen.wapiticraft_musicians.seat_pose.instrument." + instrument.key()))
                : Component.translatable("screen.wapiticraft_musicians.seat_pose.target", targetName,
                    Component.translatable("screen.wapiticraft_musicians.seat_pose.instrument." + instrument.key()));
        graphics.drawString(font, targetLabel, left + 12, top + 78, target == null ? 0xFFFF7777 : 0xFFB8C8B5, false);
        graphics.drawString(font, Component.translatable(view == SEAT_VIEW
                        ? "screen.wapiticraft_musicians.seat_pose.axes_help"
                        : "screen.wapiticraft_musicians.seat_pose.stick_axes_help"),
                left + 12, top + 99, 0xFFFFFFFF, false);
        int count = axisCount();
        for (int axis = 0; axis < count; axis++) {
            int rowY = top + 116 + axis * 23;
            graphics.drawString(font, axisLabel(axis), left + 12, rowY + 5, 0xFFE7E7E7, false);
            if (values[axis] != null) values[axis].visible = true;
        }
        for (int axis = count; axis < values.length; axis++) if (values[axis] != null) values[axis].visible = false;
        if (!statusKey.isEmpty()) graphics.drawCenteredString(font, Component.translatable(statusKey),
                width / 2, top + 274, 0xFFB8C8B5);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void selectInstrument(SeatPoseCalibration.Instrument next) {
        instrument = next;
        if (targetInstrument() != next) setTarget(null);
        if (next != SeatPoseCalibration.DRUMS && view != SEAT_VIEW) view = SEAT_VIEW;
        SeatPoseCalibration.select(instrument, target);
        refreshValues(); refreshViewButtons();
        pianoButton.setMessage(instrumentLabel(SeatPoseCalibration.PIANO));
        drumsButton.setMessage(instrumentLabel(SeatPoseCalibration.DRUMS));
    }

    private Component instrumentLabel(SeatPoseCalibration.Instrument value) {
        return Component.translatable("screen.wapiticraft_musicians.seat_pose.instrument_button." + value.key()
                + (value == instrument ? "selected" : ""));
    }

    private Component viewLabel(int value) {
        String key = switch (value) {
            case LEFT_STICK_VIEW -> "left_stick";
            case RIGHT_STICK_VIEW -> "right_stick";
            default -> "seat";
        };
        return Component.translatable("screen.wapiticraft_musicians.seat_pose.view." + key
                + (value == view ? ".selected" : ""));
    }

    private void refreshViewButtons() {
        if (seatButton == null) return;
        seatButton.setMessage(viewLabel(SEAT_VIEW));
        leftStickButton.setMessage(viewLabel(LEFT_STICK_VIEW));
        rightStickButton.setMessage(viewLabel(RIGHT_STICK_VIEW));
        leftStickButton.active = rightStickButton.active = instrument == SeatPoseCalibration.DRUMS;
    }

    private void selectView(int next) {
        if (next != SEAT_VIEW && instrument != SeatPoseCalibration.DRUMS) return;
        view = next;
        refreshValues(); refreshViewButtons();
    }

    private void refreshTarget() {
        Target aimed = aimedTarget();
        setTarget(aimed != null && aimed.instrument() == instrument ? aimed : null);
        statusKey = target == null ? "screen.wapiticraft_musicians.seat_pose.capture_failed" : "";
    }

    private void setTarget(Target found) {
        target = found == null ? null : found.musician().getUUID();
        targetEntityId = found == null ? -1 : found.musician().getId();
        targetName = found == null ? "" : found.musician().getName().getString();
        SeatPoseCalibration.target(target);
    }

    private SeatPoseCalibration.Instrument targetInstrument() {
        Minecraft minecraft = Minecraft.getInstance();
        if (target == null || minecraft.level == null) return null;
        var entity = minecraft.level.getEntity(targetEntityId);
        return entity instanceof MusicianEntity musician && target.equals(musician.getUUID())
                && musician.isVisiblySeatedInstrumentPassenger() ? SeatPoseCalibration.forEntity(musician) : null;
    }

    private static Target aimedTarget() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) return null;
        HitResult hit = minecraft.hitResult;
        if (!(hit instanceof EntityHitResult entityHit) || !(entityHit.getEntity() instanceof MusicianEntity musician)
                || !musician.isVisiblySeatedInstrumentPassenger()) return null;
        SeatPoseCalibration.Instrument instrument = SeatPoseCalibration.forEntity(musician);
        return instrument == null ? null : new Target(musician, instrument);
    }

    @Override public void tick() {
        super.tick();
        if (target != null && targetInstrument() != instrument) {
            setTarget(null);
            statusKey = "screen.wapiticraft_musicians.seat_pose.target_lost";
        }
    }

    private int axisCount() { return view == SEAT_VIEW ? 4 : 6; }
    private String axisKey(int axis) { return "screen.wapiticraft_musicians.seat_pose." + (view == SEAT_VIEW ? SEAT_AXES : STICK_AXES)[axis]; }
    private Component axisLabel(int axis) { return Component.translatable(axisKey(axis)); }
    private boolean angleAxis(int axis) { return view == SEAT_VIEW ? axis == 3 : axis >= 3; }

    private double current(int axis) {
        if (view == SEAT_VIEW) return SeatPoseCalibration.draft().value(axis);
        return SeatPoseCalibration.stickDraft(view == LEFT_STICK_VIEW).value(axis);
    }

    private void setAxis(int axis, double value) {
        if (view == SEAT_VIEW) SeatPoseCalibration.draft(SeatPoseCalibration.draft().with(axis, value));
        else SeatPoseCalibration.stickDraft(view == LEFT_STICK_VIEW,
                SeatPoseCalibration.stickDraft(view == LEFT_STICK_VIEW).with(axis, value));
    }

    private void updateAxis(int axis, String raw) {
        if (axis >= axisCount() || raw.isBlank() || raw.equals("-") || raw.endsWith(".")) return;
        try {
            double next = Double.parseDouble(raw);
            double min = angleAxis(axis) ? SeatPoseCalibration.MIN_YAW : SeatPoseCalibration.MIN_OFFSET;
            double max = angleAxis(axis) ? SeatPoseCalibration.MAX_YAW : SeatPoseCalibration.MAX_OFFSET;
            if (!Double.isFinite(next) || next < min || next > max) {
                statusKey = "screen.wapiticraft_musicians.seat_pose.value_range"; return;
            }
            setAxis(axis, next); statusKey = "";
        } catch (NumberFormatException ignored) { statusKey = "screen.wapiticraft_musicians.seat_pose.value_range"; }
    }

    private void adjust(int axis, int direction) {
        if (axis >= axisCount()) return;
        double delta = angleAxis(axis) ? (coarseStep ? 5.0D : 1.0D) : (coarseStep ? 0.05D : 0.01D);
        setAxis(axis, current(axis) + delta * direction);
        values[axis].setValue(format(current(axis)));
    }

    private void toggleStep() {
        coarseStep = !coarseStep;
        stepButton.setMessage(stepLabel());
    }

    private Component stepLabel() {
        return Component.translatable(coarseStep ? "screen.wapiticraft_musicians.seat_pose.step_coarse"
                : "screen.wapiticraft_musicians.seat_pose.step_fine");
    }

    private void resetValues() {
        if (view == SEAT_VIEW) SeatPoseCalibration.draft(SeatPoseCalibration.defaults(SeatPoseCalibration.selected()));
        else SeatPoseCalibration.stickDraft(view == LEFT_STICK_VIEW,
                view == LEFT_STICK_VIEW ? SeatPoseCalibration.leftStickDefaults() : SeatPoseCalibration.rightStickDefaults());
        refreshValues(); statusKey = "screen.wapiticraft_musicians.seat_pose.reset_done";
    }

    private void refreshValues() {
        for (int axis = 0; axis < values.length; axis++) if (values[axis] != null)
            values[axis].setValue(format(current(axis)));
    }

    private void copyValues() {
        String output;
        SeatPoseCalibration.Pose seat = SeatPoseCalibration.draft();
        if (instrument == SeatPoseCalibration.PIANO) {
            output = String.format(Locale.ROOT, "piano={x=%.4f,y=%.4f,z=%.4f,yaw=%.2f}", seat.x(), seat.y(), seat.z(), seat.yaw());
        } else {
            output = String.format(Locale.ROOT, "drums={seat:{x=%.4f,y=%.4f,z=%.4f,yaw=%.2f},left_stick:%s,right_stick:%s}",
                    seat.x(), seat.y(), seat.z(), seat.yaw(), formatStick(SeatPoseCalibration.stickDraft(true)),
                    formatStick(SeatPoseCalibration.stickDraft(false)));
        }
        Minecraft.getInstance().keyboardHandler.setClipboard(output);
        statusKey = "screen.wapiticraft_musicians.seat_pose.copied";
    }

    private static String formatStick(SeatPoseCalibration.StickPose p) {
        return String.format(Locale.ROOT, "{x=%.4f,y=%.4f,z=%.4f,pitch=%.2f,yaw=%.2f,roll=%.2f}",
                p.x(), p.y(), p.z(), p.pitch(), p.yaw(), p.roll());
    }

    private static String format(double value) { return String.format(Locale.ROOT, "%.4f", value); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { SeatPoseCalibration.deactivate(); super.onClose(); }
    private record Target(MusicianEntity musician, SeatPoseCalibration.Instrument instrument) {}
}
