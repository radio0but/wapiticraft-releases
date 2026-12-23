package fr.wapiticraft.musicians;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.level.SleepFinishedTimeEvent;

/**
 * Per-server Overworld clock. Schedule dates use absolute Overworld day-time ticks only;
 * TPS is an informational estimate and never shifts a scheduled date.
 */
@EventBusSubscriber(modid = Musicians.ID, bus = EventBusSubscriber.Bus.GAME)
public final class ConcertClock {
    public static final long TICKS_PER_DAY = 24_000L;
    public static final int MINUTES_PER_DAY = 1_440;
    /** Minecraft dayTime 0 is 06:00, so civil midnight is 18,000 ticks into the dayTime cycle. */
    public static final int MINECRAFT_CLOCK_OFFSET_TICKS = 6_000;
    public static final int RECONCILE_INTERVAL_TICKS = 20;
    public static final int MAX_SHOWS_PER_RECONCILIATION = ScheduledShowData.MAX_RECONCILE_BATCH_SIZE;
    private static final long SAMPLE_INTERVAL_NANOS = 1_000_000_000L;
    private static final long MAX_SAMPLE_GAP_NANOS = 5_000_000_000L;
    private static final double EWMA_ALPHA = 0.25D;
    private static final int REQUIRED_VALID_SAMPLES = 3;
    private static final Map<MinecraftServer, ConcertClock> INSTANCES = new WeakHashMap<>();

    private long lastGameTime = Long.MIN_VALUE;
    private long lastDayTime = Long.MIN_VALUE;
    private long lastWallNanos = Long.MIN_VALUE;
    private long firstValidWallNanos = Long.MIN_VALUE;
    private int validSamples;
    private double smoothedTps;
    private ClockHealth health = ClockHealth.WARMING;
    private long lastTimeJumpGameTick = Long.MIN_VALUE;
    private long lastTimeJumpOverworldTick = Long.MIN_VALUE;
    private long pendingSleepAdvance;

    ConcertClock() {}

    public static synchronized ConcertClock forServer(MinecraftServer server) {
        return INSTANCES.computeIfAbsent(server, ignored -> new ConcertClock());
    }

