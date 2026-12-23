package fr.wapiticraft.musicians;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("wapiticraft_show_route")
@PrefixGameTestTemplate(false)
public final class ShowRouteGameTests {
    private ShowRouteGameTests() {}

    @GameTest(template = "route", timeoutTicks = 600)
    public static void musicianDetoursViaDoor(GameTestHelper helper) {
        for (int x = 0; x <= 8; x++) for (int z = 0; z <= 26; z++) {
            helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            if (x != 0 && x != 8 && z != 0 && z != 26 && x != 4) continue;
            for (int y = 1; y <= 3; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
        }
        var door = new BlockPos(4, 1, 23);
        var state = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST);
        var start = new BlockPos(3, 1, 2);
        var target = helper.absolutePos(new BlockPos(5, 1, 2));
        var npc = helper.spawn(MusicianRegistry.MUSICIAN.get(), start);
        npc.setNoAi(true);
        helper.runAfterDelay(4, () -> {
            npc.setOnGround(true);
            helper.assertTrue(!ShowTravelGoal.navigateExactly(npc, target),
                    "A sealed wall must not yield a complete route");
            helper.setBlock(door.above(), Blocks.AIR);
            helper.setBlock(door, state);
            helper.setBlock(door.above(), state.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
            helper.assertTrue(ShowTravelGoal.navigateExactly(npc, target),
                    "A closed wooden door must provide a detour: "
                            + helper.getBlockState(door) + " / " + helper.getBlockState(door.above())
                            + ", start=" + npc.blockPosition() + ", target=" + target
                            + ", door=" + helper.absolutePos(door));
            var path = npc.getNavigation().getPath();
            var waypoint = helper.absolutePos(door);
            boolean usesDoor = false;
            for (int i = 0; i < path.getNodeCount(); i++) {
                if (path.getNodePos(i).equals(waypoint)) usesDoor = true;
            }
            helper.assertTrue(usesDoor, "The route must use the door around the separating wall");
            helper.setBlock(door, state.setValue(DoorBlock.OPEN, true));
            helper.setBlock(door.above(), state.setValue(DoorBlock.OPEN, true)
                    .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
            npc.getNavigation().stop();
            helper.assertTrue(ShowTravelGoal.navigateExactly(npc, target),
                    "The open door must also provide a detour");
            helper.setBlock(door, state);
            helper.setBlock(door.above(), state.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
            npc.getNavigation().stop();
            npc.goalSelector.removeAllGoals(goal -> !(goal instanceof net.minecraft.world.entity.ai.goal.OpenDoorGoal));
            npc.setNoAi(false);
            helper.assertTrue(ShowTravelGoal.navigateExactly(npc, target), "The musician must start walking");
            helper.succeedWhen(() -> helper.assertTrue(npc.blockPosition().equals(target),
                    "The musician must reach the other room through the wooden door"));
        });
    }

    @GameTest(template = "route", timeoutTicks = 200)
    public static void showGuitarReturnsToStandOutsideHome(GameTestHelper helper) {
        var level = helper.getLevel();
        for (int x = 1; x <= 7; x++) {
            helper.setBlock(new BlockPos(x, 0, 2), Blocks.STONE);
        }
        var stand = new BlockPos(6, 1, 2);
        var absolute = helper.absolutePos(stand);
        helper.setBlock(stand.below(), MusicianRegistry.STAGE_TILE.get());
        var state = fr.wapiticraft.tools.ModRegistry.GUITAR_STAND.get().defaultBlockState()
                .setValue(fr.wapiticraft.tools.GuitarStandBlock.FACING, Direction.WEST);
        helper.setBlock(stand, state);
        helper.setBlock(stand.above(), state.setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF,
                DoubleBlockHalf.UPPER));
        var npc = helper.spawn(MusicianRegistry.MUSICIAN.get(), new BlockPos(2, 1, 2));
        npc.goalSelector.removeAllGoals(goal -> !(goal instanceof GuitarPracticeGoal));
        npc.restrictTo(npc.blockPosition(), 1);
        var guitar = fr.wapiticraft.tools.ModRegistry.ELECTRIC_GUITAR.get();
        npc.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                new net.minecraft.world.item.ItemStack(guitar));
        MusicianPractice.rememberReturnStand(npc, level, absolute);
        MusicianPractice.markPendingCommitReturn(npc);
        helper.succeedWhen(() -> {
            helper.assertTrue(level.getBlockEntity(absolute) instanceof fr.wapiticraft.tools.InstrumentStorageBlockEntity storage
                    && storage.instrument().is(guitar) && storage.instrument().getCount() == 1,
                    "One borrowed guitar must return to the original stage stand");
            helper.assertTrue(npc.getMainHandItem().isEmpty() && !MusicianPractice.hasPendingCommitReturn(npc),
                    "The return must clear the hand and pending state");
        });
    }

    @GameTest(template="route",timeoutTicks=100)
    public static void displacedStandingMusicianWalksBackToMat(GameTestHelper h){
        for(int x=1;x<=7;x++)for(int z=1;z<=5;z++)h.setBlock(new BlockPos(x,0,z),Blocks.STONE);
        var mat=new BlockPos(4,1,3);
        var absolute=h.absolutePos(mat);
        h.setBlock(mat,MusicianRegistry.STAGE_POSITION_MAT.get());
        var npc=h.spawn(MusicianRegistry.MUSICIAN.get(),mat.south());
        npc.goalSelector.removeAllGoals(g->true);
        h.runAfterDelay(4,()->{
            npc.setOnGround(true);
            h.assertTrue(ShowTravelGoal.recenterStandingMusician(npc,h.getLevel(),absolute),"A nearby unobstructed mat must allow direct walking");
            h.succeedWhen(()->{
                boolean arrived=npc.blockPosition().equals(absolute)&&npc.distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(absolute))<=0.16;
                if(!arrived)ShowTravelGoal.recenterStandingMusician(npc,h.getLevel(),absolute);
                h.assertTrue(arrived,"Walk back to center of mat: "+npc.position());
            });
        });
    }

