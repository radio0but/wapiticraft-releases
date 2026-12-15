package fr.wapiticraft.musicians;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import com.simibubi.create.content.decoration.copycat.CopycatBlock;
import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

final class ShowStageBlock extends CopycatBlock {
    static final String SELECTION = "WapiticraftSelectedStage";

    ShowStageBlock(Properties properties) { super(properties); }

    @Override public BlockEntityType<? extends CopycatBlockEntity> getBlockEntityType() {
        return MusicianRegistry.STAGE_TILE_ENTITY.get();
    }

    @Override public boolean canConnectTexturesToward(BlockAndTintGetter level, BlockPos from, BlockPos to,
                                                      BlockState state) {
        return true;
    }

    @Override public BlockState getAcceptedBlockState(Level level, BlockPos pos, ItemStack item, Direction face) {
        BlockState material = super.getAcceptedBlockState(level, pos, item, face);
        if (material != null && level != null
                && (!isShapeFullBlock(material.getShape(level, pos))
                    || !isShapeFullBlock(material.getCollisionShape(level, pos)))) return null;
        return material;
    }

    @Override protected net.minecraft.world.phys.shapes.VoxelShape getShape(
            BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos,
            net.minecraft.world.phys.shapes.CollisionContext context) {
        return Shapes.block();
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                          Player player, BlockHitResult hit) {

        if (player instanceof ServerPlayer serverPlayer && level == serverPlayer.server.overworld()) {
            if (!player.isShiftKeyDown()) {
                StageDirectory.open(serverPlayer, pos);
                return InteractionResult.CONSUME;
            }
            player.getPersistentData().putLong(SELECTION, pos.asLong());
            player.displayClientMessage(Component.translatable("show.wapiticraft_musicians.stage_selected"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
