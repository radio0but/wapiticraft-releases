package fr.wapiticraft.settlers;

import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

final class SettlerMourningGoal extends Goal {
    private final Resident r;
    private long next,deadline,arrival=-1;
    private Path path; private UUID dead; private BlockPos grave;
    SettlerMourningGoal(Resident r){this.r=r;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    private boolean available(ServerLevel l){
        return r.isAlive()&&!r.isSleeping()&&!r.hunger().urgent()&&!r.isInWaterOrBubble()
            &&!SettlerBedGoal.bedtime(l)&&!SettlerFamilies.get(l).isGuardian(l,r);
    }
    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel l)||l.getGameTime()<next||!available(l))return false;
        next=l.getGameTime()+150;
        var b=CivicBook.get(l);var me=b.person(r.getUUID());if(me==null)return false;
        var dim=l.dimension().location().toString();
        long day=CivicBook.day(l);
        for(var p:b.people.reversed().values()){
            if(p.alive()||p.grave()==null||!p.dim().equals(dim)||day-p.death()>3||!p.grave().closerThan(r.blockPosition(),36)
                ||r.mourned(p.id())||!CivicFunerals.kin(b,me,p)||!l.hasChunkAt(p.grave()))continue;
            if(!(l.getBlockEntity(p.grave()) instanceof GraveMarker.Data d)||!p.id().equals(d.owner))continue;
            var route=ResidentHome.route(l,r,p.grave(),false);
            if(route==null)continue;path=route;dead=p.id();grave=p.grave();return true;
        }
        return false;
    }
    @Override public void start(){deadline=r.level().getGameTime()+300;arrival=-1;r.getNavigation().moveTo(path,.82);}
    @Override public boolean canContinueToUse(){
        return r.level() instanceof ServerLevel l&&available(l)&&l.getGameTime()<deadline&&(arrival<0||l.getGameTime()-arrival<80)
            &&grave!=null&&l.hasChunkAt(grave)&&l.getBlockState(grave).is(Settlers.GRAVE.get());
    }
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){
        if(!(r.level() instanceof ServerLevel l)||path==null||grave==null)return;
        if(arrival<0&&ResidentHome.close(r,path.getTarget())){
            arrival=l.getGameTime();r.getNavigation().stop();r.rememberMourned(dead);
            r.lifeStory().mourn(dead,CivicBook.get(l).name(dead),CivicBook.day(l));
        }
        if(arrival>=0){
            r.getLookControl().setLookAt(grave.getX()+.5,grave.getY()+.5,grave.getZ()+.5);
            if((l.getGameTime()-arrival)%18==0)l.sendParticles(ParticleTypes.FALLING_WATER,r.getX(),r.getEyeY(),r.getZ(),2,.10,.05,.10,0);
        }
    }
    @Override public void stop(){r.getNavigation().stop();arrival=-1;path=null;grave=null;dead=null;}
}
