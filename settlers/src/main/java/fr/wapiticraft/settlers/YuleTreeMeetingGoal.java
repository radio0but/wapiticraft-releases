package fr.wapiticraft.settlers;

import java.util.EnumSet;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

final class YuleTreeMeetingGoal extends Goal {
    private final Resident r;
    private long retry;
    private Path path;
    private YuleExchanges.Place place;
    YuleTreeMeetingGoal(Resident r){this.r=r;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel l)||r.homeCareActive(l)||!YuleParties.available(r)||r.isPassenger()||l.getGameTime()<retry)return false;
        retry=l.getGameTime()+38;place=YuleExchanges.place(l,r);
        if(place==null)return false;
        path=ResidentHome.exactPath(r,Set.of(place.aim()));
        return path!=null||ResidentHome.close(r,place.aim());
    }
    @Override public void start(){if(path!=null)r.getNavigation().moveTo(path,.95);}
    @Override public boolean canContinueToUse(){
        return r.level() instanceof ServerLevel l&&place!=null&&YuleExchanges.place(l,r)==place&&YuleParties.available(r)
            &&(!r.getNavigation().isDone()||ResidentHome.close(r,place.aim()));
    }
    @Override public void tick(){
        if(!(r.level() instanceof ServerLevel l)||place==null||!ResidentHome.close(r,place.aim()))return;
        r.getNavigation().stop();YuleExchanges.arrive(l,r);
        var tree=place.tree();
        r.getLookControl().setLookAt(tree.getX()+.5,tree.getY()+1.8,tree.getZ()+.5);
    }
    @Override public void stop(){r.getNavigation().stop();place=null;path=null;}
}
