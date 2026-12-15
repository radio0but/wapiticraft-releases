package fr.wapiticraft.tools.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;
import fr.wapiticraft.tools.StudioTarget;
import fr.wapiticraft.tools.DrumRollDocument;

import java.util.Objects;

/**
 * Server-side notification that the Drum Roll played a hit.
 * Consumers may use this to synchronize visuals with the authoritative audio
 * playback. The event is fired once for each audible hit after drum availability
 * has been checked.
 */
public final class DrumRollHitEvent extends Event {
    public enum Source { DRUM_ROLL, MASTER_SEQUENCER }

    private final ServerLevel level;
    private final StudioTarget target;
    private final BlockPos drumMatPos;
    private final int bar;
    private final int step;
    private final int drumIndex;
    private final int midiPitch;
    private final int velocity;
    private final Source source;

    public DrumRollHitEvent(ServerLevel level, BlockPos drumMatPos, int bar, int step,
                            int drumIndex, int midiPitch, int velocity) {
        this(level, StudioTarget.world(drumMatPos), drumMatPos, bar, step, drumIndex, midiPitch, velocity,
            Source.DRUM_ROLL);
    }

    /**
     * Creates an event for a real drum mat target. {@code drumMatPos} is the
     * mat's current world-space position, also for Create-carried mats.
     */
    public DrumRollHitEvent(ServerLevel level, StudioTarget target, BlockPos drumMatPos,
                            int bar, int step, int drumIndex, int midiPitch, int velocity, Source source) {
        this.level = Objects.requireNonNull(level, "level");
        this.target = Objects.requireNonNull(target, "target");
        this.drumMatPos = Objects.requireNonNull(drumMatPos, "drumMatPos").immutable();
        this.source = Objects.requireNonNull(source, "source");
        boolean sequencedPosition = bar >= 0 && step >= 0 && step < 16;
        boolean nonSequencedPosition = bar == -1 && step == -1;
        if ((!sequencedPosition && !nonSequencedPosition) || drumIndex < 0 || drumIndex >= DrumRollDocument.DRUMS.size()
                || midiPitch < 0 || midiPitch > 127 || velocity < 1 || velocity > 127) {
            throw new IllegalArgumentException("Invalid drum hit event");
        }
        this.bar = bar;
        this.step = step;
        this.drumIndex = drumIndex;
        this.midiPitch = midiPitch;
        this.velocity = velocity;
    }

    public ServerLevel level() { return level; }
    public StudioTarget target() { return target; }
    public BlockPos drumMatPos() { return drumMatPos; }
    public int bar() { return bar; }
    public int step() { return step; }
    public int drumIndex() { return drumIndex; }
    public int midiPitch() { return midiPitch; }
    public int velocity() { return velocity; }
    public Source source() { return source; }
}
