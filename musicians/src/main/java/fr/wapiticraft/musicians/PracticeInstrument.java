package fr.wapiticraft.musicians;

import net.minecraft.resources.ResourceLocation;

/** Instruments currently supported by the seated NPC practice routines. */
enum PracticeInstrument {
    DRUMS("wapiticraft_tools:drum_mat", MusicalSkill.DRUMS, "DrumXp", "DrumPracticeTicks"),
    PIANO("wapiticraft_tools:piano", MusicalSkill.PIANO, "PianoXp", "PianoPracticeTicks"),
    SINGING("wapiticraft_tools:microphone", MusicalSkill.SINGING, "SingingXp", "SingingPracticeTicks");

    private final ResourceLocation renderId;
    private final MusicalSkill skill;
    private final String xpKey;
    private final String practiceTicksKey;

    PracticeInstrument(String renderId, MusicalSkill skill, String xpKey, String practiceTicksKey) {
        this.renderId = ResourceLocation.parse(renderId);
        this.skill = skill;
        this.xpKey = xpKey;
        this.practiceTicksKey = practiceTicksKey;
    }

    ResourceLocation renderId() { return renderId; }
    MusicalSkill skill() { return skill; }
    String xpKey() { return xpKey; }
    String practiceTicksKey() { return practiceTicksKey; }
}
