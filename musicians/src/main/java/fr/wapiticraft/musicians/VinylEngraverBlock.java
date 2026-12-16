package fr.wapiticraft.musicians;

import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

final class VinylEngraverBlock extends HorizontalKineticBlock implements IBE<VinylEngraverEntity> {
    VinylEngraverBlock(Properties props){super(props);}
    @Override public Direction.Axis getRotationAxis(BlockState s){return s.getValue(HORIZONTAL_FACING).getAxis();}
    @Override public boolean hasShaftTowards(LevelReader w,BlockPos pos,BlockState s,Direction face){
        return s.getValue(HORIZONTAL_FACING).getOpposite()==face;
    }
    @Override public Class<VinylEngraverEntity> getBlockEntityClass(){return VinylEngraverEntity.class;}
    @Override public BlockEntityType<? extends VinylEngraverEntity> getBlockEntityType(){return MusicianRegistry.VINYL_ENGRAVER_ENTITY.get();}
    @Override public void setPlacedBy(Level w,BlockPos pos,BlockState s,LivingEntity placedBy,ItemStack stack){
        super.setPlacedBy(w,pos,s,placedBy,stack);
        if(!w.isClientSide&&placedBy instanceof Player p&&w.getBlockEntity(pos) instanceof VinylEngraverEntity machine)machine.claim(p.getUUID());
    }
    @Override protected InteractionResult useWithoutItem(BlockState s,Level w,BlockPos pos,Player p,BlockHitResult hit){
        if(p instanceof ServerPlayer player&&w.getBlockEntity(pos) instanceof VinylEngraverEntity machine){
            if(p.isShiftKeyDown()){
                var out=machine.take();
                if(!out.isEmpty()&&!p.addItem(out))p.drop(out,false);
            }else VinylEngraverNetwork.open(player,pos,0);
        }
        return InteractionResult.sidedSuccess(w.isClientSide);
    }
    @Override protected ItemInteractionResult useItemOn(ItemStack stack,BlockState s,Level w,BlockPos pos,Player p,
                                                         InteractionHand hand,BlockHitResult hit){
        if(!stack.is(MusicianRegistry.BLANK_VINYL.get()))return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if(!w.isClientSide&&w.getBlockEntity(pos) instanceof VinylEngraverEntity machine){
            var remainder=machine.port(Direction.DOWN).insertItem(0,stack.copy(),false);
            if(!p.isCreative())stack.shrink(stack.getCount()-remainder.getCount());
        }
        return ItemInteractionResult.sidedSuccess(w.isClientSide);
    }
    @Override public void onRemove(BlockState s,Level w,BlockPos pos,BlockState next,boolean moving){
        if(!s.is(next.getBlock())&&!w.isClientSide&&w.getBlockEntity(pos) instanceof VinylEngraverEntity machine)
            machine.dropItems(w,pos);
        super.onRemove(s,w,pos,next,moving);
    }
}
