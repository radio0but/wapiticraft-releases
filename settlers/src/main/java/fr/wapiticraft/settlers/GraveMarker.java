package fr.wapiticraft.settlers;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import java.util.UUID;

final class GraveMarker extends Block implements EntityBlock {
    private static final VoxelShape SHAPE=Shapes.or(box(2,0,2,14,3,14),box(5,3,5,11,15,11));
    GraveMarker(Properties p){super(p);}
    @Override protected VoxelShape getShape(BlockState s,BlockGetter l,BlockPos p,CollisionContext c){return SHAPE;}
    @Override public Data newBlockEntity(BlockPos p,BlockState s){return new Data(p,s);}
    @Override protected void tick(BlockState s,ServerLevel l,BlockPos p,RandomSource r){
        if(l.getBlockEntity(p) instanceof Data d&&d.epoch!=CivicBook.get(l).epoch())l.removeBlock(p,false);
    }
    @Override protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos p,Player player,BlockHitResult hit){
        if(player instanceof ServerPlayer user&&l.getBlockEntity(p) instanceof Data d&&l instanceof ServerLevel level){
            var person=CivicBook.get(level).person(d.owner);
            if(person!=null)user.displayClientMessage(Component.translatable(CivicNetwork.T+"epitaph",person.name(),person.death()+1),false);
        }
        return InteractionResult.sidedSuccess(l.isClientSide());
    }
    static final class Data extends BlockEntity {
        UUID owner;long epoch;
        Data(BlockPos p,BlockState s){super(Settlers.GRAVE_DATA.get(),p,s);}
        void mark(UUID uuid,long epoch){this.owner=uuid;this.epoch=epoch;setChanged();}
        @Override public void onLoad(){super.onLoad();if(level instanceof ServerLevel l)l.scheduleTick(worldPosition,getBlockState().getBlock(),3);}
        @Override protected void saveAdditional(CompoundTag t,HolderLookup.Provider r){
            super.saveAdditional(t,r);if(owner!=null)t.putUUID("Owner",owner);t.putLong("Epoch",epoch);
        }
        @Override protected void loadAdditional(CompoundTag t,HolderLookup.Provider r){
            super.loadAdditional(t,r);owner=t.hasUUID("Owner")?t.getUUID("Owner"):null;epoch=t.getLong("Epoch");
        }
    }
}
