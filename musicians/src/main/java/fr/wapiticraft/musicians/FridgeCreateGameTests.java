package fr.wapiticraft.musicians;

import java.util.UUID;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("wapiticraft_fridge_qa")
@PrefixGameTestTemplate(false)
public final class FridgeCreateGameTests {
    private static Block create(String id) { return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create",id)); }

    @GameTest(template="empty")
    public static void fridgeFacesPlayerInAllFourDirections(GameTestHelper h){
        var level=h.getLevel();
        var player=new ServerPlayer(level.getServer(),level,new GameProfile(UUID.randomUUID(),"FridgeQA"),ClientInformation.createDefault());
        var block=MusicianRegistry.FRIDGE.get();
        h.assertTrue(block.defaultBlockState().getValue(FridgeBlock.FACING)==Direction.NORTH,"Old fridges stay north");
        for(var direction:Direction.Plane.HORIZONTAL){
            var floor=new BlockPos(direction.get2DDataValue()+1,0,2);
            h.setBlock(floor,Blocks.STONE);
            var at=h.absolutePos(floor);
            player.setYRot(direction.toYRot());
            var stack=new ItemStack(MusicianRegistry.FRIDGE_ITEM.get());
            var hit=new BlockHitResult(Vec3.atCenterOf(at).add(0,.5,0),Direction.UP,at,false);
            var placement=new BlockPlaceContext(player,InteractionHand.MAIN_HAND,stack,hit);
            var placed=((FridgeBlock)block).getStateForPlacement(placement);
            var facing=direction.getOpposite();
            h.assertTrue(placed!=null&&placed.getValue(FridgeBlock.FACING)==facing,"Door must face the player: "+direction);
            level.setBlock(at.above(),placed,3);
            block.setPlacedBy(level,at.above(),placed,null,stack);
            var upper=level.getBlockState(at.above(2));
            h.assertTrue(upper.getValue(FridgeBlock.HALF)==DoubleBlockHalf.UPPER&&upper.getValue(FridgeBlock.FACING)==facing,
                "Top and bottom must share an orientation");
            h.assertTrue(upper.rotate(Rotation.CLOCKWISE_90).getValue(FridgeBlock.FACING)==facing.getClockWise(),
                "Structure rotation must rotate the door");
        }
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=180)
    public static void fanAndChuteFillMusiciansFridgeFromBelow(GameTestHelper h){
        var world=h.getLevel();
        var motor=new BlockPos(2,0,2);
        var fan=motor.above();
        var chute=fan.above();
        var fridge=chute.above();
        var facing=BlockStateProperties.FACING;
        h.setBlock(motor,create("creative_motor").defaultBlockState().setValue(facing,Direction.UP));
        h.setBlock(fan,create("encased_fan").defaultBlockState().setValue(facing,Direction.UP));
        h.setBlock(chute,create("chute"));
        var state=MusicianRegistry.FRIDGE.get().defaultBlockState().setValue(FridgeBlock.FACING,Direction.EAST);
        h.setBlock(fridge,state);
        h.setBlock(fridge.above(),state.setValue(FridgeBlock.HALF,DoubleBlockHalf.UPPER));
        var itemCapability=Capabilities.ItemHandler.BLOCK;
        var bottom=world.getCapability(itemCapability,h.absolutePos(fridge),Direction.DOWN);
        var top=world.getCapability(itemCapability,h.absolutePos(fridge.above()),Direction.UP);
        h.assertTrue(bottom!=null&&bottom==top,"Both halves must use the same stock");
        var invalid=new ItemStack(Items.COBBLESTONE);
        h.assertTrue(bottom.insertItem(0,invalid,true).is(Items.COBBLESTONE),"Non-food must be rejected");
        var drive=(com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity)world.getBlockEntity(h.absolutePos(motor));
        var fanEntity=(com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity)world.getBlockEntity(h.absolutePos(fan));
        var pipe=(com.simibubi.create.content.logistics.chute.ChuteBlockEntity)world.getBlockEntity(h.absolutePos(chute));
        h.startSequence().thenIdle(4).thenExecute(()->drive.generatedSpeed.setValue(128))
            .thenIdle(5).thenExecute(()->{
                if(fanEntity.getAirFlowDirection()!=Direction.UP)drive.generatedSpeed.setValue(-128);
            }).thenWaitUntil(()->h.assertTrue(pipe.getItemMotion()>0,"A powered fan must make the chute flow upward"))
            .thenExecute(()->pipe.setItem(new ItemStack(Items.BREAD,2),0.2f))
            .thenWaitUntil(()->h.assertTrue(bottom.getStackInSlot(0).is(Items.BREAD)&&bottom.getStackInSlot(0).getCount()==2,
                "The upward chute must put both breads inside the fridge"))
            .thenExecute(()->h.assertTrue(pipe.getItem().isEmpty(),"The chute must not keep a duplicate"))
            .thenSucceed();
    }
    @GameTest(template="empty",timeoutTicks=180)
    public static void createCanRestockShelfAndTicketPrinterFromBelow(GameTestHelper h){
        var world=h.getLevel();
        var shelf=BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("wapiticraft_settlers","shop_shelf"));
        var printer=BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("wapiticraft_settlers","ticket_printer"));
        if(shelf==Blocks.AIR) shelf=BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("wapiticraft_settlers","shop_display"));
        h.assertTrue(shelf!=Blocks.AIR&&printer!=Blocks.AIR,"Load the optional Settlers fixture for cross-mod automation");
        var states=java.util.List.of(shelf,printer);
        var stacks=java.util.List.of(new ItemStack(Items.BREAD,2),new ItemStack(Items.PAPER,3));
        var ports=new java.util.ArrayList<net.neoforged.neoforge.items.IItemHandler>();
        var drives=new java.util.ArrayList<com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity>();
        var fans=new java.util.ArrayList<com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity>();
        var pipes=new java.util.ArrayList<com.simibubi.create.content.logistics.chute.ChuteBlockEntity>();
        for(int i=0;i<2;i++){
            var at=new BlockPos(1+3*i,0,2);
            h.setBlock(at,create("creative_motor").defaultBlockState().setValue(BlockStateProperties.FACING,Direction.UP));
            h.setBlock(at.above(),create("encased_fan").defaultBlockState().setValue(BlockStateProperties.FACING,Direction.UP));
            h.setBlock(at.above(2),create("chute"));
            h.setBlock(at.above(3),states.get(i));
            var port=world.getCapability(Capabilities.ItemHandler.BLOCK,h.absolutePos(at.above(3)),Direction.DOWN);
            h.assertTrue(port!=null,"Automated block must expose a bottom item port");
            ports.add(port);
            drives.add((com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity)world.getBlockEntity(h.absolutePos(at)));
            fans.add((com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity)world.getBlockEntity(h.absolutePos(at.above())));
            pipes.add((com.simibubi.create.content.logistics.chute.ChuteBlockEntity)world.getBlockEntity(h.absolutePos(at.above(2))));
        }
        h.assertTrue(ports.get(1).insertItem(0,new ItemStack(Items.BREAD),true).is(Items.BREAD),
            "The ticket printer must still reject non-paper");
        h.startSequence().thenIdle(4).thenExecute(()->drives.forEach(d->d.generatedSpeed.setValue(128)))
            .thenIdle(5).thenExecute(()->{
                for(int i=0;i<2;i++)if(fans.get(i).getAirFlowDirection()!=Direction.UP)drives.get(i).generatedSpeed.setValue(-128);
            }).thenWaitUntil(()->h.assertTrue(pipes.stream().allMatch(pipe->pipe.getItemMotion()>0),"Both powered chutes flow upward"))
            .thenExecute(()->{for(int i=0;i<2;i++)pipes.get(i).setItem(stacks.get(i),0.2f);})
            .thenWaitUntil(()->{
                for(int i=0;i<2;i++){
                    var stocked=ports.get(i).getStackInSlot(0);
                    h.assertTrue(stocked.is(stacks.get(i).getItem())&&stocked.getCount()==stacks.get(i).getCount(),
                        "The shelf and printer must both take their stock from below");
                }
            }).thenSucceed();
    }
}
