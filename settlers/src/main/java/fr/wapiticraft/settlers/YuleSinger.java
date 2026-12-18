package fr.wapiticraft.settlers;

import net.minecraft.network.syncher.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.level.Level;

public final class YuleSinger extends PathfinderMob {
    private static final EntityDataAccessor<Integer> CLOTHES=SynchedEntityData.defineId(YuleSinger.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> SINGING=SynchedEntityData.defineId(YuleSinger.class,EntityDataSerializers.BOOLEAN);
    private net.minecraft.world.phys.Vec3 audience;
    YuleSinger(EntityType<? extends YuleSinger> type,Level l){super(type,l);}
    static AttributeSupplier.Builder attributes(){return Mob.createMobAttributes()
        .add(Attributes.MAX_HEALTH,12).add(Attributes.MOVEMENT_SPEED,.23).add(Attributes.FOLLOW_RANGE,96);}
    @Override protected void registerGoals(){goalSelector.addGoal(0,new FloatGoal(this));}
    @Override protected void defineSynchedData(SynchedEntityData.Builder b){
        super.defineSynchedData(b);b.define(CLOTHES,0);b.define(SINGING,false);
    }
    @Override public void tick(){
        super.tick();
        if(!level().isClientSide){
            if(tickCount>27000){discard();return;}
            if(singing()&&audience!=null){
                float yaw=(float)(Math.atan2(audience.z-getZ(),audience.x-getX())*180/Math.PI)-90;
                setYRot(yaw);setYHeadRot(yaw);setYBodyRot(yaw);
                getLookControl().setLookAt(audience.x,audience.y,audience.z,40,20);
            }
        }
    }
    public int clothes(){return entityData.get(CLOTHES);}
    void clothes(int v){entityData.set(CLOTHES,v);}
    public boolean singing(){return entityData.get(SINGING);}
    void faceAudience(net.minecraft.world.phys.Vec3 point){audience=point;}
    void singing(boolean v){entityData.set(SINGING,v);if(!v)audience=null;}
}
