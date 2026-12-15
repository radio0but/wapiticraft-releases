package fr.wapiticraft.settlers;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;

final class HomeFurniture extends Block implements EntityBlock {
    static final net.minecraft.world.level.block.state.properties.EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    static final net.minecraft.world.level.block.state.properties.DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    private final boolean fridge;
    HomeFurniture(Properties p, boolean fridge) {
        super(p);
        this.fridge=fridge;
        registerDefaultState(stateDefinition.any().setValue(HALF,DoubleBlockHalf.LOWER).setValue(FACING,Direction.NORTH));
    }
    boolean fridge() { return fridge; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) {
        b.add(HALF,FACING);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        var p=ctx.getClickedPos();
        var world=ctx.getLevel();
        return p.getY()+1 < world.getMaxBuildHeight() && world.getBlockState(p.above()).canBeReplaced()
            && world.getBlockState(p.below()).isFaceSturdy(world,p.below(),Direction.UP)
            ? defaultBlockState().setValue(FACING,ctx.getHorizontalDirection().getOpposite()) : null;
    }
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity placer,ItemStack stack) {
        if(!level.isClientSide()) level.setBlock(pos.above(),state.setValue(HALF,DoubleBlockHalf.UPPER),UPDATE_ALL);
    }
    @Override protected BlockState updateShape(BlockState state,Direction dir,BlockState neighbor,LevelAccessor world,BlockPos pos,BlockPos other) {
        boolean upper=state.getValue(HALF)==DoubleBlockHalf.UPPER;
        if(dir==(upper?Direction.DOWN:Direction.UP)) {
            if(!neighbor.is(this)||neighbor.getValue(HALF)==state.getValue(HALF)) return Blocks.AIR.defaultBlockState();
        } else if(!upper&&dir==Direction.DOWN&&!neighbor.isFaceSturdy(world,other,Direction.UP)) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state,dir,neighbor,world,pos,other);
    }
    @Override public HouseholdStock newBlockEntity(BlockPos pos,BlockState state) {
        return state.getValue(HALF)==DoubleBlockHalf.LOWER?new HouseholdStock(pos,state):null;
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit) {
        var root=state.getValue(HALF)==DoubleBlockHalf.UPPER?pos.below():pos;
        if(player instanceof ServerPlayer viewer && level.getBlockEntity(root) instanceof HouseholdStock stock) {
            var title=Component.translatable(getDescriptionId());
            viewer.openMenu(new SimpleMenuProvider((id,inv,p)->new HouseholdView(id,inv,stock),title));
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }
}
