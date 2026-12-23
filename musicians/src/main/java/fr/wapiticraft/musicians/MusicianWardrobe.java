package fr.wapiticraft.musicians;

import java.util.List;
import java.util.UUID;
import java.util.Random;

/** Stable, independently mixed stagewear. Resource filenames correspond exactly to the offline generator. */
final class MusicianWardrobe {
    static final List<String> BASES=List.of("cyan_hoodie","rose_explorer","copper_hoodie","night_hoodie","fern_hoodie","plum_explorer","dune_explorer","lake_explorer");
    static final int JACKETS=6,PANTS=4,ACCESSORIES=3;
    private MusicianWardrobe(){}
    static boolean isStageSkin(String id){
        if(id==null)return false;
        for(String base:BASES)if(id.matches("stage_"+base+"_j[0-5]_p[0-3]_a[0-2]"))return true;
        return false;
    }
    static String forMusician(String previous,UUID uuid){
        if(isStageSkin(previous))return previous;
        var rng=new Random(uuid.getMostSignificantBits()^Long.rotateLeft(uuid.getLeastSignificantBits(),19));
        String base=BASES.contains(previous)?previous:BASES.get(rng.nextInt(BASES.size()));
        return "stage_"+base+"_j"+rng.nextInt(JACKETS)+"_p"+rng.nextInt(PANTS)+"_a"+rng.nextInt(ACCESSORIES);
    }
}
