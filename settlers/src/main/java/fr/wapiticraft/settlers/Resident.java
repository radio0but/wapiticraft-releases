package fr.wapiticraft.settlers;

import fr.wapiticraft.settlers.domain.ResidentProfile;
import fr.wapiticraft.settlers.domain.ResidentAge;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageType;
import java.util.UUID;
import java.util.LinkedHashSet;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class Resident extends PathfinderMob {
    private static final EntityDataAccessor<Integer> LOOK=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> PROFILE_NAME=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> CHILD=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> FOOD=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> ENCORE_BEANIE=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.BOOLEAN);
    private static final net.minecraft.resources.ResourceLocation ENCORE_BEANIE_ITEM=net.minecraft.resources.ResourceLocation.parse("wapiticraft_musicians:antler_beanie");
    private static final EntityDataAccessor<Boolean> APPLAUDING=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> INTEREST=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> HOLDING_PARCEL=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> YULE_BUILD_PIECE=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> YULE_GREETING=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> YULE_DANCE=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> LIFE_STAGE=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> AGING_EXPRESSION=SynchedEntityData.defineId(Resident.class,EntityDataSerializers.INT);
    private static final ResidentAge.Stage[] LIFE_STAGES=ResidentAge.Stage.values();
    private static final ResourceLocation ELDER_MOBILITY=ResourceLocation.fromNamespaceAndPath(Settlers.ID,"elder_mobility");
    private net.minecraft.world.item.ItemStack sheathedSword=net.minecraft.world.item.ItemStack.EMPTY;
    private final CombatEquipment combatEquipment=new CombatEquipment();
    private long nextDefenseScan;
    private net.minecraft.world.entity.monster.Monster nearbyThreat;
    boolean hasDefenseSword(){return CombatEquipment.weapon(getMainHandItem())||CombatEquipment.weapon(sheathedSword);}
    private net.minecraft.world.item.ItemStack ownedWeapon(){return CombatEquipment.weapon(getMainHandItem())?getMainHandItem():sheathedSword;}
    int weaponPreference(){return Math.floorMod(getUUID().hashCode(),3);}
    boolean needsGear(){return !hasDefenseSword()||combatEquipment.needsArmor(this)||ownedWeapon().is(net.minecraft.world.item.Items.BOW)&&combatEquipment.arrows()<16;}
    boolean wantsGear(net.minecraft.world.item.ItemStack item){
        if(CombatEquipment.arrow(item))return ownedWeapon().is(net.minecraft.world.item.Items.BOW)&&combatEquipment.arrows()<16;
        if(CombatEquipment.weapon(item)){
            var owned=ownedWeapon();
            if(owned.isEmpty())return true;
            return weaponRank(item)>weaponRank(owned);
        }
        return combatEquipment.wantsArmor(this,item);
    }
    private int weaponRank(net.minecraft.world.item.ItemStack item){
        return CombatEquipment.score(item,net.minecraft.world.entity.EquipmentSlot.MAINHAND)+(CombatEquipment.weaponType(item)==weaponPreference()?70:0);
    }
    int gearRank(net.minecraft.world.item.ItemStack item){
        if(CombatEquipment.weapon(item))return weaponRank(item)+(!hasDefenseSword()?100:0);
        if(CombatEquipment.arrow(item))return 100;
        if(item.getItem() instanceof net.minecraft.world.item.ArmorItem a)return CombatEquipment.score(item,a.getEquipmentSlot())+50;
        return -100;
    }
    boolean hasCurrentGear(net.minecraft.world.item.ItemStack item){return !item.isEmpty()&&(CombatEquipment.weapon(item)?net.minecraft.world.item.ItemStack.isSameItemSameComponents(ownedWeapon(),item):item.getItem() instanceof net.minecraft.world.item.ArmorItem a&&net.minecraft.world.item.ItemStack.isSameItemSameComponents(combatEquipment.ownedArmor(this,a.getEquipmentSlot()),item));}
    net.minecraft.world.item.ItemStack purchaseGear(net.minecraft.world.item.ItemStack bought){
        if(!wantsGear(bought))return net.minecraft.world.item.ItemStack.EMPTY;
        if(CombatEquipment.arrow(bought)){combatEquipment.addArrows(bought.getCount());return net.minecraft.world.item.ItemStack.EMPTY;}
        if(CombatEquipment.weapon(bought)){
            var old=ownedWeapon();setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,net.minecraft.world.item.ItemStack.EMPTY);
            sheathedSword=bought.copyWithCount(1);return old;
        }
        return combatEquipment.storeArmor(this,bought);
    }
    boolean hasCombatArmor(){return combatEquipment.ownsArmor(this);}
    int combatArrows(){return combatEquipment.arrows();}
    boolean spendCombatArrow(){return combatEquipment.consumeArrow();}
    boolean stowPurchasedSword(net.minecraft.world.item.ItemStack sword){
        if(hasDefenseSword()||!sword.is(net.minecraft.tags.ItemTags.SWORDS))return false;
        sheathedSword=sword.copyWithCount(1);return true;
    }
    private void sheatheDefenseSword(){
        var held=getMainHandItem();
        if(CombatEquipment.weapon(held)&&sheathedSword.isEmpty()){
            sheathedSword=held;
            setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,net.minecraft.world.item.ItemStack.EMPTY);
        }
    }
    private void drawDefenseSword(){
        if(getMainHandItem().isEmpty()&&CombatEquipment.weapon(sheathedSword)){
            var sword=sheathedSword;sheathedSword=net.minecraft.world.item.ItemStack.EMPTY;
            setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,sword);
            setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND,0);
        }
    }
    net.minecraft.world.entity.monster.Monster defenseThreat(){return nearbyThreat;}
    boolean defenseThreatWithin(double radius){
        return nearbyThreat!=null&&nearbyThreat.isAlive()&&distanceToSqr(nearbyThreat)<=radius*radius&&hasLineOfSight(nearbyThreat);
    }
    private void updateDefenseVigilance(ServerLevel level){
        if(isBaby()||(!hasDefenseSword()&&!hasCombatArmor())||level.getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL){
            nearbyThreat=null;sheatheDefenseSword();combatEquipment.stowArmor(this);return;
        }
        // Existing save migration: a sword in the main hand is the old carry format.
        // Move the actual stack rather than creating a second item.
        if(level.getGameTime()>=nextDefenseScan||nearbyThreat!=null&&!nearbyThreat.isAlive()){
            nextDefenseScan=level.getGameTime()+6;
            double radius=defenseThreatWithin(SettlerDefenseGoal.VIGILANCE+0.5)?SettlerDefenseGoal.VIGILANCE+0.5:SettlerDefenseGoal.VIGILANCE;
            nearbyThreat=level.getEntitiesOfClass(net.minecraft.world.entity.monster.Monster.class,getBoundingBox().inflate(radius),
                m->m.isAlive()&&!(m instanceof net.minecraft.world.entity.NeutralMob)&&distanceToSqr(m)<=radius*radius&&hasLineOfSight(m))
                .stream().min(java.util.Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
        }
        if(defenseThreatWithin(SettlerDefenseGoal.VIGILANCE+0.5)){drawDefenseSword();combatEquipment.drawArmor(this);}else{ sheatheDefenseSword();combatEquipment.stowArmor(this);}
    }
    private long greetingUntil;
    private int greetingStarted;
    private long parcelUntil;
    private int yuleLiftStart;
    private net.minecraft.world.item.ItemStack yulePieceProp=net.minecraft.world.item.ItemStack.EMPTY;
    private BlockPos villageAnchor;
    private final ResidentInterest interest=new ResidentInterest();
    private final ResidentMusicMemory musicMemory=new ResidentMusicMemory();
    ResidentMusicMemory musicMemory(){return musicMemory;}
    ResidentInterest interest(){return interest;}
    public int foodPoints(){return entityData.get(FOOD);}
    public int interestPoints(){return entityData.get(INTEREST);}
    static final ResourceKey<DamageType> OLD_AGE=ResourceKey.create(Registries.DAMAGE_TYPE,
        ResourceLocation.fromNamespaceAndPath(Settlers.ID,"old_age"));
    private SettlerChildhood childhood;
    private ResidentAge life;
    private boolean movingOut,joiningCradle;
    private ResidentProfile identity;
    private final ResidentDialogue dialogue=new ResidentDialogue();
    private final LinkedHashSet<UUID> listeners=new LinkedHashSet<>();

    ResidentDialogue dialogue() { return dialogue; }

    void pauseFor(UUID viewer) {
        listeners.add(viewer);
        getNavigation().stop();
        setSpeed(0);
    }

    void resumeFor(UUID viewer) { listeners.remove(viewer); }

    boolean isTalking() { return listener()!=null; }

    SettlerChildhood childhood(){return childhood;}
    boolean movingOut(){return movingOut;}
    void arrivedAtNewHome(BlockPos home){movingOut=false;villageAnchor=home.immutable();}
    void homeChanged(){movingOut=true;homeLife.invalidate();}
    void beginCradleArrival(){joiningCradle=true;}
    boolean joiningCradle(){return joiningCradle;}
    void arrivedAtCradle(){joiningCradle=false;}
    // When a Settler climbs out of a custom cradle, use the same clear side
    // they approached instead of Minecraft's default bed wake-up offset.
    // The entry-side floor cell is also the safest waking position for a custom adult bed.
    private BlockPos adultBedApproach;
    void sleepInBed(BlockPos bed,BlockPos approach){
        adultBedApproach=approach.immutable();
        startSleeping(bed);
    }
    @Override public void stopSleeping(){
        var bed=getSleepingPos().orElse(null);
        var approach=adultBedApproach;
        adultBedApproach=null;
        super.stopSleeping();
        if(!(level() instanceof ServerLevel level)||bed==null||approach==null||isBaby()
                ||!SettlerBed.hasLoadedPair(level,bed)) return;
        var foot=SettlerBed.foot(bed,level.getBlockState(bed));
        // Like the vanilla waking offset, this moves only onto an adjacent floor cell.
        // Never choose a new location through a wall or with an obstructed standing body.
        if(!(approach.distManhattan(bed)==1||approach.distManhattan(foot)==1)
                ||!SettlerFamilies.walkable(level,approach)) return;
        var point=net.minecraft.world.phys.Vec3.atBottomCenterOf(approach);
        if(!level.noCollision(this,getBoundingBox().move(point.subtract(position()))))return;
        getNavigation().stop();setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        setPos(point.x,point.y,point.z);
    }
    private BlockPos cradleApproach;
    void sleepInCradle(BlockPos crib,BlockPos approach){
        cradleApproach=approach.immutable();
        startSleeping(crib);
    }
    private void wakeFromCradle(ServerLevel level,BlockPos crib){
        var approach=cradleApproach;
        cradleApproach=null;
        stopSleeping();
        if(approach==null||!approach.closerThan(crib,1.1)
                ||!SettlerFamilies.walkable(level,approach)
                ||!level.getBlockState(approach).getCollisionShape(level,approach).isEmpty())return;
        var centre=net.minecraft.world.phys.Vec3.atBottomCenterOf(approach);
        if(!level.noCollision(this,getBoundingBox().move(centre.subtract(position()))))return;
        getNavigation().stop();
        setPos(centre.x,centre.y,centre.z);
    }
    void adoptSurname(String family){
        var old=profile();
        applyProfile(new ResidentProfile(old.givenName(),family,old.gender(),old.sex(),old.orientation(),
            old.genes(),old.personality(),old.interest(),old.look(),old.parentA(),old.parentB(),old.surnameParent()));
    }

    @Override public boolean isBaby(){return entityData!=null&&entityData.get(CHILD);}

    public ResidentAge.Stage lifeStage(){
        if(entityData==null) return ResidentAge.Stage.ADULT;
        int stage=entityData.get(LIFE_STAGE);
        return stage>=0&&stage<LIFE_STAGES.length?LIFE_STAGES[stage]:ResidentAge.Stage.ADULT;
    }
    @Override public float getAgeScale(){return lifeStage().scale();}

    private boolean syncLifeStage() {
        if(life==null||level().isClientSide) return false;
        var stage=life.stage();
        if(entityData.get(LIFE_STAGE)==stage.ordinal())return false;
        entityData.set(LIFE_STAGE,stage.ordinal());
        if(identity!=null){entityData.set(LOOK,visibleLook(identity));entityData.set(AGING_EXPRESSION,identity.genes().aging().visibleExpression(stage));}
        syncMobility();
        return true;
    }
    public boolean hasBentBack(){return entityData!=null&&(entityData.get(AGING_EXPRESSION)&1)!=0;}
    public int bentBackSeverity(){return entityData==null?0:(entityData.get(AGING_EXPRESSION)>>>2)&3;}
    public boolean hasOrientationDifficulty(){return entityData!=null&&(entityData.get(AGING_EXPRESSION)&2)!=0;}
    /** Physical speed follows inherited visible posture, not a random per-day penalty. */
    static double mobilityScale(int severity){
        return switch(Math.clamp(severity,0,3)){case 1 -> .88;case 2 -> .72;case 3 -> .56;default -> 1.0;};
    }
    double mobilityScale(){return lifeStage()==ResidentAge.Stage.ELDER?mobilityScale(bentBackSeverity()):1.0;}
    private void syncMobility(){
        if(level().isClientSide)return;
        var speed=getAttribute(Attributes.MOVEMENT_SPEED);
        if(speed==null)return;
        double amount=mobilityScale()-1.0;
        var old=speed.getModifier(ELDER_MOBILITY);
        if(old!=null&&Double.compare(old.amount(),amount)==0)return;
        if(old!=null)speed.removeModifier(ELDER_MOBILITY);
        if(amount!=0)speed.addTransientModifier(new AttributeModifier(ELDER_MOBILITY,amount,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    private int visibleLook(ResidentProfile identity){
        return (life!=null&&life.stage()==ResidentAge.Stage.ELDER?identity.look().elderly():identity.look()).packed();
    }
    private void syncFamilyBed(ServerLevel level){
        if(childhood==null||!childhood.home().dimension().equals(level.dimension()))return;
        SettlerCradle.setTeenBed(level,childhood.home().pos(),getUUID(),lifeStage()==ResidentAge.Stage.TEEN);
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> accessor){
        super.onSyncedDataUpdated(accessor);
        if(CHILD.equals(accessor)||LIFE_STAGE.equals(accessor)) refreshDimensions();
        if(YULE_GREETING.equals(accessor))greetingStarted=tickCount;
        if(YULE_BUILD_PIECE.equals(accessor)&&level().isClientSide){
            yuleLiftStart=tickCount;
            int style=entityData.get(YULE_BUILD_PIECE);
            if(style>=GardenConstruction.FIRST_STYLE){
                var block=GardenConstruction.material(style).getBlock();
                // Pots with flowers have no block item; show the pot as a harmless visual prop.
                yulePieceProp=block.asItem()==net.minecraft.world.item.Items.AIR
                    ?net.minecraft.world.item.Items.FLOWER_POT.getDefaultInstance():block.asItem().getDefaultInstance();
            }else{
                yulePieceProp=style<0?net.minecraft.world.item.ItemStack.EMPTY:Settlers.YULE_DECOR.get().getDefaultInstance();
                if(style>=0)yulePieceProp.set(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA,
                    new net.minecraft.world.item.component.CustomModelData(9700+style));
            }
        }
    }

    private ResidentAge rollAge(int cradleDays,long ticks){
        return new ResidentAge(cradleDays,7*cradleDays+getRandom().nextInt(2*cradleDays+1),ticks);
    }

    ResidentAge age(){
        if(life==null){
            int cradleDays=3+getRandom().nextInt(4);
            int arrivalDays=cradleDays+getRandom().nextInt(cradleDays/2+1);
            life=rollAge(cradleDays,(long)arrivalDays*ResidentAge.DAY);
        }
        return life;
    }

    // Also used by the operator's single-resident command. No calendar, hunger or NPC catch-up.
    void advanceAge(long ticks){
        if(!(level() instanceof ServerLevel level)||!isAlive())return;
        age().advance(ticks);
        applyAge(level);
        if(isAlive())CivicBook.get(level).seen(level,this,false);
    }

    private void applyAge(ServerLevel level){
        if(childhood!=null&&age().adult())ageUp(level);
        if(age().oldAge())hurt(new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
            .getHolderOrThrow(OLD_AGE)),Float.MAX_VALUE);
        if(isAlive()){syncLifeStage();syncFamilyBed(level);}
    }

    void startChildhood(SettlerChildhood data){
        life=rollAge(3+getRandom().nextInt(4),0);
        childhood=data;villageAnchor=data.home().pos();movingOut=false;
        entityData.set(CHILD,true);
        syncLifeStage();
    }

    void moveCradle(GlobalPos home) {
        if(childhood!=null){
            childhood=new SettlerChildhood(home);villageAnchor=home.pos();
            if(level() instanceof ServerLevel level)syncFamilyBed(level);
        }
    }

    private void ageUp(ServerLevel level){
        var prior=childhood;
        if(prior==null) return;
        getNavigation().stop();
        if(isSleeping()) stopSleeping();
        SettlerFamilies.get(level).finish(level,this,prior.home());
        childhood=null;joiningCradle=false;movingOut=true;villageAnchor=blockPosition();
        entityData.set(CHILD,false);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,getX(),getY()+1.1,getZ(),7,.24,.27,.24,.025);
    }

    private Player listener() {
        for (var id:listeners) {
            var player=level().getPlayerByUUID(id);
            if (player!=null && player.isAlive() && distanceToSqr(player)<=36.0) return player;
        }
        return null;
    }

    private final class ListenGoal extends Goal {
        ListenGoal() { setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK)); }
        @Override public boolean canUse() { return listener()!=null && !isSleeping() && !isInWaterOrBubble(); }
        @Override public void start() { getNavigation().stop(); }
        @Override public void tick() {
            var speaker=listener();
            if (speaker==null) return;
            getNavigation().stop();
            setSpeed(0);
            getLookControl().setLookAt(speaker,28f,24f);
        }
    }
    private long civicEpoch=-1;
    private boolean registeredCivicThisLoad;
    private boolean legacyCivicStampMissing;
    private boolean firstInterestTick=true;
    static void civicJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent e){
        if(e.getLevel() instanceof ServerLevel && e.getEntity() instanceof Resident r
                &&r.legacyCivicStampMissing&&!e.loadedFromDisk()){
            r.civicEpoch=-1;r.legacyCivicStampMissing=false;
        }
    }
    private final java.util.LinkedHashSet<java.util.UUID> mourned=new java.util.LinkedHashSet<>();
    boolean mourned(java.util.UUID id){return mourned.contains(id);}
    void rememberMourned(java.util.UUID id){
        if(id==null)return;
        mourned.add(id);while(mourned.size()>32)mourned.removeFirst();
    }
    void resumeAfterLoad(){
        // Create seat mounts outlive the transient AI activity after a save/reload.
        if(level() instanceof ServerLevel level) releaseCreateSeat(level);
    }
    /** A free Create cushion is furniture, never a resident's permanent destination. */
    void recoverUnexpectedCreateSeat(ServerLevel level){
        if(getVehicle() instanceof com.simibubi.create.content.contraptions.actors.seat.SeatEntity
                &&venueChair()==null) releaseCreateSeat(level);
    }
    private void releaseCreateSeat(ServerLevel level){
        if(!(getVehicle() instanceof com.simibubi.create.content.contraptions.actors.seat.SeatEntity))return;
        BlockPos origin=getVehicle().blockPosition();
        stopRiding();
        // Use the same adjacent-floor safety checks as the musician seat exit.
        for(var dir:net.minecraft.core.Direction.Plane.HORIZONTAL){
            var p=origin.relative(dir);
            if(!level.hasChunkAt(p)||!level.getWorldBorder().isWithinBounds(p)
                    ||!level.getFluidState(p).isEmpty()
                    ||!level.getBlockState(p.below()).isFaceSturdy(level,p.below(),net.minecraft.core.Direction.UP))continue;
            var v=net.minecraft.world.entity.vehicle.DismountHelper.findSafeDismountLocation(getType(),level,p,false);
            if(v!=null&&net.minecraft.world.entity.vehicle.DismountHelper.canDismountTo(level,v,this,net.minecraft.world.entity.Pose.STANDING)){
                dismountTo(v.x,v.y,v.z);setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);break;
            }
        }
    }
    void adminRemove(ServerLevel level){
        if(isSleeping())stopSleeping();
        if(childhood!=null)SettlerFamilies.get(level).finish(level,this,childhood.home());
        SettlerBeds.get(level).release(getUUID());
        discard();
    }
    private final LifeStory lifeStory=new LifeStory();
    LifeStory lifeStory(){return lifeStory;}
    private UUID elderCareHelper;
    private long elderCareLease,elderSuppliedUntil;
    private boolean elderEscortRequested;
    boolean needsElderCare(){return lifeStage()==ResidentAge.Stage.ELDER&&(bentBackSeverity()>=2||hasOrientationDifficulty());}
    boolean needsEscort(){return lifeStage()==ResidentAge.Stage.ELDER&&(bentBackSeverity()>=3||hasOrientationDifficulty());}
    boolean elderCareAvailable(Resident helper,ServerLevel level){
        return elderCareHelper==null||elderCareHelper.equals(helper.getUUID())||level.getGameTime()>=elderCareLease;
    }
    boolean claimElderCare(Resident helper,ServerLevel level){
        if(!needsElderCare()||!elderCareAvailable(helper,level))return false;
        elderCareHelper=helper.getUUID();elderCareLease=level.getGameTime()+100;elderEscortRequested=false;return true;
    }
    boolean renewElderCare(Resident helper,ServerLevel level,boolean escort){
        if(!helper.getUUID().equals(elderCareHelper)||level.getGameTime()>=elderCareLease)return false;
        elderCareLease=level.getGameTime()+100;elderEscortRequested=escort;return true;
    }
    void releaseElderCare(Resident helper){
        if(helper.getUUID().equals(elderCareHelper)){elderCareHelper=null;elderCareLease=0;elderEscortRequested=false;}
    }
    boolean escortedHome(ServerLevel level){
        return elderEscortRequested&&elderCareHelper!=null&&level.getGameTime()<elderCareLease
            &&level.getEntity(elderCareHelper) instanceof Resident helper&&helper.isAlive()
            &&distanceToSqr(helper)<=100;
    }
    void elderSupplied(ServerLevel level){elderSuppliedUntil=level.getGameTime()+ResidentAge.DAY;}
    boolean homeCareActive(ServerLevel level){
        if(!needsEscort()||level.getGameTime()>=elderSuppliedUntil||hunger.urgent())return false;
        var fridge=homeLife.fridge(level,this);
        return fridge!=null&&fridge.accepts(level,this)&&fridge.foodCount()>0;
    }
    private final ResidentHome homeLife=new ResidentHome();
    ResidentHome homeLife(){return homeLife;}
    private final ResidentShopLife shopLife = new ResidentShopLife();
    private final ResidentHunger hunger = new ResidentHunger();
    private final ResidentHungerSpeech hungerSpeech = new ResidentHungerSpeech();
    ResidentHunger hunger() { return hunger; }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(LOOK,-1);
        builder.define(CHILD,false);
        builder.define(PROFILE_NAME,"");
        builder.define(FOOD,20);
        builder.define(INTEREST,75);
        builder.define(APPLAUDING,false);
        builder.define(ENCORE_BEANIE,false);
        builder.define(HOLDING_PARCEL,false);
        builder.define(YULE_BUILD_PIECE,-1);
        builder.define(YULE_GREETING,0);
        builder.define(YULE_DANCE,false);
        builder.define(LIFE_STAGE,ResidentAge.Stage.ADULT.ordinal());
        builder.define(AGING_EXPRESSION,0);
    }

    // A real Create cushion uses the same half-block seating surface as VenueSeat.
    // Keep this separate from venueChair(), which also governs ticket/restaurant behavior.
    public BlockPos createSeatPosition() {
        var vehicle=getVehicle();
        if (!(vehicle instanceof com.simibubi.create.content.contraptions.actors.seat.SeatEntity)) return null;
        var pos=vehicle.blockPosition();
        return level().getBlockState(pos).getBlock() instanceof com.simibubi.create.content.contraptions.actors.seat.SeatBlock ? pos : null;
    }
    public BlockPos venueChair() {
        var pos=createSeatPosition();
        return pos!=null && level().getBlockState(pos).getBlock() instanceof VenueSeat ? pos : null;
    }
    // Settlers is also distributable without Toolkit. If installed, share its cushion
    // geometry; otherwise the same Create half-block cushion is the standalone default.
    private static final double CUSHION_TOP = sharedCushionTop();
    private static double sharedCushionTop() {
        try {
            return Class.forName("fr.wapiticraft.tools.api.SeatVisualGeometry").getField("CUSHION_TOP").getDouble(null);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return .5D;
        }
    }
    public double seatVisualOriginY(BlockPos seat) {
        return seat.getY()+CUSHION_TOP-.62*getAgeScale();
    }
    public boolean yuleDancing(){return entityData.get(YULE_DANCE);}
    void yuleDancing(boolean dance){entityData.set(YULE_DANCE,dance);}
    public int yuleGreeting(){return entityData.get(YULE_GREETING);}
    public float yuleGreetingProgress(float age){return net.minecraft.util.Mth.clamp((age-greetingStarted)/24F,0F,1F);}
    void beginYuleGreeting(Resident other,int gesture){
        greetingUntil=level().getGameTime()+24;
        entityData.set(YULE_GREETING,gesture);
        getNavigation().stop();
        var look=other.position().subtract(position());
        float yaw=(float)Math.toDegrees(Math.atan2(-look.x,look.z));
        setYRot(yaw);setYHeadRot(yaw);setYBodyRot(yaw);
        getLookControl().setLookAt(other,45,30);
    }
    public boolean liftsYulePiece(){return entityData.get(YULE_BUILD_PIECE)>=0;}
    public float yuleLiftProgress(float age){return net.minecraft.util.Mth.clamp((age-yuleLiftStart)/9F,0F,1F);}
    void liftYulePiece(int style){entityData.set(YULE_BUILD_PIECE,style);}
    public boolean holdsYuleParcel(){return entityData.get(HOLDING_PARCEL);}
    void showYuleParcel(int ticks){
        if(level() instanceof ServerLevel server){
            parcelUntil=server.getGameTime()+ticks;
            entityData.set(HOLDING_PARCEL,true);
        }
    }
    @Override public net.minecraft.world.item.ItemStack getItemBySlot(net.minecraft.world.entity.EquipmentSlot slot){
        // Client-only prop: never replace a real weapon, equipment slot, drop or saved inventory.
        if(level().isClientSide&&slot==net.minecraft.world.entity.EquipmentSlot.MAINHAND){
            if(liftsYulePiece())return yulePieceProp;
            if(holdsYuleParcel())return Settlers.YULE_PARCEL.get().getDefaultInstance();
        }
        var equipped=super.getItemBySlot(slot);
        if(level().isClientSide&&slot==net.minecraft.world.entity.EquipmentSlot.HEAD&&equipped.isEmpty()&&isWearingEncoreBeanie()){
            var bonnet=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ENCORE_BEANIE_ITEM);
            return bonnet==net.minecraft.world.item.Items.AIR?equipped:bonnet.getDefaultInstance();
        }
        return equipped;
    }
    boolean isWearingEncoreBeanie(){return entityData.get(ENCORE_BEANIE);}
    void wearingEncoreBeanie(boolean value){entityData.set(ENCORE_BEANIE,value);}
    public boolean isApplauding(){return entityData.get(APPLAUDING);}
    void applauding(boolean value){entityData.set(APPLAUDING,value);}

    public int lookCode() { return entityData.get(LOOK); }

    @Override public Component getName() {
        var name=entityData.get(PROFILE_NAME);
        return hasCustomName() || name.isEmpty() ? super.getName() : Component.literal(name);
    }

    ResidentProfile profile() {
        if(identity==null) applyProfile(ResidentProfile.founder(getUUID()));
        return identity;
    }

    private void applyProfile(ResidentProfile profile) {
        identity=profile;
        if (!level().isClientSide) {
            entityData.set(LOOK,visibleLook(profile));
            entityData.set(AGING_EXPRESSION,profile.genes().aging().visibleExpression(lifeStage()));
            entityData.set(PROFILE_NAME,profile.fullName());
            syncMobility();
        }
    }

    /** The future birth system calls this after giving the newborn its own UUID. */
    void inheritFrom(Resident first,ResidentProfile.ParentRole firstRole,Resident second,ResidentProfile.ParentRole secondRole,UUID surnameParent) {
        var a=new ResidentProfile.Parent(first.getUUID(),first.profile(),firstRole);
        var b=new ResidentProfile.Parent(second.getUUID(),second.profile(),secondRole);
        applyProfile(ResidentProfile.child(getUUID(),a,b,surnameParent));
    }

    String activeGoalsForDiagnostics(){return goalSelector.getAvailableGoals().stream().filter(g->g.isRunning()).map(g->g.getGoal().getClass().getSimpleName()).sorted().collect(java.util.stream.Collectors.joining(","));}
    ResidentShopLife shopLife() { return shopLife; }
    public Resident(EntityType<? extends Resident> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setCanPickUpLoot(false);
        if (getNavigation() instanceof GroundPathNavigation ground) {
            ground.setCanOpenDoors(true);
            ground.setCanPassDoors(true);
        }
    }

    @Override protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level) {
        return new SettlerTravel.Navigation(this, level);
    }

    static AttributeSupplier.Builder residentAttributes() {
        return createMobAttributes().add(Attributes.FOLLOW_RANGE, 40.0D).add(Attributes.MOVEMENT_SPEED, 0.25D).add(Attributes.ATTACK_DAMAGE,2.0D);
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(-1, new ListenGoal());
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new OpenDoorGoal(this, true));
        goalSelector.addGoal(2, new SettlerDefenseGoal(this));
        // When starving, let a reachable stocked grocery take precedence over a failed home trip.
        goalSelector.addGoal(3, new SettlerShopGoal(this,true));
        goalSelector.addGoal(4, new SettlerHomeGoal(this,true));
        goalSelector.addGoal(3, new YuleAudienceGoal(this));
        goalSelector.addGoal(4, new SettlerAdoptionGoal(this));
        goalSelector.addGoal(4, new SettlerCradleGoal(this));
        goalSelector.addGoal(4, new SettlerBedGoal(this));
        goalSelector.addGoal(5, new ElderHomeGoal(this));
        goalSelector.addGoal(5, new ElderCareGoal(this));
        goalSelector.addGoal(5, new SettlerReturnGoal(this));
        goalSelector.addGoal(4, new YulePartyGoal(this));
        goalSelector.addGoal(5, new YuleTreeMeetingGoal(this));
        goalSelector.addGoal(6, new SettlerHomeGoal(this,false));
        goalSelector.addGoal(5, new SettlerOutingGoal(this,true));
        goalSelector.addGoal(7, new SettlerOutingGoal(this,false));
        goalSelector.addGoal(7, new SettlerCompanionGoal(this));
        goalSelector.addGoal(8, new SettlerMourningGoal(this));
        goalSelector.addGoal(8, new SettlerPortraitGoal(this));
        goalSelector.addGoal(8, new YuleTreeGoal(this));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 8));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
        goalSelector.addGoal(9, new SettlerShopGoal(this));
        goalSelector.addGoal(10, new SettlerMigrationGoal(this));
        goalSelector.addGoal(11, new VillageStroll());
    }

    @Override public void tick() {
        if (level() instanceof ServerLevel civicLevel) {
            if(firstInterestTick){firstInterestTick=false;interest.recoverConcertReturn(civicLevel,this);resumeAfterLoad();}
            if(!isNoAi())recoverUnexpectedCreateSeat(civicLevel);
            var civic=CivicBook.get(civicLevel);
            boolean newborn=civicEpoch<0;
            if(newborn)civicEpoch=civic.epoch();
            if(civicEpoch!=civic.epoch()){adminRemove(civicLevel);return;}
            if(!registeredCivicThisLoad||newborn||(tickCount+getId())%100==0){
                lifeStory.track(CivicBook.day(civicLevel));
                if(isBaby()&&!getPersistentData().getBoolean("WapitiDinedChildhoodKnown"))FamilyTable.observedChildhood(this);
                civic.seen(civicLevel,this,newborn&&isBaby());registeredCivicThisLoad=true;
            }
            if (villageAnchor==null) villageAnchor=blockPosition();
            if (identity==null) profile(); // Old residents get a stable profile without changing house or inventory.
            updateDefenseVigilance(civicLevel);
        }
        if (level() instanceof ServerLevel && !listeners.isEmpty() && listener()!=null && !isInWaterOrBubble()) {
            // Drop the previous path's horizontal momentum immediately; gravity remains normal.
            var motion=getDeltaMovement();
            setDeltaMovement(0,motion.y,0);
        }
        super.tick();
        if (level() instanceof ServerLevel level && isAlive()) {
            if(yuleGreeting()!=0&&level.getGameTime()>=greetingUntil)entityData.set(YULE_GREETING,0);
            if(holdsYuleParcel()&&(level.getGameTime()>=parcelUntil||YuleSeason.current(level.getServer()).isEmpty()))entityData.set(HOLDING_PARCEL,false);
            age().advance(1);
            if((childhood!=null&&age().adult())||age().oldAge()){
                applyAge(level);
                if(!isAlive())return;
                CivicBook.get(level).seen(level,this,false);
            }else{
                boolean changed=syncLifeStage();
                if(changed)CivicBook.get(level).seen(level,this,false);
                if(childhood!=null&&(changed||tickCount%20==0))syncFamilyBed(level);
            }
            // The vanilla damage source does not have the player's Peaceful/half-heart floor.
            // Shopping has already ticked, so a meal on this tick can prevent the damage.
            if(!isBaby()||lifeStage()==ResidentAge.Stage.TEEN)homeLife.emergencyFood(level,this);
            if (hunger.tick()) hurt(level.damageSources().starve(), 1.0F);
            if (!isAlive()) return;
            interest.tick(this,level);
            if(tickCount==1)musicMemory.useLegacyFavorite(this);
            musicMemory.observe(this,level);
            entityData.set(FOOD,hunger.points());
            entityData.set(INTEREST,interest.score());
            if ((tickCount + getId()) % 40 == 0) hungerSpeech.tick(this, level);
            if (childhood==null) {
                if ((tickCount+getId())%20==0) shopLife.observeLocation(this, level);
                if (!interest.migrant() && (tickCount+getId())%40==0) SettlerCouples.get(level).observe(this,level);
                if ((tickCount+getId())%100==0) SettlerFamilies.get(level).visitHome(this,level);
            }
            if(isSleeping()) {
                if(childhood!=null) {
                    var crib=childhood.home();
                    if(!YuleParties.childMaySleep(level,this)||!crib.dimension().equals(level.dimension())
                            ||!getSleepingPos().filter(crib.pos()::equals).isPresent()
                            ||!SettlerCradle.belongs(level,crib.pos(),getUUID())) wakeFromCradle(level,crib.pos());
                } else {
                    var claim=SettlerBeds.get(level).claimOf(getUUID());
                    if (hunger.urgent() || interest.showSoon(level) || SettlerFamilies.get(level).childUrgent(level,this)|| !SettlerBedGoal.bedtime(level)||claim==null||!claim.dimension().equals(level.dimension())
                            ||!getSleepingPos().filter(claim.pos()::equals).isPresent()) stopSleeping();
                }
            }
        }
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if(!sheathedSword.isEmpty())tag.put("SettlerSheathedSword",sheathedSword.save(registryAccess()));
        tag.put("SettlerCombatEquipment",combatEquipment.save(this));
        if (villageAnchor != null) tag.putLong("VillageAnchor", villageAnchor.asLong());
        tag.put("LifeStory",lifeStory.save());
        tag.put("ShopLife", shopLife.save(registryAccess()));
        tag.put("HomeLife",homeLife.save(registryAccess()));
        if(elderSuppliedUntil>0)tag.putLong("ElderSuppliedUntil",elderSuppliedUntil);
        tag.putLong("CivicEpoch",civicEpoch);
        var attended=new net.minecraft.nbt.ListTag();
        for(var uid:mourned){var row=new CompoundTag();row.putUUID("ID",uid);attended.add(row);}
        tag.put("Mourned",attended);
        tag.put("SettlerHunger", hunger.save());
        tag.put("SettlerInterest",interest.save());
        var sightings=musicMemory.save();
        if(!sightings.isEmpty()) tag.put("SettlerMusicMemory",sightings);
        if(childhood!=null) tag.put("SettlerChildhood",childhood.save());
        if(adultBedApproach!=null&&isSleeping())tag.putLong("SettlerBedApproach",adultBedApproach.asLong());
        if(movingOut) tag.putBoolean("SettlerMovingOut",true);
        if(joiningCradle)tag.putBoolean("SettlerJoiningCradle",true);
        if (level() instanceof ServerLevel level) {
            tag.put("ResidentProfile",ResidentProfileTags.save(profile()));
            var lifespan=age();
            var timeline=new CompoundTag();
            timeline.putInt("CradleDays",lifespan.cradleDays());
            timeline.putInt("LifespanDays",lifespan.lifespanDays());
            timeline.putLong("Ticks",lifespan.ticks());
            tag.put("SettlerAge",timeline);
            // Read-only snapshots for inspection; the world registries remain authoritative.
            var bonding=SettlerCouples.get(level).bond(getUUID());
            if(bonding!=null) {
                var bond=new CompoundTag();bond.putUUID("Partner",bonding.partner());
                bond.putString("Name",bonding.name());bond.putBoolean("Bereaved",bonding.bereaved());
                tag.put("SettlerBond",bond);
            }
            var claimed=SettlerBeds.get(level).claimOf(getUUID());
            if(claimed!=null) {
                var bed=new CompoundTag();bed.putLong("Head",claimed.pos().asLong());
                bed.putString("Dimension",claimed.dimension().location().toString());tag.put("SettlerBedClaim",bed);
            }
        }
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        adultBedApproach=tag.contains("SettlerBedApproach")?BlockPos.of(tag.getLong("SettlerBedApproach")):null;
        sheathedSword=net.minecraft.world.item.ItemStack.parseOptional(registryAccess(),tag.getCompound("SettlerSheathedSword"));
        if(!CombatEquipment.weapon(sheathedSword))sheathedSword=net.minecraft.world.item.ItemStack.EMPTY;
        combatEquipment.load(this,tag.getCompound("SettlerCombatEquipment"));
        nearbyThreat=null;nextDefenseScan=0;
        elderCareHelper=null;elderCareLease=0;elderSuppliedUntil=Math.clamp(tag.getLong("ElderSuppliedUntil"),0,level().getGameTime()+ResidentAge.DAY);elderEscortRequested=false;
        villageAnchor = tag.contains("VillageAnchor", Tag.TAG_LONG) ? BlockPos.of(tag.getLong("VillageAnchor")) : null;
        lifeStory.load(tag.getCompound("LifeStory"));
        shopLife.load(tag.getCompound("ShopLife"), registryAccess());
        homeLife.load(registryAccess(),tag.getCompound("HomeLife"));
        legacyCivicStampMissing=!tag.contains("CivicEpoch",net.minecraft.nbt.Tag.TAG_LONG);
        civicEpoch=legacyCivicStampMissing?0:tag.getLong("CivicEpoch");
        mourned.clear();
        for(var raw:tag.getList("Mourned",net.minecraft.nbt.Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;if(row.hasUUID("ID"))rememberMourned(row.getUUID("ID"));
        }
        hunger.load(tag.getCompound("SettlerHunger"));
        interest.load(tag.getCompound("SettlerInterest"));
        musicMemory.load(tag.getCompound("SettlerMusicMemory"));
        var oldChild=tag.getCompound("SettlerChildhood");
        childhood=SettlerChildhood.load(oldChild);
        var timeline=tag.getCompound("SettlerAge");
        if(timeline.contains("Ticks",Tag.TAG_LONG)&&timeline.contains("CradleDays",Tag.TAG_INT)
                &&timeline.contains("LifespanDays",Tag.TAG_INT)){
            life=new ResidentAge(timeline.getInt("CradleDays"),timeline.getInt("LifespanDays"),timeline.getLong("Ticks"));
        }else if(childhood!=null){
            int days=Math.clamp(oldChild.getInt("Days"),3,6);
            life=rollAge(days,Math.clamp(oldChild.getLong("Elapsed"),0,(long)days*ResidentAge.DAY));
        }else life=null;
        entityData.set(CHILD,childhood!=null);
        // Stage is derived from the same saved lifetime, including old-format worlds.
        syncLifeStage();
        movingOut=childhood==null&&tag.getBoolean("SettlerMovingOut");
        joiningCradle=childhood!=null&&tag.getBoolean("SettlerJoiningCradle");
        if (!level().isClientSide && tag.contains("ResidentProfile",Tag.TAG_COMPOUND))
            applyProfile(ResidentProfileTags.read(tag.getCompound("ResidentProfile"),getUUID()));
        else {identity=null;entityData.set(AGING_EXPRESSION,0);syncMobility();}
    }

    /** A background activity only: doors, floating and returning to bed take priority. */
    private final class VillageStroll extends RandomStrollGoal {
        // Keep daily activity in ticking chunks even when nobody stands next to the village.
        VillageStroll() { super(Resident.this, .75D, 100, false); }

        @Override public boolean canUse() {
            // Defer only optional leisure, never food, family, shelter or defense goals.
            return !Resident.this.isSleeping() && !interest.migrant()
                && !(level() instanceof ServerLevel l&&homeCareActive(l))
                && !(identity!=null&&identity.genes().aging().hesitatesDuringLeisure(lifeStage(),age().ticks(),getUUID().hashCode()))
                && super.canUse();
        }

        @Override public boolean canContinueToUse() {
            return !Resident.this.isSleeping() && !interest.migrant() && !(level() instanceof ServerLevel l&&homeCareActive(l)) && super.canContinueToUse();
        }

        @Override protected Vec3 getPosition() {
            if (!(level() instanceof ServerLevel level) || villageAnchor == null) return null;
            var bed = childhood==null ? SettlerBeds.get(level).claimOf(getUUID()) : null;
            BlockPos home=childhood!=null ? childhood.home().pos() : bed!=null&&bed.dimension().equals(level.dimension()) ? bed.pos() : villageAnchor;
            Vec3 center=Vec3.atBottomCenterOf(home);
            int radius=childhood!=null ? 5 : movingOut ? 24 : 16;
            double here = position().distanceToSqr(center);
            for (int i = 0; i < 3; i++) {
                Vec3 candidate = LandRandomPos.getPos(Resident.this, 8, 3);
                if (candidate == null || !level.hasChunkAt(BlockPos.containing(candidate))) continue;
                double there = candidate.distanceToSqr(center);
                if (there <= radius*radius || there < here) return candidate;
            }
            return null;
        }
    }

    // Two residents following opposite routes must not shove one another in an endless loop.
    @Override protected void doPush(Entity other) {
        if (!(other instanceof Resident)) super.doPush(other);
    }

    @Override public void die(DamageSource source) {
        super.die(source);
        if (!isAlive() && level() instanceof ServerLevel level) {
            CivicBook.get(level).death(level,this,source);
            if (isSleeping()) stopSleeping();
            if(childhood!=null) SettlerFamilies.get(level).finish(level,this,childhood.home());
            SettlerCouples.get(level).died(this,level);
            SettlerBeds.get(level).release(getUUID());
        }
    }
}
