package fr.wapiticraft.musicians;

import java.util.Map;

/** Immutable starting profile; mutable skill progress is stored on the entity. */
public record MusicianProfile(
        String id,
        String biographyKey,
        String dialogueSetId,
        int hungerIntervalTicks,
        Map<MusicalSkill, Integer> initialSkills) {
    public MusicianProfile {
        initialSkills = Map.copyOf(initialSkills);
    }

    public int initialSkill(MusicalSkill skill) {
        return initialSkills.getOrDefault(skill, 0);
    }
}
