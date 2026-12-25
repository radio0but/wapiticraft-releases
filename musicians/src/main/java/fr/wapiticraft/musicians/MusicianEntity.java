package fr.wapiticraft.musicians;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceLocation;
import fr.wapiticraft.tools.api.GuitarPerformer;
import fr.wapiticraft.tools.api.MusicPerformer;
import fr.wapiticraft.tools.InstrumentSeatRegistry;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

public final class MusicianEntity extends PathfinderMob implements GuitarPerformer, MusicPerformer {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<UUID> SEAT_RENDER_DIAGNOSTICS = ConcurrentHashMap.newKeySet();
    private static final EntityDataAccessor<String> SKIN = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> SKIN_SLIM = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> SKIN_NAME = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_LICENSE = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_CREDIT_NAME = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_CREDIT_URL = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_PAGE = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_ASSET_ID = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_SHA256 = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> SKIN_ASSET_SIZE = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> SKIN_ATTRIBUTIONS = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_PROVIDER = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_SOURCE_HASH = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> GUITAR_PRACTICING = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> GUITAR_PRACTICE_ACTIVITY = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> MUSIC_PERFORMING = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> PRACTICE_SEAT_CONFIRMED = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> PERFORMANCE_INSTRUMENT = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Long> PERFORMANCE_SEQUENCE = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> PERFORMANCE_PITCH_CLASS = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PERFORMANCE_VELOCITY = SynchedEntityData.defineId(MusicianEntity.class, EntityDataSerializers.INT);
    private static final ResourceLocation DRUM_PERFORMANCE_ID = ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drum_mat");
    private static final ResourceLocation PIANO_PERFORMANCE_ID = ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "piano");
    private static final String[] FIRST_NAMES = {"Alex", "Amara", "Bea", "Camille", "Charlie", "Dani", "Eden", "Ellis", "Emery", "Finley", "Frankie", "Harper", "Indigo", "Jules", "Kai", "Kit", "Lee", "Lou", "Marlowe", "Max", "Morgan", "Noa", "Parker", "Quinn", "Remy", "Riley", "Robin", "Rowan", "Sam", "Sky", "Toni", "Val"};
    private static final String[] LAST_NAMES = {"Bell", "Bennett", "Bishop", "Blake", "Brooks", "Campbell", "Carter", "Chen", "Clarke", "Cole", "Davis", "Ellis", "Foster", "Fox", "Gray", "Green", "Hayes", "Hill", "James", "King", "Lane", "Lee", "Martin", "Miller", "Morgan", "Parker", "Reed", "Rivera", "Ross", "Stone", "Taylor", "Wells"};
    private boolean recruited;
    private long visitorDay = Long.MIN_VALUE;
    private long visitorExpiresAt = Long.MIN_VALUE;
    private boolean manualSpawnEggVisitor;
    private boolean reservationChecked;
    private PracticeInstrument activePracticeInstrument;
    private BlockPos activePracticeSeat;
    private BlockPos activePracticeStation;
    private fr.wapiticraft.tools.PianoBlockEntity visualPiano;
    private int visualPianoPitch=-1;
    private long releaseVisualPianoAt;
    private long nextAutonomousPerformanceTick = Long.MIN_VALUE;
    private long nextPracticeGoalDiagnosticTick = Long.MIN_VALUE;
    public boolean isRecruited() { return recruited; }
    @Override public boolean isGuitarPracticing() { return entityData.get(GUITAR_PRACTICING); }
    @Override public float guitarPracticeActivity() { return entityData.get(GUITAR_PRACTICE_ACTIVITY); }
    void setGuitarPracticeState(boolean practicing, float activity) {
        boolean wasGuitar = isGuitarPracticing();
        entityData.set(GUITAR_PRACTICING, practicing);
        entityData.set(GUITAR_PRACTICE_ACTIVITY, practicing ? Math.max(0.0F, Math.min(1.0F, activity)) : 0.0F);
        if (practicing && GuitarPracticeGoal.isSupportedGuitar(getMainHandItem())) {
            setPerformanceState(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(getMainHandItem().getItem()), true);
        } else if (wasGuitar) {
            var instrument = performanceInstrument();
            if (instrument != null && net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(instrument)
                    .map(net.minecraft.world.item.ItemStack::new).filter(GuitarPracticeGoal::isSupportedGuitar).isPresent())
                setPerformanceState(null, false);
        }
    }
    @Override public net.minecraft.resources.ResourceLocation performanceInstrument() {
        String id = entityData.get(PERFORMANCE_INSTRUMENT);
        if (id.isBlank()) return null;
        try { return net.minecraft.resources.ResourceLocation.parse(id); }
        catch (RuntimeException ignored) { return null; }
    }
    @Override public boolean isPerforming() { return entityData.get(MUSIC_PERFORMING) || isGuitarPracticing(); }
    /** Synced practice-seat confirmation, exposed for short-lived client render diagnostics. */
    public boolean isPracticeSeatConfirmedForRender() { return entityData.get(PRACTICE_SEAT_CONFIRMED); }
    @Override public long performanceSequence() { return entityData.get(PERFORMANCE_SEQUENCE); }
    @Override public int performancePitchClass() { return entityData.get(PERFORMANCE_PITCH_CLASS); }
    @Override public int performanceVelocity() { return entityData.get(PERFORMANCE_VELOCITY); }
    void setSingingPerformance(boolean singing) {
        setPerformanceState(PracticeInstrument.SINGING.renderId(), singing);
    }

    private void setPerformanceState(net.minecraft.resources.ResourceLocation instrument, boolean performing) {
        entityData.set(MUSIC_PERFORMING, performing);
        entityData.set(PERFORMANCE_INSTRUMENT, performing && instrument != null ? instrument.toString() : "");
        if (!performing) {
            entityData.set(PERFORMANCE_PITCH_CLASS, -1);
            entityData.set(PERFORMANCE_VELOCITY, 0);
        }
    }
    void beginInstrumentPractice(PracticeInstrument instrument, BlockPos seat, BlockPos station) {
        if (level().isClientSide) return;
        boolean validArguments = instrument != null && seat != null && station != null;
        boolean mounted = validArguments && isMountedAtInstrumentSeat(instrument, seat);
        if (!mounted) {
            Entity vehicle = getVehicle();
            LOGGER.info("Instrument practice start rejected: musician={}, instrument={}, seat={}, station={}, passenger={}, vehicleClass={}, vehiclePos={}, exactMount={}, validArguments={}",
                    getUUID(), instrument, seat, station, isPassenger(),
                    vehicle == null ? "none" : vehicle.getClass().getName(),
                    vehicle == null ? "none" : vehicle.blockPosition(), false, validArguments);
            endInstrumentPractice();
            return;
        }
        activePracticeInstrument = instrument;
        activePracticeSeat = seat.immutable();
        activePracticeStation = station.immutable();
        entityData.set(PRACTICE_SEAT_CONFIRMED, true);
        setPerformanceState(instrument.renderId(), true);
        Entity vehicle = getVehicle();
        LOGGER.info("Instrument practice start accepted: musician={}, instrument={}, seat={}, station={}, passenger={}, vehicleClass={}, vehiclePos={}, exactMount={}, seatConfirmed={}, syncedInstrument={}, performing={}",
                getUUID(), instrument, seat, station, isPassenger(),
                vehicle == null ? "none" : vehicle.getClass().getName(),
                vehicle == null ? "none" : vehicle.blockPosition(), mounted,
                entityData.get(PRACTICE_SEAT_CONFIRMED), performanceInstrument(), isPerforming());
    }
    void endInstrumentPractice() {
        releaseVisualPianoKey();
        if (!level().isClientSide) entityData.set(PRACTICE_SEAT_CONFIRMED, false);
        activePracticeInstrument = null;
        activePracticeSeat = null;
        activePracticeStation = null;
        nextAutonomousPerformanceTick = Long.MIN_VALUE;
        if (!isGuitarPracticing()) setPerformanceState(null, false);
    }
    boolean waitingAtBandStation(java.util.UUID contract) {
        return goalSelector.getAvailableGoals().stream().filter(goal->goal.isRunning())
                .anyMatch(goal->goal.getGoal() instanceof ShowTravelGoal show && show.waitingAtBandStation(contract));
    }

    void recoverUnexpectedCreateSeat(ServerLevel level) {
        // An unowned Create cushion can trap a wandering musician just like an instrument seat.
        if(!isPerforming() && !holdsShowSeat() && ShowTravelGoal.canLeaveSeat(this))
            ShowTravelGoal.leaveOrdinarySeat(this,level,hasRestriction()?getRestrictCenter():blockPosition());
    }

    boolean holdsShowSeat() {
        return goalSelector.getAvailableGoals().stream().filter(goal -> goal.isRunning())
                .anyMatch(goal -> goal.getGoal() instanceof ShowTravelGoal show && show.holdsShowSeat());
    }

    boolean isInstrumentPracticePassenger() {
        return activePracticeInstrument != null && activePracticeSeat != null
                && isMountedAtInstrumentSeat(activePracticeInstrument, activePracticeSeat);
    }
    /** True only while mounted on the Create seat that owns this active practice session. */
    public boolean isSeatedInstrumentPractice() {
        return isPerforming() && isInstrumentPracticePassenger();
    }
    /**
     * Client-safe render predicate: active practice position fields are server-local,
     * while performance state and passenger vehicle are synchronized to observers.
     */
    public boolean isVisiblySeatedInstrumentPassenger() {
        boolean confirmed = entityData.get(PRACTICE_SEAT_CONFIRMED);
        ResourceLocation instrument = performanceInstrument();
        boolean performing = isPerforming();
        boolean passenger = isPassenger();
        Entity vehicle = getVehicle();
        BlockPos vehiclePos = vehicle == null ? null : vehicle.blockPosition();
        boolean loaded = vehiclePos != null && level().hasChunkAt(vehiclePos);
        boolean occupied = loaded && InstrumentSeatRegistry.isOccupied(level(), vehiclePos);
        boolean matchingSeat = loaded && (DRUM_PERFORMANCE_ID.equals(instrument)
                ? InstrumentSeatRegistry.isDrumSeat(level(), vehiclePos)
                : PIANO_PERFORMANCE_ID.equals(instrument)
                    && InstrumentSeatRegistry.isPianoSeat(level(), vehiclePos));
        boolean visible = confirmed && performing && passenger && vehicle != null && loaded && matchingSeat;
        if (level().isClientSide && confirmed && !visible && SEAT_RENDER_DIAGNOSTICS.add(getUUID())) {
            LOGGER.warn("Instrument practice render gate rejected musician {}: confirmed={}, performing={}, passenger={}, hasVehicle={}, matchingSeat={}, instrument={}, vehicleClass={}, vehiclePos={}, chunkLoaded={}, seatBlock={}, occupied={}",
                    getUUID(), confirmed, performing, passenger, vehicle != null, matchingSeat, instrument,
                    vehicle == null ? "none" : vehicle.getClass().getName(), vehiclePos, loaded,
                    loaded ? BuiltInRegistries.BLOCK.getKey(level().getBlockState(vehiclePos).getBlock()) : "unloaded",
                    occupied);
        }
        return visible;
    }
    boolean isMountedAtInstrumentSeat(PracticeInstrument instrument, BlockPos seat) {
        if (instrument == null || seat == null || !isPassenger() || getVehicle() == null
                || !getVehicle().blockPosition().equals(seat)) return false;
        return switch (instrument) {
            case DRUMS -> InstrumentSeatRegistry.isDrumSeat(level(), seat);
            case PIANO -> InstrumentSeatRegistry.isPianoSeat(level(), seat);
            case SINGING -> false;
        };
    }
    BlockPos activePracticeSeat() { return activePracticeSeat; }
    BlockPos activePracticeStation() { return activePracticeStation; }
    boolean isPracticingInstrument(PracticeInstrument instrument, BlockPos station) {
        return isPerforming() && isInstrumentPracticePassenger() && activePracticeInstrument == instrument
                && activePracticeStation != null && activePracticeStation.equals(station);
    }
    boolean isAtPracticeSeat(PracticeInstrument instrument, BlockPos seat) {
        return activePracticeInstrument == instrument && activePracticeSeat != null
                && isMountedAtInstrumentSeat(instrument, seat)
                && activePracticeSeat.equals(seat);
    }
    void recordInstrumentAttack(int pitchClass, int velocity) {
        if (level().isClientSide || !isPerforming()) return;
        entityData.set(PERFORMANCE_PITCH_CLASS, pitchClass < 0 ? -1 : Math.floorMod(pitchClass, 12));
        entityData.set(PERFORMANCE_VELOCITY, Math.max(1, Math.min(127, velocity)));
        entityData.set(PERFORMANCE_SEQUENCE, entityData.get(PERFORMANCE_SEQUENCE) + 1L);
        if (activePracticeInstrument != null && level() instanceof ServerLevel server) {
            nextAutonomousPerformanceTick = server.getGameTime() + autonomousPulseInterval();
        }
    }

    /**
     * Produces visual-only practice strokes while an NPC is actively seated. This never invokes
     * Toolkit playback or audio; real sequencer events can still replace the last pose at any time.
     */
    void tickAutonomousPracticeAnimation(PracticeInstrument instrument) {
        if (level().isClientSide || !(level() instanceof ServerLevel server)) return;
        tickAutonomousPracticeAnimation(instrument, server.getGameTime());
    }

    void tickAutonomousPracticeAnimation(PracticeInstrument instrument, long now) {
        if (!MusicianInstrumentPractice.canContinue(this, instrument)) return;
        tickSeatedShowAnimation(instrument, now);
    }

    void tickSeatedShowAnimation(PracticeInstrument instrument, long now) {
        if (!(level() instanceof ServerLevel server)) return;
        if (visualPiano!=null&&now>=releaseVisualPianoAt)releaseVisualPianoKey();
        if (activePracticeInstrument != instrument || !isInstrumentPracticePassenger()
                || now < nextAutonomousPerformanceTick) return;
        long sequence = performanceSequence();
        int seed = getUUID().hashCode() ^ (int) (sequence * 31L);
        int pitchClass = instrument == PracticeInstrument.PIANO ? Math.floorMod(seed, 12) : -1;
        int velocity = 68 + Math.floorMod(seed >>> 3, 38);
        recordInstrumentAttack(pitchClass, velocity);
        if(instrument==PracticeInstrument.PIANO&&activePracticeStation!=null&&server.hasChunkAt(activePracticeStation)
                &&server.getBlockEntity(activePracticeStation) instanceof fr.wapiticraft.tools.PianoBlockEntity piano){
            releaseVisualPianoKey();
            visualPiano=piano;visualPianoPitch=pitchClass;releaseVisualPianoAt=now+5;
            piano.setPitchActive(pitchClass,true);
        }
        nextAutonomousPerformanceTick = now + autonomousPulseInterval();
    }

    private void releaseVisualPianoKey(){
        if(visualPiano!=null&&!visualPiano.isRemoved())visualPiano.setPitchActive(visualPianoPitch,false);
        visualPiano=null;visualPianoPitch=-1;
    }

    private int autonomousPulseInterval() {
        int seed = getUUID().hashCode() ^ (int) (performanceSequence() * 17L);
        return 12 + Math.floorMod(seed, 9);
    }
    void endInstrumentNote(int pitchClass) {
        if (!level().isClientSide && isPerforming()
                && performancePitchClass() == Math.floorMod(pitchClass, 12))
            entityData.set(PERFORMANCE_VELOCITY, 0);
    }
    public MusicianEntity(EntityType<? extends PathfinderMob> type, Level level) { super(type, level); }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SKIN, "");
        builder.define(SKIN_SLIM, false);
        builder.define(SKIN_NAME, "");
        builder.define(SKIN_LICENSE, "");
        builder.define(SKIN_CREDIT_NAME, "");
        builder.define(SKIN_CREDIT_URL, "");
        builder.define(SKIN_PAGE, "");
        builder.define(SKIN_ASSET_ID, "");
        builder.define(SKIN_SHA256, "");
        builder.define(SKIN_ASSET_SIZE, 0);
        builder.define(SKIN_ATTRIBUTIONS, "");
        builder.define(SKIN_PROVIDER, "local");
        builder.define(SKIN_SOURCE_HASH, "");
        builder.define(GUITAR_PRACTICING, false);
        builder.define(GUITAR_PRACTICE_ACTIVITY, 0.0F);
        builder.define(MUSIC_PERFORMING, false);
        builder.define(PRACTICE_SEAT_CONFIRMED, false);
        builder.define(PERFORMANCE_INSTRUMENT, "");
        builder.define(PERFORMANCE_SEQUENCE, 0L);
        builder.define(PERFORMANCE_PITCH_CLASS, -1);
        builder.define(PERFORMANCE_VELOCITY, 0);
    }
    public String getSkinId() { return entityData.get(SKIN); }
    public boolean isSlimSkin() { return entityData.get(SKIN_SLIM); }
    public String getSkinName() { return entityData.get(SKIN_NAME); }
    public String getSkinLicense() { return entityData.get(SKIN_LICENSE); }
    public String getSkinCreditName() { return entityData.get(SKIN_CREDIT_NAME); }
    public String getSkinCreditUrl() { return entityData.get(SKIN_CREDIT_URL); }
    public String getSkinPage() { return entityData.get(SKIN_PAGE); }
    public String getSkinAssetId() { return entityData.get(SKIN_ASSET_ID); }
    public String getSkinSha256() { return entityData.get(SKIN_SHA256); }
    public int getSkinAssetSize() { return entityData.get(SKIN_ASSET_SIZE); }
    public String getSkinAttributions() { return entityData.get(SKIN_ATTRIBUTIONS); }
    public String getSkinProvider() { return entityData.get(SKIN_PROVIDER); }
    public String getSkinSourceHash() { return entityData.get(SKIN_SOURCE_HASH); }
    private void ensureSkin() {
        if (encoreGuest && getSkinId().startsWith("wapiti_guest_")) return;
        if (getSkinId().isEmpty() || (!CommunitySkinCatalog.externalSkinsEnabled()
                && (!"local".equals(getSkinProvider()) || !MusicianWardrobe.isStageSkin(getSkinId())))) {
            entityData.set(SKIN, MusicianWardrobe.forMusician("local".equals(getSkinProvider())?getSkinId():"",getUUID()));
            entityData.set(SKIN_SLIM, false);
            entityData.set(SKIN_NAME, "");
            entityData.set(SKIN_LICENSE, "");
            entityData.set(SKIN_CREDIT_NAME, "");
            entityData.set(SKIN_CREDIT_URL, "");
            entityData.set(SKIN_PAGE, "");
            entityData.set(SKIN_ASSET_ID, "");
            entityData.set(SKIN_SHA256, "");
            entityData.set(SKIN_ASSET_SIZE, 0);
            entityData.set(SKIN_ATTRIBUTIONS, "");
            entityData.set(SKIN_PROVIDER, "local");
            entityData.set(SKIN_SOURCE_HASH, "");
        }
    }
    void applyCommunitySkin(CommunitySkinCatalog.Skin skin) {
        if (level().isClientSide || skin == null) return;
        entityData.set(SKIN, skin.id());
        entityData.set(SKIN_SLIM, skin.model().equals("slim"));
        entityData.set(SKIN_NAME, skin.name());
        entityData.set(SKIN_LICENSE, skin.license());
        entityData.set(SKIN_CREDIT_NAME, skin.author());
        entityData.set(SKIN_CREDIT_URL, skin.sourceUrl());
        entityData.set(SKIN_PAGE, skin.sourceUrl());
        entityData.set(SKIN_ASSET_ID, skin.assetId());
        entityData.set(SKIN_SHA256, skin.sha256());
        entityData.set(SKIN_ASSET_SIZE, skin.byteSize());
        entityData.set(SKIN_ATTRIBUTIONS, encodeAttributions(skin.attributions()));
        entityData.set(SKIN_PROVIDER, skin.provider());
        entityData.set(SKIN_SOURCE_HASH, skin.sourceHash());
    }
    CommunitySkinCatalog.Skin skinRecord() {
        String id = getSkinId();
        boolean validAssetId = getSkinProvider().equals("skinrender")
                ? SkinIdentity.isPublicationId(getSkinAssetId()) && getSkinSourceHash().matches("(?i)[a-f0-9]{64}")
                : SkinIdentity.isPublicationId(getSkinAssetId());
        if (!SkinIdentity.isPublicationId(id) || !validAssetId || getSkinAssetSize() <= 0 || getSkinSha256().isBlank()) return null;
        return new CommunitySkinCatalog.Skin(id, getSkinAssetId(), getSkinAssetSize(), getSkinSha256(), getSkinName(),
                isSlimSkin() ? "slim" : "classic", getSkinLicense(), getSkinCreditName(), getSkinPage(), decodeAttributions(getSkinAttributions()),
                getSkinProvider(), getSkinSourceHash());
    }
    private static String encodeAttributions(java.util.List<CommunitySkinCatalog.Attribution> values) {
        return CommunitySkinCatalog.encodeAttributions(values);
    }
    private static java.util.List<CommunitySkinCatalog.Attribution> decodeAttributions(String json) {
        try {
            var parsed = com.google.gson.JsonParser.parseString(json);
            if (!parsed.isJsonArray()) return java.util.List.of();
            java.util.List<CommunitySkinCatalog.Attribution> values = new java.util.ArrayList<>();
            for (var element : parsed.getAsJsonArray()) {
                if (!element.isJsonObject()) continue;
                var item = element.getAsJsonObject();
                values.add(new CommunitySkinCatalog.Attribution(item.get("author").getAsString(),
                        item.get("license").getAsString(), item.get("sourceUrl").getAsString()));
            }
            return java.util.List.copyOf(values);
        } catch (RuntimeException ignored) { return java.util.List.of(); }
    }
    public static AttributeSupplier.Builder attributes() { return createMobAttributes().add(Attributes.MAX_HEALTH, 20).add(Attributes.MOVEMENT_SPEED, 0.25); }
    @Override
    protected ShowPathNavigation createNavigation(net.minecraft.world.level.Level level) {
        return new ShowPathNavigation(this, level);
    }

    private java.util.UUID communityGuest;
    void setCommunityGuest(java.util.UUID guest){communityGuest=guest;}
    boolean greeting(java.util.UUID guest){return guest!=null&&guest.equals(communityGuest);}

    @Override protected void registerGoals() {
        if (getNavigation() instanceof net.minecraft.world.entity.ai.navigation.GroundPathNavigation ground)
            ground.setCanOpenDoors(true);
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(0, new net.minecraft.world.entity.ai.goal.OpenDoorGoal(this, true));
        // One high-priority bedtime goal owns movement for the entire sequence:
        // dismount/release, return a carried Strat, then reach the assigned bed.
        // Splitting this between goals let stroll/practice take over between stages.
        goalSelector.addGoal(1, new ShowTravelGoal(this));
        goalSelector.addGoal(2, new GuitarSleepReturnGoal(this));
        goalSelector.addGoal(3, new MusicianCommunityWalkGoal(this));
        goalSelector.addGoal(4, new MoveTowardsRestrictionGoal(this, 1.0));
        goalSelector.addGoal(5, new GuitarPracticeGoal(this));
        if ((getUUID().hashCode() & 1) == 0) {
            goalSelector.addGoal(6, new DrumPracticeGoal(this));
            goalSelector.addGoal(7, new PianoPracticeGoal(this));
        } else {
            goalSelector.addGoal(6, new PianoPracticeGoal(this));
            goalSelector.addGoal(7, new DrumPracticeGoal(this));
        }
        goalSelector.addGoal(8, new SingingPracticeGoal(this));
        goalSelector.addGoal(8, new InstrumentInterestGoal(this));
        goalSelector.addGoal(9, new WaterAvoidingRandomStrollGoal(this, 0.8));
        goalSelector.addGoal(10, new LookAtPlayerGoal(this, MusicianEntity.class, 6));
        goalSelector.addGoal(10, new LookAtPlayerGoal(this, Player.class, 8));
        goalSelector.addGoal(11, new RandomLookAroundGoal(this));
    }
    @Override protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!level().isClientSide && player instanceof net.minecraft.server.level.ServerPlayer serverPlayer)
            MusicianConversation.open(this, serverPlayer);
        return InteractionResult.sidedSuccess(level().isClientSide);
    }
    @Override public void remove(RemovalReason reason) {
        if (!level().isClientSide) endInstrumentPractice();
        if (recruited && level() instanceof ServerLevel server && reason == RemovalReason.KILLED) GroupRegistry.onDeath(server, getUUID());
        if (!recruited && level() instanceof ServerLevel server && (reason == RemovalReason.KILLED || reason == RemovalReason.DISCARDED))
            VisitorRegistry.get(server).release(getUUID());
        super.remove(reason);
    }
    public void setFridge(BlockPos pos) { restrictTo(pos, 16); setPersistenceRequired(); if (!level().isClientSide) ensureSkin(); }
    public void beginVisit(ServerLevel level) {
        beginVisit(level, true);
    }
    void beginVisit(ServerLevel level, boolean requestCommunitySkin) {
        visitorDay = Math.floorDiv(level.getDayTime(), 24000L);
        visitorExpiresAt = visitorDay * 24000L + 12000L;
        MusicianProfiles.assignIfMissing(this);
        if (!hasCustomName()) assignVisitorName(level);
        ensureSkin();
        if (requestCommunitySkin) CommunitySkinCatalog.assignAsync(this);
    }
    private void assignVisitorName(ServerLevel level) {
        Set<String> used = new HashSet<>();
        for (ServerLevel dimension : level.getServer().getAllLevels()) {
            for (net.minecraft.world.entity.Entity entity : dimension.getAllEntities()) {
                if (entity instanceof MusicianEntity musician && musician != this && musician.hasCustomName())
                    used.add(musician.getCustomName().getString().toLowerCase(Locale.ROOT));
            }
        }
        String candidate = "";
        for (int attempt = 0; attempt < 64; attempt++) {
            candidate = FIRST_NAMES[level.getRandom().nextInt(FIRST_NAMES.length)] + " "
                    + LAST_NAMES[level.getRandom().nextInt(LAST_NAMES.length)];
            if (!used.contains(candidate.toLowerCase(Locale.ROOT))) break;
        }
        setCustomName(Component.literal(candidate));
    }

    @Override public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                                   MobSpawnType spawnType, SpawnGroupData groupData) {
        SpawnGroupData result = super.finalizeSpawn(level, difficulty, spawnType, groupData);
        if (spawnType == MobSpawnType.SPAWN_EGG && level instanceof ServerLevel serverLevel && !serverLevel.isClientSide) {
            initializeSpawnEggVisitor(serverLevel, true);
        }
        return result;
    }

    void initializeSpawnEggVisitor(ServerLevel level, boolean requestCommunitySkin) {
        recruited = false;
        manualSpawnEggVisitor = true;
        reservationChecked = true;
        BlockPos spawnPos = blockPosition();
        BlockPos fridge = findNearbyFridge(level, spawnPos);
        BlockPos anchor = fridge == null ? spawnPos : fridge;
        if (fridge != null) setFridge(fridge);
        else { restrictTo(anchor, 16); setPersistenceRequired(); ensureSkin(); }
        beginVisit(level, requestCommunitySkin);
        long dayStart = Math.floorDiv(level.getDayTime(), 24000L) * 24000L;
        if (Math.floorMod(level.getDayTime(), 24000L) >= 12000L)
            visitorExpiresAt = dayStart + 24000L + 12000L;
        // They may reserve an available anchor, but a conflict never rejects or
        // later discards an egg visitor. The persisted manual flag preserves this
        // exemption across chunk/server reloads.
        VisitorRegistry registry = VisitorRegistry.get(level);
        if (registry.canSpawnToday(level, anchor)) registry.reserve(level, anchor, getUUID());
    }

    private static BlockPos findNearbyFridge(ServerLevel level, BlockPos center) {
        BlockPos closest = null;
        double closestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-16, -8, -16), center.offset(16, 8, 16))) {
            if (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(MusicianRegistry.FRIDGE.get())) continue;
            if (level.getBlockState(pos).getValue(FridgeBlock.HALF) != net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER) continue;
            double distance = pos.distToCenterSqr(center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5);
            if (distance < closestDistance) { closest = pos.immutable(); closestDistance = distance; }
        }
        return closest;
    }
    /** Completes recruitment after the conversation GUI has been confirmed. */
    public boolean tryRecruit(ServerPlayer player) {
        if (player == null || level().isClientSide || !(level() instanceof ServerLevel serverLevel)
                || player.serverLevel() != serverLevel || isRecruited() || distanceToSqr(player) > 64.0) return false;
        MusicianProfiles.assignIfMissing(this);
        GroupRegistry.onRecruit(player, this);
        recruited = true;
        setPersistenceRequired();
        VisitorRegistry.get(serverLevel).release(getUUID());
        return true;
    }
    private boolean encoreGuest;
    boolean isEncoreGuest(){return encoreGuest;}
    void prepareEncoreGuest(String name,String skin,MusicalSkill role) {
        encoreGuest=true;recruited=true;setInvulnerable(true);
        setCustomName(Component.literal(name));setCustomNameVisible(true);
        entityData.set(SKIN,skin);entityData.set(SKIN_PROVIDER,"local");
        entityData.set(SKIN_SLIM,"wapiti_guest_manu".equals(skin));
        setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,MusicianRegistry.ANTLER_BEANIE.get().getDefaultInstance());
        setDropChance(net.minecraft.world.entity.EquipmentSlot.HEAD,0.0F);
        MusicianProfiles.setSkill(this,role,100);
    }
    @Override public boolean shouldBeSaved(){return !encoreGuest&&super.shouldBeSaved();}
    @Override public void tick() {
        holdSleepingPosition();
        super.tick();
        if (encoreGuest) return;
        if (level() instanceof ServerLevel server && !isPerforming()
                && server.getGameTime() >= nextPracticeGoalDiagnosticTick) {
            nextPracticeGoalDiagnosticTick = server.getGameTime() + 1200L;
            var needs = getPersistentData().getCompound("WapiticraftNeeds");
            int food = needs.contains("Food") ? needs.getInt("Food") : 20;
            int rest = needs.contains("Rest") ? needs.getInt("Rest") : 20;
            String runningGoals = goalSelector.getAvailableGoals().stream()
                    .filter(wrapped -> wrapped.isRunning())
                    .map(wrapped -> wrapped.getGoal().getClass().getSimpleName())
                    .sorted().collect(java.util.stream.Collectors.joining(","));
            LOGGER.info("Musician practice idle status uuid={} time={} recruited={} sleeping={} passenger={} performing={} food={} rest={} fatigue={} skillDrums={} skillPiano={} sleepReturn={} restriction={} center={} runningGoals={}",
                    getUUID(), server.getGameTime(), recruited, isSleeping(), isPassenger(), isPerforming(),
                    food, rest, MusicianPractice.fatigue(this),
                    MusicianProfiles.skill(this, MusicalSkill.DRUMS), MusicianProfiles.skill(this, MusicalSkill.PIANO),
                    MusicianNeeds.sleepReturnRequested(this), hasRestriction(),
                    hasRestriction() ? getRestrictCenter() : blockPosition(), runningGoals);
        }
        if (level() instanceof ServerLevel server && !isNoAi()) recoverUnexpectedCreateSeat(server);
        if (level() instanceof ServerLevel server) MusicianPractice.tickRecovery(this, server);
        holdSleepingPosition();
        if (!recruited && level() instanceof ServerLevel server) {
            long time = server.getDayTime();
            if (visitorDay == Long.MIN_VALUE) {
                visitorDay = Math.floorDiv(time, 24000L);
                if (visitorExpiresAt == Long.MIN_VALUE) visitorExpiresAt = visitorDay * 24000L + 12000L;
            }
            if (visitorExpiresAt == Long.MIN_VALUE) visitorExpiresAt = visitorDay * 24000L + 12000L;
            if (hasVisitExpired(time)) { discard(); return; }
            if (!manualSpawnEggVisitor && !reservationChecked && hasRestriction()) {
                reservationChecked = true;
                if (!VisitorRegistry.get(server).reconcile(server, getRestrictCenter(), getUUID())) discard();
            }
        }
    }
    boolean hasVisitExpired(long dayTime) {
        if (visitorExpiresAt != Long.MIN_VALUE) return dayTime >= visitorExpiresAt;
        return Math.floorDiv(dayTime, 24000L) != visitorDay || Math.floorMod(dayTime, 24000L) >= 12000L;
    }
    boolean isManualSpawnEggVisitor() { return manualSpawnEggVisitor; }
    /** A sleeping mob must not retain a path, swimming impulse or residual velocity. */
    private void holdSleepingPosition() {
        if (!isSleeping()) return;
        getNavigation().stop();
        setDeltaMovement(0, 0, 0);
        getSleepingPos().ifPresent(bed -> setPos(bed.getX() + 0.5, bed.getY() + 0.6875, bed.getZ() + 0.5));
    }
    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Recruited", recruited);
        tag.putLong("VisitorDay", visitorDay);
        tag.putLong("VisitorExpiresAt", visitorExpiresAt);
        tag.putBoolean("ManualSpawnEggVisitor", manualSpawnEggVisitor);
        tag.putString("SkinId", getSkinId());
        tag.putBoolean("SkinSlim", isSlimSkin());
        tag.putString("SkinName", getSkinName());
        tag.putString("SkinLicense", getSkinLicense());
        tag.putString("SkinCreditName", getSkinCreditName());
        tag.putString("SkinCreditUrl", getSkinCreditUrl());
        tag.putString("SkinPage", getSkinPage());
        tag.putString("SkinAssetId", getSkinAssetId());
        tag.putString("SkinSha256", getSkinSha256());
        tag.putInt("SkinAssetSize", getSkinAssetSize());
        tag.putString("SkinAttributions", getSkinAttributions());
        tag.putString("SkinProvider", getSkinProvider());
        tag.putString("SkinSourceHash", getSkinSourceHash());
        if (hasRestriction()) { tag.putLong("Fridge", getRestrictCenter().asLong()); }
    }
    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (GuitarPracticeGoal.shouldGuaranteeCarriedInstrumentDrop(this))
            setGuaranteedDrop(net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        recruited = tag.getBoolean("Recruited");
        if (recruited) setPersistenceRequired();
        visitorDay = tag.contains("VisitorDay") ? tag.getLong("VisitorDay") : Long.MIN_VALUE;
        visitorExpiresAt = tag.contains("VisitorExpiresAt") ? tag.getLong("VisitorExpiresAt") : Long.MIN_VALUE;
        manualSpawnEggVisitor = tag.getBoolean("ManualSpawnEggVisitor");
        reservationChecked = manualSpawnEggVisitor;
        if (visitorExpiresAt == Long.MIN_VALUE && visitorDay != Long.MIN_VALUE)
            visitorExpiresAt = visitorDay * 24000L + 12000L;
        String skin = tag.getString("SkinId");
        if (skin.matches("[a-z0-9_]{1,64}") || SkinIdentity.isPublicationId(skin)) entityData.set(SKIN, skin);
        entityData.set(SKIN_SLIM, tag.getBoolean("SkinSlim"));
        entityData.set(SKIN_NAME, tag.getString("SkinName"));
        entityData.set(SKIN_LICENSE, tag.getString("SkinLicense"));
        entityData.set(SKIN_CREDIT_NAME, tag.getString("SkinCreditName"));
        entityData.set(SKIN_CREDIT_URL, tag.getString("SkinCreditUrl"));
        entityData.set(SKIN_PAGE, tag.getString("SkinPage"));
        entityData.set(SKIN_ASSET_ID, tag.getString("SkinAssetId"));
        entityData.set(SKIN_SHA256, tag.getString("SkinSha256"));
        entityData.set(SKIN_ASSET_SIZE, tag.getInt("SkinAssetSize"));
        entityData.set(SKIN_ATTRIBUTIONS, tag.getString("SkinAttributions"));
        String provider = tag.getString("SkinProvider");
        String sourceHash = tag.getString("SkinSourceHash");
        if (provider.isBlank() && sourceHash.matches("(?i)[a-f0-9]{64}")) provider = "skinrender";
        else if (provider.isBlank() && SkinIdentity.isPublicationId(skin)) provider = "mcskingen";
        entityData.set(SKIN_PROVIDER, provider.equals("skinrender") || provider.equals("mcskingen") ? provider : "local");
        entityData.set(SKIN_SOURCE_HASH, sourceHash);
        if (!level().isClientSide) ensureSkin();
        if (!level().isClientSide) MusicianProfiles.assignIfMissing(this);
        if (tag.contains("Fridge")) setFridge(BlockPos.of(tag.getLong("Fridge")));
    }
}
