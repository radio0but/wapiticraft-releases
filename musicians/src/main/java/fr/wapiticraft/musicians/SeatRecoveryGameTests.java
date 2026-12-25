package fr.wapiticraft.musicians;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
@GameTestHolder("wapiticraft_seat_qa")
@PrefixGameTestTemplate(false)
public final class SeatRecoveryGameTests {
    @GameTest(template = "empty", timeoutTicks=100)
    public static void musicianLeavesUnplannedCreateCushion(GameTestHelper h) {
        var l=h.getLevel();var seat=h.absolutePos(new BlockPos(2,1,2));
        for(var dir:Direction.Plane.HORIZONTAL)l.setBlockAndUpdate(seat.relative(dir).below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        l.setBlockAndUpdate(seat.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        var ordinary=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("create","cyan_seat"));
        l.setBlockAndUpdate(seat,ordinary.defaultBlockState());
        var musician=MusicianRegistry.MUSICIAN.get().create(l);h.assertTrue(musician!=null,"Musician created");
        musician.moveTo(seat.getX()+.5,seat.getY(),seat.getZ()+.5,0,0);l.addFreshEntity(musician);
        com.simibubi.create.content.contraptions.actors.seat.SeatBlock.sitDown(l,seat,musician);
        h.assertTrue(musician.isPassenger(),"Real Create cushion mounted");
        h.runAfterDelay(5,()->{h.assertTrue(!musician.isPassenger(),"Idle musician left ordinary cushion without player intervention");
            h.assertTrue(!musician.blockPosition().equals(seat),"Musician left original cushion");musician.discard();h.succeed();});
    }

    // Reuse the project's actual needs tests in the small survival suite.
    @GameTest(template="empty",timeoutTicks=260)
    public static void stockedFridgeConsumesRealFood(GameTestHelper h){
        MusicianNeedsGameTests.hungryMusicianWaitsForFoodThenConsumesOneItem(h);
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void realMealBeforeLethalTick(GameTestHelper h){
        MusicianNeedsGameTests.adjacentMealPreventsLethalStarvationAtDueTick(h);
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void genuineStarvationRemainsLethal(GameTestHelper h){
        MusicianNeedsGameTests.hardStarvationCanKillMusician(h);
    }
}
