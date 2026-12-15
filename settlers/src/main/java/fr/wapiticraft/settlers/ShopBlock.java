package fr.wapiticraft.settlers;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;

final class ShopBlock extends BaseEntityBlock {
    static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final BooleanProperty MOUNTED = BooleanProperty.create("mounted");
    static final net.minecraft.world.level.block.state.properties.EnumProperty<ShopShelfStyle> STYLE =
            net.minecraft.world.level.block.state.properties.EnumProperty.create("style", ShopShelfStyle.class);
    private static final MapCodec<ShopBlock> MARKER_CODEC = simpleCodec(p -> new ShopBlock(p, false));
    private static final MapCodec<ShopBlock> DISPLAY_CODEC = simpleCodec(p -> new ShopBlock(p, true));
    private final boolean shelf;

    ShopBlock(Properties properties, boolean shelf) {
        super(properties.pushReaction(PushReaction.BLOCK));
        this.shelf = shelf;
        var base = stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(STYLE, ShopShelfStyle.RUSTIC);
        registerDefaultState(shelf ? base : base.setValue(MOUNTED,false));
    }

    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return shelf ? DISPLAY_CODEC : MARKER_CODEC; }
    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return shelf ? new ShopDisplay(pos, state) : new ShopMarker(pos, state);
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, MOUNTED, STYLE);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        if (shelf) return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
        Direction face = ctx.getClickedFace();
        if (!face.getAxis().isHorizontal()) return null;
        BlockState state = defaultBlockState().setValue(FACING,face).setValue(MOUNTED,true);
        return state.canSurvive(ctx.getLevel(),ctx.getClickedPos()) ? state : null;
    }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (placer instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof ShopMarker marker) {
            marker.placeBy(player);
            ShopNetwork.open(player,marker,"");
        }
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!shelf || player.isSpectator()) return InteractionResult.PASS;
        if (player.isShiftKeyDown() && player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty()) {
            if (level instanceof ServerLevel) {
                var next = state.cycle(STYLE);
                level.setBlock(pos, next, Block.UPDATE_ALL);
                player.displayClientMessage(Component.translatable("settlers.shop.shelf.style.selected",
                        Component.translatable("settlers.shop.shelf.style." + next.getValue(STYLE).getSerializedName())), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        openShelf(level,pos,player);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                       Player player, InteractionHand hand, BlockHitResult hit) {
        if (!shelf || player.isSpectator()) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (stack.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        // As with a chest, sneak-use with a held fitting or block should place it instead.
        if (player.isShiftKeyDown() || hand != InteractionHand.MAIN_HAND)
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        openShelf(level,pos,player);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    private static void openShelf(Level level, BlockPos pos, Player player) {
        if (player instanceof ServerPlayer server && level.getBlockEntity(pos) instanceof ShopDisplay shelf) {
            server.openMenu(new SimpleMenuProvider((id, inventory, viewer) -> new ShopShelfMenu(id,inventory,shelf),
                Component.translatable("settlers.shop.shelf.title")));
        }
    }

    @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        if (shelf || !state.getValue(MOUNTED)) return true;
        Direction face = state.getValue(FACING);
        BlockPos behind = pos.relative(face.getOpposite());
        return level.getBlockState(behind).isFaceSturdy(level,behind,face);
    }

    @Override protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor,
                                             LevelAccessor level, BlockPos pos, BlockPos next) {
        if (!shelf && state.getValue(MOUNTED) && side == state.getValue(FACING).getOpposite()
                && !state.canSurvive(level,pos)) return Blocks.AIR.defaultBlockState();
        return super.updateShape(state,side,neighbor,level,pos,next);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (shelf) return super.getShape(state,level,pos,context);
        return switch (state.getValue(FACING)) {
            case SOUTH -> box(0,2,0,16,14,3);
            case WEST -> box(13,2,0,16,14,16);
            case EAST -> box(0,2,0,3,14,16);
            default -> box(0,2,13,16,14,16);
        };
    }
    @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shelf ? super.getCollisionShape(state,level,pos,context) : Shapes.empty();
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (level instanceof ServerLevel server && !shelf && !next.is(state.getBlock()))
            ShopZones.get(server).put(pos,null);
        if (!level.isClientSide && !next.is(state.getBlock()) && level.getBlockEntity(pos) instanceof ShopDisplay display) {
            for (var item : display.drainStock()) {
                Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), item);
            }
        }
        super.onRemove(state, level, pos, next, moving);
    }
}
