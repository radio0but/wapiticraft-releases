package fr.wapiticraft.tools;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;
import fr.wapiticraft.tools.api.GuitarInstruments;

/** In-world amp that anchors live guitar audio to its position. */
public final class GuitarAmplifierBlock extends Block {
    public static final MapCodec<GuitarAmplifierBlock> CODEC = simpleCodec(GuitarAmplifierBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    public static final EnumProperty<Mode> MODE = EnumProperty.create("mode", Mode.class);

    public enum Mode implements StringRepresentable {
        STANDBY("standby"), COMPUTER("computer"), MICROPHONE("microphone"), DRUM("drum"),
        COMPUTER_DRUM("computer_drum"), GUITAR("guitar");
        private final String name;
        Mode(String name) { this.name = name; }
        @Override public String getSerializedName() { return name; }
    }

    public GuitarAmplifierBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, net.minecraft.core.Direction.NORTH)
            .setValue(POWERED, false).setValue(MODE, Mode.STANDBY));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, POWERED, MODE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            refreshMode(serverLevel, pos);
        }
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block sourceBlock,
                                BlockPos sourcePos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, sourceBlock, sourcePos, movedByPiston);
        if (!level.isClientSide && level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            refreshMode(serverLevel, pos);
        }
    }

    public static void refreshMode(net.minecraft.server.level.ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.is(ModRegistry.GUITAR_AMPLIFIER.get())) return;
        Mode mode = FrequencyNetwork.amplifierMode(level, pos);
        if (state.getValue(MODE) != mode) level.setBlock(pos, state.setValue(MODE, mode), Block.UPDATE_CLIENTS);
    }

    static void refreshAll(net.minecraft.server.level.ServerLevel level, BlockPos extra) {
        java.util.Set<BlockPos> candidates = new java.util.HashSet<>(GuitarAmpRouting.boundAmplifiers(level));
        if (extra != null) candidates.add(extra.immutable());
        // FrequencyNetwork owns the set of explicitly linked devices; this remains a small, bounded list.
        candidates.addAll(FrequencyNetwork.linkedAmplifiers(level));
        candidates.forEach(pos -> refreshMode(level, pos));
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!level.isClientSide && state.getBlock() != newState.getBlock()) {
            if (level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
                GuitarAmpRouting.unbindAmplifier(serverLevel, pos);
            }
            BlockPos matPos = DrumMatBlock.findMatForAmplifier(level, pos);
            if (matPos != null) DrumMatPlayback.stop(level, matPos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        BlockPos matPos = DrumMatBlock.findMatForAmplifier(level, pos);
        if (matPos != null) {
            if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
                openDrumRoll(serverPlayer, matPos);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!GuitarInstruments.isGuitar(stack)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            boolean connected = GuitarAmpRouting.toggle(serverPlayer, StudioTarget.world(pos));
            serverPlayer.displayClientMessage(
                net.minecraft.network.chat.Component.translatable(connected
                    ? "message.wapiticraft_tools.guitar_amp_linked" : "message.wapiticraft_tools.guitar_amp_unlinked"), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                                  Player player, BlockHitResult hit) {
        BlockPos matPos = DrumMatBlock.findMatForAmplifier(level, pos);
        if (matPos == null) return net.minecraft.world.InteractionResult.PASS;
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            openDrumRoll(serverPlayer, matPos);
        }
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static void openDrumRoll(ServerPlayer player, BlockPos matPos) {
        if (!player.serverLevel().hasChunkAt(matPos)
            || !(player.serverLevel().getBlockEntity(matPos) instanceof DrumMatBlockEntity mat)) return;
        PacketDistributor.sendToPlayer(player,
            new DrumMatStatePayload(matPos, mat.getPattern(), DrumMatPlayback.isPlaying(player.serverLevel(), matPos),
                DrumMatPlayback.isLooping(player.serverLevel(), matPos),
                DrumMatPlayback.tickPosition(player.serverLevel(), matPos),
                DrumMatBlock.getNearbyDrumIndices(player.serverLevel(), matPos)));
    }
}
