package fr.wapiticraft.settlers;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Monster;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;

/** Difficulty-only extension. Never override a monster's existing player or other vanilla target. */
final class SettlerMonsterTargeting {
    static boolean targetsSettlers(Monster monster,Difficulty difficulty){
        return !(monster instanceof NeutralMob)&&(difficulty==Difficulty.HARD||difficulty==Difficulty.NORMAL&&Math.floorMod(monster.getUUID().hashCode(),3)==0);
    }
    static void change(LivingChangeTargetEvent event){
        if(event.getEntity() instanceof Monster monster&&event.getNewAboutToBeSetTarget() instanceof Resident
                &&!targetsSettlers(monster,monster.level().getDifficulty()))event.setNewAboutToBeSetTarget(null);
    }
    static void tick(EntityTickEvent.Post event){
        if(!(event.getEntity() instanceof Monster monster)||!(monster.level() instanceof ServerLevel level)||monster.isNoAi()||!monster.isAlive())return;
        if(!targetsSettlers(monster,level.getDifficulty())){
            if(monster.getTarget() instanceof Resident)monster.setTarget(null);
            return;
        }
        if(monster.getTarget()!=null||(monster.tickCount+monster.getId())%20!=0)return;
        double radius=level.getDifficulty()==Difficulty.HARD?12:8;
        var target=level.getEntitiesOfClass(Resident.class,monster.getBoundingBox().inflate(radius),
            r->r.isAlive()&&monster.distanceToSqr(r)<=radius*radius&&monster.hasLineOfSight(r))
            .stream().min(java.util.Comparator.comparingDouble(monster::distanceToSqr)).orElse(null);
        if(target!=null)monster.setTarget(target);
    }
}
