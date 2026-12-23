package fr.wapiticraft.musicians;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** A short daytime break, above practice but below stage travel, sleep and survival. */
final class MusicianCommunityWalkGoal extends Goal {
    static final long START=6000, END=8000;
    private static final int RADIUS=27;
    private static final String STATE="WapiticraftCommunityWalk";
    private static final ResourceLocation SETTLER=ResourceLocation.fromNamespaceAndPath("wapiticraft_settlers","settler");
    private final MusicianEntity musician;
    private final HashSet<UUID> greeted=new HashSet<>();
    private LivingEntity guest;
    private BlockPos lastRouteTo;
    private long leavingDay;
    private long retry,chatUntil,guestUntil;
    private boolean returning,finished;

    MusicianCommunityWalkGoal(MusicianEntity musician){
        this.musician=musician;
        setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));
    }
    static boolean inWindow(long time){
        long tick=Math.floorMod(time,24000L);
        return tick>=START&&tick<END;
    }
    private CompoundTag data(){
        var raw=musician.getPersistentData();
        if(!raw.contains(STATE))raw.put(STATE,new CompoundTag());
        return raw.getCompound(STATE);
    }
    private boolean fitToMove(){
        if(!musician.isRecruited()||!musician.hasRestriction()||!musician.isAlive()||musician.isSleeping()
                ||musician.isInWaterOrBubble()||MusicianNeeds.sleepReturnRequested(musician)
                ||MusicianPractice.hasPendingCommitReturn(musician))return false;
        // A seated practice goal yields and dismounts normally. Never pull them out of a show or another vehicle.
        return !musician.isPassenger()||ShowTravelGoal.canLeaveSeat(musician);
    }
    private boolean allowedToVisit(ServerLevel level){
        return level==level.getServer().overworld()&&inWindow(level.getDayTime())
            &&MusicianNeeds.foodLevel(musician)>14&&!ShowTravelGoal.hasShowToday(musician,level);
    }
    @Override public boolean canUse(){
        if(!(musician.level() instanceof ServerLevel level)||!fitToMove())return false;
        var state=data();
        long day=Math.floorDiv(level.getDayTime(),24000L);
        if(state.getBoolean("Away"))return true;
        return (!state.contains("Day")||state.getLong("Day")<day)&&allowedToVisit(level)&&musician.blockPosition().closerThan(musician.getRestrictCenter(),RADIUS);
    }
    @Override public void start(){
        var level=(ServerLevel)musician.level();
        var state=data();
        long day=Math.floorDiv(level.getDayTime(),24000L);
        boolean resume=state.getBoolean("Away");
        leavingDay=resume?state.getLong("Day"):day;
        returning=resume&&state.getBoolean("Returning");
        if(!resume){
            ShowTravelGoal.leaveOrdinarySeat(musician,level,musician.getRestrictCenter());
            state.putLong("Day",day);state.putBoolean("Away",true);
            greeted.clear();
        }
        finished=false;guest=null;lastRouteTo=null;retry=0;chatUntil=0;guestUntil=0;
    }
    @Override public boolean canContinueToUse(){return !finished&&fitToMove();}
    @Override public boolean requiresUpdateEveryTick(){return true;}

    @Override public void tick(){
        if(!(musician.level() instanceof ServerLevel level)||finished)return;
        long now=level.getGameTime();
        // Stage/sleep priorities can suspend this goal; the durable Away flag then resumes the return.
        if(!returning&&(Math.floorDiv(level.getDayTime(),24000L)!=leavingDay||!allowedToVisit(level))){
            returning=true;data().putBoolean("Returning",true);retry=0;clearGuest();musician.getNavigation().stop();
        }
        if(returning){
            ShowTravelGoal.leaveOrdinarySeat(musician,level,musician.getRestrictCenter());
            if(arrived(level)){
                MusicianNeeds.mealAfterWalk(musician,level,musician.getRestrictCenter());
                var state=data();state.remove("Away");state.remove("Returning");
                finished=true;musician.getNavigation().stop();return;
            }
            if(now>=retry&&(musician.getNavigation().isDone()||musician.getNavigation().isStuck())){
                retry=now+20;
                ShowTravelGoal.navigateAdjacent(musician,level,musician.getRestrictCenter());
            }
            return;
        }

        var home=musician.getRestrictCenter();
        if(guest!=null&&(!validGuest(guest,home)||now>=guestUntil)){
            if(guest!=null)greeted.add(guest.getUUID());
            clearGuest();retry=now;
        }
        if(guest!=null&&musician.distanceToSqr(guest)<=9&&musician.hasLineOfSight(guest)){
            musician.getNavigation().stop();musician.getLookControl().setLookAt(guest,35F,28F);
            if(chatUntil==0){
                musician.setCommunityGuest(guest.getUUID());
                data().putUUID("LastMet",guest.getUUID());
                chatUntil=now+65;guestUntil=chatUntil+1;
            }
            if(now<chatUntil)return;
            greeted.add(guest.getUUID());clearGuest();retry=now+15;
            return;
        }
        if(now<retry)return;
        retry=now+32;
        if(guest==null){
            List<LivingEntity> nearby=level.getEntitiesOfClass(LivingEntity.class,
                new net.minecraft.world.phys.AABB(home).inflate(RADIUS),e->validGuest(e,home)&&!greeted.contains(e.getUUID()));
            nearby.sort(Comparator.comparingDouble(musician::distanceToSqr));
            for(var candidate:nearby.stream().limit(5).toList()){
                if(musician.distanceToSqr(candidate)<=9&&musician.hasLineOfSight(candidate)
                        ||approach(level,candidate.blockPosition())){
                    guest=candidate;guestUntil=now+240;lastRouteTo=candidate.blockPosition();return;
                }
                greeted.add(candidate.getUUID());
            }
        }else if(musician.getNavigation().isDone()||musician.getNavigation().isStuck()
                ||lastRouteTo==null||!guest.blockPosition().closerThan(lastRouteTo,3)){
            if(approach(level,guest.blockPosition()))lastRouteTo=guest.blockPosition();
            else {greeted.add(guest.getUUID());clearGuest();}
        }
        if(guest==null&&musician.getNavigation().isDone())stroll(level,home);
    }
    private boolean arrived(ServerLevel level){
        BlockPos home=musician.getRestrictCenter();
        if(!level.hasChunkAt(home)||musician.distanceToSqr(Vec3.atCenterOf(home))>8.0)return false;
        var hit=level.clip(new net.minecraft.world.level.ClipContext(musician.getEyePosition(),Vec3.atCenterOf(home),
            net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,musician));
        return hit.getType()==net.minecraft.world.phys.HitResult.Type.MISS||hit.getBlockPos().equals(home)
            ||hit.getBlockPos().equals(home.above())&&level.getBlockState(home.above()).is(MusicianRegistry.FRIDGE.get());
    }
    private boolean validGuest(LivingEntity e,BlockPos home){
        if(e==musician||!e.isAlive()||e.isSleeping()||e.isInvisible()||!e.blockPosition().closerThan(home,RADIUS))return false;
        return e instanceof Player p?!p.isSpectator():e instanceof Villager||BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).equals(SETTLER);
    }
    private boolean approach(ServerLevel level,BlockPos target){
        var spots=new HashSet<BlockPos>();
        for(var side:Direction.Plane.HORIZONTAL)for(int dy=-1;dy<=1;dy++){
            BlockPos pos=target.relative(side,2).above(dy);
            if(!level.hasChunkAt(pos)||!level.getWorldBorder().isWithinBounds(pos)||!level.getFluidState(pos).isEmpty()
               ||!level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)
               ||!level.getBlockState(pos).getCollisionShape(level,pos).isEmpty()
               ||!level.getBlockState(pos.above()).getCollisionShape(level,pos.above()).isEmpty())continue;
            spots.add(pos);
        }
        return !spots.isEmpty()&&((ShowPathNavigation)musician.getNavigation()).moveToShowPosition(spots);
    }
    private void stroll(ServerLevel level,BlockPos home){
        for(int i=0;i<4;i++){
            Vec3 point=LandRandomPos.getPos(musician,12,4);
            if(point==null)continue;
            var at=BlockPos.containing(point);
            if(!level.hasChunkAt(at)||!at.closerThan(home,RADIUS)||at.distSqr(home)<25||at.distSqr(musician.blockPosition())<16)continue;
            if(ShowTravelGoal.navigateExactly(musician,at))return;
        }
    }
    private void clearGuest(){guest=null;chatUntil=0;lastRouteTo=null;musician.setCommunityGuest(null);}
    @Override public void stop(){
        clearGuest();musician.getNavigation().stop();
    }
}
