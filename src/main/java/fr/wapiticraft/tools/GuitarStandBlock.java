package fr.wapiticraft.tools;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import fr.wapiticraft.tools.api.GuitarInstruments;
import java.util.UUID;

/** A simple display stand that stores one Wapiticraft guitar. */
public final class GuitarStandBlock extends DoublePlantBlock implements net.minecraft.world.level.block.EntityBlock {
    public static final MapCodec<GuitarStandBlock> CODEC = simpleCodec(GuitarStandBlock::new);
    public static final BooleanProperty HAS_GUITAR = BooleanProperty.create("has_guitar");
    /** Selects the generic item renderer for addon guitars; legacy vanilla guitar models remain unchanged. */
    public static final BooleanProperty CUSTOM_INSTRUMENT = BooleanProperty.create("custom_instrument");
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public GuitarStandBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
            .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER)
            .setValue(FACING, Direction.NORTH)
            .setValue(HAS_GUITAR, false)
            .setValue(CUSTOM_INSTRUMENT, false));
    }

    @Override
    public MapCodec<? extends DoublePlantBlock> codec() {
        return CODEC;
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
            ? new InstrumentStorageBlockEntity(pos, state) : null;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.DOUBLE_BLOCK_HALF, HAS_GUITAR, CUSTOM_INSTRUMENT, FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        return state == null ? null : state.setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        BlockPos upperPos = pos.above();
        BlockState upper = level.getBlockState(upperPos);
        if (upper.getBlock() == this) {
            level.setBlock(upperPos, upper
                .setValue(FACING, state.getValue(FACING))
                .setValue(HAS_GUITAR, state.getValue(HAS_GUITAR))
                .setValue(CUSTOM_INSTRUMENT, state.getValue(CUSTOM_INSTRUMENT)), Block.UPDATE_ALL);
        }
    }

    @Override
    protected boolean mayPlaceOn(BlockState floor, BlockGetter level, BlockPos floorPos) {
        return floor.isFaceSturdy(level, floorPos, Direction.UP);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        BlockPos basePos = lowerPos(state, pos);
        BlockState baseState = level.getBlockState(basePos);
        if (!isCompleteStructure(level, basePos) || !GuitarInstruments.isGuitar(stack) || baseState.getValue(HAS_GUITAR)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) {
            InstrumentStorageBlockEntity storage = InstrumentStorageBlockEntity.getOrCreate(level, basePos);
            if (storage == null || storage.hasInstrumentReservation() || !storage.instrument().isEmpty()) return ItemInteractionResult.FAIL;
            storage.setInstrument(stack);
            if (!setGuitarState(level, basePos, true, !stack.is(ModRegistry.ELECTRIC_GUITAR.get()))) return ItemInteractionResult.FAIL;
            if (!player.getAbilities().instabuild) stack.shrink(1);
            player.displayClientMessage(Component.translatable("message.wapiticraft_tools.guitar_stand_placed"), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        BlockPos basePos = lowerPos(state, pos);
        if (!isCompleteStructure(level, basePos)) return InteractionResult.PASS;
        if (!level.getBlockState(basePos).getValue(HAS_GUITAR)) return InteractionResult.PASS;
        if (!level.isClientSide) {
            if (!(level.getBlockEntity(basePos) instanceof InstrumentStorageBlockEntity storage)
                    || storage.hasInstrumentReservation()) return InteractionResult.FAIL;
            if (!setGuitarState(level, basePos, false, false)) return InteractionResult.FAIL;
            ItemStack guitar = storage.takeInstrument();
            if (guitar.isEmpty()) guitar = new ItemStack(ModRegistry.ELECTRIC_GUITAR.get());
            if (!player.getInventory().add(guitar) && player instanceof ServerPlayer serverPlayer) {
                serverPlayer.drop(guitar, false);
            }
            player.displayClientMessage(Component.translatable("message.wapiticraft_tools.guitar_stand_taken"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!movedByPiston && !level.isClientSide && state.getBlock() != newState.getBlock()
            && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
            && state.getValue(HAS_GUITAR)) {
            ItemStack guitar = level.getBlockEntity(pos) instanceof InstrumentStorageBlockEntity storage
                ? storage.takeInstrumentForBreak() : ItemStack.EMPTY;
            Block.popResource(level, pos, guitar.isEmpty() ? new ItemStack(ModRegistry.ELECTRIC_GUITAR.get()) : guitar);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    private static BlockPos lowerPos(BlockState state, BlockPos pos) {
        return state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
    }

    private static boolean setGuitarState(Level level, BlockPos lowerPos, boolean hasGuitar, boolean customInstrument) {
        if (!isCompleteStructure(level, lowerPos)) return false;
        BlockPos upperPos = lowerPos.above();
        BlockState lower = level.getBlockState(lowerPos);
        BlockState upper = level.getBlockState(upperPos);
        BlockState nextLower = lower.setValue(HAS_GUITAR, hasGuitar)
            .setValue(CUSTOM_INSTRUMENT, hasGuitar && customInstrument);
        BlockState nextUpper = upper.setValue(HAS_GUITAR, hasGuitar)
            .setValue(CUSTOM_INSTRUMENT, hasGuitar && customInstrument);
        level.setBlock(lowerPos, nextLower, Block.UPDATE_ALL);
        level.setBlock(upperPos, nextUpper, Block.UPDATE_ALL);
        return true;
    }

    /** Reserves an occupied stand. The caller may pass either half of the stand. */
    public static boolean tryReserveInstrument(ServerLevel level, BlockPos anyHalf, UUID owner) {
        if (level == null || anyHalf == null || owner == null || level.isClientSide || !level.hasChunkAt(anyHalf)) return false;
        InstrumentStorageBlockEntity storage = reservationStorage(level, anyHalf);
        BlockPos lower = canonicalLower(level, anyHalf);
        return storage != null && lower != null && isContentCoherent(level, lower, storage)
            && storage.reserveForTake(owner);
    }

    /** Reserves a loaded empty stand before an entity returns its guitar to it. */
    public static boolean tryReserveEmptyStand(ServerLevel level, BlockPos anyHalf, UUID owner) {
        if (level == null || anyHalf == null || owner == null || level.isClientSide || !level.hasChunkAt(anyHalf)) return false;
        InstrumentStorageBlockEntity storage = reservationStorage(level, anyHalf);
        BlockPos lower = canonicalLower(level, anyHalf);
        return storage != null && lower != null && isContentCoherent(level, lower, storage)
            && storage.reserveForStore(owner);
    }

    /**
     * Returns the lower position for either half of a complete stand if both
     * blocks are already loaded; returns null for an incomplete/unloaded stand.
     * This helper never requests or force-loads chunks.
     */
    public static BlockPos getCompleteStandBase(ServerLevel level, BlockPos anyHalf) {
        return canonicalLower(level, anyHalf);
    }

    /** Commits a reserved take; failure returns EMPTY and leaves the stand unchanged. */
    public static ItemStack takeReservedInstrument(ServerLevel level, BlockPos anyHalf, UUID owner) {
        BlockPos lower = canonicalLower(level, anyHalf);
        if (lower == null || !isCompleteStructure(level, lower)
                || !(level.getBlockEntity(lower) instanceof InstrumentStorageBlockEntity storage)
                || !isContentCoherent(level, lower, storage) || !storage.canTakeReserved(owner)) return ItemStack.EMPTY;
        ItemStack previous = storage.instrument();
        ItemStack taken = storage.takeReserved(owner);
        if (taken.isEmpty()) return ItemStack.EMPTY;
        if (!setGuitarState(level, lower, false, false)) {
            storage.restoreFailedCommit(owner, true, previous);
            return ItemStack.EMPTY;
        }
        storage.syncInstrumentUpdate();
        return taken;
    }

    /** Commits one exact guitar item without mutating the input stack. */
    public static boolean storeReservedInstrument(ServerLevel level, BlockPos anyHalf, UUID owner, ItemStack stack) {
        BlockPos lower = canonicalLower(level, anyHalf);
        if (lower == null || !isCompleteStructure(level, lower)
                || !(level.getBlockEntity(lower) instanceof InstrumentStorageBlockEntity storage)
                || !isContentCoherent(level, lower, storage) || !storage.canStoreReserved(owner, stack)) return false;
        if (!storage.storeReserved(owner, stack)) return false;
        if (!setGuitarState(level, lower, true, !stack.is(ModRegistry.ELECTRIC_GUITAR.get()))) {
            storage.restoreFailedCommit(owner, false, ItemStack.EMPTY);
            return false;
        }
        storage.syncInstrumentUpdate();
        return true;
    }

    /** Releases the lease when a goal is cancelled or abandons the stand. */
    public static void releaseReservation(ServerLevel level, BlockPos anyHalf, UUID owner) {
        BlockPos lower = canonicalLower(level, anyHalf);
        if (lower != null && level.getBlockEntity(lower) instanceof InstrumentStorageBlockEntity storage)
            storage.releaseReservation(owner);
    }

    private static InstrumentStorageBlockEntity reservationStorage(ServerLevel level, BlockPos anyHalf) {
        BlockPos lower = canonicalLower(level, anyHalf);
        if (lower == null || !isCompleteStructure(level, lower)) return null;
        return InstrumentStorageBlockEntity.getOrCreate(level, lower);
    }

    private static BlockPos canonicalLower(ServerLevel level, BlockPos anyHalf) {
        if (level == null || anyHalf == null || !level.hasChunkAt(anyHalf)) return null;
        BlockState state = level.getBlockState(anyHalf);
        if (!(state.getBlock() instanceof GuitarStandBlock)) return null;
        BlockPos lower = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER
            ? anyHalf.below() : anyHalf;
        return isCompleteStructure(level, lower) ? lower : null;
    }

    private static boolean isCompleteStructure(Level level, BlockPos lower) {
        if (lower == null || !level.hasChunkAt(lower) || !level.hasChunkAt(lower.above())) return false;
        BlockState base = level.getBlockState(lower);
        BlockState upper = level.getBlockState(lower.above());
        return base.getBlock() instanceof GuitarStandBlock
            && base.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
            && upper.getBlock() instanceof GuitarStandBlock
            && upper.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER
            && base.getValue(FACING) == upper.getValue(FACING)
            && base.getValue(HAS_GUITAR) == upper.getValue(HAS_GUITAR)
            && base.getValue(CUSTOM_INSTRUMENT) == upper.getValue(CUSTOM_INSTRUMENT);
    }

    private static boolean isContentCoherent(ServerLevel level, BlockPos lower, InstrumentStorageBlockEntity storage) {
        if (lower == null || storage == null || !storage.getBlockPos().equals(lower)
                || !isCompleteStructure(level, lower)) return false;
        BlockState base = level.getBlockState(lower);
        ItemStack stack = storage.instrument();
        boolean occupied = base.getValue(HAS_GUITAR);
        if (occupied != !stack.isEmpty()) return false;
        if (!occupied) return !base.getValue(CUSTOM_INSTRUMENT);
        return GuitarInstruments.isGuitar(stack)
            && base.getValue(CUSTOM_INSTRUMENT) == !stack.is(ModRegistry.ELECTRIC_GUITAR.get());
    }

}
