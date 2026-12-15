package fr.wapiticraft.tools;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.util.RandomSource;

/** Create-compatible piano bench that records which way its keyboard faces. */
public final class PianoSeatBlock extends SeatBlock {
    public static final MapCodec<PianoSeatBlock> CODEC = simpleCodec(PianoSeatBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public PianoSeatBlock(Properties properties) {
        super(properties, DyeColor.BROWN);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    public MapCodec<? extends PianoSeatBlock> codec() {
        return CODEC;
    }

    /** Keep Create's automatic fall-to-seat mounting for players; NPC practice mounts are explicit. */
    @Override
    public void updateEntityAfterFallOn(BlockGetter level, Entity entity) {
        if (entity instanceof Player) super.updateEntityAfterFallOn(level, entity);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        if (state == null) return null;
        Direction towardPiano = findPianoDirection(context.getLevel(), context.getClickedPos());
        if (towardPiano == null
                || !context.getLevel().getBlockState(context.getClickedPos().below())
                    .isFaceSturdy(context.getLevel(), context.getClickedPos().below(), Direction.UP)) return null;
        return state.setValue(FACING, towardPiano);
    }

    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
            && findPianoDirection(level, pos) == state.getValue(FACING);
    }

    @Override
    public BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                  LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (level instanceof ServerLevel serverLevel && !canSurvive(state, serverLevel, pos)) {
            serverLevel.scheduleTick(pos, this, 1);
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!canSurvive(state, level, pos)) level.destroyBlock(pos, true);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                               Player player, InteractionHand hand, BlockHitResult hit) {
        DyeColor dye = DyeColor.getColor(stack);
        if (dye != null && dye != getColor()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    /** Returns the direction from the bench to the front of a matching piano. */
    private static Direction findPianoDirection(LevelReader level, BlockPos seatPos) {
        for (Direction towardPiano : Direction.Plane.HORIZONTAL) {
            BlockState piano = level.getBlockState(seatPos.relative(towardPiano));
            if (piano.getBlock() instanceof PianoBlock
                    && piano.getValue(PianoBlock.HALF) == DoubleBlockHalf.LOWER
                    && piano.getValue(PianoBlock.FACING) == towardPiano.getOpposite()) {
                return towardPiano;
            }
        }
        return null;
    }
}
