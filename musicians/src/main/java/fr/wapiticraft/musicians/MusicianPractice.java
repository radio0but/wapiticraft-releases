package fr.wapiticraft.musicians;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.server.level.ServerLevel;

/** Persistent progression and fatigue rules for recruited musicians' practice. */
public final class MusicianPractice {
    public static final int STAND_SCAN_INTERVAL_TICKS = 200; // Bounded search at most once per 10 seconds per eligible musician.
    public static final int PRACTICE_XP_INTERVAL_TICKS = 200; // One XP every 10 seconds of loaded practice.
    public static final int XP_PER_GUITAR_SKILL_POINT = 20; // One skill point per 200 seconds of practice.
    // One XP still takes 200 active ticks; an uninterrupted session stops after one MC hour.
    public static final int FATIGUE_PER_XP = 8;
    public static final int MAX_FATIGUE = 100;
    public static final int PRACTICE_STOP_FATIGUE = 40;
    public static final int PRACTICE_RESUME_FATIGUE = 20;
    /** Two Minecraft hours of active practice per musician per Minecraft day. */
    public static final int MAX_DAILY_PRACTICE_TICKS = 2_000;
    public static final int SLEEP_RECOVERY_INTERVAL_TICKS = 40;
    public static final int RESTED_AWAKE_RECOVERY_INTERVAL_TICKS = 40;
    public static final int MIN_START_FOOD = 12;
    public static final int MIN_START_REST = 12;
    public static final int MIN_CONTINUE_FOOD = 8;
    public static final int MIN_CONTINUE_REST = 8;
    public static final int MIN_REST_FOR_AWAKE_RECOVERY = 16;
    public static final int MAX_GUITAR_XP = 1_000_000;
    public static final int STAND_SEARCH_RADIUS = 16;

    private static final String DATA_KEY = "WapiticraftPractice";
    private static final String XP_KEY = "GuitarXp";
    private static final String FATIGUE_KEY = "Fatigue";
    private static final String PRACTICE_TICKS_KEY = "GuitarPracticeTicks";
    private static final String RECOVERY_TICKS_KEY = "RecoveryTicks";
    private static final String LAST_RECOVERY_GAME_TICK_KEY = "LastRecoveryGameTick";
    private static final String DAILY_PRACTICE_DAY_KEY = "DailyPracticeDay";
    private static final String DAILY_PRACTICE_TICKS_KEY = "DailyPracticeTicks";
    private static final String LAST_DAILY_PRACTICE_TICK_KEY = "LastDailyPracticeGameTick";
    private static final String RETURN_STAND_POS_KEY = "GuitarReturnStandPos";
    private static final String RETURN_STAND_DIMENSION_KEY = "GuitarReturnStandDimension";
    private static final String PENDING_COMMIT_RETURN_KEY = "GuitarPendingCommitReturn";

    private MusicianPractice() {}

    private static CompoundTag data(MusicianEntity musician) {
        CompoundTag root = musician.getPersistentData();
        if (!root.contains(DATA_KEY, Tag.TAG_COMPOUND)) root.put(DATA_KEY, new CompoundTag());
        return root.getCompound(DATA_KEY);
    }

    public static long guitarXp(MusicianEntity musician) {
        return Math.max(0L, Math.min(MAX_GUITAR_XP, data(musician).getLong(XP_KEY)));
    }

    public static int fatigue(MusicianEntity musician) {
        return Math.max(0, Math.min(MAX_FATIGUE, data(musician).getInt(FATIGUE_KEY)));
    }

    static void addFatigue(MusicianEntity musician, int amount) {
        if (!musician.isRecruited() || amount <= 0) return;
        data(musician).putInt(FATIGUE_KEY, Math.min(MAX_FATIGUE, fatigue(musician) + amount));
    }

    static long practiceTicks(MusicianEntity musician) {
        return Math.max(0L, data(musician).getLong(PRACTICE_TICKS_KEY));
    }

