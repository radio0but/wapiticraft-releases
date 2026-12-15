package fr.wapiticraft.tools;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;

/** A placed drum instrument, valid only on or directly beside a drum-mat tile. */
public final class DrumPieceBlock extends Block implements net.minecraft.world.level.block.EntityBlock {
    public static final MapCodec<DrumPieceBlock> CODEC = simpleCodec(DrumPieceBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final IntegerProperty HIT_FRAME = IntegerProperty.create("hit_frame", 0, 4);
    public DrumPieceBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(HIT_FRAME, 0));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return (this == ModRegistry.DRUM_KICK.get() || this == ModRegistry.DRUM_FLOOR_TOM.get())
            ? new InstrumentStorageBlockEntity(pos, state) : null;
    }

    @Override
    public void setPlacedBy(net.minecraft.world.level.Level level, BlockPos pos, BlockState state,
                            net.minecraft.world.entity.LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof InstrumentStorageBlockEntity storage)
            storage.setInstrument(stack);
    }

    @Override
    protected java.util.List<net.minecraft.world.item.ItemStack> getDrops(BlockState state,
        net.minecraft.world.level.storage.loot.LootParams.Builder builder) {
        java.util.List<net.minecraft.world.item.ItemStack> drops = super.getDrops(state, builder);
        var entity = builder.getOptionalParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.BLOCK_ENTITY);
        if (entity instanceof InstrumentStorageBlockEntity storage && !storage.instrument().isEmpty()) {
            java.util.List<net.minecraft.world.item.ItemStack> updated = new java.util.ArrayList<>(drops);
            for (int i = 0; i < updated.size(); i++) {
                if (updated.get(i).is(storage.instrument().getItem())) updated.set(i, storage.instrument().copyWithCount(updated.get(i).getCount()));
            }
            return updated;
        }
        return drops;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HIT_FRAME);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        return DrumPlacement.hasNearbyMat(context.getLevel(), pos)
            ? defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite()) : null;
    }

    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
            && DrumPlacement.hasNearbyMat(level, pos);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        // Create removes carriage blocks one by one while taking a contraption. A rug may
        // temporarily disappear before this piece is captured, so defer support cleanup.
        if (level instanceof ServerLevel serverLevel && !canSurvive(state, serverLevel, pos))
            serverLevel.scheduleTick(pos, this, 1);
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    /** Index into DrumRollDocument.DRUMS used by this physical instrument. */
    public int drumIndex() {
        return switch (BuiltInRegistries.BLOCK.getKey(this).getPath()) {
            case "drum_kick" -> 0;
            case "drum_floor_tom" -> 4;
            case "drum_snare" -> 1;
            case "drum_closed_hihat" -> 3;
            case "drum_low_tom" -> 4;
            case "drum_open_hihat" -> 5;
            case "drum_mid_tom" -> 6;
            case "drum_crash" -> 7;
            case "drum_high_tom" -> 8;
            case "drum_ride" -> 9;
            default -> -1;
        };
    }

    public void triggerHit(ServerLevel level, BlockPos pos, int drumIndex) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() != this) return;
        int frame = state.getValue(HIT_FRAME);
        int firstFrame = drumIndex == 5 && BuiltInRegistries.BLOCK.getKey(this).getPath().equals("drum_closed_hihat") ? 3 : 1;
        int nextFrame = frame == firstFrame ? firstFrame + 1 : firstFrame;
        level.setBlock(pos, state.setValue(HIT_FRAME, nextFrame), Block.UPDATE_CLIENTS);
        level.scheduleTick(pos, this, 2);
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        // A delayed support check lets Create collect the full drum assembly before cleanup.
        // If the piece stayed in the world after its rug was removed, drop it normally.
        if (!canSurvive(state, level, pos)) {
            level.destroyBlock(pos, true);
            return;
        }
        if (state.getValue(HIT_FRAME) != 0) {
            level.setBlock(pos, state.setValue(HIT_FRAME, 0), Block.UPDATE_CLIENTS);
        }
    }
}
