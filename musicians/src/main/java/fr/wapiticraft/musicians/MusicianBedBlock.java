package fr.wapiticraft.musicians;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A two-cell bed rendered as ordinary block models, so it needs no vanilla bed block entity. */
public final class MusicianBedBlock extends HorizontalDirectionalBlock {
    public static final MapCodec<MusicianBedBlock> CODEC = simpleCodec(MusicianBedBlock::new);
    public static final EnumProperty<BedPart> PART = EnumProperty.create("part", BedPart.class);
    public static final BooleanProperty OCCUPIED = BooleanProperty.create("occupied");
    private static final VoxelShape SHAPE = box(0, 0, 0, 16, 9, 16);

    public MusicianBedBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)
                .setValue(PART, BedPart.FOOT).setValue(OCCUPIED, false));
    }

    @Override protected MapCodec<? extends HorizontalDirectionalBlock> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART, OCCUPIED);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction facing = context.getHorizontalDirection();
        BlockPos foot = context.getClickedPos();
        BlockPos head = foot.relative(facing);
        Level level = context.getLevel();
        if (!level.getBlockState(head).canBeReplaced(context)
                || !level.getBlockState(foot.below()).isFaceSturdy(level, foot.below(), Direction.UP)
                || !level.getBlockState(head.below()).isFaceSturdy(level, head.below(), Direction.UP)) return null;
        return defaultBlockState().setValue(FACING, facing).setValue(PART, BedPart.FOOT).setValue(OCCUPIED, false);
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.LivingEntity placer,
                                      net.minecraft.world.item.ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide) {
            BlockPos head = pos.relative(state.getValue(FACING));
            level.setBlock(head, state.setValue(PART, BedPart.HEAD), Block.UPDATE_ALL);
        }
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                               LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (direction == Direction.DOWN && !neighbor.isFaceSturdy(level, neighborPos, Direction.UP)) return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }

    @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
        super.onPlace(state, level, pos, oldState, moving);
        if (!level.isClientSide && !oldState.is(this)) level.scheduleTick(pos, this, 1);
    }

    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        Direction partnerDirection = state.getValue(PART) == BedPart.FOOT
                ? state.getValue(FACING) : state.getValue(FACING).getOpposite();
        BlockState partner = level.getBlockState(pos.relative(partnerDirection));
        if (!partner.is(this) || partner.getValue(PART) == state.getValue(PART)
                || partner.getValue(FACING) != state.getValue(FACING)) {
            level.destroyBlock(pos, true);
        }
    }

    @Override protected VoxelShape getShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos, CollisionContext context) { return SHAPE; }

    /** Let LivingEntity's vanilla sleep validation recognize this custom bed. */
    @Override public boolean isBed(BlockState state, BlockGetter level, BlockPos pos, LivingEntity sleeper) {
        return state.is(this) && state.getValue(PART) == BedPart.HEAD && pairedPartIsValid(level, pos, state);
    }

    /** Keep the custom head state's occupied bit in sync with sleeping NPCs. */
    @Override public void setBedOccupied(BlockState state, Level level, BlockPos pos, LivingEntity sleeper, boolean occupied) {
        if (state.is(this) && state.getValue(PART) == BedPart.HEAD && state.getValue(OCCUPIED) != occupied) {
            level.setBlock(pos, state.setValue(OCCUPIED, occupied), Block.UPDATE_ALL);
        }
    }

    private static boolean pairedPartIsValid(BlockGetter level, BlockPos pos, BlockState head) {
        BlockPos footPos = pos.relative(head.getValue(FACING).getOpposite());
        BlockState foot = level.getBlockState(footPos);
        return foot.getBlock() == head.getBlock() && foot.getValue(PART) == BedPart.FOOT
                && foot.getValue(FACING) == head.getValue(FACING);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level instanceof ServerLevel server && player instanceof ServerPlayer serverPlayer) {
            BlockPos head = state.getValue(PART) == BedPart.HEAD ? pos : pos.relative(state.getValue(FACING));
            MusicianNeeds.onMusicianBedUse(serverPlayer, server, head);
        }
        return InteractionResult.CONSUME;
    }

    @Override public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        removeOtherHalf(level, pos, state);
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!state.is(newState.getBlock())) {
            if (level instanceof ServerLevel server) {
                BlockPos head=state.getValue(PART)==BedPart.HEAD?pos:pos.relative(state.getValue(FACING));
                MusicianNeeds.BedClaims.get(server).remove(MusicianNeeds.bedKey(server,head));
            }
            removeOtherHalf(level, pos, state);
        }
        super.onRemove(state, level, pos, newState, moving);
    }

    private void removeOtherHalf(LevelAccessor level, BlockPos pos, BlockState state) {
        Direction otherDirection = state.getValue(PART) == BedPart.FOOT
                ? state.getValue(FACING) : state.getValue(FACING).getOpposite();
        BlockPos otherPos = pos.relative(otherDirection);
        BlockState other = level.getBlockState(otherPos);
        if (other.is(this) && other.getValue(PART) != state.getValue(PART)
                && other.getValue(FACING)==state.getValue(FACING)) {
            level.setBlock(otherPos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | 512);
        }
    }
}
