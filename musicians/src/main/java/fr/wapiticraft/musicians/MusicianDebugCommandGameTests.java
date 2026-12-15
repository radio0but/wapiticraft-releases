package fr.wapiticraft.musicians;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Musicians.ID)
@PrefixGameTestTemplate(false)
public final class MusicianDebugCommandGameTests {
    private MusicianDebugCommandGameTests() {}

    @GameTest(template = "empty")
    public static void debugReportReadsStatsWithoutMutatingQuotaOrNbt(GameTestHelper helper) {
        MusicianEntity musician = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (musician == null) {
            helper.fail("Could not create musician for read-only debug report test");
            return;
        }

        long currentDay = Math.floorDiv(helper.getLevel().getDayTime(), 24_000L);
        CompoundTag needs = new CompoundTag();
        needs.putInt("Food", 7);
        needs.putInt("Rest", 15);
        musician.getPersistentData().put("WapiticraftNeeds", needs);

        CompoundTag practice = new CompoundTag();
        practice.putInt("Fatigue", 32);
        practice.putLong("DailyPracticeDay", currentDay - 1L);
        practice.putInt("DailyPracticeTicks", 1_234);
        practice.putLong("GuitarXp", 4L);
        musician.getPersistentData().put("WapiticraftPractice", practice);

        CompoundTag instruments = new CompoundTag();
        instruments.putLong("PianoXp", 2L);
        instruments.putLong("DrumXp", 3L);
        musician.getPersistentData().put("WapiticraftInstrumentPractice", instruments);

        CompoundTag before = musician.getPersistentData().copy();
        var report = MusicianDebugCommand.reportReadOnly(musician, helper.getLevel());
        if (!before.equals(musician.getPersistentData())) {
            helper.fail("Read-only debug formatting changed musician persistent data");
            return;
        }
        int effectiveQuota = MusicianDebugCommand.effectiveQuotaQuotaTicks(practice, currentDay, 1_234);
        if (report.size() < 10 || effectiveQuota != 0) {
            helper.fail("Read-only report omitted lines or computed a stale day's quota as current");
            return;
        }
        helper.succeed();
    }
}
