package fr.wapiticraft.musicians;

import net.minecraft.resources.ResourceLocation;

/** Recruited musicians sit at a configured piano and follow pitch-class note events. */
final class PianoPracticeGoal extends SeatedInstrumentPracticeGoal {
    PianoPracticeGoal(MusicianEntity musician) {
        super(musician, PracticeInstrument.PIANO,
                ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "piano_seat"));
    }
}
