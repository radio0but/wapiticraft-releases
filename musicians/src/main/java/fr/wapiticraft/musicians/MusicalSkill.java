package fr.wapiticraft.musicians;

/** Persisted musical disciplines; values are 0..100 and are not exposed in biographies. */
public enum MusicalSkill {
    GUITAR("guitar"), SINGING("singing"), PIANO("piano"), DRUMS("drums");

    private final String id;
    MusicalSkill(String id) { this.id = id; }
    public String id() { return id; }
    public String translationKey() { return "skill.wapiticraft_musicians." + id; }
}
