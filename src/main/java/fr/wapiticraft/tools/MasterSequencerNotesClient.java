package fr.wapiticraft.tools;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/** Client-owned looping sound voices so MIDI note-off packets can release sustained samples. */
public final class MasterSequencerNotesClient {
    private record VoiceKey(StudioTarget owner, String id) {}
    private static final Map<VoiceKey, NoteSound> VOICES = new HashMap<>();

    private MasterSequencerNotesClient() {}

    public static void receive(MasterSequencerNotePayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!payload.start()) {
            if (payload.voiceId().isEmpty()) stopAll(payload.ownerTarget());
            else stop(new VoiceKey(payload.ownerTarget(), payload.voiceId()));
            return;
        }
        ResourceLocation id = ResourceLocation.tryParse(payload.soundId());
        if (id == null) return;
        SoundEvent event = BuiltInRegistries.SOUND_EVENT.getOptional(id).orElse(null);
        if (event == null) return;
        VoiceKey key = new VoiceKey(payload.ownerTarget(), payload.voiceId());
        stop(key);
        NoteSound sound = new NoteSound(event, payload.positionTarget(), payload.volume(), payload.pitch());
        VOICES.put(key, sound);
        minecraft.getSoundManager().play(sound);
    }

    private static void stopAll(StudioTarget owner) {
        VOICES.keySet().stream().filter(key -> key.owner().equals(owner)).toList().forEach(MasterSequencerNotesClient::stop);
    }

    private static void stop(VoiceKey key) {
        NoteSound sound = VOICES.remove(key);
        if (sound != null) Minecraft.getInstance().getSoundManager().stop(sound);
    }

    private static final class NoteSound extends AbstractTickableSoundInstance {
        private final StudioTarget target;
        private AbstractContraptionEntity movingEntity;

        private NoteSound(SoundEvent event, StudioTarget target, float volume, float pitch) {
            super(event, SoundSource.RECORDS, RandomSource.create());
            this.target = target;
            this.volume = volume;
            this.pitch = pitch;
            this.looping = true;
            this.delay = 0;
            this.attenuation = Attenuation.LINEAR;
        }

        @Override public void tick() {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.level == null) { stop(); return; }
            Vec3 position;
            if (!target.isContraption()) {
                BlockPos block = target.position();
                position = new Vec3(block.getX() + .5, block.getY() + .7, block.getZ() + .5);
            } else {
                if (movingEntity == null || movingEntity.isRemoved()
                    || !movingEntity.getUUID().equals(target.contraptionId())) {
                    movingEntity = findContraption(minecraft, target.contraptionId());
                }
                if (movingEntity == null) { stop(); return; }
                position = movingEntity.toGlobalVector(new Vec3(target.position().getX() + .5,
                    target.position().getY() + .7, target.position().getZ() + .5), 1.0F);
            }
            x = position.x; y = position.y; z = position.z;
        }

        private static AbstractContraptionEntity findContraption(Minecraft minecraft, java.util.UUID uuid) {
            for (Entity entity : minecraft.level.entitiesForRendering()) {
                if (entity instanceof AbstractContraptionEntity moving && entity.getUUID().equals(uuid)) return moving;
            }
            return null;
        }
    }
}
