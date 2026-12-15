package fr.wapiticraft.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic server-side clock for a master arrangement. It does not play sounds or
 * schedule game events; each advance returns the project-tick intervals callers must process.
 *
 * <p>A server tick is nominally 50 ms. Call {@link #advanceElapsedNanos(long)} with measured
 * elapsed time when the server has fallen behind, so the caller can catch up every crossed
 * event. Returned event ranges use the half-open form {@code [fromTickInclusive, toTickExclusive)};
 * adjacent ranges therefore neither lose nor repeat an event at their shared boundary.</p>
 */
public final class MasterSequencerTransport {
    public static final long SERVER_TICK_NANOS = 50_000_000L;
    private static final long NANOS_PER_MINUTE = 60_000_000_000L;
    private MasterSequencerProject project;
    private boolean playing;
    private long absoluteTick;
    private int playheadTick;
    /** Fractional tick numerator, with NANOS_PER_MINUTE as its denominator. */
    private long fractionalTickNumerator;
    private long pendingLoopCrossings;

    public MasterSequencerTransport(MasterSequencerProject project) {
        this.project = Objects.requireNonNull(project, "project");
    }

    public MasterSequencerProject project() { return project; }
    public boolean isPlaying() { return playing; }

    /** Monotonic musical time since rewind, including time traversed through loop repetitions. */
    public long positionTick() { return absoluteTick; }

    /** Current tick on the arrangement timeline, from zero through the project end. */
    public int playheadTick() { return playheadTick; }

    /** Starts or resumes at the current playhead. Starting at the end rewinds to tick zero. */
    public void start() {
        if (playheadTick >= project.lengthTicks()) playheadTick = 0;
        if (project.loopEnabled() && playheadTick >= project.loopEndTick()) {
            playheadTick = project.loopStartTick();
            pendingLoopCrossings++;
        }
        fractionalTickNumerator = 0;
        playing = true;
    }

    /** Stops while preserving the arrangement playhead. */
    public void stop() {
        playing = false;
        fractionalTickNumerator = 0;
    }

    /** Resets the arrangement and monotonic position to the beginning, leaving playback stopped. */
    public void rewind() {
        playing = false;
        absoluteTick = 0;
        playheadTick = 0;
        fractionalTickNumerator = 0;
        pendingLoopCrossings = 0;
    }

    /**
     * Applies live project edits without resetting musical time. A shortened arrangement clamps
     * or stops the playhead; a newly active loop wraps immediately if the playhead is past its end.
     */
    public void setProject(MasterSequencerProject replacement) {
        project = Objects.requireNonNull(replacement, "project");
        if (playheadTick > project.lengthTicks()) {
            playheadTick = (int) project.lengthTicks();
            if (!project.loopEnabled()) playing = false;
        }
        if (playing && project.loopEnabled() && playheadTick >= project.loopEndTick()) {
            playheadTick = project.loopStartTick();
            pendingLoopCrossings++;
        }
    }

    /** Advances exactly one nominal 50 ms server tick. */
    public TickResult advanceServerTick() {
        return advanceElapsedNanos(SERVER_TICK_NANOS);
    }

    /** Advances by measured elapsed real time, retaining fractional PPQ ticks across calls. */
    public TickResult advanceElapsedNanos(long elapsedNanos) {
        if (elapsedNanos < 0) throw new IllegalArgumentException("Elapsed time cannot be negative");
        long fromAbsolute = absoluteTick;
        int fromPlayhead = playheadTick;
        if (!playing) {
            long pending = pendingLoopCrossings;
            pendingLoopCrossings = 0;
            return new TickResult(fromAbsolute, absoluteTick, fromPlayhead, playheadTick,
                pending, playing, List.of());
        }
        if (elapsedNanos == 0) {
            return new TickResult(fromAbsolute, absoluteTick, fromPlayhead, playheadTick,
                0, playing, List.of());
        }

        long deltaTicks = ticksForElapsed(elapsedNanos, project.tempoBpm());
        long loops = pendingLoopCrossings;
        pendingLoopCrossings = 0;
        List<TickInterval> intervals = new ArrayList<>(3);
        long advanced;

        if (project.loopEnabled()) {
            advanced = advanceLooping(deltaTicks, intervals);
            loops = saturatedAdd(loops, lastAdvanceLoopCount);
        } else {
            advanced = advanceToEnd(deltaTicks, intervals);
        }
        absoluteTick = saturatedAdd(absoluteTick, advanced);
        return new TickResult(fromAbsolute, absoluteTick, fromPlayhead, playheadTick,
            loops, playing, intervals);
    }

    private long lastAdvanceLoopCount;

    private long advanceLooping(long deltaTicks, List<TickInterval> intervals) {
        lastAdvanceLoopCount = 0;
        int loopStart = project.loopStartTick();
        int loopEnd = project.loopEndTick();
        long loopLength = (long) loopEnd - loopStart;
        long remaining = deltaTicks;
        // If loop settings changed while the playhead was beyond the new end, normalize before moving.
        if (playheadTick >= loopEnd) {
            playheadTick = loopStart;
            lastAdvanceLoopCount++;
        }

        long toBoundary = loopEnd - (long) playheadTick;
        if (remaining < toBoundary) {
            appendInterval(intervals, playheadTick, (long) playheadTick + remaining, 1);
            playheadTick += (int) remaining;
            return remaining;
        }

        // Reach the exclusive loop end and wrap. The initial pass may include pre-loop material.
        appendInterval(intervals, playheadTick, loopEnd, 1);
        remaining -= toBoundary;
        lastAdvanceLoopCount++;
        playheadTick = loopStart;

        long fullLoops = remaining / loopLength;
        long tail = remaining % loopLength;
        if (fullLoops > 0) {
            appendInterval(intervals, loopStart, loopEnd, fullLoops);
        }
        if (tail > 0) appendInterval(intervals, loopStart, (long) loopStart + tail, 1);
        lastAdvanceLoopCount = saturatedAdd(lastAdvanceLoopCount, fullLoops);
        playheadTick = loopStart + (int) tail;
        return deltaTicks;
    }

    private long advanceToEnd(long deltaTicks, List<TickInterval> intervals) {
        long available = project.lengthTicks() - playheadTick;
        long advanced = Math.min(deltaTicks, Math.max(0, available));
        appendInterval(intervals, playheadTick, (long) playheadTick + advanced, 1);
        playheadTick += (int) advanced;
        if (playheadTick >= project.lengthTicks()) playing = false;
        return advanced;
    }

    private long ticksForElapsed(long elapsedNanos, int tempoBpm) {
        long factor = (long) tempoBpm * PianoRollDocument.TICKS_PER_QUARTER;
        long wholeMinutes = elapsedNanos / NANOS_PER_MINUTE;
        long remainderNanos = elapsedNanos % NANOS_PER_MINUTE;
        long wholeTicks = wholeMinutes > Long.MAX_VALUE / factor ? Long.MAX_VALUE : wholeMinutes * factor;
        long scaledRemainder = remainderNanos * factor + fractionalTickNumerator;
        long fractionalTicks = scaledRemainder / NANOS_PER_MINUTE;
        fractionalTickNumerator = scaledRemainder % NANOS_PER_MINUTE;
        return saturatedAdd(wholeTicks, fractionalTicks);
    }

    private static void appendInterval(List<TickInterval> intervals, long from, long to, long repetitions) {
        if (to > from && repetitions > 0)
            intervals.add(new TickInterval((int) from, (int) to, repetitions));
    }

    private static long saturatedAdd(long left, long right) {
        if (right > 0 && left > Long.MAX_VALUE - right) return Long.MAX_VALUE;
        return left + right;
    }

    /**
     * One event-processing range in project ticks. The same range may represent many consecutive
     * loop passes through {@code repetitions}; callers can process it repeatedly without a huge list.
     */
    public record TickInterval(int fromTickInclusive, int toTickExclusive, long repetitions) {
        public TickInterval {
            if (fromTickInclusive < 0 || toTickExclusive < fromTickInclusive || repetitions < 1)
                throw new IllegalArgumentException("Invalid tick interval");
        }
    }

    /** Result for one call to advance. Absolute position is monotonic across loop wraps. */
    public record TickResult(long absoluteStartTick, long absoluteEndTick,
                             int playheadStartTick, int playheadEndTick,
                             long loopsCrossed, boolean playing, List<TickInterval> intervals) {
        public TickResult {
            intervals = List.copyOf(Objects.requireNonNull(intervals, "intervals"));
        }

        public long ticksAdvanced() { return absoluteEndTick - absoluteStartTick; }
    }
}
