package fr.wapiticraft.tools.api;

import net.minecraft.resources.ResourceLocation;

/**
 * Client-visible state for a humanoid performing an instrument. Implementations
 * own synchronization and may expose a new attack by incrementing the sequence.
 */
public interface MusicPerformer {
    /** Registry id of the instrument or station currently being performed. */
    ResourceLocation performanceInstrument();

    /** Whether the performer is currently seated/actively playing. */
    boolean isPerforming();

    /** Monotonically increasing attack counter, used to detect transient note/hit events. */
    long performanceSequence();

    /** Last piano pitch class (0..11), or -1 when the latest attack was not a piano note. */
    int performancePitchClass();

    /** Last attack velocity (1..127), or 0 when there is no active attack. */
    int performanceVelocity();
}
