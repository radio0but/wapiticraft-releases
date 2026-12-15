package fr.wapiticraft.settlers;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A two-block bed with ordinary block models; only residents choose and use it. */
final class SettlerBed extends HorizontalDirectionalBlock {
    private static final MapCodec<SettlerBed> CODEC = simpleCodec(SettlerBed::new);
    static final net.minecraft.world.level.block.state.properties.EnumProperty<BedPart> PART = BlockStateProperties.BED_PART;
    static final net.minecraft.world.level.block.state.properties.BooleanProperty OCCUPIED = BlockStateProperties.OCCUPIED;
    private static final VoxelShape SHAPE = box(0, 0, 0, 16, 9, 16);

    SettlerBed(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)
                .setValue(PART, BedPart.FOOT).setValue(OCCUPIED, false));
    }

    @Override protected MapCodec<SettlerBed> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART, OCCUPIED);
    }

    static BlockPos head(BlockPos pos, BlockState state) {
        return state.getValue(PART) == BedPart.HEAD ? pos : pos.relative(state.getValue(FACING));
    }

    static BlockPos foot(BlockPos head, BlockState state) {
        return head.relative(state.getValue(FACING).getOpposite());
    }

    static boolean matchingHalf(BlockState state, BlockState other) {
        return other.is(state.getBlock()) && other.getValue(PART) != state.getValue(PART)
                && other.getValue(FACING) == state.getValue(FACING);
    }

    static boolean hasLoadedPair(ServerLevel level, BlockPos head) {
        if (!level.hasChunkAt(head)) return false;
        BlockState state = level.getBlockState(head);
        if (!state.is(Settlers.BED.get()) || state.getValue(PART) != BedPart.HEAD) return false;
        BlockPos foot = foot(head, state);
        return level.hasChunkAt(foot) && matchingHalf(state, level.getBlockState(foot));
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos foot = context.getClickedPos();
        Direction facing = context.getHorizontalDirection().getOpposite();
        BlockPos head = foot.relative(facing);
        if (!level.getWorldBorder().isWithinBounds(head) || !level.getBlockState(head).canBeReplaced(context)
                || !stableFloor(level, foot) || !stableFloor(level, head)) return null;
        return defaultBlockState().setValue(FACING, facing);
    }

    private static boolean stableFloor(BlockGetter level, BlockPos pos) {
        BlockPos below = pos.below();
        return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                                     LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel server) {
            server.setBlock(head(pos, state), state.setValue(PART, BedPart.HEAD), Block.UPDATE_ALL);
        }
    }

    @Override protected void onPlace(BlockState state, Level world, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, world, pos, old, moving);
        if (world instanceof ServerLevel level && !old.is(this)) {
            if (state.getValue(PART) == BedPart.HEAD) SettlerBeds.get(level).add(level, pos, state.getValue(FACING));
            level.scheduleTick(pos, this, 1);
        }
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                               LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (direction == Direction.DOWN && !neighbor.isFaceSturdy(level, neighborPos, Direction.UP)) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }

    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockPos head = head(pos, state);
        BlockPos foot = foot(head, state);
        if (!level.hasChunkAt(head) || !level.hasChunkAt(foot)) {
            level.scheduleTick(pos, this, 40);
        } else if (!hasLoadedPair(level, head) || !stableFloor(level, pos)) {
            level.destroyBlock(pos, true);
        }
    }

    @Override protected void onRemove(BlockState state, Level world, BlockPos pos, BlockState replacement, boolean moving) {
        if (!replacement.is(this) && world instanceof ServerLevel level) {
            BlockPos head = head(pos, state);
            SettlerBeds.get(level).forget(level, head, state.getValue(FACING));
            BlockPos other = state.getValue(PART) == BedPart.HEAD ? foot(head, state) : head;
            if (level.hasChunkAt(other) && matchingHalf(state, level.getBlockState(other))) {
                // No second loot drop when the first half is removed.
                level.removeBlock(other, false);
            }
        }
        super.onRemove(state, world, pos, replacement, moving);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override public boolean isBed(BlockState state, BlockGetter level, BlockPos pos, LivingEntity sleeper) {
        return state.is(this) && state.getValue(PART) == BedPart.HEAD
                && matchingHalf(state, level.getBlockState(foot(pos, state)));
    }

    @Override public void setBedOccupied(BlockState state, Level level, BlockPos pos, LivingEntity sleeper, boolean occupied) {
        if (state.is(this) && state.getValue(PART) == BedPart.HEAD && state.getValue(OCCUPIED) != occupied) {
            level.setBlock(pos, state.setValue(OCCUPIED, occupied), Block.UPDATE_ALL);
        }
    }
}