    static void rememberReturnStand(MusicianEntity musician, ServerLevel level, net.minecraft.core.BlockPos pos) {
        CompoundTag practice = data(musician);
        practice.putLong(RETURN_STAND_POS_KEY, pos.asLong());
        practice.putString(RETURN_STAND_DIMENSION_KEY, level.dimension().location().toString());
    }

    static net.minecraft.core.BlockPos rememberedReturnStand(MusicianEntity musician, ServerLevel level) {
        CompoundTag practice = data(musician);
        if (!practice.contains(RETURN_STAND_POS_KEY)
                || !practice.getString(RETURN_STAND_DIMENSION_KEY).equals(level.dimension().location().toString())) return null;
        return net.minecraft.core.BlockPos.of(practice.getLong(RETURN_STAND_POS_KEY));
    }

    static void clearReturnStand(MusicianEntity musician) {
        CompoundTag practice = data(musician);
        practice.remove(RETURN_STAND_POS_KEY);
        practice.remove(RETURN_STAND_DIMENSION_KEY);
    }

    static boolean hasPendingCommitReturn(MusicianEntity musician) {
        return data(musician).getBoolean(PENDING_COMMIT_RETURN_KEY);
    }

    private static void ensureDailyPracticeDay(MusicianEntity musician, long dayIndex) {
        CompoundTag practice = data(musician);
        // World time can be moved backward with commands. Keep the greatest day
        // already recorded so rewinding and advancing again cannot mint quota.
        if (practice.contains(DAILY_PRACTICE_DAY_KEY)
                && dayIndex <= practice.getLong(DAILY_PRACTICE_DAY_KEY)) return;
        practice.putLong(DAILY_PRACTICE_DAY_KEY, dayIndex);
        practice.putInt(DAILY_PRACTICE_TICKS_KEY, 0);
        practice.remove(LAST_DAILY_PRACTICE_TICK_KEY);
    }

    static int dailyPracticeTicksUsed(MusicianEntity musician, long dayIndex) {
        ensureDailyPracticeDay(musician, dayIndex);
        return Math.max(0, Math.min(MAX_DAILY_PRACTICE_TICKS,
                data(musician).getInt(DAILY_PRACTICE_TICKS_KEY)));
    }

    static boolean hasDailyPracticeBudget(MusicianEntity musician, ServerLevel level) {
        return level != null && hasDailyPracticeBudget(musician, Math.floorDiv(level.getDayTime(), 24_000L));
    }

    static boolean hasDailyPracticeBudget(MusicianEntity musician, long dayIndex) {
        return musician.isRecruited() && dailyPracticeTicksUsed(musician, dayIndex) < MAX_DAILY_PRACTICE_TICKS;
    }

    /** Consumes one active session tick, deduplicated across all three instrument goals. */
    static boolean consumeDailyPracticeTick(MusicianEntity musician, ServerLevel level) {
        if (level == null) return false;
        return consumeDailyPracticeTick(musician,
                Math.floorDiv(level.getDayTime(), 24_000L), level.getGameTime());
    }

    /** Explicit clock overload for deterministic GameTests; production passes ServerLevel. */
    static boolean consumeDailyPracticeTick(MusicianEntity musician, long dayIndex, long gameTick) {
        if (!musician.isRecruited()) return false;
        ensureDailyPracticeDay(musician, dayIndex);
        CompoundTag practice = data(musician);
        int used = dailyPracticeTicksUsed(musician, dayIndex);
        if (used >= MAX_DAILY_PRACTICE_TICKS
                || (practice.contains(LAST_DAILY_PRACTICE_TICK_KEY)
                    && practice.getLong(LAST_DAILY_PRACTICE_TICK_KEY) == gameTick)) return false;
        practice.putInt(DAILY_PRACTICE_TICKS_KEY, used + 1);
        practice.putLong(LAST_DAILY_PRACTICE_TICK_KEY, gameTick);
        return true;
    }

