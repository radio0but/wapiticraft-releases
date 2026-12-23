package fr.wapiticraft.musicians;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.*;

final class VinylEngraverEntity extends KineticBlockEntity {
    static final int WORK=3_200;
    private UUID owner,release;
    private int edition,progress;
    private final ItemStackHandler stacks=new ItemStackHandler(2){
        @Override public boolean isItemValid(int slot,ItemStack stack){return slot==0&&stack.is(MusicianRegistry.BLANK_VINYL.get());}
        @Override protected void onContentsChanged(int slot){setChanged();sendData();}
    };
    private final IItemHandler shared=new Port(true,true),in=new Port(true,false);
    VinylEngraverEntity(BlockPos pos,BlockState s){super(MusicianRegistry.VINYL_ENGRAVER_ENTITY.get(),pos,s);}
    @Override public float calculateStressApplied(){lastStressApplied=4f;return lastStressApplied;}
    IItemHandler port(Direction side){return side==Direction.UP?in:shared;}
    void claim(UUID id){if(owner==null){owner=id;setChanged();}}
    boolean canConfigure(ServerPlayer p){return owner==null||owner.equals(p.getUUID())||p.hasPermissions(2);}
    boolean configure(ServerPlayer p,UUID id,int number){
        if(!canConfigure(p)||!(level instanceof ServerLevel s)||AlbumCatalog.get(s).edition(id,number).isEmpty())return false;
        claim(p.getUUID());
        if(!Objects.equals(id,release)||number!=edition){release=id;edition=number;progress=0;setChanged();sendData();}
        return true;
    }
    Optional<AlbumCatalog.Edition> album(){
        return level instanceof ServerLevel s&&release!=null?AlbumCatalog.get(s).edition(release,edition):Optional.empty();
    }
    int progress(){return progress;}
    int inputCount(){return stacks.getStackInSlot(0).getCount();}
    int outputCount(){return stacks.getStackInSlot(1).getCount();}
    ItemStack take(){return stacks.extractItem(1,64,false);}
    void dropItems(Level w,BlockPos at){for(int i=0;i<2;i++)Containers.dropItemStack(w,at.getX(),at.getY(),at.getZ(),stacks.getStackInSlot(i));}
    @Override public void tick(){
        super.tick();
        if(!(level instanceof ServerLevel server)||getSpeed()==0||stacks.getStackInSlot(0).isEmpty())return;
        var album=album().orElse(null);if(album==null)return;
        var result=VinylDisc.make(album);var out=stacks.getStackInSlot(1);
        if(!out.isEmpty()&&(!ItemStack.isSameItemSameComponents(out,result)||out.getCount()>=result.getMaxStackSize()))return;
        progress=Math.min(WORK,progress+Math.max(1,(int)Math.abs(getSpeed())));
        if(progress<WORK){setChanged();if(level.getGameTime()%10==0)sendData();return;}
        stacks.setStackInSlot(1,result.copyWithCount(out.getCount()+1));
        stacks.extractItem(0,1,false);progress=0;setChanged();sendData();
        if (server == server.getServer().overworld()) EncoreHistory.get(server).pressed();
        var operator = owner == null ? null : server.getServer().getPlayerList().getPlayer(owner);
        if (operator != null && operator.level() == server && worldPosition.distToCenterSqr(operator.position()) <= 24 * 24)
            NativeProgress.award(operator, "first_press");
    }
    @Override protected void write(CompoundTag tag,HolderLookup.Provider p,boolean client){
        super.write(tag,p,client);
        if(!client&&owner!=null)tag.putUUID("Owner",owner);
        if(release!=null)tag.putUUID("Release",release);
        tag.putInt("Edition",edition);tag.putInt("Progress",progress);tag.put("Inventory",stacks.serializeNBT(p));
    }
    @Override protected void read(CompoundTag tag,HolderLookup.Provider p,boolean client){
        super.read(tag,p,client);
        if(!client)owner=tag.hasUUID("Owner")?tag.getUUID("Owner"):null;
        release=tag.hasUUID("Release")?tag.getUUID("Release"):null;
        edition=tag.getInt("Edition");progress=Math.clamp(tag.getInt("Progress"),0,WORK);
        if(tag.contains("Inventory")){
            var inventory=tag.getCompound("Inventory").copy();
            inventory.putInt("Size",2);stacks.deserializeNBT(p,inventory);
        }
    }
    private final class Port implements IItemHandler {
        private final boolean insert,extract;
        Port(boolean insert,boolean extract){this.insert=insert;this.extract=extract;}
        @Override public int getSlots(){return 2;}
        @Override public ItemStack getStackInSlot(int slot){return slot>=0&&slot<2?stacks.getStackInSlot(slot):ItemStack.EMPTY;}
        @Override public ItemStack insertItem(int slot,ItemStack stack,boolean simulate){
            return slot==0&&insert?stacks.insertItem(0,stack,simulate):stack;
        }
        @Override public ItemStack extractItem(int slot,int amount,boolean simulate){
            return slot==1&&extract?stacks.extractItem(1,amount,simulate):ItemStack.EMPTY;
        }
        @Override public int getSlotLimit(int slot){return 64;}
        @Override public boolean isItemValid(int slot,ItemStack stack){return insert&&slot==0&&stacks.isItemValid(0,stack);}
    }
}
