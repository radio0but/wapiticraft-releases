package fr.wapitiwoop.strat.client;

/** Calibrated item transforms shared by the normal renderer and optional development tuner. */
final class StratPoseTuning {
    static final float[] POSITION_STEPS = {0.01F, 0.05F, 0.1F, 0.25F, 0.5F, 1.0F, 2.0F, 4.0F};
    static final float[] ROTATION_STEPS = {0.01F, 0.05F, 0.1F, 0.25F, 0.5F, 1.0F, 2.0F, 5.0F, 10.0F};
    static final float[] SCALE_STEPS = {0.01F, 0.02F, 0.05F, 0.1F, 0.25F, 0.5F};

    static int positionStepIndex = 1;
    static int rotationStepIndex = 1;
    static int scaleStepIndex = 2;
    private static float customPositionStep = Float.NaN;
    private static float customRotationStep = Float.NaN;
    private static float customScaleStep = Float.NaN;
    static int mode;

    static final Transform hand = new Transform(26.0F, 182.0F, -43.0F, -1.50F, 0.25F, -0.75F, 1.75F);
    static final Transform icon = new Transform(2.0F, 3.0F, -43.0F, 0.75F, -0.25F, 0.0F, 1.25F);
    // User-calibrated guitar-on-stand transform; kept active in standard non-dev builds.
    static final Transform stand = new Transform(2.0F, 180.0F, 0.0F, -1.40F, 1.95F, -1.45F, 2.690F);

    static Transform selected() { return switch (mode) { case 1 -> icon; case 2 -> stand; default -> hand; }; }
    static float positionStep() { return Float.isNaN(customPositionStep) ? POSITION_STEPS[positionStepIndex] : customPositionStep; }
    static float rotationStep() { return Float.isNaN(customRotationStep) ? ROTATION_STEPS[rotationStepIndex] : customRotationStep; }
    static float scaleStep() { return Float.isNaN(customScaleStep) ? SCALE_STEPS[scaleStepIndex] : customScaleStep; }

    static float step(int category) {
        return switch (category) { case 0 -> positionStep(); case 2 -> scaleStep(); default -> rotationStep(); };
    }

    static void setCustomStep(int category, float value) {
        switch (category) {
            case 0 -> customPositionStep = value;
            case 2 -> customScaleStep = value;
            default -> customRotationStep = value;
        }
    }

    static void cycleStep(int category, int direction) {
        float[] steps = switch (category) { case 0 -> POSITION_STEPS; case 2 -> SCALE_STEPS; default -> ROTATION_STEPS; };
        float current = step(category);
        int selected = -1;
        for (int i = 0; i < steps.length; i++) if (Math.abs(steps[i] - current) < 0.00001F) { selected = i; break; }
        int next;
        if (selected >= 0) next = Math.floorMod(selected + direction, steps.length);
        else if (direction > 0) {
            next = 0;
            while (next < steps.length - 1 && steps[next] <= current) next++;
        } else {
            next = steps.length - 1;
            while (next > 0 && steps[next] >= current) next--;
        }
        setCustomStep(category, Float.NaN);
        int index = next;
        switch (category) {
            case 0 -> positionStepIndex = index;
            case 2 -> scaleStepIndex = index;
            default -> rotationStepIndex = index;
        }
    }

    static final class Transform {
        float rotationX, rotationY, rotationZ;
        float x, y, z;
        float scale;
        private final float[] defaults;

        Transform(float rx, float ry, float rz, float x, float y, float z, float scale) {
            this.rotationX = rx; this.rotationY = ry; this.rotationZ = rz;
            this.x = x; this.y = y; this.z = z; this.scale = scale;
            this.defaults = new float[]{rx, ry, rz, x, y, z, scale};
        }

        void reset() {
            rotationX = defaults[0]; rotationY = defaults[1]; rotationZ = defaults[2];
            x = defaults[3]; y = defaults[4]; z = defaults[5]; scale = defaults[6];
        }
    }

    private StratPoseTuning() {}
}
