package fr.wapiticraft.settlers;

import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Monster;

/** A short defensive radius only: no player/animal targets, raiding, or pursuit away from home. */
final class SettlerDefenseGoal extends Goal {
    private final Resident r;
    private Monster threat;
    private long search,strike,approach;
    SettlerDefenseGoal(Resident r){this.r=r;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    private boolean ready(){return !r.isBaby()&&r.getMainHandItem().is(ItemTags.SWORDS);}
    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel level)||!ready()||level.getGameTime()<search)return false;
        search=level.getGameTime()+12;
        var child=SettlerFamilies.get(level).childOf(level,r);
        var partner=SettlerCouples.get(level).nearbyPartner(r,level);
        threat=level.getEntitiesOfClass(Monster.class,r.getBoundingBox().inflate(6,3,6),
            m->m.isAlive()&&!(m instanceof Creeper)&&r.hasLineOfSight(m)
                &&(m.getTarget()==r||child!=null&&m.getTarget()==child||partner!=null&&m.getTarget()==partner
                    ||r.getLastHurtByMob()==m||child!=null&&r.distanceToSqr(child)<36&&child.distanceToSqr(m)<25))
            .stream().min(Comparator.comparingDouble(r::distanceToSqr)).orElse(null);
        return threat!=null;
    }
    @Override public void start(){if(r.isSleeping())r.stopSleeping();strike=0;approach=0;}
    @Override public boolean canContinueToUse(){return ready()&&threat!=null&&threat.isAlive()&&r.distanceToSqr(threat)<64.0;}
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){
        if(threat==null)return;
        long now=r.level().getGameTime();
        r.getLookControl().setLookAt(threat,30,30);
        if(r.distanceToSqr(threat)<=4.0&&r.hasLineOfSight(threat)){
            r.getNavigation().stop();
            if(now>=strike){
                strike=now+22;
                r.swing(InteractionHand.MAIN_HAND);
                r.doHurtTarget(threat);
            }
        } else if(now>=approach){
            approach=now+10;
            r.getNavigation().moveTo(threat,.98);
        }
    }
    @Override public void stop(){r.getNavigation().stop();threat=null;}
}
