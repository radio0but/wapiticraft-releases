package fr.wapiticraft.musicians;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Server-side prototype needs; only loaded musicians are simulated. */
public final class MusicianNeeds {
    private static final String DATA = "WapiticraftNeeds";
    private static final String SLEEP_RETURN_REQUESTED = "SleepReturnRequested";
    private static final String STARVATION_TICKS = "StarvationTicks";
    private static final String STARVATION_LAST_TICK = "StarvationLastGameTick";
    static final int STARVATION_INTERVAL_TICKS = 80;
    private MusicianNeeds() {}

    private static CompoundTag data(MusicianEntity musician) {
        CompoundTag root = musician.getPersistentData();
        if (!root.contains(DATA, Tag.TAG_COMPOUND)) {
            CompoundTag needs = new CompoundTag();
            needs.putInt("Food", 20);
            needs.putInt("Rest", 20);
            root.put(DATA, needs);
        }
        return root.getCompound(DATA);
    }
    public static int foodLevel(MusicianEntity musician) { return data(musician).getInt("Food"); }
    static void mealAfterWalk(MusicianEntity musician,ServerLevel level,BlockPos home){
        if(!level.hasChunkAt(home)||!(level.getBlockEntity(home) instanceof FridgeBlockEntity fridge))return;
        var needs=data(musician);
        if(needs.getInt("Food")>=20)return;
        for(int slot=0;slot<fridge.getContainerSize();slot++){
            var food=fridge.getItem(slot).get(DataComponents.FOOD);
            if(food==null||food.nutrition()<=0)continue;
            fridge.removeItem(slot,1);fridge.setChanged();
            needs.putInt("Food",Math.min(20,needs.getInt("Food")+food.nutrition()));
            return;
        }
    }
    /** Performances can consult this without advancing needs or loading chunks. */
    public static boolean readyToPerform(MusicianEntity musician) {
        CompoundTag needs = data(musician);
        if (!musician.isRecruited() || needs.getInt("Food") <= 0 || needs.getInt("Rest") <= 0
                || !(musician.level() instanceof ServerLevel level) || assignedBed(musician, level) == null) return false;
        return true;
    }
    static boolean sleepReturnRequested(MusicianEntity musician) { return data(musician).getBoolean(SLEEP_RETURN_REQUESTED); }

    static BlockPos assignedBed(MusicianEntity musician, ServerLevel level) {
        CompoundTag needs = data(musician);
        if (!needs.contains("Bed") || !needs.getString("BedDimension").equals(level.dimension().location().toString())) return null;
        BlockPos bed = BlockPos.of(needs.getLong("Bed"));
        if (!level.hasChunkAt(bed) || !isSupportedBed(level.getBlockState(bed))
                || !BedClaims.get(level).owns(key(level, bed), musician.getUUID())) return null;
        return canonicalBed(level, bed);
    }

    private static void updateSleepReturnRequest(MusicianEntity musician, ServerLevel level, CompoundTag needs) {
        boolean nighttimeBedtime = !level.isDay() && assignedBed(musician, level) != null;
        boolean carryingPracticeInstrument = GuitarPracticeGoal.shouldGuaranteeCarriedInstrumentDrop(musician);
        if (musician.isSleeping() && (carryingPracticeInstrument || musician.isInstrumentPracticePassenger()))
            musician.stopSleeping();
        if (nighttimeBedtime) needs.putBoolean(SLEEP_RETURN_REQUESTED, true);
        else needs.remove(SLEEP_RETURN_REQUESTED);
    }
    static boolean isSupportedBed(BlockState state) {
        return state.getBlock() instanceof MusicianBedBlock;
    }
    private static BlockPos head(BlockState state, BlockPos pos) {
        if (!(state.getBlock() instanceof MusicianBedBlock)) return pos;
        return state.getValue(MusicianBedBlock.PART) == BedPart.HEAD ? pos : pos.relative(state.getValue(MusicianBedBlock.FACING));
    }
    private static String key(ServerLevel level, BlockPos pos) {
        return level.dimension().location() + ":" + pos.asLong();
    }
    static BlockPos canonicalBed(ServerLevel level, BlockPos pos) { return head(level.getBlockState(pos), pos); }
    static String bedKey(ServerLevel level, BlockPos pos) { return key(level, pos); }
    static void clearBed(MusicianEntity musician) {
        data(musician).remove("Bed"); data(musician).remove("BedDimension");
        if (musician.isSleeping()) musician.stopSleeping();
    }
    static void setBed(MusicianEntity musician, ServerLevel level, BlockPos bed) {
        data(musician).putLong("Bed", bed.asLong());
        data(musician).putString("BedDimension", level.dimension().location().toString());
    }