    /** Sampling runs once per second from real server ticks; no filesystem or external clock is used. */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ConcertClock clock = forServer(server);
        ServerLevel overworld = server.overworld();
        Snapshot snapshot = clock.snapshot(overworld, System.nanoTime());
        OggStagePlayback.tick(overworld,snapshot);
        SecretEncore.tick(overworld,snapshot);
        VinylPlayback.tick(server);
        if (server.getTickCount() % RECONCILE_INTERVAL_TICKS == 0) {
            ScheduledShowData.get(overworld).expireRealShows(System.currentTimeMillis());
            ScheduledShowData.get(overworld).reconcileScheduled(clock, snapshot,
                    MAX_SHOWS_PER_RECONCILIATION);
        }
    }

    /** Trust only an Overworld bed event whose exact advance is seen in the next sample. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSleepFinished(SleepFinishedTimeEvent event) {
        if (event.getLevel() instanceof ServerLevel level && level == level.getServer().overworld()) {
            forServer(level.getServer()).recordSleepAdvance(level.getDayTime(), event.getNewTime());
        }
    }

    synchronized void recordSleepAdvance(long bedtime, long wakeTime) {
        long advance = wakeTime - bedtime;
        if (lastDayTime != Long.MIN_VALUE && bedtime >= lastDayTime && advance > 0 && advance <= TICKS_PER_DAY)
            pendingSleepAdvance += advance;
    }

    public synchronized Snapshot snapshot(ServerLevel ignoredDimension, long wallNanos) {
        ServerLevel overworld = ignoredDimension.getServer().overworld();
        if (ShowWarpTime.active(overworld)) {
            resetBaseline(overworld.getGameTime(), overworld.getDayTime(), wallNanos, ClockHealth.CLOCK_UNRELIABLE);
            return snapshotOf(overworld.getGameTime(), overworld.getDayTime());
        }
        return observe(overworld.getGameTime(), overworld.getDayTime(), wallNanos);
    }

    public Snapshot snapshot(ServerLevel level) {
        return snapshot(level, System.nanoTime());
    }

    /** Deterministic sampling seam used by GameTests; values are Overworld game/day ticks and monotonic nanos. */
    synchronized Snapshot observe(long gameTime, long dayTime, long wallNanos) {
        if (lastWallNanos == Long.MIN_VALUE) {
            resetBaseline(gameTime, dayTime, wallNanos, ClockHealth.WARMING);
            return snapshotOf(gameTime, dayTime);
        }

        long wallDelta = wallNanos - lastWallNanos;
        long gameDelta = gameTime - lastGameTime;
        long dayDelta = dayTime - lastDayTime;
        if (wallDelta < 0L) {
            resetBaseline(gameTime, dayTime, wallNanos, ClockHealth.CLOCK_UNRELIABLE);
            return snapshotOf(gameTime, dayTime);
        }
        if (wallDelta < SAMPLE_INTERVAL_NANOS) return snapshotOf(gameTime, dayTime);
        if (wallDelta > MAX_SAMPLE_GAP_NANOS || gameDelta <= 0L) {
            resetBaseline(gameTime, dayTime, wallNanos, ClockHealth.CLOCK_UNRELIABLE);
            return snapshotOf(gameTime, dayTime);
        }

        long allowedDayDrift = Math.max(2L, Math.round(gameDelta * 0.05D));
        long bedAdvance = pendingSleepAdvance;
        pendingSleepAdvance = 0L;
        if (bedAdvance > 0 && dayDelta >= bedAdvance
                && Math.abs((dayDelta - bedAdvance) - gameDelta) <= allowedDayDrift) {
            // Reconciliation still checks whether an individual date has passed.
            // A bed skip invalidates the ETA estimator, not future contracts or their tickets.
            resetBaseline(gameTime, dayTime, wallNanos, ClockHealth.WARMING);
            return snapshotOf(gameTime, dayTime);
        }
        if (dayDelta == 0L) {
            resetBaseline(gameTime, dayTime, wallNanos, ClockHealth.CLOCK_UNRELIABLE);
            return snapshotOf(gameTime, dayTime);
        }
        if (dayDelta < 0L || Math.abs(dayDelta - gameDelta) > allowedDayDrift) {
            lastTimeJumpGameTick = gameTime;
            lastTimeJumpOverworldTick = dayTime;
            resetBaseline(gameTime, dayTime, wallNanos, ClockHealth.TIME_JUMPED);
            return snapshotOf(gameTime, dayTime);
        }

        double measuredTps = gameDelta * 1_000_000_000.0D / wallDelta;
        if (!Double.isFinite(measuredTps) || measuredTps < 0.1D || measuredTps > 25.0D) {
            resetBaseline(gameTime, dayTime, wallNanos, ClockHealth.CLOCK_UNRELIABLE);
            return snapshotOf(gameTime, dayTime);
        }
        if (validSamples == 0) {
            smoothedTps = measuredTps;
            firstValidWallNanos = wallNanos - wallDelta;
        } else {
            smoothedTps += EWMA_ALPHA * (measuredTps - smoothedTps);
        }
        validSamples++;
        lastGameTime = gameTime;
        lastDayTime = dayTime;
        lastWallNanos = wallNanos;
        health = validSamples >= REQUIRED_VALID_SAMPLES
                && wallNanos - firstValidWallNanos >= 2L * SAMPLE_INTERVAL_NANOS
                ? ClockHealth.RELIABLE : ClockHealth.WARMING;
        return snapshotOf(gameTime, dayTime);
    }

    /** Pure assessment: reaching or skipping the scheduled tick requests rescheduling; it never starts a show. */
    public Assessment assessSchedule(ScheduledShowData.Show show, Snapshot current) {
        if (show.status() == ScheduledShowData.Status.CANCELLED || show.status() == ScheduledShowData.Status.STARTED
                || show.status() == ScheduledShowData.Status.FINISHED
                || show.status() == ScheduledShowData.Status.SHORTENED)
            return assessment(Decision.ETA_UNAVAILABLE, AssessmentReason.NONE, current, 0L);
        if (show.status() == ScheduledShowData.Status.NEEDS_RESCHEDULE) {
            return assessment(Decision.NEEDS_RESCHEDULE, assessmentReason(show.rescheduleReason()), current,
                    Math.max(0L, current.currentOverworldTick() - show.scheduledOverworldTick()));
        }
        if (current.health() == ClockHealth.TIME_JUMPED
                || current.lastTimeJumpGameTick() != Long.MIN_VALUE)
            return assessment(Decision.NEEDS_RESCHEDULE, AssessmentReason.TIME_JUMPED, current, 0L);
        if (current.currentOverworldTick() >= show.scheduledOverworldTick()) {
            return assessment(Decision.NEEDS_RESCHEDULE, AssessmentReason.SCHEDULE_PASSED,
                    current, current.currentOverworldTick() - show.scheduledOverworldTick());
        }
        if (current.health() != ClockHealth.RELIABLE) {
            AssessmentReason reason = current.health() == ClockHealth.WARMING
                    ? AssessmentReason.CLOCK_WARMING : AssessmentReason.CLOCK_UNRELIABLE;
            return assessment(Decision.ETA_UNAVAILABLE, reason, current, 0L);
        }
        return assessment(Decision.KEEP_SCHEDULED, AssessmentReason.NONE, current, 0L);
    }

    /** Persists the reschedule-required state when assessment says so; it still never launches a show. */
    public Reconciliation assessAndRecord(ScheduledShowData data, ScheduledShowData.Show show, Snapshot current) {
        Assessment assessment = data.realTime(show) != null
                ? assessment(Decision.ETA_UNAVAILABLE, AssessmentReason.NONE, current, 0L)
                : assessSchedule(show, current);
        ScheduledShowData.Show recorded = assessment.decision() == Decision.NEEDS_RESCHEDULE
                ? data.markNeedsReschedule(show.showId(), rescheduleReason(assessment.reason()), assessment.observedOverworldTick())
                    .orElse(show)
                : data.find(show.showId()).orElse(show);
        return new Reconciliation(assessment, recorded);
    }

    synchronized void acknowledgeTimeJump(long gameTick) {
        if (lastTimeJumpGameTick != gameTick) return;
        lastTimeJumpGameTick = Long.MIN_VALUE;
        lastTimeJumpOverworldTick = Long.MIN_VALUE;
        if (health == ClockHealth.TIME_JUMPED) health = ClockHealth.WARMING;
    }

    public static long absoluteOverworldTick(long targetDay, int hour, int minute) {
        if (targetDay < 0L) throw new IllegalArgumentException("targetDay must be non-negative");
        if (hour < 0 || hour >= 24 || minute < 0 || minute >= 60)
            throw new IllegalArgumentException("hour/minute out of range");
        long minutesOfDay = hour * 60L + minute;
        long civilTickOfDay = (minutesOfDay * TICKS_PER_DAY + MINUTES_PER_DAY / 2L) / MINUTES_PER_DAY;
        long tickOfDay = Math.floorMod(civilTickOfDay - MINECRAFT_CLOCK_OFFSET_TICKS, TICKS_PER_DAY);
        return Math.addExact(Math.multiplyExact(targetDay, TICKS_PER_DAY), tickOfDay);
    }

    /** Converts an Overworld dayTime tick to the nearest displayed Minecraft clock minute. */
    public static TimeOfDay tickOfDayToHourMinute(int tickOfDay) {
        if (tickOfDay < 0 || tickOfDay >= TICKS_PER_DAY)
            throw new IllegalArgumentException("tickOfDay out of range");
        long civilTickOfDay = Math.floorMod(tickOfDay + (long) MINECRAFT_CLOCK_OFFSET_TICKS, TICKS_PER_DAY);
        long roundedMinute = (civilTickOfDay * MINUTES_PER_DAY + TICKS_PER_DAY / 2L) / TICKS_PER_DAY;
        int minuteOfDay = (int) Math.floorMod(roundedMinute, MINUTES_PER_DAY);
        return new TimeOfDay(minuteOfDay / 60, minuteOfDay % 60);
    }

    /** Counts calendar-day boundaries between current and target Overworld day-time ticks. */
    public static int delayDaysUntil(long currentOverworldTick, long targetOverworldTick) {
        long days = Math.max(0L, Math.floorDiv(targetOverworldTick, TICKS_PER_DAY)
                - Math.floorDiv(currentOverworldTick, TICKS_PER_DAY));
        return (int) Math.min(Integer.MAX_VALUE, days);
    }

    private Snapshot snapshotOf(long gameTime, long dayTime) {
        return new Snapshot(gameTime, dayTime, Math.floorDiv(dayTime, TICKS_PER_DAY),
                (int) Math.floorMod(dayTime, TICKS_PER_DAY), smoothedTps, health, validSamples,
                lastTimeJumpGameTick, lastTimeJumpOverworldTick);
    }

    private void resetBaseline(long gameTime, long dayTime, long wallNanos, ClockHealth resetHealth) {
        lastGameTime = gameTime;
        lastDayTime = dayTime;
        lastWallNanos = wallNanos;
        pendingSleepAdvance = 0L;
        firstValidWallNanos = Long.MIN_VALUE;
        validSamples = 0;
        smoothedTps = 0.0D;
        health = resetHealth;
    }

    private static AssessmentReason assessmentReason(ScheduledShowData.RescheduleReason reason) {
        return switch (reason) {
            case TIME_JUMPED -> AssessmentReason.TIME_JUMPED;
            case PLAYBACK_UNAVAILABLE, SCHEDULE_PASSED, SLOT_TAKEN -> AssessmentReason.SCHEDULE_PASSED;
            case NONE -> AssessmentReason.NONE;
        };
    }

    private static ScheduledShowData.RescheduleReason rescheduleReason(AssessmentReason reason) {
        return switch (reason) {
            case TIME_JUMPED -> ScheduledShowData.RescheduleReason.TIME_JUMPED;
            case SCHEDULE_PASSED -> ScheduledShowData.RescheduleReason.SCHEDULE_PASSED;
            default -> throw new IllegalArgumentException("Assessment does not require rescheduling: " + reason);
        };
    }

    private static Assessment assessment(Decision decision, AssessmentReason reason,
                                        Snapshot now, long lateness) {
        return new Assessment(decision, reason, now.currentOverworldTick(), lateness,
                now.currentDay(), now.tickOfDay(), now.smoothedTps(), now.health() == ClockHealth.RELIABLE);
    }

    public enum ClockHealth { WARMING, RELIABLE, CLOCK_UNRELIABLE, TIME_JUMPED }
    public enum Decision { KEEP_SCHEDULED, ETA_UNAVAILABLE, NEEDS_RESCHEDULE }
    public enum AssessmentReason { NONE, CLOCK_WARMING, CLOCK_UNRELIABLE, TIME_JUMPED, SCHEDULE_PASSED }

    public record Snapshot(long currentGameTick, long currentOverworldTick, long currentDay,
                           int tickOfDay, double smoothedTps, ClockHealth health, int validSamples,
                           long lastTimeJumpGameTick, long lastTimeJumpOverworldTick) {
        public boolean reliable() { return health == ClockHealth.RELIABLE; }
    }

    public record TimeOfDay(int hour, int minute) {}

    public record Assessment(Decision decision, AssessmentReason reason,
                             long observedOverworldTick, long latenessTicks, long currentDay,
                             int tickOfDay, double smoothedTps, boolean clockReliable) {}

    public record Reconciliation(Assessment assessment, ScheduledShowData.Show show) {}
}
