package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.GuitarStandBlock;
import fr.wapiticraft.tools.InstrumentStorageBlockEntity;
import fr.wapiticraft.tools.ModRegistry;
import fr.wapiticraft.tools.api.GuitarInstruments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.List;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Set;
import java.util.UUID;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

/** Transaction and scope checks for the Wapiti-Strat practice loop. */
@GameTestHolder(Musicians.ID)
@PrefixGameTestTemplate(false)
public final class GuitarPracticeGoalGameTests {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation STRAT_ID = ResourceLocation.fromNamespaceAndPath("wapiti_strat", "wapiti_strat");

    private GuitarPracticeGoalGameTests() {}

    @GameTest(template = "empty")
    public static void toolkitGuitarPractisesUnderItsOwnId(GameTestHelper helper) {
        ItemStack guitar = new ItemStack(ModRegistry.ELECTRIC_GUITAR.get());
        if (!GuitarPracticeGoal.isSupportedGuitar(guitar) || GuitarPracticeGoal.isWapitiStrat(guitar)) {
            helper.fail("The Toolkit guitar is accepted independently of the Strat addon"); return;
        }
        var npc = createMusician(helper, true, helper.absolutePos(new BlockPos(2, 1, 2)));
        if (npc == null) return;
        MusicianProfiles.setSkill(npc, MusicalSkill.GUITAR, 25);
        npc.setItemSlot(EquipmentSlot.MAINHAND, guitar);
        var goal = new GuitarPracticeGoal(npc);
        if (!goal.canUse() || !npc.isGuitarPracticing() || !goal.isPractisingPhase()
                || !ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "electric_guitar").equals(npc.performanceInstrument())) {
            helper.fail("Toolkit guitar acts and animates under its own item identifier"); return;
        }
        if (!GuitarPracticeGoal.shouldGuaranteeCarriedInstrumentDrop(npc)) {
            helper.fail("A genuinely carried Toolkit guitar keeps the same safe return/drop handling"); return;
        }
        goal.stop();
        if (npc.isGuitarPracticing() || npc.performanceInstrument() != null) {
            helper.fail("Stopping guitar practice clears just its own performance"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void pendingCommitRecoveryDoesNotAnimateOrEarnXp(GameTestHelper helper) {
        BlockPos pos = helper.absolutePos(new BlockPos(2, 1, 2));
        MusicianEntity musician = createMusician(helper, true, pos);
        if (musician == null) return;
        musician.restrictTo(pos, 1);
        ItemStack toolkitGuitar = new ItemStack(ModRegistry.ELECTRIC_GUITAR.get());
        musician.setItemSlot(EquipmentSlot.MAINHAND, toolkitGuitar.copy());
        MusicianPractice.markPendingCommitReturn(musician);

        GuitarPracticeGoal goal = new GuitarPracticeGoal(musician);
        if (!goal.canUse()) { helper.fail("A pending mismatched TAKE stack must activate return recovery"); return; }
        goal.start();
        if (musician.isGuitarPracticing() || musician.guitarPracticeActivity() != 0.0F
                || MusicianPractice.guitarXp(musician) != 0L
                || !musician.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()) {
            helper.fail("The commit-recovery marker may return/drop its exact stack, but cannot practice or award XP"); return;
        }
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(4))
                .stream().filter(drop -> drop.getItem().is(ModRegistry.ELECTRIC_GUITAR.get())).toList();
        if (drops.size() != 1 || !drops.get(0).getItem().is(ModRegistry.ELECTRIC_GUITAR.get())
                || drops.get(0).getItem().getCount() != 1) {
            helper.fail("The pending commit recovery must preserve the exact mismatched guitar once"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void stratAcquisitionAndReturnAreTransactional(GameTestHelper helper) {
        ItemStack strat = requireStratStack(helper);
        if (strat.isEmpty()) return;
        if (!GuitarInstruments.isGuitar(strat)) { helper.fail("Registered Wapiti-Strat is not accepted by the Toolkit guitar contract"); return; }

        BlockPos stand = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos musicianPos = stand.relative(Direction.WEST);
        helper.getLevel().setBlock(musicianPos.below(), Blocks.STONE.defaultBlockState(), 3);
        if (!placeStand(helper, stand, strat)) return;
        MusicianEntity musician = createMusician(helper, true, musicianPos);
        if (musician == null) return;
        prepareNeeds(musician);
        GuitarPracticeGoal goal = new GuitarPracticeGoal(musician);

        if (!goal.acquireAt(helper.getLevel(), stand)) {
            helper.fail("A recruited musician should acquire the reserved Strat from an occupied stand"); return;
        }
        ItemStack held = musician.getItemBySlot(EquipmentSlot.MAINHAND);
        if (!GuitarPracticeGoal.isWapitiStrat(held) || held.getCount() != 1
                || !((InstrumentStorageBlockEntity) helper.getLevel().getBlockEntity(stand)).instrument().isEmpty()) {
            helper.fail("Acquisition must move exactly one Strat from stand to musician"); return;
        }

        goal.beginReturn(helper.getLevel());
        if (musician.isGuitarPracticing() || musician.guitarPracticeActivity() != 0.0F) {
            helper.fail("Strat performance state must stop before the return transaction"); return;
        }
        goal.tickReturn(helper.getLevel());
        ItemStack stored = ((InstrumentStorageBlockEntity) helper.getLevel().getBlockEntity(stand)).instrument();
        if (!musician.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()
                || !GuitarPracticeGoal.isWapitiStrat(stored) || stored.getCount() != 1
                || !helper.getLevel().getEntitiesOfClass(ItemEntity.class, musician.getBoundingBox().inflate(4)).isEmpty()) {
            helper.fail("Successful return must store one Strat, clear the hand, and create no duplicate drop"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "isolated_strat_fatigue", timeoutTicks = 720)
    public static void stratRemainsEquippedUntilPracticeFatigueGate(GameTestHelper helper) {
        ItemStack strat = requireStratStack(helper);
        if (strat.isEmpty()) return;
        BlockPos stand = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos musicianPos = stand.relative(Direction.WEST);
        helper.getLevel().setBlock(musicianPos.below(), Blocks.STONE.defaultBlockState(), 3);
        if (!placeStand(helper, stand, strat)) return;
        MusicianEntity musician = createMusician(helper, true, musicianPos);
        if (musician == null) return;
        musician.restrictTo(stand, 16);
        prepareNeeds(musician);
        // Keep global skill-first arbitration deterministic if other targets
        // become visible in a neighboring GameTest structure.
        MusicianProfiles.setSkill(musician, MusicalSkill.GUITAR, 90);
        MusicianProfiles.setSkill(musician, MusicalSkill.PIANO, 0);
        MusicianProfiles.setSkill(musician, MusicalSkill.DRUMS, 0);

        GuitarPracticeGoal goal = new GuitarPracticeGoal(musician);
        if (!goal.canUse()) { helper.fail("Eligible recruited musician did not select the occupied Strat stand"); return; }
        goal.start();
        goal.tick(); // Arrive and commit the stand-to-hand transaction.
        if (!GuitarPracticeGoal.isWapitiStrat(musician.getItemBySlot(EquipmentSlot.MAINHAND))
                || !goal.isPractisingPhase() || !musician.isGuitarPracticing()) {
            helper.fail("After acquisition the goal must enter PRACTISING with the Strat held"); return;
        }
        // Begin below the resume threshold, then observe a complete three-XP session.
        CompoundTag practice = musician.getPersistentData().getCompound("WapiticraftPractice");
        practice.putLong("GuitarXp", 19L);
        practice.putInt("Fatigue", MusicianPractice.PRACTICE_RESUME_FATIGUE);
        practice.putLong("GuitarPracticeTicks", 0L);
        musician.getPersistentData().put("WapiticraftPractice", practice);
        runRealPracticeTicks(helper, goal, musician, stand, 1,
                3 * MusicianPractice.PRACTICE_XP_INTERVAL_TICKS);
    }

    @GameTest(template = "empty")
    public static void carriedStratResumesPracticeAfterReload(GameTestHelper helper) {
        ItemStack strat = requireStratStack(helper);
        if (strat.isEmpty()) return;
        BlockPos pos = helper.absolutePos(new BlockPos(2, 1, 2));
        MusicianEntity original = createMusician(helper, true, pos);
        if (original == null) return;
        prepareNeeds(original);
        MusicianProfiles.setSkill(original, MusicalSkill.GUITAR, 0);
        original.setItemSlot(EquipmentSlot.MAINHAND, strat.copyWithCount(1));
        CompoundTag practice = new CompoundTag();
        practice.putLong("GuitarXp", 3L);
        practice.putInt("Fatigue", 12);
        practice.putLong("GuitarPracticeTicks", 37L);
        original.getPersistentData().put("WapiticraftPractice", practice);

        CompoundTag saved = original.saveWithoutId(new CompoundTag());
        original.discard();
        MusicianEntity restored = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (restored == null) { helper.fail("Could not create carried-Strat reload fixture"); return; }
        restored.load(saved.copy());
        restored.setNoGravity(true);
        restored.setNoAi(true);
        if (!helper.getLevel().addFreshEntity(restored)) { helper.fail("Could not add reloaded musician"); return; }
        if (restored.isGuitarPracticing()) {
            helper.fail("Practice animation flag must be re-established by the resumed goal after load"); return;
        }

        GuitarPracticeGoal goal = new GuitarPracticeGoal(restored);
        if (!goal.canUse()) { helper.fail("A recruited musician with a carried Strat should resume its goal after reload"); return; }
        goal.start();
        if (!goal.isPractisingPhase() || !restored.isGuitarPracticing()
                || !GuitarPracticeGoal.isWapitiStrat(restored.getItemBySlot(EquipmentSlot.MAINHAND))) {
            helper.fail("Reload must resume PRACTISING with the persisted Strat still equipped"); return;
        }
        goal.tick();
        if (!restored.isGuitarPracticing() || !GuitarPracticeGoal.isWapitiStrat(restored.getItemBySlot(EquipmentSlot.MAINHAND))
                || MusicianPractice.practiceTicks(restored) != 38L) {
            helper.fail("The resumed goal must count practice and keep the Strat in hand"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "bedtime_return", timeoutTicks = 600)
    public static void musicianReturnsStratBeforeStartingBedtimeSleep(GameTestHelper helper) {
        ItemStack strat = requireStratStack(helper);
        if (strat.isEmpty()) return;
        BlockPos musicianPos = helper.absolutePos(new BlockPos(2, 2, 2));
        Direction route = findClearNightRoute(helper, musicianPos, 6);
        if (route == null) {
            helper.fail("No clear 6-block GameTest corridor is available for the bedtime return fixture"); return;
        }
        // Keep the stand beyond the interaction range so this exercises path
        // completion/replanning rather than an immediate nearby commit.
        BlockPos emptyStand = musicianPos.relative(route, 6);
        if (!placeStand(helper, emptyStand, ItemStack.EMPTY)) return;
        BlockPos bedFoot = findClearBedFoot(helper, emptyStand, route);
        if (bedFoot == null) {
            helper.fail("No clear orthogonal bed position is available beside the return stand"); return;
        }
        MusicianEntity musician = prepareNightStratMusician(helper, musicianPos, route, 6, bedFoot, strat, 16);
        if (musician == null) return;
        Set<UUID> priorStratDrops = existingStratDropIds(helper, musicianPos);
        waitUntilSleepingAfterReturn(helper, musician, musicianPos, bedFoot.relative(route), emptyStand,
                false, priorStratDrops, 1);
    }

    @GameTest(template = "empty", timeoutTicks = 600)
    public static void musicianDropsStratThenSleepsWhenNoStandAvailable(GameTestHelper helper) {
        ItemStack strat = requireStratStack(helper);
        if (strat.isEmpty()) return;
        BlockPos musicianPos = helper.absolutePos(new BlockPos(2, 2, 3));
        Direction route = findClearNightRoute(helper, musicianPos, 1);
        if (route == null) {
            helper.fail("No clear 2-block GameTest corridor is available for the no-stand bedtime fixture"); return;
        }
        // Keep the search/restriction radius tight so stands belonging to
        // neighboring GameTest templates cannot become return destinations.
        BlockPos bedFoot = musicianPos.relative(route, 1);
        if (!isClearBedFoot(helper, bedFoot, route)) {
            helper.fail("Detected no-stand bed cell is obstructed"); return;
        }
        // A valid side approach to the bed is three blocks from the spawn; keep
        // enough restriction radius for that route while remaining local to this fixture.
        MusicianEntity musician = prepareNightStratMusician(helper, musicianPos, route, 1, bedFoot, strat, 4);
        if (musician == null) return;
        Set<UUID> priorStratDrops = existingStratDropIds(helper, musicianPos);
        waitUntilSleepingAfterReturn(helper, musician, musicianPos, bedFoot.relative(route), null,
                true, priorStratDrops, 1);
    }

    private static Direction findClearNightRoute(GameTestHelper helper, BlockPos origin, int bedDistance) {
        StringBuilder testedAxes = new StringBuilder();
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            boolean clear = true;
            for (int step = 0; step <= bedDistance; step++) {
                BlockPos feet = origin.relative(direction, step);
                BlockPos head = feet.above();
                BlockPos floor = feet.below();
                if (!helper.getLevel().hasChunkAt(feet) || !helper.getLevel().hasChunkAt(head)
                        || !helper.getLevel().hasChunkAt(floor)) {
                    clear = false;
                    testedAxes.append(direction.getName()).append(':').append(feet).append(" unloaded; ");
                    break;
                }
                BlockState feetState = helper.getLevel().getBlockState(feet);
                BlockState headState = helper.getLevel().getBlockState(head);
                BlockState floorState = helper.getLevel().getBlockState(floor);
                if (!feetState.getCollisionShape(helper.getLevel(), feet).isEmpty()
                        || !headState.getCollisionShape(helper.getLevel(), head).isEmpty()
                        || floorState.is(Blocks.BARRIER)) {
                    clear = false;
                    testedAxes.append(direction.getName()).append(':').append(feet)
                            .append(" feet=").append(feetState).append(" head=").append(headState)
                            .append(" floor=").append(floorState).append("; ");
                    break;
                }
            }
            if (clear) return direction;
        }
        if (testedAxes.length() > 0) LOGGER.warn("No clear bedtime GameTest route from {}: {}", origin, testedAxes);
        return null;
    }

    private static BlockPos findClearBedFoot(GameTestHelper helper, BlockPos stand, Direction route) {
        for (Direction side : List.of(route.getClockWise(), route.getCounterClockWise())) {
            BlockPos foot = stand.relative(side);
            if (isClearBedFoot(helper, foot, route)) return foot;
        }
        return null;
    }

    private static boolean isClearBedFoot(GameTestHelper helper, BlockPos foot, Direction facing) {
        BlockPos head = foot.relative(facing);
        for (BlockPos part : List.of(foot, head)) {
            BlockPos floor = part.below();
            if (!helper.getLevel().hasChunkAt(part) || !helper.getLevel().hasChunkAt(floor)
                    || !helper.getLevel().getBlockState(part).getCollisionShape(helper.getLevel(), part).isEmpty()
                    || helper.getLevel().getBlockState(floor).is(Blocks.BARRIER)) return false;
        }
        return true;
    }

    private static MusicianEntity prepareNightStratMusician(GameTestHelper helper, BlockPos musicianPos,
            Direction route, int corridorDistance, BlockPos bedFoot, ItemStack strat, int restrictionRadius) {
        // Give vanilla land navigation a real, level walking surface from the
        // spawn point past the stand and toward the bed. The actor stands with
        // its feet one block above this floor.
        for (int step = 0; step <= corridorDistance; step++) {
            BlockPos feet = musicianPos.relative(route, step);
            helper.getLevel().setBlock(feet.below(),
                    Blocks.STONE.defaultBlockState(), 3);
        }
        helper.getLevel().setBlock(musicianPos.below(), Blocks.STONE.defaultBlockState(), 3);
        BlockPos bedHead = bedFoot.relative(route);
        helper.getLevel().setBlock(bedFoot.below(), Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(bedHead.below(), Blocks.STONE.defaultBlockState(), 3);
        BlockState bedFootState = MusicianRegistry.MUSICIAN_BED.get().defaultBlockState()
                .setValue(MusicianBedBlock.FACING, route)
                .setValue(MusicianBedBlock.PART, BedPart.FOOT)
                .setValue(MusicianBedBlock.OCCUPIED, false);
        helper.getLevel().setBlock(bedFoot, bedFootState, 3);
        MusicianRegistry.MUSICIAN_BED.get().setPlacedBy(helper.getLevel(), bedFoot, bedFootState, null, ItemStack.EMPTY);
        // The bedtime goal approaches the bed from an adjacent walkable cell;
        // give each clear side a real floor instead of leaving isolated supports.
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos approach = bedHead.relative(side);
            if (approach.equals(bedFoot)
                    || !helper.getLevel().hasChunkAt(approach)
                    || !helper.getLevel().getBlockState(approach).getCollisionShape(helper.getLevel(), approach).isEmpty())
                continue;
            BlockPos approachFloor = approach.below();
            if (helper.getLevel().hasChunkAt(approachFloor)
                    && !helper.getLevel().getBlockState(approachFloor).is(Blocks.BARRIER))
                helper.getLevel().setBlock(approachFloor, Blocks.STONE.defaultBlockState(), 3);
        }

        MusicianEntity musician = createMusician(helper, true, musicianPos);
        if (musician == null) return null;
        musician.setNoGravity(false);
        musician.setNoAi(false);
        musician.restrictTo(musicianPos, restrictionRadius);
        if (musician.isNoAi() || !helper.getLevel().getBlockState(musicianPos.below()).is(Blocks.STONE)
                || !helper.getLevel().getBlockState(musicianPos).isAir()) {
            helper.fail("Sleep-return fixture must use an active AI musician standing above solid ground"); return null;
        }
        prepareNeeds(musician);
        musician.setItemSlot(EquipmentSlot.MAINHAND, strat.copyWithCount(1));
        String bedKey = MusicianNeeds.bedKey(helper.getLevel(), bedHead);
        if (!MusicianNeeds.BedClaims.get(helper.getLevel()).claim(bedKey, musician.getUUID(), "Test Musician")) {
            helper.fail("Could not assign the test musician bed claim"); return null;
        }
        MusicianNeeds.setBed(musician, helper.getLevel(), bedHead);
        helper.getLevel().setDayTime(13000L);
        return musician;
    }

    @GameTest(template = "empty")
    public static void carriedStratDropsExactlyOnceOnDeath(GameTestHelper helper) {
        ItemStack strat = requireStratStack(helper);
        if (strat.isEmpty()) return;
        BlockPos pos = helper.absolutePos(new BlockPos(2, 1, 2));
        MusicianEntity musician = createMusician(helper, true, pos);
        if (musician == null) return;
        musician.setItemSlot(EquipmentSlot.MAINHAND, strat.copyWithCount(1));
        if (!new GuitarPracticeGoal(musician).canUse()) {
            helper.fail("A carried Strat should activate the safe return/drop path"); return;
        }
        if (!GuitarPracticeGoal.shouldGuaranteeCarriedInstrumentDrop(musician)) {
            helper.fail("A carried Strat must receive guaranteed equipment drop handling"); return;
        }
        helper.getLevel().getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(true, helper.getLevel().getServer());
        helper.getLevel().getGameRules().getRule(GameRules.RULE_DOENTITYDROPS).set(true, helper.getLevel().getServer());
        musician.hurt(helper.getLevel().damageSources().generic(), 100.0F);

        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                new net.minecraft.world.phys.AABB(pos).inflate(4)).stream()
                .filter(drop -> GuitarPracticeGoal.isWapitiStrat(drop.getItem())).toList();
        if (musician.isAlive() || drops.size() != 1
                || drops.get(0).getItem().getCount() != 1) {
            helper.fail("A carried Strat must drop exactly once on death; alive=" + musician.isAlive()
                    + ", drops=" + drops.size() + ", health=" + musician.getHealth()); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void stratDropsExactlyOnceWhenNoStandCanReceiveIt(GameTestHelper helper) {
        ItemStack strat = requireStratStack(helper);
        if (strat.isEmpty()) return;
        BlockPos stand = helper.absolutePos(new BlockPos(2, 1, 2));
        MusicianEntity musician = createMusician(helper, true, stand);
        if (musician == null) return;
        prepareNeeds(musician);
        if (!placeStand(helper, stand, strat)) return;
        GuitarPracticeGoal goal = new GuitarPracticeGoal(musician);
        if (!goal.acquireAt(helper.getLevel(), stand)) {
            helper.fail("Could not acquire Strat for no-destination fixture"); return;
        }
        helper.getLevel().destroyBlock(stand, false);
        helper.getLevel().destroyBlock(stand.above(), false);
        // GameTest structures share a nearby batch area. Restrict this musician
        // to the destroyed source area so another test's stand cannot receive it.
        musician.restrictTo(stand, 1);
        goal.beginReturn(helper.getLevel());

        List<ItemEntity> allNearbyItems = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(stand).inflate(4));
        List<ItemEntity> drops = allNearbyItems.stream().filter(drop -> GuitarPracticeGoal.isWapitiStrat(drop.getItem())).toList();
        String dropSummary = allNearbyItems.stream().map(drop -> BuiltInRegistries.ITEM.getKey(drop.getItem().getItem())
                + " x" + drop.getItem().getCount() + " @" + drop.blockPosition()).collect(java.util.stream.Collectors.joining("; "));
        if (!musician.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty() || drops.size() != 1
                || !GuitarPracticeGoal.isWapitiStrat(drops.get(0).getItem()) || drops.get(0).getItem().getCount() != 1) {
            helper.fail("No-stand return must preserve exactly one drop: hand="
                    + BuiltInRegistries.ITEM.getKey(musician.getItemBySlot(EquipmentSlot.MAINHAND).getItem())
                    + " x" + musician.getItemBySlot(EquipmentSlot.MAINHAND).getCount() + ", "
                    + goal.returnDiagnostics() + ", drops=" + dropSummary); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void visitorsCannotAcquireStrat(GameTestHelper helper) {
        MusicianEntity visitor = createMusician(helper, false, helper.absolutePos(new BlockPos(2, 1, 2)));
        if (visitor == null) return;
        prepareNeeds(visitor);
        if (MusicianPractice.canStart(visitor) || visitor.isRecruited()) {
            helper.fail("Visitors must never start the recruited musician practice routine"); return;
        }
        helper.succeed();
    }

    private static ItemStack requireStratStack(GameTestHelper helper) {
        var item = BuiltInRegistries.ITEM.getOptional(STRAT_ID);
        if (item.isEmpty()) {
            helper.fail("Required item wapiti_strat:wapiti_strat is not registered; stage Wapiti-Strat in musicians/run/gametest/mods");
            return ItemStack.EMPTY;
        }
        return new ItemStack(item.get());
    }

    private static boolean placeStand(GameTestHelper helper, BlockPos lower, ItemStack instrument) {
        helper.getLevel().setBlock(lower.below(), Blocks.STONE.defaultBlockState(), 3);
        BlockState base = ModRegistry.GUITAR_STAND.get().defaultBlockState()
                .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER)
                .setValue(GuitarStandBlock.FACING, Direction.NORTH)
                .setValue(GuitarStandBlock.HAS_GUITAR, !instrument.isEmpty())
                .setValue(GuitarStandBlock.CUSTOM_INSTRUMENT, !instrument.isEmpty() && !instrument.is(ModRegistry.ELECTRIC_GUITAR.get()));
        BlockState upper = base.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER);
        helper.getLevel().setBlock(lower, base, 3);
        helper.getLevel().setBlock(lower.above(), upper, 3);
        if (!instrument.isEmpty()) {
            if (!(helper.getLevel().getBlockEntity(lower) instanceof InstrumentStorageBlockEntity storage)) {
                helper.fail("Guitar stand did not create its storage block entity"); return false;
            }
            storage.setInstrument(instrument);
        }
        return true;
    }

    private static void prepareNeeds(MusicianEntity musician) {
        CompoundTag needs = new CompoundTag();
        needs.putInt("Food", 20);
        needs.putInt("Rest", 20);
        musician.getPersistentData().put("WapiticraftNeeds", needs);
    }

    private static void runRealPracticeTicks(GameTestHelper helper, GuitarPracticeGoal goal,
            MusicianEntity musician, BlockPos stand, int elapsed, int duration) {
        helper.runAfterDelay(1, () -> {
            boolean canContinue = goal.canContinueToUse();
            if (elapsed % 20 == 0) {
                var level = helper.getLevel();
                long day = Math.floorDiv(level.getDayTime(), 24_000L);
                ItemStack hand = musician.getItemBySlot(EquipmentSlot.MAINHAND);
                LOGGER.info("Strat fatigue GameTest heartbeat elapsed={} gameTime={} dayTime={} "
                                + "phase={} canContinue={} xp={} fatigue={} dailyQuota={} practiceTicks={} "
                                + "mainHand={}x{} chunkLoaded={} entityRemoved={}",
                        elapsed, level.getGameTime(), level.getDayTime(),
                        goal.isPractisingPhase() ? "PRACTISING" : goal.isReturningPhase() ? "RETURNING" : "NONE",
                        canContinue, MusicianPractice.guitarXp(musician), MusicianPractice.fatigue(musician),
                        MusicianPractice.dailyPracticeTicksUsed(musician, day), MusicianPractice.practiceTicks(musician),
                        BuiltInRegistries.ITEM.getKey(hand.getItem()), hand.getCount(),
                        level.hasChunkAt(musician.blockPosition()), musician.isRemoved());
            }
            if (!canContinue) {
                helper.fail("Practice unexpectedly stopped before the fatigue threshold at tick " + elapsed
                        + "; phase=" + goal.returnDiagnostics());
                return;
            }
            goal.tick();
            if (elapsed == MusicianPractice.PRACTICE_XP_INTERVAL_TICKS) {
                if (!GuitarPracticeGoal.isWapitiStrat(musician.getItemBySlot(EquipmentSlot.MAINHAND))
                        || !musician.isGuitarPracticing() || !goal.isPractisingPhase()
                        || MusicianPractice.guitarXp(musician) != 20L
                        || MusicianPractice.practiceTicks(musician) != 0L
                        || MusicianPractice.fatigue(musician) != 28) {
                    helper.fail("After one real practice interval the Strat must remain held and practice continue below the fatigue threshold");
                    return;
                }
            }
            if (elapsed == 2 * MusicianPractice.PRACTICE_XP_INTERVAL_TICKS
                    && (!GuitarPracticeGoal.isWapitiStrat(musician.getItemBySlot(EquipmentSlot.MAINHAND))
                    || !musician.isGuitarPracticing() || !goal.isPractisingPhase()
                    || MusicianPractice.guitarXp(musician) != 21L
                    || MusicianPractice.fatigue(musician) != 36)) {
                helper.fail("The goal must continue practicing through two XP intervals before the fatigue gate");
                return;
            }
            if (elapsed >= duration) {
                int dailyTicks = MusicianPractice.dailyPracticeTicksUsed(musician,
                        Math.floorDiv(helper.getLevel().getDayTime(), 24_000L));
                if (!GuitarPracticeGoal.isWapitiStrat(musician.getItemBySlot(EquipmentSlot.MAINHAND))
                        || !goal.isReturningPhase() || musician.isGuitarPracticing()
                        || musician.guitarPracticeActivity() != 0.0F
                || MusicianPractice.guitarXp(musician) != 22L
                        || MusicianPractice.practiceTicks(musician) != 0L
                        || MusicianPractice.fatigue(musician) < MusicianPractice.PRACTICE_STOP_FATIGUE
                        || dailyTicks != duration) {
                    helper.fail("The fatigue gate must stop practice and begin return only after the XP interval; "
                            + goal.returnDiagnostics() + ", XP=" + MusicianPractice.guitarXp(musician)
                            + ", fatigue=" + MusicianPractice.fatigue(musician) + ", dailyTicks=" + dailyTicks);
                    return;
                }
                goal.tick(); // Complete the return transaction at the remembered, now-empty source stand.
                if (!musician.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()
                        || !(helper.getLevel().getBlockEntity(stand) instanceof InstrumentStorageBlockEntity storage)
                        || !GuitarPracticeGoal.isWapitiStrat(storage.instrument())
                        || storage.instrument().getCount() != 1
                        || goal.isReturningPhase()
                        || !helper.getLevel().getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(stand).inflate(4)).isEmpty()) {
                    helper.fail("Fatigue return must transactionally restore exactly one Strat to the stand without a drop; "
                            + goal.returnDiagnostics());
                    return;
                }
                helper.succeed();
                LOGGER.info("Strat fatigue GameTest completed elapsed={} finalXP={} fatigue={} dailyQuota={}",
                        elapsed, MusicianPractice.guitarXp(musician), MusicianPractice.fatigue(musician), dailyTicks);
                return;
            }
            runRealPracticeTicks(helper, goal, musician, stand, elapsed + 1, duration);
        });
    }

    private static void waitUntilSleepingAfterReturn(GameTestHelper helper, MusicianEntity musician, BlockPos origin,
            BlockPos bedHead, BlockPos returnStand, boolean expectDrop, Set<UUID> priorStratDrops, int elapsed) {
        helper.runAfterDelay(1, () -> {
            try {
            ItemStack hand = musician.getItemBySlot(EquipmentSlot.MAINHAND);
            boolean returned = returnStand != null
                    && helper.getLevel().getBlockEntity(returnStand) instanceof InstrumentStorageBlockEntity storage
                    && GuitarPracticeGoal.isWapitiStrat(storage.instrument()) && storage.instrument().getCount() == 1;
            List<ItemEntity> stratDrops = helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                    new net.minecraft.world.phys.AABB(origin).inflate(12)).stream()
                    .filter(item -> GuitarPracticeGoal.isWapitiStrat(item.getItem()))
                    .filter(item -> !priorStratDrops.contains(item.getUUID())).toList();
            boolean instrumentTransferComplete = expectDrop
                    ? stratDrops.size() == 1 && stratDrops.get(0).getItem().getCount() == 1
                    : returned;
            var activeSleepGoal = musician.goalSelector.getAvailableGoals().stream()
                    .filter(wrapped -> wrapped.getGoal() instanceof GuitarSleepReturnGoal)
                    .findFirst().orElse(null);
            if (instrumentTransferComplete && !musician.isSleeping()
                    && (activeSleepGoal == null || !activeSleepGoal.isRunning())) {
                helper.fail("The same high-priority bedtime goal must keep routing to the bed after instrument transfer; "
                        + "returned=" + returned + ", dropped=" + stratDrops.size()
                        + ", position=" + musician.blockPosition() + ", navTarget="
                        + musician.getNavigation().getTargetPos());
                return;
            }
            if (musician.isSleeping()) {
                boolean storageExpected = expectDrop ? !returned : returned;
                boolean dropsExpected = expectDrop ? stratDrops.size() == 1 && stratDrops.get(0).getItem().getCount() == 1
                        : stratDrops.isEmpty();
                var bedtimeGoal = musician.goalSelector.getAvailableGoals().stream()
                        .map(wrapped -> wrapped.getGoal())
                        .filter(GuitarSleepReturnGoal.class::isInstance)
                        .map(GuitarSleepReturnGoal.class::cast).findFirst().orElse(null);
                BlockPos storedApproach = bedtimeGoal == null ? null : bedtimeGoal.lastStoredApproach();
                int approachDx = storedApproach == null || returnStand == null ? Integer.MAX_VALUE
                        : storedApproach.getX() - returnStand.getX();
                int approachDz = storedApproach == null || returnStand == null ? Integer.MAX_VALUE
                        : storedApproach.getZ() - returnStand.getZ();
                boolean standApproachRecorded = expectDrop || (storedApproach != null
                        && storedApproach.getY() == returnStand.getY()
                        && (approachDx != 0 || approachDz != 0)
                        && approachDx * approachDx + approachDz * approachDz <= 9);
                if (!hand.isEmpty() || !storageExpected || !dropsExpected || musician.isGuitarPracticing()
                        || musician.guitarPracticeActivity() != 0.0F || !standApproachRecorded) {
                    helper.fail("Musician began sleeping before returning the Strat; hand="
                            + BuiltInRegistries.ITEM.getKey(hand.getItem()) + " x" + hand.getCount()
                            + ", returned=" + returned + ", dropped=" + stratDrops.size()
                            + ", practicing=" + musician.isGuitarPracticing()
                            + ", activity=" + musician.guitarPracticeActivity()
                            + ", storedApproach=" + storedApproach);
                    return;
                }
                helper.succeed();
                return;
            }
            if (elapsed > 5 && GuitarPracticeGoal.isWapitiStrat(hand) && !musician.isGuitarPracticing()
                    && !MusicianNeeds.sleepReturnRequested(musician)) {
                helper.fail("Night sleep intent was not held while the Strat return was pending at tick " + elapsed);
                return;
            }
            if (elapsed >= 500) {
                var sleepGoal = musician.goalSelector.getAvailableGoals().stream()
                        .filter(wrapped -> wrapped.getGoal() instanceof GuitarSleepReturnGoal).findFirst().orElse(null);
                var path = musician.getNavigation().getPath();
                String diagnostic = "Musician did not return the Strat then sleep before timeout; hand="
                        + BuiltInRegistries.ITEM.getKey(hand.getItem()) + " x" + hand.getCount()
                        + ", returned=" + returned + ", sleeping=" + musician.isSleeping()
                        + ", sleepRequest=" + MusicianNeeds.sleepReturnRequested(musician)
                        + ", position=" + musician.blockPosition() + ", noAi=" + musician.isNoAi()
                        + ", sleepGoal=" + (sleepGoal == null ? "not-registered"
                            : "priority=" + sleepGoal.getPriority() + ", running=" + sleepGoal.isRunning()
                                + ", canUse=" + sleepGoal.canUse() + ", canContinue=" + sleepGoal.canContinueToUse()
                                + ", state=" + ((GuitarSleepReturnGoal) sleepGoal.getGoal()).diagnostics()
                                + ", bedPath=" + ((GuitarSleepReturnGoal) sleepGoal.getGoal())
                                        .bedNavigationDiagnostics())
                        + ", navDone=" + musician.getNavigation().isDone()
                        + ", navStuck=" + musician.getNavigation().isStuck()
                        + ", navTarget=" + musician.getNavigation().getTargetPos()
                        + ", path=" + (path == null ? "null" : "done=" + path.isDone() + ", nodes="
                            + path.getNodeCount() + ", nextIndex=" + path.getNextNodeIndex() + ", next="
                            + (path.getNextNodeIndex() >= 0 && path.getNextNodeIndex() < path.getNodeCount()
                                    ? path.getNodePos(path.getNextNodeIndex()) : "none"))
                        + ", restriction=" + musician.getRestrictCenter() + "/" + musician.getRestrictRadius()
                        + ", bed=" + bedHead + " state=" + helper.getLevel().getBlockState(bedHead)
                        + ", returnStand=" + (returnStand == null ? "none" : returnStand + " state=" + helper.getLevel().getBlockState(returnStand));
                LOGGER.error("Bedtime return GameTest timed out: {}", diagnostic);
                helper.fail("Musician did not return the Strat and sleep before tick 500; details are in latest.log.");
                return;
            }
            waitUntilSleepingAfterReturn(helper, musician, origin, bedHead, returnStand, expectDrop,
                    priorStratDrops, elapsed + 1);
            } catch (IndexOutOfBoundsException exception) {
                StringWriter trace = new StringWriter();
                exception.printStackTrace(new PrintWriter(trace));
                LOGGER.error("Index error in bedtime return test at tick {} for musician {}", elapsed,
                        musician.getUUID(), exception);
                helper.fail("Index error in bedtime return test at tick " + elapsed + "; stacktrace in latest.log.");
            }
        });
    }

    private static Set<UUID> existingStratDropIds(GameTestHelper helper, BlockPos origin) {
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(origin).inflate(12))
                .stream().filter(item -> GuitarPracticeGoal.isWapitiStrat(item.getItem()))
                .map(ItemEntity::getUUID).collect(java.util.stream.Collectors.toSet());
    }

    private static MusicianEntity createMusician(GameTestHelper helper, boolean recruited, BlockPos pos) {
        MusicianEntity musician = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (musician == null) { helper.fail("Could not create musician for guitar goal test"); return null; }
        musician.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        musician.setNoGravity(true);
        CompoundTag saved = new CompoundTag();
        saved.putBoolean("Recruited", recruited);
        musician.readAdditionalSaveData(saved);
        if (!helper.getLevel().addFreshEntity(musician)) {
            helper.fail("Could not add musician for guitar goal test"); return null;
        }
        musician.setNoAi(true);
        return musician;
    }
}
