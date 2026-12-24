package fr.wapiticraft.musicians;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Musicians.ID)
@PrefixGameTestTemplate(false)
public final class MusicianGameTests {
    private MusicianGameTests() {}

    @GameTest(template = "empty")
    public static void musicianProfilesAndSkillsAreStable(GameTestHelper helper) {
        if (MusicianProfiles.all().size() != 20) {
            helper.fail("Expected exactly 20 bundled musician profiles");
            return;
        }
        MusicianEntity musician = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (musician == null) {
            helper.fail("Could not create musician for profile test");
            return;
        }
        MusicianProfile assigned = MusicianProfiles.assignIfMissing(musician);
        String id = assigned.id();
        int startingGuitar = MusicianProfiles.skill(musician, MusicalSkill.GUITAR);
        MusicianProfiles.setSkill(musician, MusicalSkill.GUITAR, 97);
        if (MusicianProfiles.assignIfMissing(musician) != assigned
                || !MusicianProfiles.profileId(musician).equals(id)
                || MusicianProfiles.skill(musician, MusicalSkill.GUITAR) != 97) {
            helper.fail("Profile or skill changed after assignment");
            return;
        }
        for (MusicalSkill skill : MusicalSkill.values()) {
            int value = MusicianProfiles.skill(musician, skill);
            if (value < 0 || value > 100) {
                helper.fail("Invalid persisted skill value for " + skill.id());
                return;
            }
        }
        if (startingGuitar < 0 || assigned.biographyKey().isBlank() || assigned.dialogueSetId().isBlank()
                || MusicianProfiles.hungerIntervalTicks(musician) < 600) {
            helper.fail("Profile is missing biography, dialogue identity, skills, or food behavior");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void bedClaimsPersistAndAvoidConflicts(GameTestHelper helper) {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        MusicianNeeds.BedClaims claims = new MusicianNeeds.BedClaims();
        if (!claims.claim("first", alice, "Alex") || claims.claim("first", bob)) helper.fail("bed assigned twice");
        if (!claims.claim("second", alice, "Alex") || claims.owns("first", alice)) helper.fail("moving bed did not release old assignment");
        CompoundTag saved = claims.save(new CompoundTag(), helper.getLevel().registryAccess());
        MusicianNeeds.BedClaims loaded = MusicianNeeds.BedClaims.load(saved, helper.getLevel().registryAccess());
        if (!loaded.owns("second", alice) || !loaded.ownerName("second").equals("Alex") || loaded.claim("second", bob)) helper.fail("bed claim or owner name failed to survive save/load");
        CompoundTag legacy = new CompoundTag();
        CompoundTag oldBed = new CompoundTag(); oldBed.putString("Key", "legacy"); oldBed.putUUID("Owner", bob);
        net.minecraft.nbt.ListTag legacyBeds = new net.minecraft.nbt.ListTag(); legacyBeds.add(oldBed); legacy.put("Beds", legacyBeds);
        MusicianNeeds.BedClaims migrated = MusicianNeeds.BedClaims.load(legacy, helper.getLevel().registryAccess());
        if (!migrated.owns("legacy", bob) || !migrated.ownerName("legacy").isBlank()) helper.fail("legacy bed claim should load with an unknown-name fallback");
        loaded.release(alice);
        if (!loaded.claim("second", bob)) helper.fail("released bed remains reserved");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void musicianBedClaimClearsOnBlockReplacementAndShowsPhysicalState(GameTestHelper h) {
        var level=h.getLevel();
        var block=MusicianRegistry.MUSICIAN_BED.get();
        var floor=new BlockPos(3,0,3);
        for(int x=2;x<=4;x++)for(int z=2;z<=4;z++){
            h.setBlock(new BlockPos(x,0,z),net.minecraft.world.level.block.Blocks.STONE);
            h.setBlock(new BlockPos(x,1,z),net.minecraft.world.level.block.Blocks.AIR);
        }
        var player=new net.minecraft.server.level.ServerPlayer(level.getServer(),level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"BedQA"),net.minecraft.server.level.ClientInformation.createDefault());
        var at=h.absolutePos(floor);
        for(var direction:Direction.Plane.HORIZONTAL){
            player.setYRot(direction.toYRot());
            var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(at).add(0,.5,0),Direction.UP,at,false);
            var ctx=new net.minecraft.world.item.context.BlockPlaceContext(player,net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(block),hit);
            var state=block.getStateForPlacement(ctx);
            h.assertTrue(state!=null&&state.getValue(MusicianBedBlock.FACING)==direction,"Bed placement matches look direction "+direction);
        }
        var foot=at.above();var head=foot.north();
        var state=block.defaultBlockState().setValue(MusicianBedBlock.FACING,Direction.NORTH);
        level.setBlock(foot,state,3);block.setPlacedBy(level,foot,state,null,ItemStack.EMPTY);
        var claims=MusicianNeeds.BedClaims.get(level); var id=UUID.randomUUID();var key=MusicianNeeds.bedKey(level,head);
        h.assertTrue(claims.claim(key,id,"Alex"),"Bed assignment");
        h.assertTrue(BedAssignmentNetwork.physicalStatus(level,head).endsWith("empty_now"),"Assigned but empty now");
        level.setBlock(head,level.getBlockState(head).setValue(MusicianBedBlock.OCCUPIED,true),3);
        h.assertTrue(BedAssignmentNetwork.physicalStatus(level,head).endsWith("sleeping_now"),"Physically occupied");
        h.assertTrue(claims.owns(key,id),"Occupancy bit does not clear claim");
        level.setBlock(foot,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
        h.assertTrue(claims.owner(key)==null&&claims.ownerName(key).isBlank(),"Non-player removal clears claim and name");
        h.assertTrue(level.getBlockState(head).isAir(),"Matching bed half removed");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void fridgeAutomationFiltersAndExtracts(GameTestHelper helper) {
        FridgeBlockEntity fridge = new FridgeBlockEntity(BlockPos.ZERO, MusicianRegistry.FRIDGE.get().defaultBlockState());
        var inventory = fridge.itemHandler();
        ItemStack rejected = inventory.insertItem(0, new ItemStack(Items.COBBLESTONE, 3), false);
        if (rejected.getCount() != 3 || !inventory.getStackInSlot(0).isEmpty()) helper.fail("non-food entered fridge");
        ItemStack remaining = inventory.insertItem(0, new ItemStack(Items.APPLE, 3), false);
        if (!remaining.isEmpty() || inventory.getStackInSlot(0).getCount() != 3) helper.fail("food was not inserted");
        ItemStack extracted = inventory.extractItem(0, 2, false);
        if (!extracted.is(Items.APPLE) || extracted.getCount() != 2 || inventory.getStackInSlot(0).getCount() != 1) helper.fail("food was not extracted");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void musicianBedHasTwoPartsAndNoVanillaBlockEntity(GameTestHelper helper) {
        BlockPos foot = new BlockPos(2, 1, 2);
        helper.setBlock(new BlockPos(2, 0, 2), net.minecraft.world.level.block.Blocks.STONE);
        helper.setBlock(new BlockPos(2, 0, 1), net.minecraft.world.level.block.Blocks.STONE);
        var footPlacement = MusicianRegistry.MUSICIAN_BED.get().defaultBlockState()
                .setValue(MusicianBedBlock.FACING, Direction.NORTH)
                .setValue(MusicianBedBlock.PART, BedPart.FOOT)
                .setValue(MusicianBedBlock.OCCUPIED, false);
        helper.setBlock(foot, footPlacement);
        MusicianRegistry.MUSICIAN_BED.get().setPlacedBy(helper.getLevel(), helper.absolutePos(foot), footPlacement, null, ItemStack.EMPTY);

        var footState = helper.getBlockState(foot);
        if (!footState.is(MusicianRegistry.MUSICIAN_BED.get())
                || footState.getValue(MusicianBedBlock.PART) != BedPart.FOOT) {
            helper.fail("Musician bed foot was not placed");
            return;
        }
        BlockPos head = foot.relative(footState.getValue(MusicianBedBlock.FACING));
        var headState = helper.getBlockState(head);
        if (!headState.is(MusicianRegistry.MUSICIAN_BED.get())
                || headState.getValue(MusicianBedBlock.PART) != BedPart.HEAD) {
            helper.fail("Musician bed head was not placed at " + head + "; facing="
                    + footState.getValue(MusicianBedBlock.FACING) + "; found=" + headState
                    + "; foot=" + footState + "; footPos=" + foot);
            return;
        }
        if (helper.getLevel().getBlockEntity(helper.absolutePos(foot)) != null
                || helper.getLevel().getBlockEntity(helper.absolutePos(head)) != null) {
            helper.fail("Musician bed must not create vanilla BedBlockEntity");
            return;
        }
        helper.getLevel().destroyBlock(helper.absolutePos(foot), true, null);
        if (!helper.getBlockState(head).isAir()) {
            helper.fail("Breaking the foot did not remove the head");
            return;
        }
        var drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                new AABB(helper.absolutePos(foot)).inflate(2), entity -> entity.getItem().is(MusicianRegistry.MUSICIAN_BED_ITEM.get()));
        if (drops.size() != 1) {
            helper.fail("Breaking either half must drop exactly one musician bed, got " + drops.size());
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void musicianCanRemainSleepingOnCustomBed(GameTestHelper helper) {
        BlockPos foot = new BlockPos(2, 1, 2);
        helper.setBlock(new BlockPos(2, 0, 2), net.minecraft.world.level.block.Blocks.STONE);
        helper.setBlock(new BlockPos(2, 0, 1), net.minecraft.world.level.block.Blocks.STONE);
        var footState = MusicianRegistry.MUSICIAN_BED.get().defaultBlockState()
                .setValue(MusicianBedBlock.FACING, Direction.NORTH)
                .setValue(MusicianBedBlock.PART, BedPart.FOOT)
                .setValue(MusicianBedBlock.OCCUPIED, false);
        helper.setBlock(foot, footState);
        BlockPos absoluteFoot = helper.absolutePos(foot);
        MusicianRegistry.MUSICIAN_BED.get().setPlacedBy(helper.getLevel(), absoluteFoot, footState, null, ItemStack.EMPTY);
        BlockPos head = absoluteFoot.relative(Direction.NORTH);
        MusicianEntity musician = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (musician == null) { helper.fail("Could not create musician for sleep test"); return; }
        musician.setPos(head.getX() + .5, head.getY(), head.getZ() + .5);
        helper.getLevel().addFreshEntity(musician);
        musician.startSleeping(head);
        if (!musician.isSleeping() || !helper.getLevel().getBlockState(head).getValue(MusicianBedBlock.OCCUPIED)) {
            helper.fail("Custom bed did not accept the musician as a sleeper");
            return;
        }
        double x = musician.getX(), y = musician.getY(), z = musician.getZ();
        musician.setDeltaMovement(0.4, 0.2, -0.4);
        for (int tick = 1; tick <= 40; tick++) {
            int elapsed = tick;
            helper.runAfterDelay(tick, () -> {
                if (!musician.isSleeping()) helper.fail("Musician woke during sleep test at tick " + elapsed);
                else if (musician.distanceToSqr(x, y, z) > 1.0e-8)
                    helper.fail("Sleeping musician drifted from the bed at tick " + elapsed);
                else if (elapsed == 40) helper.succeed();
            });
        }
    }

    @GameTest(template = "empty")
    public static void vanillaBedsAreNotMusicBeds(GameTestHelper helper) {
        if (MusicianNeeds.isSupportedBed(net.minecraft.world.level.block.Blocks.RED_BED.defaultBlockState())) {
            helper.fail("Vanilla beds must not open musician assignment or be reserved");
            return;
        }
        helper.succeed();
    }
}
