package fr.wapiticraft.musicians;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
final class ProducerDeskBlock extends Block {
    ProducerDeskBlock(Properties properties) { super(properties); }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
        Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) ProducerDeskNetwork.open(serverPlayer, pos, 0);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
