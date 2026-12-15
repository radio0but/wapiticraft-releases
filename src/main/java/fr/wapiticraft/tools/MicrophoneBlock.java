package fr.wapiticraft.tools;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A microphone on a low stand, opening the looper on the client. */
public final class MicrophoneBlock extends HorizontalDirectionalBlock {
    public static final MapCodec<MicrophoneBlock> CODEC = simpleCodec(MicrophoneBlock::new);
    private record Part(double x1,double y1,double z1,double x2,double y2,double z2) {}
    private static final java.util.List<Part> PARTS = java.util.List.of(
        new Part(3,0,3,13,1,13), new Part(7.25,1,7.25,8.75,21,8.75),
        new Part(6,21,6,10,28,10), new Part(7,22,5.8,9,27,6),
        new Part(3,2,5,7,6,7), new Part(3.5,2.5,4.9,6.5,5.5,5),
        new Part(9,2,5,13,6,7), new Part(9.5,2.5,4.9,12.5,5.5,5));
    private static final java.util.Map<Direction,VoxelShape> SHAPES = java.util.Map.of(
        Direction.NORTH, createShape(Direction.NORTH), Direction.EAST, createShape(Direction.EAST),
        Direction.SOUTH, createShape(Direction.SOUTH), Direction.WEST, createShape(Direction.WEST));
    public MicrophoneBlock(Properties properties) { super(properties); registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)); }
    @Override protected MapCodec<? extends HorizontalDirectionalBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) { return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite()); }
    @Override protected BlockState rotate(BlockState state, Rotation rotation) { return state.setValue(FACING, rotation.rotate(state.getValue(FACING))); }
    @Override protected BlockState mirror(BlockState state, Mirror mirror) { return state.rotate(mirror.getRotation(state.getValue(FACING))); }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    private static VoxelShape createShape(Direction facing) {
        VoxelShape shape = Shapes.empty();
        for (Part part : PARTS) {
            double x1=part.x1(),z1=part.z1(),x2=part.x2(),z2=part.z2();
            switch (facing) {
                case EAST -> { double nx1=16-z2,nx2=16-z1; z1=x1; z2=x2; x1=nx1; x2=nx2; }
                case SOUTH -> { double nx1=16-x2,nx2=16-x1,nz1=16-z2,nz2=16-z1; x1=nx1; x2=nx2; z1=nz1; z2=nz2; }
                case WEST -> { double nx1=z1,nx2=z2,nz1=16-x2,nz2=16-x1; x1=nx1; x2=nx2; z1=nz1; z2=nz2; }
                default -> { }
            }
            shape=Shapes.or(shape,Block.box(x1,part.y1(),z1,x2,part.y2(),z2));
        }
        return shape;
    }
    @Override protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return player.isShiftKeyDown() ? ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION : ItemInteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return player.isShiftKeyDown() ? InteractionResult.PASS : InteractionResult.sidedSuccess(level.isClientSide);
    }
}
