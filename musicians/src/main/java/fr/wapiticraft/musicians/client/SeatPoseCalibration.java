package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.MusicianEntity;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Ephemeral client preview only; closing the tuner always discards its draft. */
final class SeatPoseCalibration {
    static final Instrument PIANO = new Instrument("piano", ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "piano"));
    static final Instrument DRUMS = new Instrument("drums", ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drum_mat"));
    static final double MIN_OFFSET = -4.0D;
    static final double MAX_OFFSET = 4.0D;
    static final double MIN_YAW = -180.0D;
    static final double MAX_YAW = 180.0D;

    private static boolean active;
    private static Instrument selected = PIANO;
    private static UUID target;
    private static Pose pianoDraft = defaults(PIANO);
    private static Pose drumsDraft = defaults(DRUMS);
    private static StickPose leftStickDraft = leftStickDefaults();
    private static StickPose rightStickDraft = rightStickDefaults();

    private SeatPoseCalibration() {}

    /** Offsets relative to the Create rider anchor. The upholstered bench top is half a block high. */
    static Pose defaults(Instrument instrument) {
        if (instrument == PIANO) return new Pose(0.0D, fr.wapiticraft.tools.api.SeatVisualGeometry.anchorOffset(1.016D), -0.17D, 0.0D);
        if (instrument == DRUMS) return new Pose(0.0D, fr.wapiticraft.tools.api.SeatVisualGeometry.anchorOffset(1.01D), -0.12D, 0.0D);
        return new Pose(0.0D, fr.wapiticraft.tools.api.SeatVisualGeometry.anchorOffset(1.0325D), 0.0D, 0.0D);
    }

    // Model-part space: y runs down the arm; the hand occupies its last few pixels.
    static StickPose leftStickDefaults() { return new StickPose(0.05D, 0.52D, 0.0D, 5.0D, 0.0D, 0.0D); }
    static StickPose rightStickDefaults() { return new StickPose(-0.05D, 0.52D, 0.0D, 5.0D, 0.0D, 0.0D); }

    static void activate(Instrument instrument, UUID targetId) {
        pianoDraft = defaults(PIANO);
        drumsDraft = defaults(DRUMS);
        leftStickDraft = leftStickDefaults();
        rightStickDraft = rightStickDefaults();
        selected = instrument == null ? PIANO : instrument;
        target = targetId;
        active = true;
    }

    static void deactivate() {
        active = false;
        target = null;
        pianoDraft = defaults(PIANO);
        drumsDraft = defaults(DRUMS);
        leftStickDraft = leftStickDefaults();
        rightStickDraft = rightStickDefaults();
        selected = PIANO;
    }

    static void select(Instrument instrument, UUID targetId) {
        selected = instrument == null ? PIANO : instrument;
        target = targetId;
    }

    static void target(UUID targetId) { target = targetId; }
    static Instrument selected() { return selected; }
    static UUID target() { return target; }
    static boolean active() { return active; }

    static Pose draft() { return selected == DRUMS ? drumsDraft : pianoDraft; }

    static void draft(Pose value) {
        if (value == null) return;
        if (selected == DRUMS) drumsDraft = value;
        else pianoDraft = value;
    }

    static StickPose stickDraft(boolean left) { return left ? leftStickDraft : rightStickDraft; }

    static void stickDraft(boolean left, StickPose value) {
        if (value == null) return;
        if (left) leftStickDraft = value;
        else rightStickDraft = value;
    }

    /** Active drafts affect only the currently targeted seated drummer; other NPCs keep the exact base transform. */
    static StickPose renderStickPose(MusicianEntity musician, boolean left) {
        StickPose base = left ? leftStickDefaults() : rightStickDefaults();
        if (active && selected == DRUMS && target != null && target.equals(musician.getUUID())
                && musician.isVisiblySeatedInstrumentPassenger() && forEntity(musician) == DRUMS)
            return stickDraft(left);
        return base;
    }

    /** Returns the active draft only for the exact preview NPC, while still seated at its matching instrument. */
    static Pose renderPose(MusicianEntity musician) {
        // Calibrate the physical seated pose as soon as the rider mounts the instrument
        // bench; the performance flag is intentionally false while waiting for a concert.
        Instrument instrument = mountedInstrument(musician);
        if (instrument == null) return mountedCreateSeat(musician) ? defaults(null) : null;
        if (active && target != null && target.equals(musician.getUUID()) && selected == instrument)
            return draft();
        return defaults(instrument);
    }

    static boolean mountedCreateSeat(MusicianEntity musician) {
        var vehicle = musician.getVehicle();
        if (!(vehicle instanceof com.simibubi.create.content.contraptions.actors.seat.SeatEntity)) return false;
        var pos = vehicle.blockPosition();
        return musician.level().hasChunkAt(pos) && musician.level().getBlockState(pos).getBlock()
                instanceof com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
    }

    static Instrument mountedInstrument(MusicianEntity musician) {
        if (!mountedCreateSeat(musician)) return null;
        var level = musician.level();
        var pos = musician.getVehicle().blockPosition();
        if (fr.wapiticraft.tools.InstrumentSeatRegistry.isPianoSeat(level, pos)) return PIANO;
        if (fr.wapiticraft.tools.InstrumentSeatRegistry.isDrumSeat(level, pos)) return DRUMS;
        return null;
    }

    static Instrument forEntity(MusicianEntity musician) {
        ResourceLocation id = musician.performanceInstrument();
        if (PIANO.id().equals(id)) return PIANO;
        if (DRUMS.id().equals(id)) return DRUMS;
        return null;
    }

    record Instrument(String key, ResourceLocation id) {}
    record StickPose(double x, double y, double z, double pitch, double yaw, double roll) {
        private static double bounded(double value, double min, double max) {
            return Double.isFinite(value) ? Math.max(min, Math.min(max, value)) : min;
        }
        double value(int axis) {
            return switch (axis) {
                case 0 -> x; case 1 -> y; case 2 -> z;
                case 3 -> pitch; case 4 -> yaw; default -> roll;
            };
        }
        StickPose with(int axis, double value) {
            double translation = bounded(value, MIN_OFFSET, MAX_OFFSET);
            double rotation = bounded(value, MIN_YAW, MAX_YAW);
            return switch (axis) {
                case 0 -> new StickPose(translation, y, z, pitch, yaw, roll);
                case 1 -> new StickPose(x, translation, z, pitch, yaw, roll);
                case 2 -> new StickPose(x, y, translation, pitch, yaw, roll);
                case 3 -> new StickPose(x, y, z, rotation, yaw, roll);
                case 4 -> new StickPose(x, y, z, pitch, rotation, roll);
                default -> new StickPose(x, y, z, pitch, yaw, rotation);
            };
        }
    }
    record Pose(double x, double y, double z, double yaw) {
        Pose clamp() {
            return new Pose(bounded(x, MIN_OFFSET, MAX_OFFSET), bounded(y, MIN_OFFSET, MAX_OFFSET),
                    bounded(z, MIN_OFFSET, MAX_OFFSET), bounded(yaw, MIN_YAW, MAX_YAW));
        }
        private static double bounded(double value, double min, double max) {
            return Double.isFinite(value) ? Math.max(min, Math.min(max, value)) : min;
        }
        double value(int axis) {
            return switch (axis) { case 0 -> x; case 1 -> y; case 2 -> z; default -> yaw; };
        }
        Pose with(int axis, double value) {
            return switch (axis) {
                case 0 -> new Pose(value, y, z, yaw).clamp();
                case 1 -> new Pose(x, value, z, yaw).clamp();
                case 2 -> new Pose(x, y, value, yaw).clamp();
                default -> new Pose(x, y, z, value).clamp();
            };
        }
    }
}
