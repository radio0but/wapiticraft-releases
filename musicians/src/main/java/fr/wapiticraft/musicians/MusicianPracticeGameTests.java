package fr.wapiticraft.musicians;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/** Deterministic checks for practice progression state independent from stand routing. */
@GameTestHolder(Musicians.ID)
@PrefixGameTestTemplate(false)
public final class MusicianPracticeGameTests {
    private MusicianPracticeGameTests() {}

    @GameTest(template = "empty")
    public static void recruitedGuitarPracticeStopsAtFatigueThreshold(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper, true);
        if (musician == null) return;
        prepareForPractice(musician);
        int startingSkill = MusicianProfiles.skill(musician, MusicalSkill.GUITAR);

        for (int tick = 0; tick < MusicianPractice.PRACTICE_XP_INTERVAL_TICKS
                * (MusicianPractice.PRACTICE_STOP_FATIGUE / MusicianPractice.FATIGUE_PER_XP); tick++) {
            MusicianPractice.recordPracticeTick(musician, true);
        }

        long expectedXp = MusicianPractice.PRACTICE_STOP_FATIGUE / MusicianPractice.FATIGUE_PER_XP;
        if (MusicianPractice.guitarXp(musician) != expectedXp) {
            helper.fail("Practice should stop at the new fatigue threshold after " + expectedXp + " XP"); return;
        }
        if (MusicianProfiles.skill(musician, MusicalSkill.GUITAR) != startingSkill) {
            helper.fail("Guitar skill must not advance before twenty practice XP"); return;
        }
        if (MusicianPractice.fatigue(musician) != MusicianPractice.PRACTICE_STOP_FATIGUE
                || MusicianPractice.canContinueWithGuitar(musician, true)) {
            helper.fail("Fatigue should reach the unchanged stop threshold and end practice"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void guitarSkillProgressesWhenFatigueIsRecovered(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper, true);
        if (musician == null) return;
        prepareForPractice(musician);
        MusicianProfiles.setSkill(musician, MusicalSkill.GUITAR, 30);
        long recoveryNow = 0L;

        for (int earned = 0; earned < MusicianPractice.XP_PER_GUITAR_SKILL_POINT; earned++) {
            for (int tick = 0; tick < MusicianPractice.PRACTICE_XP_INTERVAL_TICKS; tick++) {
                MusicianPractice.recordPracticeTick(musician, true);
            }
            if (MusicianPractice.guitarXp(musician) != earned + 1L
                    || MusicianPractice.fatigue(musician) != MusicianPractice.FATIGUE_PER_XP) {
                helper.fail("Each practice interval should grant one XP and the configured fatigue amount"); return;
            }
            musician.setGuitarPracticeState(false, 0.0F);
            for (int tick = 0; tick < MusicianPractice.FATIGUE_PER_XP
                    * MusicianPractice.SLEEP_RECOVERY_INTERVAL_TICKS; tick++) {
                MusicianPractice.tickRecovery(musician, helper.getLevel(), true, ++recoveryNow);
            }
            if (MusicianPractice.fatigue(musician) != 0) {
                helper.fail("Sleep recovery should restore the fatigue needed to continue skill practice"); return;
            }
            musician.setGuitarPracticeState(true, 1.0F);
        }

        if (MusicianPractice.guitarXp(musician) != MusicianPractice.XP_PER_GUITAR_SKILL_POINT
                || MusicianProfiles.skill(musician, MusicalSkill.GUITAR) != 31) {
            helper.fail("Twenty XP with recovery should advance guitar skill exactly once"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void practiceXpSkillAndFatiguePersistOnRecruitedMusician(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper, true);
        if (musician == null) return;
        prepareForPractice(musician);
        for (int tick = 0; tick < MusicianPractice.PRACTICE_XP_INTERVAL_TICKS
                * (MusicianPractice.PRACTICE_STOP_FATIGUE / MusicianPractice.FATIGUE_PER_XP); tick++) {
            MusicianPractice.recordPracticeTick(musician, true);
        }
        long xp = MusicianPractice.guitarXp(musician);
        int fatigue = MusicianPractice.fatigue(musician);
        int skill = MusicianProfiles.skill(musician, MusicalSkill.GUITAR);
        var saved = musician.saveWithoutId(new CompoundTag());

        MusicianEntity restored = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (restored == null) { helper.fail("Could not create persistence fixture"); return; }
        restored.load(saved.copy());
        if (!restored.isRecruited() || MusicianPractice.guitarXp(restored) != xp
                || MusicianPractice.fatigue(restored) != fatigue
                || MusicianProfiles.skill(restored, MusicalSkill.GUITAR) != skill) {
            helper.fail("Recruited musician practice XP, skill, or fatigue changed after save/load"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void visitorsCannotEarnGuitarPracticeXp(GameTestHelper helper) {
        MusicianEntity visitor = createMusician(helper, false);
        if (visitor == null) return;
        prepareForPractice(visitor);
        int skill = MusicianProfiles.skill(visitor, MusicalSkill.GUITAR);
        for (int tick = 0; tick < MusicianPractice.PRACTICE_XP_INTERVAL_TICKS * 2; tick++) {
            MusicianPractice.recordPracticeTick(visitor, true);
        }
        if (MusicianPractice.guitarXp(visitor) != 0 || MusicianPractice.fatigue(visitor) != 0
                || MusicianProfiles.skill(visitor, MusicalSkill.GUITAR) != skill) {
            helper.fail("A visitor must not accumulate practice XP, skill, or fatigue"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void toolkitGuitarDoesNotEarnStratPracticeProgress(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper, true);
        if (musician == null) return;
        prepareForPractice(musician);
        for (int tick = 0; tick < MusicianPractice.PRACTICE_XP_INTERVAL_TICKS; tick++) {
            MusicianPractice.recordPracticeTick(musician);
        }
        if (MusicianPractice.guitarXp(musician) != 0 || MusicianPractice.practiceTicks(musician) != 0) {
            helper.fail("The vanilla Toolkit guitar cannot earn the Wapiti-Strat practice progression"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void fatigueRecoversDuringRest(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper, true);
        if (musician == null) return;
        prepareForPractice(musician);
        for (int tick = 0; tick < MusicianPractice.PRACTICE_XP_INTERVAL_TICKS
                * (MusicianPractice.PRACTICE_STOP_FATIGUE / MusicianPractice.FATIGUE_PER_XP); tick++) {
            MusicianPractice.recordPracticeTick(musician, true);
        }
        musician.setGuitarPracticeState(false, 0.0F);
        musician.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        for (long tick = 1; tick <= MusicianPractice.SLEEP_RECOVERY_INTERVAL_TICKS; tick++) {
            MusicianPractice.tickRecovery(musician, helper.getLevel(), true, tick);
        }
        if (MusicianPractice.fatigue(musician) != MusicianPractice.PRACTICE_STOP_FATIGUE - 1) {
            helper.fail("One point of fatigue should recover per forty sleeping ticks"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void sharedDailyPracticeBudgetPersistsDeduplicatesAndRearmsNextDay(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper, true);
        if (musician == null) return;
        long day = Math.floorDiv(helper.getLevel().getDayTime(), 24_000L);
        long firstTick = helper.getLevel().getGameTime() + 10_000L;
        for (int tick = 0; tick < MusicianPractice.MAX_DAILY_PRACTICE_TICKS - 1; tick++) {
            if (!MusicianPractice.consumeDailyPracticeTick(musician, day, firstTick + tick)) {
                helper.fail("The shared daily budget must accept every active tick through 1999"); return;
            }
        }
        if (MusicianPractice.dailyPracticeTicksUsed(musician, day) != 1_999
                || !MusicianPractice.hasDailyPracticeBudget(musician, day)) {
            helper.fail("A recruited musician must have one practice tick remaining at usage 1999"); return;
        }
        long lastTick = firstTick + MusicianPractice.MAX_DAILY_PRACTICE_TICKS - 1L;
        if (!MusicianPractice.consumeDailyPracticeTick(musician, day, lastTick)
                || MusicianPractice.consumeDailyPracticeTick(musician, day, lastTick)
                || MusicianPractice.consumeDailyPracticeTick(musician, day, lastTick + 1L)
                || MusicianPractice.dailyPracticeTicksUsed(musician, day) != 2_000
                || MusicianPractice.hasDailyPracticeBudget(musician, day)) {
            helper.fail("The 2000th active tick must exhaust the shared quota and be counted only once"); return;
        }

        CompoundTag saved = musician.saveWithoutId(new CompoundTag());
        MusicianEntity restored = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (restored == null) { helper.fail("Could not create daily budget reload fixture"); return; }
        restored.load(saved.copy());
        if (MusicianPractice.dailyPracticeTicksUsed(restored, day) != 2_000
                || MusicianPractice.hasDailyPracticeBudget(restored, day)
                || MusicianPractice.dailyPracticeTicksUsed(restored, day + 1L) != 0
                || !MusicianPractice.hasDailyPracticeBudget(restored, day + 1L)
                || !MusicianPractice.consumeDailyPracticeTick(restored, day + 1L, lastTick + 2L)
                || MusicianPractice.dailyPracticeTicksUsed(restored, day + 1L) != 1) {
            helper.fail("The shared practice quota must persist through reload and reset only on a new Minecraft day"); return;
        }
        if (MusicianPractice.dailyPracticeTicksUsed(restored, day) != 1
                || MusicianPractice.dailyPracticeTicksUsed(restored, day + 1L) != 1
                || MusicianPractice.dailyPracticeTicksUsed(restored, day + 2L) != 0) {
            helper.fail("Moving world time backward must keep the recorded quota; only advancing beyond the saved day resets it"); return;
        }

        MusicianEntity visitor = createMusician(helper, false);
        if (visitor == null) return;
        if (MusicianPractice.consumeDailyPracticeTick(visitor, day, firstTick)
                || MusicianPractice.dailyPracticeTicksUsed(visitor, day) != 0) {
            helper.fail("Visitors must never consume a recruited musician's practice quota"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void restedMusicianCanResumeAfterShortCooldown(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper, true);
        if (musician == null) return;
        prepareForPractice(musician);
        CompoundTag practice = musician.getPersistentData().getCompound("WapiticraftPractice");
        practice.putInt("Fatigue", MusicianPractice.PRACTICE_STOP_FATIGUE);
        musician.getPersistentData().put("WapiticraftPractice", practice);
        musician.setGuitarPracticeState(false, 0.0F);
        musician.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        musician.getPersistentData().getCompound("WapiticraftNeeds").putInt("Rest", 20);
        long now = helper.getLevel().getGameTime() + 1_000L;
        for (int tick = 0; tick < (MusicianPractice.PRACTICE_STOP_FATIGUE
                - MusicianPractice.PRACTICE_RESUME_FATIGUE) * MusicianPractice.RESTED_AWAKE_RECOVERY_INTERVAL_TICKS; tick++) {
            MusicianPractice.tickRecovery(musician, helper.getLevel(), false, now + tick);
        }
        if (MusicianPractice.fatigue(musician) != MusicianPractice.PRACTICE_RESUME_FATIGUE
                || !MusicianPractice.canStart(musician)) {
            helper.fail("A rested musician must recover to the resume gate and become eligible again after the configured cooldown"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void poorNeedsPreventStartingPractice(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper, true);
        if (musician == null) return;
        CompoundTag needs = new CompoundTag();
        needs.putInt("Food", 20);
        needs.putInt("Rest", 20);
        musician.getPersistentData().put("WapiticraftNeeds", needs);
        if (!MusicianPractice.canStart(musician)) {
            helper.fail("A well-fed, rested recruited musician should be eligible to practice"); return;
        }
        needs.putInt("Food", MusicianPractice.MIN_START_FOOD - 1);
        if (MusicianPractice.canStart(musician)) {
            helper.fail("A hungry musician must not start guitar practice"); return;
        }
        needs.putInt("Food", 20);
        needs.putInt("Rest", MusicianPractice.MIN_START_REST - 1);
        if (MusicianPractice.canStart(musician)) {
            helper.fail("An exhausted musician must not start guitar practice"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void practiceTickCounterSurvivesSaveLoad(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper, true);
        if (musician == null) return;
        prepareForPractice(musician);
        for (int tick = 0; tick < MusicianPractice.PRACTICE_XP_INTERVAL_TICKS - 1; tick++) {
            MusicianPractice.recordPracticeTick(musician, true);
        }
        var saved = musician.saveWithoutId(new CompoundTag());
        MusicianEntity restored = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (restored == null) { helper.fail("Could not create practice counter fixture"); return; }
        restored.load(saved.copy());
        restored.setGuitarPracticeState(true, 0.4F);
        if (MusicianPractice.practiceTicks(restored) != MusicianPractice.PRACTICE_XP_INTERVAL_TICKS - 1
                || !MusicianPractice.recordPracticeTick(restored, true)
                || MusicianPractice.guitarXp(restored) != 1L) {
            helper.fail("The final practice tick after reload should grant exactly one XP"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void rememberedReturnStandSurvivesSaveLoad(GameTestHelper helper) {
        MusicianEntity musician = createMusician(helper, true);
        if (musician == null) return;
        BlockPos stand = helper.absolutePos(new BlockPos(5, 1, 5));
        MusicianPractice.rememberReturnStand(musician, helper.getLevel(), stand);
        var saved = musician.saveWithoutId(new CompoundTag());
        MusicianEntity restored = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (restored == null) { helper.fail("Could not create return stand fixture"); return; }
        restored.load(saved.copy());
        if (!stand.equals(MusicianPractice.rememberedReturnStand(restored, helper.getLevel()))) {
            helper.fail("The practice return stand must survive recruited entity save/load"); return;
        }
        helper.succeed();
    }

    private static void prepareForPractice(MusicianEntity musician) {
        CompoundTag needs = new CompoundTag();
        needs.putInt("Food", 20);
        needs.putInt("Rest", 20);
        musician.getPersistentData().put("WapiticraftNeeds", needs);
        musician.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(fr.wapiticraft.tools.ModRegistry.ELECTRIC_GUITAR.get()));
        musician.setGuitarPracticeState(true, 1.0F);
    }

    private static MusicianEntity createMusician(GameTestHelper helper, boolean recruited) {
        MusicianEntity musician = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (musician == null) { helper.fail("Could not create musician for practice test"); return null; }
        BlockPos pos = helper.absolutePos(new BlockPos(2, 1, 2));
        musician.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0.0F, 0.0F);
        musician.setNoGravity(true);
        CompoundTag saved = new CompoundTag();
        saved.putBoolean("Recruited", recruited);
        musician.readAdditionalSaveData(saved);
        if (!helper.getLevel().addFreshEntity(musician)) {
            helper.fail("Could not add musician for practice test"); return null;
        }
        musician.setNoAi(true);
        return musician;
    }
}
