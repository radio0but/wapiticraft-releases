package fr.wapiticraft.settlers.domain;

/** Age in actively lived ticks, independent of the world's daylight clock. */
public final class ResidentAge {
    public static final int DAY=24000;
    /** Stable visual life stages; the existing fertility and lethal thresholds remain unchanged. */
    public enum Stage {
        CHILD(.5f), TEEN(.75f), ADULT(1f), ELDER(.9f);
        private final float scale;
        Stage(float scale){this.scale=scale;}
        public float scale(){return scale;}
    }
    private final int cradleDays;
    private final int lifespanDays;
    private long ticks;

    public ResidentAge(int cradleDays,int lifespanDays,long ticks) {
        this.cradleDays=Math.clamp(cradleDays,3,6);
        this.lifespanDays=Math.clamp(lifespanDays,7*this.cradleDays,9*this.cradleDays);
        this.ticks=Math.clamp(ticks,0,lifespanTicks());
    }

    public int cradleDays(){return cradleDays;}
    public int lifespanDays(){return lifespanDays;}
    public long ticks(){return ticks;}
    public int days(){return (int)(ticks/DAY);}
    public int fertilityEndDays(){return 6*cradleDays;}
    public long lifespanTicks(){return (long)lifespanDays*DAY;}
    public long teenStartTicks(){return (long)cradleDays*DAY*2/3;}
    public Stage stage(){
        if(ticks<(long)cradleDays*DAY) return ticks<teenStartTicks()?Stage.CHILD:Stage.TEEN;
        return fertile()?Stage.ADULT:Stage.ELDER;
    }
    public boolean adult(){return ticks>=(long)cradleDays*DAY;}
    public boolean fertile(){return adult()&&ticks<(long)fertilityEndDays()*DAY;}
    public boolean oldAge(){return ticks>=lifespanTicks();}

    public void advance(long activeTicks){
        if(activeTicks>0) ticks+=Math.min(activeTicks,lifespanTicks()-ticks);
    }
}
