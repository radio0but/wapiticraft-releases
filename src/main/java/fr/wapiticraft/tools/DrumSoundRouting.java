package fr.wapiticraft.tools;

import net.minecraft.sounds.SoundEvent;

/** Maps General MIDI percussion notes to Wapiticraft-specific, resource-pack-overridable sounds. */
final class DrumSoundRouting {
    private DrumSoundRouting() {}

    static SoundEvent forMidiPitch(int pitch) {
        return switch (pitch) {
            case 35, 36 -> ModRegistry.DRUM_KICK_SOUND.get();
            case 37, 38, 40 -> ModRegistry.DRUM_SNARE_SOUND.get();
            case 39 -> ModRegistry.DRUM_CLAP_SOUND.get();
            case 42, 44 -> ModRegistry.DRUM_CLOSED_HIHAT_SOUND.get();
            case 46 -> ModRegistry.DRUM_OPEN_HIHAT_SOUND.get();
            case 41, 43, 45 -> ModRegistry.DRUM_FLOOR_TOM_SOUND.get();
            case 47, 48 -> ModRegistry.DRUM_MID_TOM_SOUND.get();
            case 50 -> ModRegistry.DRUM_HIGH_TOM_SOUND.get();
            case 49, 52, 55, 57 -> ModRegistry.DRUM_CRASH_SOUND.get();
            case 51, 53, 59 -> ModRegistry.DRUM_RIDE_SOUND.get();
            case 54, 56, 58 -> ModRegistry.DRUM_CLAP_SOUND.get();
            default -> ModRegistry.DRUM_CLOSED_HIHAT_SOUND.get();
        };
    }
}
