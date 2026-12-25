package fr.wapiticraft.settlers;

import java.util.EnumSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;

/** Uses ordinary paths. Each can do errands while close; when separated, trail or wait for the other. */
final class SettlerCompanionGoal extends Goal {
    private static final double JOIN=2.7, CLOSE=1.65, WAIT=6.5, LIMIT=32;
    private final Resident resident;
    private Resident partner;
    private boolean following;
    private long recalc,until,nextWait,nextSearch;

    SettlerCompanionGoal(Resident resident) {
        this.resident=resident;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override public boolean canUse() {
        if(!(resident.level() instanceof ServerLevel level)||!available(resident)||resident.hunger().urgent()||resident.homeCareActive(level)) return false;
        if(SettlerFamilies.get(level).nurseryOf(level,resident)!=null)return false;
        var other=SettlerCouples.get(level).nearbyPartner(resident,level);
        if(other==null||!available(other)) return false;
        if(SettlerBedGoal.bedtime(level) && SettlerBeds.get(level).claimOf(resident.getUUID())!=null) return false;
        double gap=resident.distanceToSqr(other);
        if(gap>LIMIT*LIMIT) return false;
        // The hungry one leads; when their needs match the same UUID wins on both sides.
        boolean follows=isFollower(level,other);
        long now=level.getGameTime();
        if(follows) {
            if(gap<=JOIN*JOIN||now<nextSearch) return false;
            nextSearch=now+13;
            var path=resident.getNavigation().createPath(other.blockPosition(),1);
            if(path==null||!path.canReach()) return false;
        } else if((gap<=WAIT*WAIT && !other.isTalking()) || now<nextWait) return false;
        partner=other;following=follows;
        return true;
    }

    private boolean isFollower(ServerLevel level,Resident other) {
        if (resident.hunger().urgent() != other.hunger().urgent()) return other.hunger().urgent();
        boolean selfHungry=resident.shopLife().due(ShopCategory.GROCER,level.getGameTime());
        boolean otherHungry=other.shopLife().due(ShopCategory.GROCER,level.getGameTime());
        if(selfHungry!=otherHungry) return otherHungry;
        return resident.getUUID().compareTo(other.getUUID())>0;
    }

    private static boolean available(Resident r) {
        return r.isAlive()&&!r.isRemoved()&&!r.isSleeping()&&!r.isInWaterOrBubble();
    }

    @Override public void start() {
        recalc=0;
        until=resident.level().getGameTime()+(following?150:100);
        if(!following) resident.getNavigation().stop();
        tick();
    }

    @Override public boolean canContinueToUse() {
        if(!(resident.level() instanceof ServerLevel level)||!available(resident)||resident.hunger().urgent()
                ||partner==null||!available(partner)
                ||resident.level()!=partner.level()||level.getGameTime()>=until||following!=isFollower(level,partner)) return false;
        if(SettlerFamilies.get(level).nurseryOf(level,resident)!=null)return false;
        if(SettlerBedGoal.bedtime(level)&&SettlerBeds.get(level).claimOf(resident.getUUID())!=null) return false;
        double gap=resident.distanceToSqr(partner);
        return gap<=LIMIT*LIMIT&&(following ? gap>CLOSE*CLOSE : gap>JOIN*JOIN||partner.isTalking());
    }

    @Override public void tick() {
        if(partner==null||!following) return;
        long now=resident.level().getGameTime();
        if(now<recalc) return;
        recalc=now+11;
        var path=resident.getNavigation().createPath(partner.blockPosition(),1);
        if(path!=null&&path.canReach()) resident.getNavigation().moveTo(path,1.00D);
    }

    @Override public void stop() {
        resident.getNavigation().stop();
        if(!following) nextWait=resident.level().getGameTime()+75;
        partner=null;
    }
}