    @GameTest(template="route")
    public static void microphoneDoesNotBlockMovement(GameTestHelper h){
        var level=h.getLevel();var p=h.absolutePos(new BlockPos(4,1,2));
        for(var dir:net.minecraft.core.Direction.Plane.HORIZONTAL){
            var state=fr.wapiticraft.tools.ModRegistry.MICROPHONE.get().defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,dir);
            level.setBlockAndUpdate(p,state);
            h.assertTrue(state.getCollisionShape(level,p).isEmpty(),"Mic stand must not obstruct a musician or path in any orientation");
            h.assertTrue(!state.getShape(level,p).isEmpty(),"Mic remains targetable visually and for interaction");
        }
        h.succeed();
    }

    @GameTest(template = "route", timeoutTicks = 300)
    public static void communityRecallLeavesCreateSeat(GameTestHelper h){
        var level=h.getLevel();for(int x=1;x<=7;x++)for(int z=1;z<=4;z++)h.setBlock(new BlockPos(x,0,z),Blocks.STONE);
        var chair=new BlockPos(2,1,2);var home=h.absolutePos(new BlockPos(6,1,2));
        var ordinary=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("create","green_seat"));
        h.setBlock(chair,ordinary);var npc=h.spawn(MusicianRegistry.MUSICIAN.get(),chair);
        var saved=new net.minecraft.nbt.CompoundTag();npc.addAdditionalSaveData(saved);saved.putBoolean("Recruited",true);
        npc.readAdditionalSaveData(saved);npc.restrictTo(home,16);npc.goalSelector.removeAllGoals(goal->!(goal instanceof MusicianCommunityWalkGoal));
        var outing=new net.minecraft.nbt.CompoundTag();outing.putBoolean("Away",true);outing.putBoolean("Returning",true);outing.putLong("Day",Math.floorDiv(level.getDayTime(),24000));
        npc.getPersistentData().put("WapiticraftCommunityWalk",outing);
        com.simibubi.create.content.contraptions.actors.seat.SeatBlock.sitDown(level,h.absolutePos(chair),npc);
        h.assertTrue(npc.isPassenger(),"Recall starts while mounted on Create seat");
        h.succeedWhen(()->h.assertTrue(!npc.isPassenger()&&!outing.getBoolean("Away")&&npc.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(home))<=8,
            "Musician returns from ordinary cushion to home: "+npc.position()+" passenger="+npc.isPassenger()));
    }

    @GameTest(template = "route", timeoutTicks = 300)
    public static void singerLeavesCreateSeatForShow(GameTestHelper h){
        var level=h.getLevel();
        for(int x=1;x<=7;x++)for(int z=1;z<=4;z++)h.setBlock(new BlockPos(x,0,z),Blocks.STONE);
        var mat=new BlockPos(6,1,2);var microphone=mat.south();var chair=new BlockPos(2,1,2);
        h.setBlock(mat.below(),MusicianRegistry.STAGE_TILE.get());h.setBlock(microphone.below(),MusicianRegistry.STAGE_TILE.get());
        h.setBlock(mat,MusicianRegistry.STAGE_POSITION_MAT.get().defaultBlockState().setValue(StagePositionMat.SINGER,true));
        h.setBlock(microphone,fr.wapiticraft.tools.ModRegistry.MICROPHONE.get());
        var ordinary=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("create","green_seat"));
        h.setBlock(chair,ordinary);var npc=h.spawn(MusicianRegistry.MUSICIAN.get(),chair);
        npc.goalSelector.removeAllGoals(goal->!(goal instanceof ShowTravelGoal));
        npc.restrictTo(h.absolutePos(chair),16);
        MusicianProfiles.setSkill(npc,MusicalSkill.SINGING,100);
        com.simibubi.create.content.contraptions.actors.seat.SeatBlock.sitDown(level,h.absolutePos(chair),npc);
        h.assertTrue(npc.isPassenger()&&ShowTravelGoal.canLeaveSeat(npc),"Saved ordinary Create seat is allowed to yield");
        var id=java.util.UUID.randomUUID();var owner=java.util.UUID.randomUUID();var shows=ScheduledShowData.get(level);long now=level.getDayTime();
        shows.scheduleIfAbsent(id,owner,now,0,0);shows.setStage(id,owner,h.absolutePos(mat.below()));
        h.assertTrue(shows.startAt(id,now),"Show starts");npc.getPersistentData().putUUID("WapiticraftShowAssignment",id);
        h.succeedWhen(()->h.assertTrue(!npc.isPassenger()&&npc.isPerforming(),"Singer walks from seat to microphone without teleport: pos="+npc.position()+" target="+h.absolutePos(mat)+" passenger="+npc.isPassenger()+" onGround="+npc.onGround()+" path="+npc.getNavigation().getPath()+" performing="+npc.isPerforming()));
    }

    @GameTest(template = "route", timeoutTicks = 300)
    public static void cancelledShowSendsSingerHome(GameTestHelper helper) {
        var level = helper.getLevel();
        for (int x = 1; x <= 7; x++) {
            for (int z = 1; z <= 4; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        }
        var home = helper.absolutePos(new BlockPos(2, 1, 2));
        var mat = new BlockPos(6, 1, 2);
        var microphone = mat.south();
        helper.setBlock(mat.below(), MusicianRegistry.STAGE_TILE.get());
        helper.setBlock(microphone.below(), MusicianRegistry.STAGE_TILE.get());
        helper.setBlock(mat, MusicianRegistry.STAGE_POSITION_MAT.get().defaultBlockState()
                .setValue(StagePositionMat.SINGER, true));
        helper.setBlock(microphone, fr.wapiticraft.tools.ModRegistry.MICROPHONE.get());
        var npc = helper.spawn(MusicianRegistry.MUSICIAN.get(), mat);
        npc.goalSelector.removeAllGoals(goal -> !(goal instanceof ShowTravelGoal));
        npc.restrictTo(home, 16);
        MusicianProfiles.setSkill(npc, MusicalSkill.SINGING, 50);
        var contract = java.util.UUID.randomUUID();
        var owner = java.util.UUID.randomUUID();
        var data = ScheduledShowData.get(level);
        long now = level.getDayTime();
        data.scheduleIfAbsent(contract, owner, now, 0, 0);
        data.setStage(contract, owner, helper.absolutePos(mat.below()));
        data.startAt(contract, now);
        npc.getPersistentData().putUUID("WapiticraftShowAssignment", contract);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(npc.isPerforming(), "Singer must perform before cancellation"))
                .thenExecute(() -> helper.assertTrue(data.cancel(contract, owner), "The organizer must cancel the active show"))
                .thenWaitUntil(() -> helper.assertTrue(!npc.isPerforming()
                        && npc.distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(home)) <= 4.0,
                        "The singer must stop and walk back to their own group's home anchor"))
                .thenSucceed();
    }

    @GameTest(template = "route")
    public static void normalAndShortenedShowsHaveDistinctTerminalStates(GameTestHelper helper) {
        var data = new ScheduledShowData();
        var owner = java.util.UUID.randomUUID();
        var normal = java.util.UUID.randomUUID();
        var shortened = java.util.UUID.randomUUID();
        for (var contract : java.util.List.of(normal, shortened)) {
            data.scheduleIfAbsent(contract, owner, 100, 0, 0);
            data.setStage(contract, owner, BlockPos.ZERO);
            helper.assertTrue(!data.startAt(contract, 99), "Skill must not advance the scheduled start");
            helper.assertTrue(data.startAt(contract, 100), "Show starts at its scheduled time");
        }
        data.finishPlayback(normal);
        data.shortenPlayback(shortened);
        data.finishPlayback(shortened);
        helper.assertTrue(data.findByContract(normal).orElseThrow().status() == ScheduledShowData.Status.FINISHED,
                "Normal playback must finish normally");
        helper.assertTrue(data.findByContract(shortened).orElseThrow().status() == ScheduledShowData.Status.SHORTENED,
                "A later playback callback must not overwrite the shortened status");
        helper.assertTrue(ShowTravelGoal.performanceLimitTicks(5) < ShowTravelGoal.performanceLimitTicks(70),
                "Higher skill must allow a longer active performance");
        helper.succeed();
    }
}
