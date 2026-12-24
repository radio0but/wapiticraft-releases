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

@GameTestHolder("wapiticraft_bed_qa")
@PrefixGameTestTemplate(false)
public final class BedUxGameTests {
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
}
