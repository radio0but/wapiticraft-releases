package fr.wapiticraft.tools.api;

/**
 * Client-rendering state exposed by humanoid NPCs that use a held guitar.
 * Implementations must return the same state on tracking clients; this API
 * deliberately contains no dependency on a particular NPC mod.
 */
public interface GuitarPerformer {
    /** True while the entity is actively practising/playing its held guitar. */
    boolean isGuitarPracticing();

    /** A normalized animation activity value in the inclusive range 0..1. */
    float guitarPracticeActivity();
}
