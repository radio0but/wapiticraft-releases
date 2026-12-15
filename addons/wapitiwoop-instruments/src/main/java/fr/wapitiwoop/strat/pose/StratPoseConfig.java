package fr.wapitiwoop.strat.pose;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.Arrays;

/** Server-owned calibrated poses; each state carries body rotations and the held-guitar transform. */
public final class StratPoseConfig {
    public static final int IDLE = 0, CONNECTED = 1, PLAYING_POS1 = 2, PLAYING_POS2 = 3;
    public static final int LEFT_X = 0, LEFT_Y = 1, LEFT_Z = 2;
    public static final int RIGHT_X = 3, RIGHT_Y = 4, RIGHT_Z = 5;
    public static final int HEAD_X = 6, HEAD_Y = 7, HEAD_Z = 8;
    public static final int GUITAR_RX = 9, GUITAR_RY = 10, GUITAR_RZ = 11;
    public static final int GUITAR_X = 12, GUITAR_Y = 13, GUITAR_Z = 14, GUITAR_SCALE = 15;
    public static final int VALUE_COUNT = 16;
    public static final int CONTEXT_HAND = 0, CONTEXT_ICON = 1, CONTEXT_STAND = 2;
    public static final int CONTEXT_COUNT = 3, CONTEXT_VALUE_COUNT = 7;
    private final float[][] values;
    private final float[][] contexts;
    private boolean idleOverride;

    private StratPoseConfig(float[][] values, float[][] contexts, boolean idleOverride) {
        this.values = values;
        this.contexts = contexts;
        this.idleOverride = idleOverride;
    }

    public static StratPoseConfig defaults() {
        float[][] values = new float[4][VALUE_COUNT];
        float[][] contexts = {
            {26.0F, 182.0F, -43.0F, -1.50F, 0.25F, -0.75F, 1.75F},
            {2.0F, 3.0F, -43.0F, 0.75F, -0.25F, 0.0F, 1.25F},
            {2.0F, 180.0F, 0.0F, -1.40F, 1.95F, -1.45F, 2.690F}
        };
        for (float[] pose : values) {
            pose[GUITAR_RX] = 26.0F; pose[GUITAR_RY] = 182.0F; pose[GUITAR_RZ] = -43.0F;
            pose[GUITAR_X] = -1.50F; pose[GUITAR_Y] = 0.25F; pose[GUITAR_Z] = -0.75F;
            pose[GUITAR_SCALE] = 1.75F;
        }
        setPose1(values[CONNECTED]);
        setPose1(values[PLAYING_POS1]);
        setPose1(values[PLAYING_POS2]);
        values[PLAYING_POS2][LEFT_Y] = 28.46F;
        values[PLAYING_POS2][HEAD_X] = 4.63F;
        for (float[] pose : values) System.arraycopy(contexts[CONTEXT_HAND], 0, pose, GUITAR_RX, CONTEXT_VALUE_COUNT);
        return new StratPoseConfig(values, contexts, false);
    }

    private static void setPose1(float[] pose) {
        pose[LEFT_X] = -91.10F; pose[LEFT_Y] = -7.94F; pose[LEFT_Z] = -12.13F;
        pose[RIGHT_X] = -60.88F; pose[RIGHT_Y] = -1.76F; pose[RIGHT_Z] = 4.00F;
        pose[HEAD_X] = -23.97F; pose[HEAD_Y] = -11.35F; pose[HEAD_Z] = 0.0F;
    }

    public float get(int state, int index) { return values[state][index]; }
    public void set(int state, int index, float value) { values[state][index] = value; }
    public boolean idleOverride() { return idleOverride; }
    public void idleOverride(boolean value) { idleOverride = value; }
    public float getContext(int context, int index) { return contexts[context][index]; }
    public void setContext(int context, int index, float value) { contexts[context][index] = value; }
    public float[] contextTransform(int context) { return contexts[context].clone(); }

    public float[] guitarTransform(int state) {
        return Arrays.copyOfRange(values[state], GUITAR_RX, VALUE_COUNT);
    }

