package fr.wapiticraft.settlers;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

final class CivicPanelBlock extends Block {
    CivicPanelBlock(Properties p){super(p);}
    @Override protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos p,Player user,BlockHitResult h){
        if(user instanceof ServerPlayer player)CivicNetwork.open(player,p);
        return InteractionResult.sidedSuccess(l.isClientSide());
    }
}
