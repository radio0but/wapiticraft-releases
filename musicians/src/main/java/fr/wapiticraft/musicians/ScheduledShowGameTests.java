package fr.wapiticraft.musicians;

import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Musicians.ID)
@PrefixGameTestTemplate(false)
public final class ScheduledShowGameTests {
    private ScheduledShowGameTests() {}

    @GameTest(template = "empty")
    public static void stageShowStartsOnceAndCanBeCancelled(GameTestHelper helper) {
        var shows = new ScheduledShowData();
        UUID contract = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        shows.scheduleIfAbsent(contract, owner, 100, 0, 0);
        helper.assertTrue(shows.setStage(contract, owner, net.minecraft.core.BlockPos.ZERO), "Owner links stage");
        helper.assertTrue(!shows.startAt(contract, 99), "Cannot start early");
        helper.assertTrue(shows.startAt(contract, 100), "Starts at the scheduled tick");
        helper.assertTrue(!shows.startAt(contract, 100), "Cannot start twice");
        helper.assertTrue(shows.cancel(contract, owner), "Started show can be cancelled");
        helper.assertTrue(!shows.startAt(contract, 100), "Cannot restart a cancelled show");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void copiedContractsResolveToOneShowAndSurviveSaveLoad(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ItemStack original = new ItemStack(Items.PAPER);
        UUID canonicalId = ContractIdentity.getOrCreateOriginal(original);
        ItemStack copy = ContractIdentity.copyContract(original);
        helper.assertTrue(ContractIdentity.canonicalId(original).orElseThrow().equals(canonicalId),
                "Original must retain its canonical contract identity");
        helper.assertTrue(ContractIdentity.canonicalId(copy).orElseThrow().equals(canonicalId),
                "Copy must resolve to the original canonical identity");
        helper.assertTrue(ContractIdentity.isCopy(copy) && !ContractIdentity.isCopy(original),
                "Original and copy metadata must remain distinguishable");
        ItemStack persistedOriginal = ItemStack.parse(level.registryAccess(), original.save(level.registryAccess()))
                .orElse(ItemStack.EMPTY);
        ItemStack persistedCopy = ItemStack.parse(level.registryAccess(), copy.save(level.registryAccess()))
                .orElse(ItemStack.EMPTY);
        helper.assertTrue(ContractIdentity.canonicalId(persistedOriginal).orElse(null) != null
                        && ContractIdentity.canonicalId(persistedOriginal).orElseThrow().equals(canonicalId)
                        && ContractIdentity.canonicalId(persistedCopy).orElseThrow().equals(canonicalId)
                        && ContractIdentity.isCopy(persistedCopy),
                "Original/copy canonical identity and copy marker must survive ItemStack save/load");

        ScheduledShowData data = new ScheduledShowData();
        long now = level.getDayTime();
        long target = now + 3L * ConcertClock.TICKS_PER_DAY + 19_500L;
        UUID owner = UUID.randomUUID();
        ScheduledShowData.Show first = data.scheduleIfAbsent(canonicalId, owner, target,
                ConcertClock.delayDaysUntil(now, target), now);
        ScheduledShowData.Show copiedRequest = data.scheduleIfAbsent(
                ContractIdentity.canonicalId(copy).orElseThrow(), owner, target, 3, now);
        helper.assertTrue(first.showId().equals(copiedRequest.showId()),
                "Scheduling from a copied contract must return the same unique show");
        helper.assertTrue(ScheduledShowData.showCount(data) == 1, "Only one show may exist per contract identity");

        CompoundTag saved = data.save(new CompoundTag(), level.registryAccess());
        ScheduledShowData restored = ScheduledShowData.load(saved.copy(), level.registryAccess());
        ScheduledShowData.Show roundTrip = restored.findByContract(canonicalId).orElse(null);
        helper.assertTrue(roundTrip != null && roundTrip.showId().equals(first.showId())
                        && roundTrip.scheduledOverworldTick() == target
                        && roundTrip.status() == ScheduledShowData.Status.SCHEDULED,
                "Saved schedule must restore the same show UUID and fixed Overworld date");
        ScheduledShowData.Show duplicateAfterLoad = restored.scheduleIfAbsent(canonicalId, owner,
                target + ConcertClock.TICKS_PER_DAY, 4, now);
        helper.assertTrue(duplicateAfterLoad.showId().equals(first.showId())
                        && ScheduledShowData.showCount(restored) == 1,
                "Reloaded copies must not mint another show");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void clockSmoothsRealTickSamplesAndDetectsTimeJumps(GameTestHelper helper) {
        // Use a fresh clock instance to keep this deterministic and independent of server sampling.
        ConcertClock clock = new ConcertClock();
        long second = 1_000_000_000L;
        ConcertClock.Snapshot sample = clock.observe(100L, 100L, second);
        helper.assertTrue(!sample.reliable() && sample.health() == ConcertClock.ClockHealth.WARMING,
                "One sample is insufficient to trust the clock");
        ScheduledShowData warmingData = new ScheduledShowData();
        ScheduledShowData.Show warmingShow = warmingData.scheduleIfAbsent(UUID.randomUUID(), UUID.randomUUID(),
                10_000L, 0, 100L);
        ConcertClock.Reconciliation warmingResult = clock.assessAndRecord(warmingData, warmingShow, sample);
        helper.assertTrue(warmingResult.assessment().decision() == ConcertClock.Decision.ETA_UNAVAILABLE
                        && warmingResult.assessment().reason() == ConcertClock.AssessmentReason.CLOCK_WARMING
                        && warmingResult.show().status() == ScheduledShowData.Status.SCHEDULED,
                "A warming clock hides the ETA without changing the valid scheduled event");
        ConcertClock frozenClock = new ConcertClock();
        frozenClock.observe(10L, 10L, second);
        ConcertClock.Snapshot frozen = frozenClock.observe(30L, 10L, second * 2);
        ConcertClock.Assessment frozenAssessment = frozenClock.assessSchedule(warmingShow, frozen);
        helper.assertTrue(frozen.health() == ConcertClock.ClockHealth.CLOCK_UNRELIABLE
                        && frozenAssessment.decision() == ConcertClock.Decision.ETA_UNAVAILABLE
                        && warmingData.find(warmingShow.showId()).orElseThrow().status()
                            == ScheduledShowData.Status.SCHEDULED,
                "A frozen daylight clock hides ETA but does not invalidate the show date");
        sample = clock.observe(120L, 120L, second * 2);
        sample = clock.observe(140L, 140L, second * 3);
        sample = clock.observe(160L, 160L, second * 4);
        helper.assertTrue(sample.reliable() && Math.abs(sample.smoothedTps() - 20.0D) < 0.01D,
                "Three consistent real-time samples should produce reliable 20 TPS");

        long target = 10_000L;
        UUID contractId = UUID.randomUUID();
        ScheduledShowData jumpData = new ScheduledShowData();
        ScheduledShowData.Show show = jumpData.scheduleIfAbsent(contractId,
                UUID.randomUUID(), target, 0, 160L);
        ConcertClock.Assessment beforeDue = clock.assessSchedule(show, sample);
        helper.assertTrue(beforeDue.decision() == ConcertClock.Decision.KEEP_SCHEDULED,
                "Reliable clock before the fixed target must keep the schedule");

        ConcertClock.Snapshot jumped = clock.observe(180L, 5_000L, second * 5);
        ConcertClock.Assessment afterJump = clock.assessSchedule(show, jumped);
        helper.assertTrue(jumped.health() == ConcertClock.ClockHealth.TIME_JUMPED
                        && afterJump.decision() == ConcertClock.Decision.NEEDS_RESCHEDULE
                        && afterJump.reason() == ConcertClock.AssessmentReason.TIME_JUMPED,
                "A skipped/changed Overworld clock only requests rescheduling");
        int jumpProcessed = jumpData.reconcileScheduled(clock, jumped, 1);
        ScheduledShowData.Show jumpedShow = jumpData.find(show.showId()).orElseThrow();
        helper.assertTrue(jumpedShow.status() == ScheduledShowData.Status.NEEDS_RESCHEDULE
                        && jumpedShow.rescheduleReason() == ScheduledShowData.RescheduleReason.TIME_JUMPED
                        && jumpProcessed == 1,
                "Periodic server reconciliation must persist time-jump state without launching a show");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void sleepingKeepsFutureShowsAndFlagsOnlyPassedSlots(GameTestHelper helper) {
        var clock=new ConcertClock();
        long second=1_000_000_000L;
        clock.observe(100,17_980,second);
        var data=new ScheduledShowData();
        var owner=UUID.randomUUID();
        var missed=data.scheduleIfAbsent(UUID.randomUUID(),owner,20_000,0,17_980);
        var morning=data.scheduleIfAbsent(UUID.randomUUID(),owner,28_000,1,17_980);
        clock.recordSleepAdvance(17_993,24_000);
        var woke=clock.observe(120,24_007,second*2);
        helper.assertTrue(woke.lastTimeJumpGameTick()==Long.MIN_VALUE,"A normal bed skip is not a manual clock change");
        data.reconcileScheduled(clock,woke,128);
        helper.assertTrue(data.find(missed.showId()).orElseThrow().status()==ScheduledShowData.Status.NEEDS_RESCHEDULE,
                "Only the performance with a passed slot needs reprogramming");
        var kept=data.find(morning.showId()).orElseThrow();
        helper.assertTrue(kept.status()==ScheduledShowData.Status.SCHEDULED&&kept.scheduledOverworldTick()==28_000
                    &&kept.contractId().equals(morning.contractId()),"Morning show date and ticket identity are unchanged");

        // A distinct administrative time jump is still detected, even with a sleep event between samples.
        clock.recordSleepAdvance(24_013,48_000);
        var manual=clock.observe(140,52_007,second*3);
        helper.assertTrue(manual.lastTimeJumpGameTick()==140,"Do not hide an independent day-time jump");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void reachedScheduleRequiresRescheduleWithoutLaunching(GameTestHelper helper) {
        ConcertClock clock = new ConcertClock();
        long second = 1_000_000_000L;
        clock.observe(0L, 0L, second);
        clock.observe(20L, 20L, second * 2);
        clock.observe(40L, 40L, second * 3);
        ConcertClock.Snapshot current = clock.observe(60L, 60L, second * 4);
        long due = 60L;
        ScheduledShowData data = new ScheduledShowData();
        UUID owner = UUID.randomUUID();
        List<ScheduledShowData.Show> shows = List.of(
                data.scheduleIfAbsent(UUID.randomUUID(), owner, due, 0, 0L),
                data.scheduleIfAbsent(UUID.randomUUID(), owner, due, 0, 0L),
                data.scheduleIfAbsent(UUID.randomUUID(), owner, due, 0, 0L));
        ScheduledShowData.Show show = shows.getFirst();
        ConcertClock.Assessment assessment = clock.assessSchedule(show, current);
        helper.assertTrue(assessment.decision() == ConcertClock.Decision.NEEDS_RESCHEDULE
                        && assessment.reason() == ConcertClock.AssessmentReason.SCHEDULE_PASSED
                        && assessment.latenessTicks() == 0L,
                "At the scheduled tick the event must be flagged for rescheduling, never launched");
        int processed = data.reconcileScheduled(clock, current, 1);
        ScheduledShowData.Show flagged = data.find(show.showId()).orElseThrow();
        long needsReschedule = shows.stream().filter(s -> data.find(s.showId()).orElseThrow().status()
                == ScheduledShowData.Status.NEEDS_RESCHEDULE).count();
        helper.assertTrue(processed == 1 && needsReschedule == 1
                        && flagged.status() == ScheduledShowData.Status.NEEDS_RESCHEDULE,
                "Bounded server reconciliation must update only its batch and never start a show");
        data.reconcileScheduled(clock, current, 1);
        data.reconcileScheduled(clock, current, 1);
        helper.assertTrue(shows.stream().allMatch(s -> data.find(s.showId()).orElseThrow().status()
                        == ScheduledShowData.Status.NEEDS_RESCHEDULE),
                "Repeated periodic batches must eventually flag every passed schedule");
        CompoundTag flaggedTag = data.save(new CompoundTag(), helper.getLevel().registryAccess());
        ScheduledShowData restored = ScheduledShowData.load(flaggedTag.copy(), helper.getLevel().registryAccess());
        ScheduledShowData.Show persistedFlag = restored.find(show.showId()).orElseThrow();
        helper.assertTrue(persistedFlag.status() == ScheduledShowData.Status.NEEDS_RESCHEDULE
                        && persistedFlag.rescheduleReason() == ScheduledShowData.RescheduleReason.SCHEDULE_PASSED,
                "Reschedule-required state must survive SavedData serialization");
        ScheduledShowData.Show moved = data.reschedule(show.showId(), owner, 24_000L + 12_000L,
                1, assessment.observedOverworldTick()).orElseThrow();
        helper.assertTrue(flagged.status() == ScheduledShowData.Status.NEEDS_RESCHEDULE
                        && moved.showId().equals(show.showId()) && moved.contractId().equals(show.contractId())
                        && moved.status() == ScheduledShowData.Status.SCHEDULED,
                "Rescheduling must retain identity and only update the stored date/status");
        long dayOne0430 = ConcertClock.absoluteOverworldTick(1L, 4, 30);
        long dayTwo1930 = ConcertClock.absoluteOverworldTick(2L, 19, 30);
        long day1281500 = ConcertClock.absoluteOverworldTick(128L, 15, 0);
        long day1291930 = ConcertClock.absoluteOverworldTick(129L, 19, 30);
        ConcertClock.TimeOfDay decodedOne0430 = ConcertClock.tickOfDayToHourMinute(
                (int) Math.floorMod(dayOne0430, ConcertClock.TICKS_PER_DAY));
        ConcertClock.TimeOfDay decodedTwo1930 = ConcertClock.tickOfDayToHourMinute(
                (int) Math.floorMod(dayTwo1930, ConcertClock.TICKS_PER_DAY));
        helper.assertTrue(dayOne0430 == 46_500L && dayTwo1930 == 61_500L
                        && day1291930 - day1281500 == 28_500L
                        && decodedOne0430.equals(new ConcertClock.TimeOfDay(4, 30))
                        && decodedTwo1930.equals(new ConcertClock.TimeOfDay(19, 30))
                        && ConcertClock.absoluteOverworldTick(0L, 0, 1) == 18_017L
                        && ConcertClock.tickOfDayToHourMinute(18_017).equals(new ConcertClock.TimeOfDay(0, 1))
                        && ConcertClock.tickOfDayToHourMinute(0).equals(new ConcertClock.TimeOfDay(6, 0))
                        && ConcertClock.tickOfDayToHourMinute(6_000).equals(new ConcertClock.TimeOfDay(12, 0))
                        && ConcertClock.tickOfDayToHourMinute(9_000).equals(new ConcertClock.TimeOfDay(15, 0))
                        && ConcertClock.tickOfDayToHourMinute(17_983).equals(new ConcertClock.TimeOfDay(23, 59))
                        && ConcertClock.delayDaysUntil(23_999L, 24_000L) == 1
                        && ConcertClock.delayDaysUntil(1_000L, 23_000L) == 0,
                "Fixed day/time conversion and day-delay calculation must use Overworld ticks");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void timeJumpSweepCutoffSurvivesReloadAndLeavesNewShowsScheduled(GameTestHelper helper) {
        ConcertClock clock = new ConcertClock();
        long second = 1_000_000_000L;
        clock.observe(0L, 0L, second);
        clock.observe(20L, 20L, second * 2);
        clock.observe(40L, 40L, second * 3);
        ConcertClock.Snapshot reliable = clock.observe(60L, 60L, second * 4);

        ScheduledShowData data = new ScheduledShowData();
        UUID owner = UUID.randomUUID();
        List<ScheduledShowData.Show> preJumpShows = new ArrayList<>();
        for (int i = 0; i < ScheduledShowData.MAX_RECONCILE_BATCH_SIZE + 2; i++) {
            preJumpShows.add(data.scheduleIfAbsent(UUID.randomUUID(), owner, 100_000L, 4, 60L));
        }
        ConcertClock.Snapshot jumped = clock.observe(80L, 5_000L, second * 5);
        int firstBatch = data.reconcileScheduled(clock, jumped, 64);
        helper.assertTrue(firstBatch == 64 && preJumpShows.stream().filter(show ->
                        data.find(show.showId()).orElseThrow().status() == ScheduledShowData.Status.NEEDS_RESCHEDULE).count() == 64,
                "Time-jump reconciliation must process only its bounded prefix");

        ScheduledShowData.Show postJumpShow = data.scheduleIfAbsent(UUID.randomUUID(), owner,
                200_000L, 8, jumped.currentOverworldTick());
        CompoundTag saved = data.save(new CompoundTag(), helper.getLevel().registryAccess());
        ScheduledShowData restored = ScheduledShowData.load(saved.copy(), helper.getLevel().registryAccess());

        restored.reconcileScheduled(clock, jumped, 64);
        int finalBatch = restored.reconcileScheduled(clock, jumped, 64);
        long oldRescheduled = preJumpShows.stream().filter(show -> restored.find(show.showId()).orElseThrow().status()
                == ScheduledShowData.Status.NEEDS_RESCHEDULE).count();
        ScheduledShowData.Show newShowAfterReload = restored.find(postJumpShow.showId()).orElseThrow();
        helper.assertTrue(oldRescheduled == preJumpShows.size() && finalBatch == 2
                        && newShowAfterReload.status() == ScheduledShowData.Status.SCHEDULED
                        && newShowAfterReload.rescheduleReason() == ScheduledShowData.RescheduleReason.NONE,
                "Frozen sequence cutoff must finish pre-jump records after reload without flagging later contracts");
        helper.assertTrue(reliable.reliable(), "Fixture must begin from a trusted clock sample");
        helper.succeed();
    }
}
