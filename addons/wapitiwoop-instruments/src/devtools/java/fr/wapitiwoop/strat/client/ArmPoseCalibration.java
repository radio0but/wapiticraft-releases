package fr.wapitiwoop.strat.client;

/** Temporary in-memory values only; the user copies and sends them for permanent integration. */
final class ArmPoseCalibration {
    static final Arm LEFT = new Arm();
    static final Arm RIGHT = new Arm();
    static final Arm HEAD = new Arm();
    static boolean preview;
    static boolean captureStartingPose;
    static boolean initialized;
    static int selectedPart;

    static Arm selected() { return selectedPart == 0 ? LEFT : selectedPart == 1 ? RIGHT : HEAD; }

    static String values() {
        return String.format(java.util.Locale.ROOT,
            "leftArm: rotation=[%.2f, %.2f, %.2f] degrees; rightArm: rotation=[%.2f, %.2f, %.2f] degrees; head: rotation=[%.2f, %.2f, %.2f] degrees",
            LEFT.x, LEFT.y, LEFT.z, RIGHT.x, RIGHT.y, RIGHT.z, HEAD.x, HEAD.y, HEAD.z);
    }

    static final class Arm {
        float x, y, z;
        float axis(int axis) { return axis == 0 ? x : axis == 1 ? y : z; }
        void axis(int axis, float value) { if (axis == 0) x = value; else if (axis == 1) y = value; else z = value; }
        void reset() { x = y = z = 0.0F; }
    }

    private ArmPoseCalibration() {}
}
