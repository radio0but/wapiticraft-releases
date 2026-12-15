package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.api.DrumRollHitEvent;
import fr.wapiticraft.tools.api.PianoNoteEvent;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;

/** Routes authoritative Toolkit notes only to musicians actively seated at that source. */
final class MusicianInstrumentEvents {
    private MusicianInstrumentEvents() {}

    @SubscribeEvent
    public static void drumRollHit(DrumRollHitEvent event) {
        AABB range = new AABB(event.drumMatPos()).inflate(12.0D, 5.0D, 12.0D);
        for (MusicianEntity musician : event.level().getEntitiesOfClass(MusicianEntity.class, range)) {
            if (musician.isPracticingInstrument(PracticeInstrument.DRUMS, event.drumMatPos()))
                musician.recordInstrumentAttack(-1, event.velocity());
        }
    }

    @SubscribeEvent
    public static void pianoNote(PianoNoteEvent event) {
        if (event.noteOn()) {
            AABB range = new AABB(event.pianoPos()).inflate(12.0D, 5.0D, 12.0D);
            for (MusicianEntity musician : event.level().getEntitiesOfClass(MusicianEntity.class, range)) {
                if (musician.isPracticingInstrument(PracticeInstrument.PIANO, event.pianoPos()))
                    musician.recordInstrumentAttack(event.pitchClass(), event.velocity());
            }
            return;
        }
        AABB range = new AABB(event.pianoPos()).inflate(12.0D, 5.0D, 12.0D);
        for (MusicianEntity musician : event.level().getEntitiesOfClass(MusicianEntity.class, range)) {
            if (musician.isPracticingInstrument(PracticeInstrument.PIANO, event.pianoPos()))
                musician.endInstrumentNote(event.pitchClass());
        }
    }
}