    static void markPendingCommitReturn(MusicianEntity musician) {
        data(musician).putBoolean(PENDING_COMMIT_RETURN_KEY, true);
    }

    static void clearPendingCommitReturn(MusicianEntity musician) {
        data(musician).remove(PENDING_COMMIT_RETURN_KEY);
    }

    public static boolean canStart(MusicianEntity musician) {
        if (!(musician.level() instanceof ServerLevel level) || !hasDailyPracticeBudget(musician, level)) return false;
        if (!musician.isRecruited() || musician.isSleeping() || musician.isGuitarPracticing()
                || !musician.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()) return false;
        return foodLevel(musician) >= MIN_START_FOOD
            && restLevel(musician) >= MIN_START_REST
            && fatigue(musician) <= PRACTICE_RESUME_FATIGUE
            && MusicianProfiles.skill(musician, MusicalSkill.GUITAR) < 100;
    }

    /** Whether an equipped guitar can resume its interrupted practice after reload or goal restart. */
    static boolean canResumeCarriedGuitar(MusicianEntity musician) {
        return musician.level() instanceof ServerLevel level && hasDailyPracticeBudget(musician, level)
            && musician.isRecruited() && !musician.isSleeping()
            && GuitarPracticeGoal.isSupportedGuitar(musician.getItemBySlot(EquipmentSlot.MAINHAND))
            && foodLevel(musician) > MIN_CONTINUE_FOOD
            && restLevel(musician) > MIN_CONTINUE_REST
            && fatigue(musician) < PRACTICE_STOP_FATIGUE
            && MusicianProfiles.skill(musician, MusicalSkill.GUITAR) < 100;
    }

    public static boolean canContinue(MusicianEntity musician) {
        return canContinueWithGuitar(musician, GuitarPracticeGoal.isSupportedGuitar(musician.getItemBySlot(EquipmentSlot.MAINHAND)));
    }

    static boolean canContinueWithGuitar(MusicianEntity musician, boolean hasCompatibleGuitar) {
        if (!musician.isRecruited() || musician.isSleeping() || !musician.isGuitarPracticing()
                || !hasCompatibleGuitar) return false;
        if (!(musician.level() instanceof ServerLevel level) || !hasDailyPracticeBudget(musician, level)) return false;
        return foodLevel(musician) > MIN_CONTINUE_FOOD
            && restLevel(musician) > MIN_CONTINUE_REST
            && fatigue(musician) < PRACTICE_STOP_FATIGUE
            && MusicianProfiles.skill(musician, MusicalSkill.GUITAR) < 100;
    }

    private static int foodLevel(MusicianEntity musician) {
        CompoundTag needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
        return needs.contains("Food") ? needs.getInt("Food") : 20;
    }

    private static int restLevel(MusicianEntity musician) {
        CompoundTag needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
        return needs.contains("Rest") ? needs.getInt("Rest") : 20;
    }

    /** Counts one loaded server tick spent actively practising with a real guitar. */
    static boolean recordPracticeTick(MusicianEntity musician) {
        return recordPracticeTick(musician,
                GuitarPracticeGoal.isSupportedGuitar(musician.getItemBySlot(EquipmentSlot.MAINHAND)));
    }

