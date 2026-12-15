package fr.wapiticraft.settlers;

import java.util.UUID;

/** Stagger ticket errands by interest, once per performance, without a race against polling order. */
final class TicketRush {
    static final int FAN=0, INTERESTED=1, CASUAL=2;

    private TicketRush(){}

    static int delay(UUID resident,UUID contract,long date,int tier){
        int hash=31*(31*resident.hashCode()+contract.hashCode())+Long.hashCode(date);
        return switch(tier){
            case FAN -> Math.floorMod(hash,20);
            case INTERESTED -> 260+Math.floorMod(hash,260);
            default -> 640+Math.floorMod(hash,600);
        };
    }

    static double speed(int tier){
        return switch(tier){
            case FAN -> 1.27;
            case INTERESTED -> .98;
            default -> .82;
        };
    }
}