    public StratPoseConfig copy() {
        float[][] copy = new float[4][VALUE_COUNT];
        for (int i = 0; i < values.length; i++) copy[i] = Arrays.copyOf(values[i], VALUE_COUNT);
        float[][] contextCopy = new float[CONTEXT_COUNT][];
        for (int i = 0; i < CONTEXT_COUNT; i++) contextCopy[i] = contexts[i].clone();
        return new StratPoseConfig(copy, contextCopy, idleOverride);
    }

    public boolean isValid() {
        for (int state = 0; state < values.length; state++) {
            for (int i = 0; i < VALUE_COUNT; i++) {
                float value = values[state][i];
                if (!Float.isFinite(value)) return false;
                if (i >= GUITAR_X && i <= GUITAR_Z) {
                    if (value < -64.0F || value > 64.0F) return false;
                } else if (i == GUITAR_SCALE) {
                    if (value < 0.25F || value > 8.0F) return false;
                } else if (value < -360.0F || value > 360.0F) return false;
            }
        }
        for (float[] context : contexts) {
            for (int i = 0; i < context.length; i++) {
                float value = context[i];
                if (!Float.isFinite(value)) return false;
                if (i >= 3 && i <= 5) { if (value < -64.0F || value > 64.0F) return false; }
                else if (i == 6) { if (value < .25F || value > 8.0F) return false; }
                else if (value < -360.0F || value > 360.0F) return false;
            }
        }
        return true;
    }

    public void encode(RegistryFriendlyByteBuf buffer) {
        buffer.writeBoolean(idleOverride);
        for (float[] state : values) for (float value : state) buffer.writeFloat(value);
        for (float[] context : contexts) for (float value : context) buffer.writeFloat(value);
    }

    public static StratPoseConfig decode(RegistryFriendlyByteBuf buffer) {
        boolean idleOverride = buffer.readBoolean();
        float[][] values = new float[4][VALUE_COUNT];
        for (int state = 0; state < values.length; state++)
            for (int index = 0; index < VALUE_COUNT; index++) values[state][index] = buffer.readFloat();
        float[][] contexts = new float[CONTEXT_COUNT][CONTEXT_VALUE_COUNT];
        for (int context = 0; context < contexts.length; context++)
            for (int index = 0; index < CONTEXT_VALUE_COUNT; index++) contexts[context][index] = buffer.readFloat();
        return new StratPoseConfig(values, contexts, idleOverride);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("idleOverride", idleOverride);
        for (int i = 0; i < values.length; i++) {
            CompoundTag pose = new CompoundTag();
            for (int axis = 0; axis < VALUE_COUNT; axis++) pose.putFloat("v" + axis, values[i][axis]);
            tag.put("state_" + i, pose);
        }
        for (int i = 0; i < contexts.length; i++) {
            CompoundTag context = new CompoundTag();
            for (int axis = 0; axis < CONTEXT_VALUE_COUNT; axis++) context.putFloat("v" + axis, contexts[i][axis]);
            tag.put("context_" + i, context);
        }
        return tag;
    }

    public static StratPoseConfig load(CompoundTag tag) {
        StratPoseConfig defaults = defaults();
        boolean idleOverride = tag.getBoolean("idleOverride");
        float[][] values = new float[4][VALUE_COUNT];
        float[][] contexts = new float[CONTEXT_COUNT][CONTEXT_VALUE_COUNT];
        for (int state = 0; state < values.length; state++) {
            String key = "state_" + state;
            if (!tag.contains(key, CompoundTag.TAG_COMPOUND)) values[state] = defaults.values[state].clone();
            else {
                CompoundTag stored = tag.getCompound(key);
                for (int axis = 0; axis < VALUE_COUNT; axis++) values[state][axis] = stored.contains("v" + axis)
                    ? stored.getFloat("v" + axis) : defaults.values[state][axis];
            }
        }
        for (int context = 0; context < contexts.length; context++) {
            String key = "context_" + context;
            if (!tag.contains(key, CompoundTag.TAG_COMPOUND)) contexts[context] = defaults.contexts[context].clone();
            else {
                CompoundTag stored = tag.getCompound(key);
                for (int axis = 0; axis < CONTEXT_VALUE_COUNT; axis++) contexts[context][axis] = stored.contains("v" + axis)
                    ? stored.getFloat("v" + axis) : defaults.contexts[context][axis];
            }
        }
        StratPoseConfig result = new StratPoseConfig(values, contexts, idleOverride);
        return result.isValid() ? result : defaults;
    }
}