    /** Core progression check; the boolean overload also permits deterministic model-only fixtures without a real guitar. */
    static boolean recordPracticeTick(MusicianEntity musician, boolean hasCompatibleGuitar) {
        if (!musician.isRecruited() || !musician.isGuitarPracticing()
                || !hasCompatibleGuitar
                || fatigue(musician) >= PRACTICE_STOP_FATIGUE
                || MusicianProfiles.skill(musician, MusicalSkill.GUITAR) >= 100) return false;
        CompoundTag practice = data(musician);
        long activeTicks = Math.min(PRACTICE_XP_INTERVAL_TICKS,
                Math.max(0L, practice.getLong(PRACTICE_TICKS_KEY)) + 1L);
        if (activeTicks < PRACTICE_XP_INTERVAL_TICKS) {
            practice.putLong(PRACTICE_TICKS_KEY, activeTicks);
            return false;
        }
        practice.putLong(PRACTICE_TICKS_KEY, 0L);
        long previousXp = guitarXp(musician);
        if (previousXp >= MAX_GUITAR_XP) return false;
        long nextXp = Math.min(MAX_GUITAR_XP, previousXp + 1);
        practice.putLong(XP_KEY, nextXp);
        practice.putInt(FATIGUE_KEY, Math.min(MAX_FATIGUE, fatigue(musician) + FATIGUE_PER_XP));
        if (previousXp / XP_PER_GUITAR_SKILL_POINT < nextXp / XP_PER_GUITAR_SKILL_POINT) {
            int currentSkill = MusicianProfiles.skill(musician, MusicalSkill.GUITAR);
            MusicianProfiles.setSkill(musician, MusicalSkill.GUITAR, currentSkill + 1);
        }
        return true;
    }

    /** Production entry point. Daily time is charged only when an instrument goal actively ticks. */
    static boolean recordActivePracticeTick(MusicianEntity musician, ServerLevel level) {
        if (!canContinue(musician) || !consumeDailyPracticeTick(musician, level)) return false;
        return recordPracticeTick(musician);
    }

    /** Called on loaded server ticks; skipped time while chunks are unloaded is never caught up. */
    static void tickRecovery(MusicianEntity musician, ServerLevel level) {
        tickRecovery(musician, level, musician.isSleeping());
    }

    static void tickRecovery(MusicianEntity musician, ServerLevel level, boolean sleeping) {
        tickRecovery(musician, level, sleeping, level.getGameTime());
    }

    /** Explicit tick source keeps recovery tests deterministic without changing game time. */
    static void tickRecovery(MusicianEntity musician, ServerLevel level, boolean sleeping, long now) {
        if (!musician.isRecruited() || musician.level() != level) return;
        CompoundTag practice = data(musician);
        int currentFatigue = fatigue(musician);
        if (currentFatigue <= 0) {
            practice.remove(RECOVERY_TICKS_KEY);
            practice.remove(LAST_RECOVERY_GAME_TICK_KEY);
            return;
        }
        if (musician.isGuitarPracticing() || musician.isPerforming()
                || GuitarPracticeGoal.isSupportedGuitar(musician.getItemBySlot(EquipmentSlot.MAINHAND))) {
            practice.putInt(RECOVERY_TICKS_KEY, 0);
            practice.putLong(LAST_RECOVERY_GAME_TICK_KEY, level.getGameTime());
            return;
        }

        CompoundTag needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
        int rest = needs.contains("Rest") ? needs.getInt("Rest") : 20;
        if (!sleeping && rest < MIN_REST_FOR_AWAKE_RECOVERY) {
            practice.putInt(RECOVERY_TICKS_KEY, 0);
            practice.putLong(LAST_RECOVERY_GAME_TICK_KEY, level.getGameTime());
            return;
        }

        long last = practice.getLong(LAST_RECOVERY_GAME_TICK_KEY);
        if (practice.contains(LAST_RECOVERY_GAME_TICK_KEY) && now == last) return;
        int accumulated = practice.contains(LAST_RECOVERY_GAME_TICK_KEY) && now == last + 1
                ? practice.getInt(RECOVERY_TICKS_KEY) + 1 : 1;
        int interval = sleeping ? SLEEP_RECOVERY_INTERVAL_TICKS : RESTED_AWAKE_RECOVERY_INTERVAL_TICKS;
        practice.putLong(LAST_RECOVERY_GAME_TICK_KEY, now);
        if (accumulated >= interval) {
            practice.putInt(FATIGUE_KEY, Math.max(0, currentFatigue - 1));
            practice.putInt(RECOVERY_TICKS_KEY, 0);
        } else {
            practice.putInt(RECOVERY_TICKS_KEY, accumulated);
        }
    }

}
