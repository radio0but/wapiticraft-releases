package fr.wapiticraft.settlers;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Counts active entity ticks, never world time or time spent unloaded. */
final class ResidentHunger {
    static final int MAX_FOOD = 20;
    static final int FOOD_TICKS = 1200;
    static final int STARVE_TICKS = 200;
    private int food = MAX_FOOD;
    private int drainTicks;
    private int starvingTicks;

    int points() { return food; }
    boolean hungry() { return food <= 8; }
    boolean urgent() { return food <= 6; }

    /** Returns true only when the next half-heart of starvation damage is due. */
    boolean tick() {
        if (food > 0) {
            if (++drainTicks >= FOOD_TICKS) {
                drainTicks = 0;
                food--;
            }
            return false;
        }
        if (++starvingTicks < STARVE_TICKS) return false;
        starvingTicks = 0;
        return true;
    }

    /** Reserve actual nutrition points and return how much was needed. */
    int eat(int nutrition) {
        int accepted = Math.clamp(nutrition, 0, MAX_FOOD - food);
        food += accepted;
        if (food > 0) starvingTicks = 0;
        return accepted;
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Food", food);
        tag.putInt("DrainTicks", drainTicks);
        tag.putInt("StarveTicks", starvingTicks);
        return tag;
    }

    void load(CompoundTag tag) {
        food = tag.contains("Food", Tag.TAG_INT) ? Math.clamp(tag.getInt("Food"), 0, MAX_FOOD) : MAX_FOOD;
        drainTicks = food == 0 ? 0 : Math.clamp(tag.getInt("DrainTicks"), 0, FOOD_TICKS - 1);
        starvingTicks = food > 0 ? 0 : Math.clamp(tag.getInt("StarveTicks"), 0, STARVE_TICKS - 1);
    }
}
