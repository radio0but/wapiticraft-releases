package fr.wapiticraft.musicians;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import org.slf4j.Logger;

/** Focused checks for the autonomous food loop. */
@GameTestHolder(Musicians.ID)
@PrefixGameTestTemplate(false)
public final class MusicianNeedsGameTests {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final java.util.Map<UUID, List<String>> STARVATION_DAMAGE_TRACE = new ConcurrentHashMap<>();
    static {
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post event) -> {
            if (event.getEntity() instanceof MusicianEntity musician) {
                List<String> trace = STARVATION_DAMAGE_TRACE.get(musician.getUUID());
                if (trace != null) trace.add("gameTime=" + musician.level().getGameTime()
                        + ",source=" + event.getSource().getMsgId()
                        + ",damage=" + event.getNewDamage()
                        + ",health=" + musician.getHealth());
            }
        });
    }
    private MusicianNeedsGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 260)
    public static void hungryMusicianWaitsForFoodThenConsumesOneItem(GameTestHelper helper) {
        BlockPos fridgeRelative = new BlockPos(1, 1, 1);
        BlockPos fridgePos = helper.absolutePos(fridgeRelative);
        helper.setBlock(fridgeRelative, MusicianRegistry.FRIDGE.get().defaultBlockState());
        helper.setBlock(new BlockPos(1, 0, 1), net.minecraft.world.level.block.Blocks.STONE);
        helper.setBlock(new BlockPos(2, 0, 1), net.minecraft.world.level.block.Blocks.STONE);
        if (!(helper.getBlockEntity(fridgeRelative) instanceof FridgeBlockEntity fridge)) {
            helper.fail("Fridge block entity was not created");
            return;
        }

        var musician = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (musician == null) {
            helper.fail("Musician entity could not be created");
            return;
        }
        BlockPos musicianPos = helper.absolutePos(new BlockPos(2, 1, 1));
        musician.moveTo(musicianPos.getX() + .5, musicianPos.getY(), musicianPos.getZ() + .5, 0, 0);
        musician.setNoGravity(true);
        CompoundTag saved = new CompoundTag();
        saved.putBoolean("Recruited", true);
        saved.putLong("Fridge", fridgePos.asLong());
        musician.readAdditionalSaveData(saved);
        CompoundTag needs = new CompoundTag();
        needs.putInt("Food", 8);
        needs.putInt("Rest", 20);
        musician.getPersistentData().put("WapiticraftNeeds", needs);
        if (!helper.getLevel().addFreshEntity(musician)) {
            helper.fail("Musician entity could not be added to test level");
            return;
        }

        waitForTicks(helper, 110, () -> {
            if (MusicianNeeds.foodLevel(musician) != 8 || !fridge.getItem(0).isEmpty()) {
                helper.fail("Hungry musician consumed or changed hunger with an empty fridge");
                return;
            }

            fridge.setItem(0, new ItemStack(Items.APPLE, 2));
            fridge.setChanged();
            int foodBefore = MusicianNeeds.foodLevel(musician);
            waitUntilConsumed(helper, musician, fridge, foodBefore, 0);
        });
    }

    @GameTest(template = "empty", timeoutTicks = 220)
    public static void starvationDealsOneDamageEveryEightyTicks(GameTestHelper helper) {
        MusicianEntity musician = starvingMusician(helper, true, 20.0F);
        if (musician == null) return;
        advance(musician, helper, MusicianDifficulty.HARD, 1, 79);
        if (musician.getHealth() != 20.0F) { helper.fail("Starvation damaged the musician before 80 loaded ticks"); return; }
        MusicianNeeds.tickStarvation(musician, helper.getLevel(), 80, MusicianDifficulty.HARD);
        if (musician.getHealth() != 19.0F) { helper.fail("Starvation did not deal one damage on tick 80"); return; }
        advance(musician, helper, MusicianDifficulty.HARD, 81, 79);
        if (musician.getHealth() != 19.0F) { helper.fail("Starvation repeated before the next 80-tick interval"); return; }
        CompoundTag needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
        if (needs.getInt("StarvationTicks") != 79 || needs.getLong("StarvationLastGameTick") != 159L) {
            helper.fail("The second starvation interval did not reach tick 79 before its deadline"); return;
        }
        MusicianNeeds.tickStarvation(musician, helper.getLevel(), 160, MusicianDifficulty.HARD);
        if (needs.getInt("StarvationTicks") != 0 || needs.getLong("StarvationLastGameTick") != 160L) {
            helper.fail("The starvation interval did not reset at tick 160"); return;
        }
        // These calls synthesize game-time values without advancing the entity's vanilla
        // hurt immunity timer. The second damage attempt is therefore not asserted here.
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "musicians_real_time_starvation", timeoutTicks = 280)
    public static void realTimeHardStarvationRepeatsAndKills(GameTestHelper helper) {
        MusicianDifficulty previous = CommunitySkinUsernameConfig.difficulty();
        if (CommunitySkinUsernameConfig.setDifficulty(MusicianDifficulty.HARD)
                != CommunitySkinUsernameConfig.Result.DIFFICULTY_UPDATED) {
            helper.fail("Could not set isolated test config to Hard");
            return;
        }

        BlockPos repeatedSpawn = findSafeStarvationSpawn(helper, new BlockPos(2, 1, 2), java.util.Set.of());
        BlockPos fatalSpawn = repeatedSpawn == null ? null
                : findSafeStarvationSpawn(helper, new BlockPos(5, 1, 2), java.util.Set.of(repeatedSpawn));
        if (repeatedSpawn == null || fatalSpawn == null) {
            CommunitySkinUsernameConfig.setDifficulty(previous);
            helper.fail("Could not find two air-clear starvation fixture cells inside this template");
            return;
        }
        MusicianEntity repeatedDamage = starvingMusician(helper, true, 20.0F, repeatedSpawn);
        MusicianEntity fatalDamage = starvingMusician(helper, true, 1.0F, fatalSpawn);
        if (repeatedDamage == null || fatalDamage == null) {
            CommunitySkinUsernameConfig.setDifficulty(previous);
            return;
        }
        CompoundTag fatalNeeds = fatalDamage.getPersistentData().getCompound("WapiticraftNeeds");
        CompoundTag repeatedNeeds = repeatedDamage.getPersistentData().getCompound("WapiticraftNeeds");
        if (!fatalDamage.isAlive() || fatalDamage.getHealth() != 1.0F
                || MusicianNeeds.foodLevel(fatalDamage) != 0
                || fatalNeeds.contains("StarvationTicks") || fatalNeeds.contains("StarvationLastGameTick")
                || !repeatedDamage.isAlive() || repeatedDamage.getHealth() != 20.0F
                || MusicianNeeds.foodLevel(repeatedDamage) != 0
                || repeatedNeeds.contains("StarvationTicks") || repeatedNeeds.contains("StarvationLastGameTick")) {
            CommunitySkinUsernameConfig.setDifficulty(previous);
            helper.fail("Starvation fixture invalid before start: fatal=" + fatalDamage.getUUID()
                    + ",alive=" + fatalDamage.isAlive() + ",health=" + fatalDamage.getHealth()
                    + ",food=" + MusicianNeeds.foodLevel(fatalDamage) + ",needs=" + fatalNeeds
                    + "; repeated=" + repeatedDamage.getUUID() + ",alive=" + repeatedDamage.isAlive()
                    + ",health=" + repeatedDamage.getHealth() + ",food=" + MusicianNeeds.foodLevel(repeatedDamage)
                    + ",needs=" + repeatedNeeds);
            return;
        }
        STARVATION_DAMAGE_TRACE.put(fatalDamage.getUUID(), new CopyOnWriteArrayList<>());
        STARVATION_DAMAGE_TRACE.put(repeatedDamage.getUUID(), new CopyOnWriteArrayList<>());
        long startGameTime = helper.getLevel().getGameTime();
        logStarvationProbe("start", repeatedDamage, startGameTime);
        logStarvationProbe("start", fatalDamage, startGameTime);
        observeRealTimeStarvation(helper, repeatedDamage, fatalDamage, previous, startGameTime, -1L, 0);
    }

    private static void observeRealTimeStarvation(GameTestHelper helper, MusicianEntity repeatedDamage,
            MusicianEntity fatalDamage, MusicianDifficulty previous, long startGameTime,
            long firstDamageGameTime, int elapsed) {
        if (elapsed > 260) {
            finishRealTimeStarvationTest(helper, previous, "Real-time starvation did not complete within 260 ticks");
            return;
        }
        helper.runAfterDelay(1, () -> {
            if (elapsed <= 2) {
                logStarvationProbe("elapsed=" + elapsed, repeatedDamage, helper.getLevel().getGameTime());
                logStarvationProbe("elapsed=" + elapsed, fatalDamage, helper.getLevel().getGameTime());
            }
            float health = repeatedDamage.getHealth();
            CompoundTag fatalNeeds = fatalDamage.getPersistentData().getCompound("WapiticraftNeeds");
            long fatalLastTick = fatalNeeds.getLong("StarvationLastGameTick");
            int fatalElapsedTicks = fatalNeeds.getInt("StarvationTicks");
            if (fatalDamage.isAlive()) {
                if (fatalElapsedTicks >= 80 || (fatalNeeds.contains("StarvationLastGameTick")
                        && fatalLastTick - startGameTime >= 80L)) {
                    finishRealTimeStarvationTest(helper, previous,
                            "The one-HP musician survived its own first starvation update at or after tick 80");
                    return;
                }
            } else if (fatalDamage.getHealth() > 0.0F
                    || Math.abs((fatalLastTick - startGameTime) - 80L) > 1L) {
                finishRealTimeStarvationTest(helper, previous,
                        "One-HP death timestamp mismatch: alive=" + fatalDamage.isAlive()
                                + ", health=" + fatalDamage.getHealth()
                                + ", start=" + startGameTime + ", lastTick=" + fatalLastTick
                                + ", delta=" + (fatalLastTick - startGameTime)
                                + ", starvationTicks=" + fatalElapsedTicks
                                + ", fatalUuid=" + fatalDamage.getUUID()
                                + ", fatalDamageSources=" + damageTrace(fatalDamage)
                                + ", repeatedUuid=" + repeatedDamage.getUUID()
                                + ", repeatedDamageSources=" + damageTrace(repeatedDamage));
                return;
            }
            if (firstDamageGameTime < 0 && health < 20.0F) {
                long appliedAt = repeatedDamage.getPersistentData().getCompound("WapiticraftNeeds")
                        .getLong("StarvationLastGameTick");
                if (health != 19.0F || Math.abs((appliedAt - startGameTime) - 80L) > 1L) {
                    finishRealTimeStarvationTest(helper, previous,
                            "First real-time starvation hit was not one damage near the 80-tick mark");
                    return;
                }
                observeRealTimeStarvation(helper, repeatedDamage, fatalDamage, previous,
                        startGameTime, appliedAt, elapsed + 1);
                return;
            }
            if (firstDamageGameTime >= 0 && health < 19.0F) {
                long appliedAt = repeatedDamage.getPersistentData().getCompound("WapiticraftNeeds")
                        .getLong("StarvationLastGameTick");
                if (health != 18.0F || appliedAt - firstDamageGameTime != 80L
                        || fatalDamage.isAlive()) {
                    finishRealTimeStarvationTest(helper, previous,
                            "Second real-time hit was not exactly 80 ticks after the first, or the separate one-HP victim survived its first interval");
                    return;
                }
                finishRealTimeStarvationTest(helper, previous, null);
                return;
            }
            observeRealTimeStarvation(helper, repeatedDamage, fatalDamage, previous,
                    startGameTime, firstDamageGameTime, elapsed + 1);
        });
    }

    private static void finishRealTimeStarvationTest(GameTestHelper helper,
            MusicianDifficulty previous, String failure) {
        STARVATION_DAMAGE_TRACE.clear();
        CommunitySkinUsernameConfig.Result restored = CommunitySkinUsernameConfig.setDifficulty(previous);
        if (restored != CommunitySkinUsernameConfig.Result.DIFFICULTY_UPDATED) {
            helper.fail("Could not restore the original Musicians difficulty after the test");
        } else if (failure == null) {
            helper.succeed();
        } else {
            helper.fail(failure);
        }
    }

    private static void logStarvationProbe(String stage, MusicianEntity musician, long time) {
        CompoundTag needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
        LOGGER.info("Starvation fixture probe stage={} uuid={} time={} alive={} health={} food={} "
                        + "timerPresent={} timer={} lastTickPresent={} lastTick={} damageSources={}",
                stage, musician.getUUID(), time, musician.isAlive(), musician.getHealth(),
                MusicianNeeds.foodLevel(musician), needs.contains("StarvationTicks"),
                needs.getInt("StarvationTicks"), needs.contains("StarvationLastGameTick"),
                needs.getLong("StarvationLastGameTick"), damageTrace(musician));
    }

    private static List<String> damageTrace(MusicianEntity musician) {
        return STARVATION_DAMAGE_TRACE.getOrDefault(musician.getUUID(), List.of());
    }

    @GameTest(template = "empty")
    public static void eatingResetsAndStopsStarvationTimer(GameTestHelper helper) {
        MusicianEntity musician = starvingMusician(helper, true, 20.0F);
        if (musician == null) return;
        for (long tick = 1; tick <= 40; tick++)
            MusicianNeeds.tickStarvation(musician, helper.getLevel(), tick, MusicianDifficulty.HARD);
        musician.getPersistentData().getCompound("WapiticraftNeeds").putInt("Food", 1);
        MusicianNeeds.tickStarvation(musician, helper.getLevel(), 41, MusicianDifficulty.HARD);
        if (musician.getPersistentData().getCompound("WapiticraftNeeds").contains("StarvationTicks")) {
            helper.fail("Eating did not clear the pending starvation timer"); return;
        }
        musician.getPersistentData().getCompound("WapiticraftNeeds").putInt("Food", 0);
        for (long tick = 42; tick <= 120; tick++)
            MusicianNeeds.tickStarvation(musician, helper.getLevel(), tick, MusicianDifficulty.HARD);
        if (musician.getHealth() != 20.0F) { helper.fail("Restored food failed to restart the full 80-tick grace period"); return; }
        MusicianNeeds.tickStarvation(musician, helper.getLevel(), 121, MusicianDifficulty.HARD);
        if (musician.getHealth() != 19.0F) { helper.fail("Starvation did not resume after food returned to zero"); return; }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void adjacentMealPreventsLethalStarvationAtDueTick(GameTestHelper helper) {
        BlockPos fridgeRelative = new BlockPos(1, 1, 1);
        BlockPos fridgePos = helper.absolutePos(fridgeRelative);
        helper.setBlock(fridgeRelative, MusicianRegistry.FRIDGE.get().defaultBlockState());
        helper.setBlock(new BlockPos(1, 0, 1), net.minecraft.world.level.block.Blocks.STONE);
        helper.setBlock(new BlockPos(2, 0, 1), net.minecraft.world.level.block.Blocks.STONE);
        if (!(helper.getBlockEntity(fridgeRelative) instanceof FridgeBlockEntity fridge)) {
            helper.fail("Fridge block entity was not created for famine rescue test"); return;
        }
        fridge.setItem(0, new ItemStack(Items.APPLE));
        MusicianEntity musician = starvingMusician(helper, true, 1.0F);
        if (musician == null) return;
        musician.moveTo(fridgePos.getX() + 1.0, fridgePos.getY(), fridgePos.getZ(), 0.0F, 0.0F);
        musician.setFridge(fridgePos);
        long dueTick = 1000L + Math.floorMod((long) musician.getId() - 1000L, 100L);
        CompoundTag needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
        needs.putInt("StarvationTicks", 79);
        needs.putLong("StarvationLastGameTick", dueTick - 1);

        MusicianNeeds.tickNeeds(musician, helper.getLevel(), dueTick, MusicianDifficulty.HARD);
        if (musician.getHealth() != 1.0F || !musician.isAlive()) {
            helper.fail("Musician died from famine before consuming food available at the due tick"); return;
        }
        if (MusicianNeeds.foodLevel(musician) != 4 || !fridge.getItem(0).isEmpty()) {
            helper.fail("Adjacent food was not consumed before resolving the starvation tick"); return;
        }
        if (needs.contains("StarvationTicks") || needs.contains("StarvationLastGameTick")) {
            helper.fail("A successful meal did not clear the starvation countdown"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void onlyPeacefulDisablesStarvationDamage(GameTestHelper helper) {
        MusicianEntity easy = starvingMusician(helper, true, 1.0F);
        MusicianEntity normal = starvingMusician(helper, true, 1.0F);
        MusicianEntity peaceful = starvingMusician(helper, true, 1.0F);
        if (easy == null || normal == null || peaceful == null) return;
        advance(easy, helper, MusicianDifficulty.EASY, 1, 80);
        advance(normal, helper, MusicianDifficulty.NORMAL, 1, 80);
        advance(peaceful, helper, MusicianDifficulty.PEACEFUL, 1, 80);
        if (easy.getHealth() != 0.0F || easy.isAlive()) { helper.fail("Easy should allow starvation to be lethal"); return; }
        if (normal.getHealth() != 0.0F || normal.isAlive()) { helper.fail("Normal should allow starvation to be lethal"); return; }
        if (peaceful.getHealth() != 1.0F || !peaceful.isAlive()) { helper.fail("Peaceful should keep the musician alive at zero food"); return; }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void musicianDifficultyScalesHungerIntervals(GameTestHelper helper) {
        int base = 2400;
        if (MusicianDifficulty.PEACEFUL.hungerIntervalTicks(base) != base
                || MusicianDifficulty.NORMAL.hungerIntervalTicks(base) != base
                || MusicianDifficulty.EASY.hungerIntervalTicks(base) != base * 2
                || MusicianDifficulty.HARD.hungerIntervalTicks(base) != base / 2) {
            helper.fail("Musicians difficulty did not apply the expected hunger interval multiplier"); return;
        }
        if (MusicianDifficulty.HARD.hungerIntervalTicks(1) != 1) {
            helper.fail("Hard hunger interval must be clamped to at least one tick"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void peacefulStillDecaysFoodButDisablesStarvation(GameTestHelper helper) {
        MusicianEntity musician = starvingMusician(helper, true, 20.0F);
        if (musician == null) return;
        musician.getPersistentData().getCompound("WapiticraftNeeds").putInt("Food", 5);
        net.minecraft.world.Difficulty previous = helper.getLevel().getDifficulty();
        helper.getLevel().getServer().setDifficulty(net.minecraft.world.Difficulty.HARD, false);
        MusicianNeeds.tickNeeds(musician, helper.getLevel(), 0, MusicianDifficulty.PEACEFUL);
        if (MusicianNeeds.foodLevel(musician) != 4) {
            helper.getLevel().getServer().setDifficulty(previous, false);
            helper.fail("Peaceful setting should retain normal food depletion"); return;
        }
        musician.getPersistentData().getCompound("WapiticraftNeeds").putInt("Food", 0);
        advance(musician, helper, MusicianDifficulty.PEACEFUL, 1, 160);
        if (musician.getHealth() != 20.0F) {
            helper.getLevel().getServer().setDifficulty(previous, false);
            helper.fail("Peaceful setting should prevent starvation damage independently of world difficulty"); return;
        }
        helper.getLevel().getServer().setDifficulty(previous, false);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void fridgeAcceptsItemsWithGenericFoodComponent(GameTestHelper helper) {
        BlockPos relative = new BlockPos(1, 1, 1);
        helper.setBlock(relative, MusicianRegistry.FRIDGE.get().defaultBlockState());
        if (!(helper.getBlockEntity(relative) instanceof FridgeBlockEntity fridge)) {
            helper.fail("Fridge block entity was not created"); return;
        }
        if (!fridge.canPlaceItem(0, new ItemStack(Items.APPLE))
                || fridge.canPlaceItem(0, new ItemStack(Items.STONE))) {
            helper.fail("Fridge should accept items carrying FOOD and reject items without it"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void fridgeAcceptsCrittersAndCrawlersFoods(GameTestHelper helper) {
        if (!ModList.get().isLoaded("cnc")) {
            helper.fail("Critters & Crawlers is not loaded in this GameTest environment"); return;
        }
        BlockPos relative = new BlockPos(1, 1, 1);
        helper.setBlock(relative, MusicianRegistry.FRIDGE.get().defaultBlockState());
        if (!(helper.getBlockEntity(relative) instanceof FridgeBlockEntity fridge)) {
            helper.fail("Fridge block entity was not created"); return;
        }
        String[] ids = {"cnc:cooked_venison", "cnc:pemmican"};
        for (int slot = 0; slot < ids.length; slot++) {
            ResourceLocation id = ResourceLocation.parse(ids[slot]);
            var item = BuiltInRegistries.ITEM.get(id);
            if (item == Items.AIR) { helper.fail("Missing registered C&C food item " + id); return; }
            ItemStack stack = new ItemStack(item);
            if (!stack.has(DataComponents.FOOD)) {
                helper.fail("Registered C&C item has no FOOD component: " + id); return;
            }
            if (!fridge.canPlaceItem(slot, stack)) {
                helper.fail("Fridge rejected C&C food carrying FOOD: " + id); return;
            }
            fridge.setItem(slot, stack);
            if (fridge.getItem(slot).get(DataComponents.FOOD) == null) {
                helper.fail("C&C food did not remain in the fridge: " + id); return;
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void hardStarvationCanKillMusician(GameTestHelper helper) {
        MusicianEntity musician = starvingMusician(helper, true, 1.0F);
        if (musician == null) return;
        advance(musician, helper, MusicianDifficulty.HARD, 1, 80);
        if (musician.getHealth() > 0.0F) {
            helper.fail("Hard starvation did not kill the musician"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void visitorDoesNotSufferStarvationDamage(GameTestHelper helper) {
        MusicianEntity musician = starvingMusician(helper, false, 20.0F);
        if (musician == null) return;
        advance(musician, helper, MusicianDifficulty.HARD, 1, 160);
        if (musician.getHealth() != 20.0F) { helper.fail("Visitor received recruited musician starvation damage"); return; }
        helper.succeed();
    }

    private static MusicianEntity starvingMusician(GameTestHelper helper, boolean recruited, float health) {
        BlockPos spawn = findSafeStarvationSpawn(helper, new BlockPos(2, 1, 2), java.util.Set.of());
        if (spawn == null) {
            helper.fail("Could not find an air-clear starvation fixture cell inside this template");
            return null;
        }
        return starvingMusician(helper, recruited, health, spawn);
    }

    private static BlockPos findSafeStarvationSpawn(GameTestHelper helper, BlockPos preferred,
            java.util.Set<BlockPos> reserved) {
        java.util.List<BlockPos> candidates = new java.util.ArrayList<>();
        candidates.add(preferred);
        for (int x = 1; x <= 6; x++)
            for (int z = 1; z <= 6; z++) {
                BlockPos candidate = new BlockPos(x, 1, z);
                if (!candidates.contains(candidate)) candidates.add(candidate);
            }
        for (BlockPos relative : candidates) {
            if (reserved.stream().anyMatch(other -> Math.abs(other.getX() - relative.getX()) < 2
                    && Math.abs(other.getZ() - relative.getZ()) < 2)) continue;
            BlockPos spawn = helper.absolutePos(relative);
            BlockPos floor = spawn.below();
            if (!helper.getLevel().hasChunkAt(spawn) || !helper.getLevel().hasChunkAt(spawn.above())
                    || !helper.getLevel().hasChunkAt(floor)) continue;
            boolean entityOccupies = !helper.getLevel().getEntitiesOfClass(MusicianEntity.class,
                    new net.minecraft.world.phys.AABB(spawn).inflate(1.0D)).isEmpty();
            if (entityOccupies
                    || !helper.getLevel().getBlockState(spawn).getCollisionShape(helper.getLevel(), spawn).isEmpty()
                    || !helper.getLevel().getBlockState(spawn.above()).getCollisionShape(helper.getLevel(), spawn.above()).isEmpty()
                    || helper.getLevel().getBlockState(floor).is(net.minecraft.world.level.block.Blocks.BARRIER)) continue;
            helper.getLevel().setBlock(floor, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
            if (!helper.getLevel().getBlockState(floor).isFaceSturdy(helper.getLevel(), floor,
                    net.minecraft.core.Direction.UP)) continue;
            return relative;
        }
        return null;
    }

    private static MusicianEntity starvingMusician(GameTestHelper helper, boolean recruited, float health,
            BlockPos relativePos) {
        MusicianEntity musician = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (musician == null) { helper.fail("Could not create musician for starvation test"); return null; }
        BlockPos spawn = helper.absolutePos(relativePos);
        helper.getLevel().setBlock(spawn.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
        if (!helper.getLevel().getBlockState(spawn).getCollisionShape(helper.getLevel(), spawn).isEmpty()
                || !helper.getLevel().getBlockState(spawn.above()).getCollisionShape(helper.getLevel(), spawn.above()).isEmpty()) {
            helper.fail("Starvation fixture spawn must have clear feet/head space; spawn=" + spawn
                    + ", feet=" + helper.getLevel().getBlockState(spawn)
                    + ", head=" + helper.getLevel().getBlockState(spawn.above()));
            return null;
        }
        musician.setNoGravity(true);
        musician.setNoAi(true);
        musician.moveTo(spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D, 0.0F, 0.0F);
        CompoundTag saved = new CompoundTag();
        saved.putBoolean("Recruited", recruited);
        musician.readAdditionalSaveData(saved);
        CompoundTag needs = new CompoundTag();
        needs.putInt("Food", 0);
        needs.putInt("Rest", 20);
        musician.getPersistentData().put("WapiticraftNeeds", needs);
        musician.setHealth(health);
        if (!helper.getLevel().addFreshEntity(musician)) {
            helper.fail("Could not add musician for starvation test"); return null;
        }
        return musician;
    }

    private static void advance(MusicianEntity musician, GameTestHelper helper, MusicianDifficulty difficulty,
            long startTick, int count) {
        for (long tick = startTick; tick < startTick + count; tick++)
            MusicianNeeds.tickStarvation(musician, helper.getLevel(), tick, difficulty);
    }

    private static void waitForTicks(GameTestHelper helper, int ticks, Runnable check) {
        if (ticks <= 0) { check.run(); return; }
        helper.runAfterDelay(1, () -> waitForTicks(helper, ticks - 1, check));
    }

    private static void waitUntilConsumed(GameTestHelper helper, MusicianEntity musician,
            FridgeBlockEntity fridge, int foodBefore, int elapsed) {
        if (elapsed > 110) {
            helper.fail("Musician did not consume food within 110 game ticks");
            return;
        }
        helper.runAfterDelay(1, () -> {
            if (fridge.getItem(0).getCount() == 1) {
                if (MusicianNeeds.foodLevel(musician) != foodBefore + 4) {
                    helper.fail("One apple was consumed but hunger restoration was unexpected (food="
                        + MusicianNeeds.foodLevel(musician) + ")");
                    return;
                }
                helper.succeed();
            } else {
                waitUntilConsumed(helper, musician, fridge, foodBefore, elapsed + 1);
            }
        });
    }
}
