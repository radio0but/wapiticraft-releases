package fr.wapiticraft.musicians;

import net.minecraft.resources.ResourceLocation;

/** Recruited musicians sit at a configured drum kit and follow Drum Roll hits. */
final class DrumPracticeGoal extends SeatedInstrumentPracticeGoal {
    DrumPracticeGoal(MusicianEntity musician) {
        super(musician, PracticeInstrument.DRUMS,
                ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drum_seat"));
    }
}
