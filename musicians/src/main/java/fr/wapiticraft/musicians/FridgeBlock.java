package fr.wapiticraft.musicians;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import org.jetbrains.annotations.Nullable;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

public final class FridgeBlock extends BaseEntityBlock {
    public static final MapCodec<FridgeBlock> CODEC = simpleCodec(FridgeBlock::new);
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public FridgeBlock(Properties properties) {
        super(properties);
        // Keep the old model's default for fridges saved before the facing property existed.
        registerDefaultState(stateDefinition.any().setValue(HALF,DoubleBlockHalf.LOWER).setValue(FACING,Direction.NORTH));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(HALF,FACING); }
    @Nullable @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        return pos.getY() < context.getLevel().getMaxBuildHeight() - 1 && context.getLevel().getBlockState(pos.above()).canBeReplaced(context) ? defaultBlockState().setValue(FACING,context.getHorizontalDirection().getOpposite()) : null;
    }
    @Override protected BlockState rotate(BlockState state,Rotation rotation) {
        return state.setValue(FACING,rotation.rotate(state.getValue(FACING)));
    }
    @Override protected BlockState mirror(BlockState state,Mirror mirror) {
        return rotate(state,mirror.getRotation(state.getValue(FACING)));
    }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return state.getValue(HALF) == DoubleBlockHalf.LOWER ? new FridgeBlockEntity(pos, state) : null; }
    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || state.getValue(HALF) != DoubleBlockHalf.LOWER) return null;
        return createTickerHelper(type, MusicianRegistry.FRIDGE_ENTITY.get(), (world, pos, blockState, entity) -> {
            if (world instanceof ServerLevel server && server.getGameTime() % 100L == 0L) trySpawnVisitor(server, pos);
        });
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        BlockPos lower = state.getValue(HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
        if (player.isShiftKeyDown()) {
            if (level instanceof ServerLevel server) {
                VisitorRegistry.get(server).choosePrincipal(server, lower);
                player.displayClientMessage(Component.translatable("message.wapiticraft_musicians.principal_selected"), true);
                if (trySpawnVisitor(server, lower)) {
                    player.displayClientMessage(Component.translatable("message.wapiticraft_musicians.visitor_arrived"), false);
                } else if (Math.floorMod(server.getDayTime(), 24000L) >= 12000L) {
                    player.displayClientMessage(Component.translatable("message.wapiticraft_musicians.visitor_night"), false);
                } else if (!VisitorRegistry.get(server).canSpawnToday(server, lower)) {
                    player.displayClientMessage(Component.translatable("message.wapiticraft_musicians.visitor_limit"), false);
                } else {
                    player.displayClientMessage(Component.translatable("message.wapiticraft_musicians.no_spawn_space"), false);
                }
            }
        } else if (!level.isClientSide && level.getBlockEntity(lower) instanceof FridgeBlockEntity fridge) player.openMenu(fridge);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!state.is(newState.getBlock())) {
            if (level instanceof ServerLevel server && state.getValue(HALF) == DoubleBlockHalf.LOWER) VisitorRegistry.get(server).clearPrincipal(server, pos);
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof FridgeBlockEntity fridge) Containers.dropContents(level, pos, fridge);
            BlockPos other = state.getValue(HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
            BlockState otherState = level.getBlockState(other);
            if (otherState.is(this) && otherState.getValue(HALF) != state.getValue(HALF)) level.destroyBlock(other, false);
        }
        super.onRemove(state, level, pos, newState, moving);
    }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        level.setBlock(pos.above(), state.setValue(HALF, DoubleBlockHalf.UPPER), 3);
        if (!(level instanceof ServerLevel server)) return;
        VisitorRegistry visitors = VisitorRegistry.get(server);
        if (!visitors.hasPrincipal()) {
            visitors.choosePrincipal(server, pos);
            if (placer instanceof Player player) player.displayClientMessage(Component.translatable("message.wapiticraft_musicians.principal_selected"), true);
        }
        trySpawnVisitor(server, pos);
    }
    private static boolean trySpawnVisitor(ServerLevel server, BlockPos pos) {
        VisitorRegistry visitors = VisitorRegistry.get(server);
        if (!visitors.isPrincipal(server, pos) || Math.floorMod(server.getDayTime(), 24000L) >= 12000L || !visitors.canSpawnToday(server, pos)) return false;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos spawn = pos.relative(direction);
            MusicianEntity musician = MusicianRegistry.MUSICIAN.get().create(server);
            if (musician == null) return false;
            musician.moveTo(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, 0, 0);
            if (server.getBlockState(spawn.below()).isFaceSturdy(server, spawn.below(), Direction.UP)
                && server.noCollision(musician) && !server.containsAnyLiquid(musician.getBoundingBox())) {
                musician.setFridge(pos);
                musician.beginVisit(server);
                if (server.addFreshEntity(musician)) {
                    visitors.reserve(server, pos, musician.getUUID());
                    return true;
                }
            }
        }
        return false;
    }
}
