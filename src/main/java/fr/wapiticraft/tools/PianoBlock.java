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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;

/** Two-block-tall piano sections; neighboring sections share an uninterrupted keyboard. */
public final class PianoBlock extends BaseEntityBlock {
    public static final MapCodec<PianoBlock> CODEC = simpleCodec(PianoBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    public static final BooleanProperty LEFT = BooleanProperty.create("left");
    public static final BooleanProperty RIGHT = BooleanProperty.create("right");

    public PianoBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)
            .setValue(HALF, DoubleBlockHalf.LOWER).setValue(LEFT, false).setValue(RIGHT, false));
    }

    @Override public MapCodec<PianoBlock> codec() { return CODEC; }

    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PianoBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide
            ? createTickerHelper(type, ModRegistry.PIANO_ENTITY.get(), PianoBlockEntity::clientTick) : null;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HALF, LEFT, RIGHT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        if (!context.getLevel().getBlockState(pos.above()).canBeReplaced(context)) return null;
        Direction facing = context.getHorizontalDirection().getOpposite();
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockState neighbor = context.getLevel().getBlockState(pos.relative(side));
            if (!(neighbor.getBlock() instanceof PianoBlock)) continue;
            Direction neighborFacing = neighbor.getValue(FACING);
            if (side == neighborFacing.getClockWise() || side == neighborFacing.getCounterClockWise()) {
                facing = neighborFacing;
                break;
            }
        }
        return defaultBlockState().setValue(FACING, facing);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                            net.minecraft.world.entity.LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide) return;
        BlockPos upperPos = pos.above();
        if (level.getBlockState(upperPos).canBeReplaced()) {
            level.setBlock(upperPos, state.setValue(HALF, DoubleBlockHalf.UPPER), Block.UPDATE_ALL);
            updateConnectedSections(level, pos);
            updateConnectedSections(level, upperPos);
        }
    }

    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        if (state.getValue(HALF) == DoubleBlockHalf.UPPER) {
            BlockState below = level.getBlockState(pos.below());
            return below.is(this) && below.getValue(HALF) == DoubleBlockHalf.LOWER
                && below.getValue(FACING) == state.getValue(FACING);
        }
        return level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP);
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block sourceBlock,
                                BlockPos sourcePos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, sourceBlock, sourcePos, movedByPiston);
        if (!level.isClientSide) updateConnectedSections(level, pos);
    }

    /** Recompute end caps on a row of matching piano sections without causing neighbor-update recursion. */
    private static void updateConnectedSections(Level level, BlockPos origin) {
        BlockState originState = level.getBlockState(origin);
        if (!(originState.getBlock() instanceof PianoBlock)) return;
        Direction right = originState.getValue(FACING).getClockWise();
        Direction left = right.getOpposite();
        DoubleBlockHalf half = originState.getValue(HALF);
        Direction facing = originState.getValue(FACING);
        BlockPos first = origin;
        for (int i = 0; i < 256; i++) {
            BlockPos candidate = first.relative(left);
            BlockState candidateState = level.getBlockState(candidate);
            if (!isSameSection(candidateState, facing, half)) break;
            first = candidate;
        }
        BlockPos cursor = first;
        for (int i = 0; i < 256; i++) {
            BlockState current = level.getBlockState(cursor);
            if (!isSameSection(current, facing, half)) break;
            BlockState before = level.getBlockState(cursor.relative(left));
            BlockState after = level.getBlockState(cursor.relative(right));
            boolean hasLeft = isSameSection(before, facing, half);
            boolean hasRight = isSameSection(after, facing, half);
            if (current.getValue(LEFT) != hasLeft || current.getValue(RIGHT) != hasRight) {
                level.setBlock(cursor, current.setValue(LEFT, hasLeft).setValue(RIGHT, hasRight), Block.UPDATE_CLIENTS);
            }
            cursor = cursor.relative(right);
        }
        if (!level.isClientSide && half == DoubleBlockHalf.LOWER && level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            FrequencyNetwork.reconcilePianoAssembly(serverLevel, assemblySections(level, first));
        }
    }

    private static boolean isSameSection(BlockState state, Direction facing, DoubleBlockHalf half) {
        return state.getBlock() instanceof PianoBlock && state.getValue(FACING) == facing && state.getValue(HALF) == half;
    }

    /** Returns every lower block of the assembled piano row, beginning at its physical left end. */
    public static java.util.List<BlockPos> assemblySections(Level level, BlockPos pianoPos) {
        BlockState state = level.getBlockState(pianoPos);
        if (!(state.getBlock() instanceof PianoBlock)) return java.util.List.of();
        if (state.getValue(HALF) == DoubleBlockHalf.UPPER) {
            pianoPos = pianoPos.below();
            state = level.getBlockState(pianoPos);
        }
        Direction facing = state.getValue(FACING);
        Direction left = facing.getCounterClockWise();
        Direction right = facing.getClockWise();
        BlockPos first = pianoPos;
        for (int i = 0; i < 256; i++) {
            BlockPos previous = first.relative(left);
            if (!isSameSection(level.getBlockState(previous), facing, DoubleBlockHalf.LOWER)) break;
            first = previous;
        }
        java.util.ArrayList<BlockPos> result = new java.util.ArrayList<>();
        BlockPos cursor = first;
        for (int i = 0; i < 256 && isSameSection(level.getBlockState(cursor), facing, DoubleBlockHalf.LOWER); i++) {
            result.add(cursor.immutable());
            cursor = cursor.relative(right);
        }
        return java.util.List.copyOf(result);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean movedByPiston) {
        if (state.getBlock() != replacement.getBlock()) {
            if (!level.isClientSide && !movedByPiston) {
                BlockPos partner = state.getValue(HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
                if (level.getBlockState(partner).is(this)) level.destroyBlock(partner, false);
                updateConnectedSections(level, pos.relative(state.getValue(FACING).getClockWise()));
                updateConnectedSections(level, pos.relative(state.getValue(FACING).getCounterClockWise()));
            }
            super.onRemove(state, level, pos, replacement, movedByPiston);
        }
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
