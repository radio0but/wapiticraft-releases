package fr.wapiticraft.settlers;

import java.util.EnumSet;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;

/** Vigilance does not reserve movement or interrupt routine; only a nearby hostile triggers combat. */
final class SettlerDefenseGoal extends Goal {
    static final double VIGILANCE=6.0;
    static final double COMBAT=3.0;
    private final Resident r;
    private long strike,approach;
    SettlerDefenseGoal(Resident r){this.r=r;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    private boolean ready(){return !r.isBaby()&&CombatEquipment.weapon(r.getMainHandItem())&&(!r.getMainHandItem().is(Items.BOW)||r.combatArrows()>0);}
    @Override public boolean canUse(){return ready()&&r.defenseThreatWithin(COMBAT);}
    @Override public void start(){
        if(r.isSleeping())r.stopSleeping();
        r.stopRiding();r.yuleDancing(false);
        strike=0;approach=0;
    }
    @Override public boolean canContinueToUse(){return ready()&&r.defenseThreatWithin(COMBAT);}
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){
        if(!canContinueToUse())return;
        var threat=r.defenseThreat();
        long now=r.level().getGameTime();
        r.getLookControl().setLookAt(threat,30,30);
        if(r.getMainHandItem().is(Items.BOW)){
            r.getNavigation().stop();
            if(!r.isUsingItem()){if(now>=strike)r.startUsingItem(InteractionHand.MAIN_HAND);return;}
            if(r.getTicksUsingItem()>=20){
                var bow=r.getMainHandItem();
                if(r.spendCombatArrow()){
                    var arrow=ProjectileUtil.getMobArrow(r,new ItemStack(Items.ARROW),1F,bow);
                    double dx=threat.getX()-r.getX(), dz=threat.getZ()-r.getZ();
                    double dy=threat.getY(1D/3D)-arrow.getY();
                    arrow.shoot(dx,dy+Math.sqrt(dx*dx+dz*dz)*.2D,dz,1.6F,4F);
                    r.level().addFreshEntity(arrow);
                    bow.hurtAndBreak(1,r,EquipmentSlot.MAINHAND);
                    r.playSound(net.minecraft.sounds.SoundEvents.SKELETON_SHOOT,1F,1F);
                }
                r.stopUsingItem();strike=now+15;
            }
            return;
        }
        if(r.distanceToSqr(threat)<=4.0){
            r.getNavigation().stop();
            if(now>=strike){
                strike=now+22;
                r.swing(InteractionHand.MAIN_HAND);
                if(r.doHurtTarget(threat))r.getMainHandItem().hurtAndBreak(1,r,EquipmentSlot.MAINHAND);
            }
        }else if(now>=approach){
            approach=now+10;
            r.getNavigation().moveTo(threat,.98);
        }
    }
    @Override public void stop(){r.getNavigation().stop();r.stopUsingItem();}
}
