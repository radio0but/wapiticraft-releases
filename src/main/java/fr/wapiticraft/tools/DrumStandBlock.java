package fr.wapiticraft.tools;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;

/** Craftable stand that accepts one snare or tom and can only be set up by a drum mat. */
public final class DrumStandBlock extends Block implements net.minecraft.world.level.block.EntityBlock {
    public static final MapCodec<DrumStandBlock> CODEC = simpleCodec(DrumStandBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<Instrument> INSTRUMENT = EnumProperty.create("instrument", Instrument.class);
    public static final IntegerProperty HIT_FRAME = IntegerProperty.create("hit_frame", 0, 2);

    public DrumStandBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)
            .setValue(INSTRUMENT, Instrument.EMPTY).setValue(HIT_FRAME, 0));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new InstrumentStorageBlockEntity(pos, state);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, INSTRUMENT, HIT_FRAME);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        if (!context.getLevel().getBlockState(pos.below()).isFaceSturdy(context.getLevel(), pos.below(), Direction.UP)
            || !DrumPlacement.hasNearbyMat(context.getLevel(), pos)) return null;
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
            && DrumPlacement.hasNearbyMat(level, pos);
    }

    @Override
    protected java.util.List<ItemStack> getDrops(BlockState state,
        net.minecraft.world.level.storage.loot.LootParams.Builder builder) {
        java.util.List<ItemStack> drops = new java.util.ArrayList<>(super.getDrops(state, builder));
        var entity = builder.getOptionalParameter(
            net.minecraft.world.level.storage.loot.parameters.LootContextParams.BLOCK_ENTITY);
        if (entity instanceof InstrumentStorageBlockEntity storage && !storage.instrument().isEmpty()) {
            drops.add(storage.instrument().copy());
        }
        return drops;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        // Preserve the loaded instrument during Create's per-block carriage extraction.
        // If its rug/support is genuinely gone, tick() drops it after the assembly settles.
        if (level instanceof ServerLevel serverLevel && !canSurvive(state, serverLevel, pos))
            serverLevel.scheduleTick(pos, this, 1);
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        Instrument instrument = Instrument.forItem(stack);
        if (instrument == Instrument.EMPTY || state.getValue(INSTRUMENT) != Instrument.EMPTY) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) {
            InstrumentStorageBlockEntity storage = InstrumentStorageBlockEntity.getOrCreate(level, pos);
            if (storage == null) return ItemInteractionResult.FAIL;
            level.setBlock(pos, state.setValue(INSTRUMENT, instrument), Block.UPDATE_ALL);
            storage.setInstrument(stack);
            if (!player.getAbilities().instabuild) stack.shrink(1);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        Instrument instrument = state.getValue(INSTRUMENT);
        if (instrument == Instrument.EMPTY) return InteractionResult.PASS;
        if (!level.isClientSide) {
            level.setBlock(pos, state.setValue(INSTRUMENT, Instrument.EMPTY), Block.UPDATE_ALL);
            ItemStack recovered = level.getBlockEntity(pos) instanceof InstrumentStorageBlockEntity storage
                ? storage.takeInstrument() : ItemStack.EMPTY;
            if (recovered.isEmpty()) recovered = instrument.createStack();
            if (!player.getInventory().add(recovered) && player instanceof ServerPlayer serverPlayer) {
                serverPlayer.drop(recovered, false);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public void triggerHit(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() != this || state.getValue(INSTRUMENT).drumIndex() < 0) return;
        int frame = state.getValue(HIT_FRAME);
        level.setBlock(pos, state.setValue(HIT_FRAME, frame == 1 ? 2 : 1), Block.UPDATE_CLIENTS);
        level.scheduleTick(pos, this, 2);
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        // Delay support cleanup so Create's carriage assembly can move the stand with its rug.
        if (!canSurvive(state, level, pos)) {
            level.destroyBlock(pos, true);
            return;
        }
        if (state.getValue(HIT_FRAME) != 0) {
            level.setBlock(pos, state.setValue(HIT_FRAME, 0), Block.UPDATE_CLIENTS);
        }
    }

    public enum Instrument implements net.minecraft.util.StringRepresentable {
        EMPTY("empty", null), SNARE("snare", ModRegistry.DRUM_SNARE_ITEM),
        LOW_TOM("low_tom", ModRegistry.DRUM_LOW_TOM_ITEM), MID_TOM("mid_tom", ModRegistry.DRUM_MID_TOM_ITEM),
        HIGH_TOM("high_tom", ModRegistry.DRUM_HIGH_TOM_ITEM);

        private final String serializedName;
        private final java.util.function.Supplier<net.minecraft.world.item.Item> item;

        Instrument(String serializedName, java.util.function.Supplier<net.minecraft.world.item.Item> item) {
            this.serializedName = serializedName;
            this.item = item;
        }

        @Override
        public String getSerializedName() {
            return serializedName;
        }

        static Instrument forItem(ItemStack stack) {
            for (Instrument instrument : values()) {
                if (instrument.item != null && stack.is(instrument.item.get())) return instrument;
            }
            return EMPTY;
        }

        ItemStack createStack() {
            return item == null ? ItemStack.EMPTY : new ItemStack(item.get());
        }

        public int drumIndex() {
            return switch (this) {
                case SNARE -> 1;
                case LOW_TOM -> 4;
                case MID_TOM -> 6;
                case HIGH_TOM -> 8;
                default -> -1;
            };
        }
    }
}
