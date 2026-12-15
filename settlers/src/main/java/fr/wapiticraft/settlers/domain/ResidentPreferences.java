package fr.wapiticraft.settlers.domain;

import fr.wapiticraft.settlers.domain.ResidentProfile.Interest;
import fr.wapiticraft.settlers.domain.ResidentProfile.Temperament;
import fr.wapiticraft.settlers.domain.ResidentProfile.Tone;
import java.util.UUID;

/** Soft tendencies from saved traits, never from gender, ancestry, or skin. */
public final class ResidentPreferences {
    private ResidentPreferences(){}
    // sociability, curiosity, patience, humor, directness, expressiveness
    private static final int[][] VOICES={
        {82,58,54,28,19,48}, // warm
        {48,45,61,25,85,29}, // dry
        {55,60,42,92,42,68}, // playful
        {15,42,72,42,44,24}, // reserved
        {52,92,59,38,47,56}, // curious
        {51,38,85,36,79,53}, // practical
        {39,63,77,42,38,29}, // cautious
        {86,71,31,65,30,92}, // bubbly
        {36,76,53,50,19,65}, // dreamy
        {80,46,79,40,39,37}, // helpful
        {34,32,25,42,84,41}, // grumpy
        {63,60,34,66,65,87}, // rocker
    };

    public static Tone voice(Temperament p,Interest i) {
        var traits=p.traits();
        var voices=Tone.values();
        long best=Long.MAX_VALUE;
        Tone chosen=Tone.WARM;
        for(int voice=0;voice<VOICES.length;voice++){
            long score=0;
            for(int j=0;j<traits.length;j++){int d=traits[j]-VOICES[voice][j];score+=(long)d*d;}
            if(voices[voice]==Tone.ROCKER) score+=i==Interest.MUSIC?-550L:1050L;
            if(score<best){best=score;chosen=voices[voice];}
        }
        return chosen;
    }

    public static Interest secondary(Temperament p,Interest preferred,UUID id) {
        Interest picked=null;int top=Integer.MIN_VALUE;
        for(Interest candidate:Interest.values()) {
            if(candidate==preferred) continue;
            int bonus=switch(candidate){
                case BOOKS -> p.curiosity()+p.patience()/2;
                case MUSIC -> p.expressiveness()+p.humor()/2;
                case DECOR -> p.expressiveness()/2+p.curiosity()/2+p.sociability()/3;
                case GENERAL -> p.directness()+p.patience()/3;
            };
            // A stable tie-breaker means two residents with the same temperament need not pick the same thing.
            bonus+=Math.floorMod(Integer.rotateLeft(id.hashCode(),candidate.ordinal()*7)^0x7c83a71c,31);
            if(bonus>top) {top=bonus;picked=candidate;}
        }
        return picked;
    }

    public static boolean triesSecondaryFirst(Temperament p,UUID id,long calendarDay,long leisureCycleStart) {
        int flip=Math.floorMod(Long.hashCode(calendarDay)^Long.hashCode(Long.rotateLeft(leisureCycleStart,17))
            ^ Integer.rotateLeft(id.hashCode(),11),100);
        return flip < 8+p.curiosity()/4;
    }
}
