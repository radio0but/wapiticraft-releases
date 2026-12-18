package fr.wapiticraft.settlers;

import com.mojang.serialization.MapCodec;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.*;

public final class DiningTop extends CarpetBlock implements EntityBlock {
    private static final MapCodec<DiningTop> CODEC=simpleCodec(DiningTop::new);
    private static final VoxelShape TOP=box(0,0,0,16,2,16);
    DiningTop(Properties p){super(p);}
    @Override public MapCodec<DiningTop> codec(){return CODEC;}
    @Override public VoxelShape getShape(BlockState s,BlockGetter l,BlockPos p,CollisionContext c){return TOP;}
    @Override public BlockEntity newBlockEntity(BlockPos p,BlockState s){return new Data(p,s);}
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level l,BlockState s,BlockEntityType<T> t){
        return l.isClientSide||t!=Settlers.DINING_TOP_DATA.get()?null:(w,p,b,e)->((Data)e).expire();
    }
    public static final class Data extends BlockEntity {
        private record Serving(ItemStack dish,long expiry){}
        private final EnumMap<Direction,Serving> servings=new EnumMap<>(Direction.class);
        Data(BlockPos p,BlockState s){super(Settlers.DINING_TOP_DATA.get(),p,s);}
        public ItemStack servedAt(Direction side){
            var food=servings.get(side);
            return food==null?ItemStack.EMPTY:food.dish();
        }
        void serve(Direction side,ItemStack actualFood){
            if(level==null||level.isClientSide||actualFood.isEmpty())return;
            servings.put(ResidentMeals.roast(actualFood)?Direction.UP:side,new Serving(actualFood.copyWithCount(1),level.getGameTime()+80));
            sync();
        }
        private void expire(){
            if(!servings.isEmpty()&&servings.values().removeIf(s->level.getGameTime()>=s.expiry()))sync();
        }
        private void sync(){level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),Block.UPDATE_CLIENTS);}
        // Display only: no inventory, drops or on-disk servings.
        @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries){
            var tag=new CompoundTag();
            tag.putBoolean("MealDisplay",true);
            servings.forEach((side,s)->tag.put(side.getName(),s.dish().save(registries)));
            return tag;
        }
        @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registries){
            super.loadAdditional(tag,registries);servings.clear();
            for(var side:Direction.values()){
                var stack=ItemStack.parseOptional(registries,tag.getCompound(side.getName()));
                if(!stack.isEmpty())servings.put(side,new Serving(stack,Long.MAX_VALUE));
            }
        }
    }
}
