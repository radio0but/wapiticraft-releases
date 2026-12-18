package fr.wapiticraft.settlers.domain;

/** Local Minecraft clock: 06:00 is tick zero. */
public final class YuleHours {
    public static final int ARRIVAL=9000,DINNER=11000,NAP=13000,CHILD_GIFTS=17000,
        ADULT_GIFTS=17500,CHILD_BED=18000,END=21000,WAKE=23000,TREE_END=1100;
    private YuleHours(){}
    public static int hour(long time){return (int)Math.floorMod(time,24000L);}
    public static boolean childRest(int hour){return hour>=NAP&&hour<CHILD_GIFTS||hour>=CHILD_BED&&hour<WAKE;}
    public static boolean choir(int hour){return hour>=ARRIVAL&&hour<DINNER;}
}