    @SubscribeEvent public static void select(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getLevel() instanceof ServerLevel) || event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getTarget() instanceof MusicianEntity musician) || !musician.isRecruited()) return;
        // Let orphaned recruits complete the recruitment dialogue to restore their group.
        if (!GroupRegistry.hasMember((ServerLevel) event.getLevel(), musician.getUUID())) return;
        if (event.getEntity() instanceof ServerPlayer player)
            MusicianConversation.open(musician, player);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void assign(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        BlockState state = event.getLevel().getBlockState(event.getPos());
        if (!isSupportedBed(state)) return;

        // Only our custom bed opens the assignment interface. Vanilla beds keep
        // their normal sleep interaction at every time of day.
        if (!(state.getBlock() instanceof MusicianBedBlock)) return;
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof ServerPlayer player)) return;
        BedAssignmentNetwork.open(player, level, head(state, event.getPos()), "");
    }

    /** Called by MusicianBedBlock.useWithoutItem on the authoritative server. */
    public static void onMusicianBedUse(ServerPlayer player, ServerLevel level, BlockPos bed) {
        BedAssignmentNetwork.open(player, level, head(level.getBlockState(bed), bed), "");
    }

    @SubscribeEvent public static void broken(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && isSupportedBed(event.getState())) {
            BedClaims.get(level).remove(key(level, head(event.getState(), event.getPos())));
        }
    }

    @SubscribeEvent public static void died(LivingDeathEvent event) {
        if (event.getEntity() instanceof MusicianEntity musician && musician.level() instanceof ServerLevel level)
            BedClaims.get(level).release(musician.getUUID());
    }

    @SubscribeEvent public static void tick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof MusicianEntity musician) || !(musician.level() instanceof ServerLevel level) || !musician.isRecruited()) return;
        tickNeeds(musician, level);
    }

    /** One authoritative needs tick, split out so GameTests can exercise the exact server logic. */
    static void tickNeeds(MusicianEntity musician, ServerLevel level) {
        tickNeeds(musician, level, level.getGameTime(), CommunitySkinUsernameConfig.difficulty());
    }

    static void tickNeeds(MusicianEntity musician, ServerLevel level, long time, MusicianDifficulty difficulty) {
        if (musician.level() != level || !musician.isRecruited()) return;
        CompoundTag needs = data(musician);
        if (!needs.contains("Rest")) needs.putInt("Rest", 20);
        updateSleepReturnRequest(musician, level, needs);
        int hungerInterval = difficulty.hungerIntervalTicks(MusicianProfiles.hungerIntervalTicks(musician));
        if (time % hungerInterval == 0) {
            needs.putInt("Food", Math.max(0, needs.getInt("Food") - 1));
        }
        try {
            if (time % 2400 == 0) {
                if (!musician.isSleeping()) needs.putInt("Rest", Math.max(0, needs.getInt("Rest") - 1));
            }
            if (musician.isSleeping() && time % 400 == 0) needs.putInt("Rest", Math.min(20, needs.getInt("Rest") + 1));
            if (musician.holdsShowSeat()) return;
            // Clear a Create seat and sleep immediately when already at the assigned bed.
            // The priority BedtimeGoal owns movement for farther beds, preventing stroll
            // goals from replacing a path issued by this post-entity tick event.
            if (sleepReturnRequested(musician)) {
                if (GuitarPracticeGoal.shouldGuaranteeCarriedInstrumentDrop(musician)) return;
                if (musician.isInstrumentPracticePassenger())
                    MusicianInstrumentPractice.releaseForSleep(level, musician);
                if (!musician.isSleeping()) {
                    BlockPos assigned = assignedBed(musician, level);
                    if (assigned != null) {
                        ShowTravelGoal.leaveOrdinarySeat(musician,level,assigned);
                        if (musician.distanceToSqr(assigned.getX() + .5, assigned.getY() + .5, assigned.getZ() + .5) < 4) {
                            musician.startSleeping(assigned);
                            if (musician.isSleeping()) return;
                        }
                        return;
                    }
                }
            }
            if (time % 100 != Math.floorMod(musician.getId(), 100)) return;
            if (musician.isSleeping()) {
                if (level.isDay()) musician.stopSleeping();
                return;
            }
            if (sleepReturnRequested(musician) && GuitarPracticeGoal.shouldGuaranteeCarriedInstrumentDrop(musician)) return;
            if (sleepReturnRequested(musician) && musician.isInstrumentPracticePassenger()) {
                MusicianInstrumentPractice.releaseForSleep(level, musician);
                return;
            }
            if (!level.isDay() && needs.contains("Bed") && needs.getString("BedDimension").equals(level.dimension().location().toString())) {
                BlockPos bed = BlockPos.of(needs.getLong("Bed"));
                if (!level.hasChunkAt(bed)) return;
                if (!isSupportedBed(level.getBlockState(bed)) || !BedClaims.get(level).owns(key(level, bed), musician.getUUID())) {
                    needs.remove("Bed"); needs.remove("BedDimension");
                } else if (musician.distanceToSqr(bed.getX() + .5, bed.getY() + .5, bed.getZ() + .5) < 4) {
                    musician.startSleeping(bed);
                    return;
                } else {
                    musician.getNavigation().moveTo(bed.getX() + .5, bed.getY(), bed.getZ() + .5, 1.0);
                    return;
                }
            }
            if (needs.getInt("Food") > 14) return;
            BlockPos center = musician.hasRestriction() ? musician.getRestrictCenter() : musician.blockPosition();
            // Bounded scan avoids chunk loads and scales with loaded musicians only.
            for (BlockPos pos : BlockPos.betweenClosed(center.offset(-8, -3, -8), center.offset(8, 3, 8))) {
                if (!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof FridgeBlockEntity fridge)) continue;
                for (int slot = 0; slot < fridge.getContainerSize(); slot++) {
                    ItemStack stack = fridge.getItem(slot);
                    var food = stack.get(DataComponents.FOOD);
                    if (food == null) continue;
                    if (musician.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) > 9) {
                        ShowTravelGoal.leaveOrdinarySeat(musician,level,pos);
                        ShowTravelGoal.navigateAdjacent(musician,level,pos);
                    } else {
                        fridge.removeItem(slot, 1);
                        fridge.setChanged();
                        needs.putInt("Food", Math.min(20, needs.getInt("Food") + Math.max(1, food.nutrition())));
                    }
                    return;
                }
            }
        } finally {
            // Resolve a meal before applying starvation on this same tick.
            tickStarvation(musician, level, time, difficulty);
        }
    }

    /**
     * Advances the recruited musician's starvation timer once per loaded server tick.
     * The elapsed-tick counter is persistent and does not catch up while its chunk is unloaded.
     */
    static void tickStarvation(MusicianEntity musician, ServerLevel level, long gameTime, MusicianDifficulty difficulty) {
        if (musician.level() != level || !musician.isRecruited() || !musician.isAlive()) return;
        CompoundTag needs = data(musician);
        if (needs.getInt("Food") > 0 || difficulty == MusicianDifficulty.PEACEFUL) {
            needs.remove(STARVATION_TICKS);
            needs.remove(STARVATION_LAST_TICK);
            return;
        }

        long lastTick = needs.getLong(STARVATION_LAST_TICK);
        if (needs.contains(STARVATION_LAST_TICK) && lastTick == gameTime) return;
        // A game-time jump indicates the entity was not ticked (for example, its chunk was
        // unloaded). Count this loaded tick, but never apply offline catch-up damage.
        int elapsed = needs.contains(STARVATION_LAST_TICK) && gameTime == lastTick + 1
                ? needs.getInt(STARVATION_TICKS) + 1 : 1;
        needs.putLong(STARVATION_LAST_TICK, gameTime);
        if (elapsed < STARVATION_INTERVAL_TICKS) {
            needs.putInt(STARVATION_TICKS, elapsed);
            return;
        }
        needs.putInt(STARVATION_TICKS, 0);
        if (musician.getHealth() > 0.0F) musician.hurt(level.damageSources().starve(), 1.0F);
    }

    public static final class BedClaims extends SavedData {
        private static final Factory<BedClaims> FACTORY = new Factory<>(BedClaims::new, BedClaims::load, null);
        private final Map<String, UUID> owners = new HashMap<>();
        private final Map<String, String> ownerNames = new HashMap<>();
        static BedClaims get(ServerLevel level) { return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "wapiticraft_musicians_beds"); }
        static UUID readOnlyOwner(ServerLevel level, String key) {
            BedClaims claims = level.getServer().overworld().getDataStorage().get(FACTORY, "wapiticraft_musicians_beds");
            return claims == null ? null : claims.owners.get(key);
        }
        static BedClaims load(CompoundTag tag, HolderLookup.Provider provider) {
            BedClaims claims = new BedClaims();
            ListTag list = tag.getList("Beds", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag e = list.getCompound(i);
                if (e.hasUUID("Owner")) {
                    String key = e.getString("Key");
                    claims.owners.put(key, e.getUUID("Owner"));
                    if (e.contains("Name", Tag.TAG_STRING) && !e.getString("Name").isBlank()) claims.ownerNames.put(key, e.getString("Name"));
                }
            }
            return claims;
        }
        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
            ListTag list = new ListTag();
            owners.forEach((key, owner) -> {
                CompoundTag e = new CompoundTag(); e.putString("Key", key); e.putUUID("Owner", owner);
                String name = ownerNames.get(key); if (name != null && !name.isBlank()) e.putString("Name", name);
                list.add(e);
            });
            tag.put("Beds", list); return tag;
        }
        boolean claim(String key, UUID owner) {
            return claim(key, owner, "");
        }
        boolean claim(String key, UUID owner, String name) {
            UUID current = owners.get(key);
            if (current != null && !current.equals(owner)) return false;
            owners.entrySet().removeIf(entry -> {
                boolean remove = entry.getValue().equals(owner) && !entry.getKey().equals(key);
                if (remove) ownerNames.remove(entry.getKey());
                return remove;
            });
            owners.put(key, owner);
            if (name != null && !name.isBlank()) ownerNames.put(key, name);
            else if (!owner.equals(current)) ownerNames.remove(key);
            setDirty(); return true;
        }
        boolean owns(String key, UUID owner) { return owner.equals(owners.get(key)); }
        UUID owner(String key) { return owners.get(key); }
        String ownerName(String key) { return ownerNames.getOrDefault(key, ""); }
        void updateOwnerName(String key, UUID owner, String name) {
            if (owner.equals(owners.get(key)) && name != null && !name.isBlank() && !name.equals(ownerNames.get(key))) {
                ownerNames.put(key, name); setDirty();
            }
        }
        void release(UUID owner) {
            boolean changed = owners.entrySet().removeIf(entry -> {
                boolean remove = entry.getValue().equals(owner);
                if (remove) ownerNames.remove(entry.getKey());
                return remove;
            });
            if (changed) setDirty();
        }
        void remove(String key) {
            if (owners.remove(key) != null) { ownerNames.remove(key); setDirty(); }
        }
    }
}
