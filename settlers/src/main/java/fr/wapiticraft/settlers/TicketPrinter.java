package fr.wapiticraft.settlers;

import java.util.UUID;
import java.util.function.Predicate;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

final class TicketPrinter extends BaseEntityBlock {
    private static final MapCodec<TicketPrinter> CODEC=simpleCodec(TicketPrinter::new);
    TicketPrinter(Properties properties){super(properties);}
    @Override protected MapCodec<? extends TicketPrinter> codec(){return CODEC;}
    @Override public RenderShape getRenderShape(BlockState state){return RenderShape.MODEL;}
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new Stock(pos,state);}
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type){
        return level.isClientSide?null:createTickerHelper(type,Settlers.PRINTER_STOCK.get(),Stock::tick);
    }
    @Override protected ItemInteractionResult useItemOn(ItemStack item,BlockState state,Level level,BlockPos pos,Player player,InteractionHand hand,BlockHitResult hit){
        if(player.isSpectator())return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if(!(level.getBlockEntity(pos) instanceof Stock stock))return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if(!ShowBridge.available()){
            if(!level.isClientSide)player.displayClientMessage(Component.translatable("settlers.ticket.integration"),true);
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if(item.is(Settlers.SHOW_TICKET.get())){
            if(level instanceof ServerLevel s){
                boolean returned=stock.returnTicket(s,item);
                player.displayClientMessage(Component.translatable(returned?"settlers.ticket.returned":"settlers.ticket.return_refused"),true);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        var contract=ShowBridge.contract(item);
        if(contract.isPresent()){
            if(level instanceof ServerLevel s){
                var show=ShowBridge.find(s,contract.get());
                if(show==null){
                    player.displayClientMessage(Component.translatable("settlers.ticket.link_missing"),true);
                }else if(!show.owner().equals(player.getUUID())&&!player.hasPermissions(2)){
                    player.displayClientMessage(Component.translatable("settlers.ticket.link_owner"),true);
                }else if(!show.scheduled()||show.remaining(s)<=0){
                    player.displayClientMessage(Component.translatable("settlers.ticket.link_closed"),true);
                }else{
                    stock.contract=show.id();stock.setChanged();
                    stock.status(player);
                }
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if(item.is(Items.PAPER)){
            if(!level.isClientSide){
                var left=stock.slots.insertItem(0,item.copy(),false);
                if(!player.getAbilities().instabuild)item.shrink(item.getCount()-left.getCount());
                stock.status(player);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit){
        if(player.isSpectator())return InteractionResult.PASS;
        if(!level.isClientSide&&level.getBlockEntity(pos) instanceof Stock stock){
            if(ShowBridge.available()) {
                if(!player.isShiftKeyDown()){
                    var out=stock.takeMatching(item->stock.sellable((ServerLevel)level,item));
                    if(!out.isEmpty()&&!player.addItem(out))player.drop(out,false);
                }
                stock.status(player);
            }else player.displayClientMessage(Component.translatable("settlers.ticket.integration"),true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moving){
        if(!state.is(next.getBlock())&&!level.isClientSide&&level.getBlockEntity(pos) instanceof Stock stock){
            for(int i=0;i<Stock.SLOTS;i++){
                var stack=stock.slots.extractItem(i,64,false);
                if(!stack.isEmpty())Containers.dropItemStack(level,pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,stack);
            }
        }
        super.onRemove(state,level,pos,next,moving);
    }
    static final class Stock extends BlockEntity {
        static final int SLOTS=10;
        private UUID contract;
        private final ItemStackHandler slots=new ItemStackHandler(SLOTS){
            @Override public boolean isItemValid(int slot,ItemStack stack){return slot==0&&stack.is(Items.PAPER);}
            @Override protected void onContentsChanged(int slot){setChanged();}
        };
        private final IItemHandler all=new Port(true,true),in=new Port(true,false),out=new Port(false,true);
        Stock(BlockPos pos,BlockState state){super(Settlers.PRINTER_STOCK.get(),pos,state);}
        IItemHandler port(Direction side){return !ShowBridge.available()?null:side==null||side==Direction.DOWN?all:side==Direction.UP?in:out;}
        @Override public void onLoad(){
            super.onLoad();
            if(level instanceof ServerLevel s)ShopDirectory.get(s).addPrinter(worldPosition);
        }
        @Override public void setRemoved(){
            if(level instanceof ServerLevel s)ShopDirectory.get(s).removePrinter(worldPosition);
            super.setRemoved();
        }
        private ShopMarker office(ServerLevel s){
            var shop=ShopDirectory.get(s).at(s,worldPosition);
            return shop!=null&&shop.category()==ShopCategory.BOX_OFFICE?shop:null;
        }
        boolean sellable(ServerLevel s,ItemStack item){
            var data=ShowTickets.Ticket.read(item);
            if(!ShowTickets.get(s).valid(data))return false;
            var show=data.show(s);
            return show!=null&&(show.started()||show.scheduled()&&show.remaining(s)>0);
        }
        boolean returnTicket(ServerLevel s,ItemStack item){
            var ticket=ShowTickets.Ticket.read(item);var book=ShowTickets.get(s);
            if(!book.valid(ticket)||!sellable(s,item)||!java.util.Objects.equals(contract,ticket.key().contract()))return false;
            for(int i=1;i<SLOTS;i++)if(slots.getStackInSlot(i).isEmpty()){
                var returned=book.transfer(ticket);
                if(returned==null)return false;
                var copy=item.copyWithCount(1);
                copy.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.of(returned.encode()));
                slots.setStackInSlot(i,copy);item.shrink(1);return true;
            }
            // Full output tray: release the seat and refund one sheet for reprinting, if possible.
            if(slots.insertItem(0,new ItemStack(Items.PAPER),true).isEmpty()&&book.release(ticket)){
                slots.insertItem(0,new ItemStack(Items.PAPER),false);item.shrink(1);return true;
            }
            return false;
        }
        ItemStack peekMatching(Predicate<ItemStack> match){
            int slot=matchingSlot(match);
            return slot<0?ItemStack.EMPTY:slots.getStackInSlot(slot);
        }
        ItemStack takeMatching(Predicate<ItemStack> match){
            int slot=matchingSlot(match);
            return slot<0?ItemStack.EMPTY:slots.extractItem(slot,1,false);
        }
        private int matchingSlot(Predicate<ItemStack> match){
            for(int i=1;i<SLOTS;i++){
                var item=slots.getStackInSlot(i);
                if(!item.isEmpty()&&match.test(item))return i;
            }
            return -1;
        }
        void status(Player p){
            if(!(level instanceof ServerLevel s))return;
            int paper=slots.getStackInSlot(0).getCount(),ready=0;
            for(int i=1;i<SLOTS;i++)if(sellable(s,slots.getStackInSlot(i)))ready++;
            Component message;
            var show=ShowBridge.find(s,contract);
            if(office(s)==null)message=Component.translatable("settlers.ticket.no_office");
            else if(contract==null)message=Component.translatable("settlers.ticket.unbound",paper);
            else if(show==null)message=Component.translatable("settlers.ticket.not_scheduled");
            else if(!s.hasChunkAt(show.stage()))message=Component.translatable("settlers.ticket.hall_unloaded");
            else{
                var hall=ShowBridge.venue(s,show);
                if(hall==null)message=Component.translatable("settlers.ticket.no_hall",show.stage().getX(),show.stage().getY(),show.stage().getZ());
                else{
                    var seats=VenueDirectory.get(s).seats(s,hall,show.stage(),true);
                    int total=seats.size(),issued=ShowTickets.get(s).issued(show,seats);
                    var key=total==0?"settlers.ticket.no_seats":show.started()?"settlers.ticket.already_started":
                        !show.scheduled()||show.remaining(s)<=0?"settlers.ticket.not_scheduled":"settlers.ticket.count";
                    message=Component.translatable(key,total,issued,ready,paper);
                }
            }
            p.displayClientMessage(message,true);
        }
        static void tick(Level level,BlockPos pos,BlockState state,Stock stock){
            if(!(level instanceof ServerLevel s)||!ShowBridge.available()
                ||(s.getGameTime()+pos.asLong())%20!=0||stock.office(s)==null)return;
            int empty=-1;
            for(int i=1;i<SLOTS;i++){
                var item=stock.slots.getStackInSlot(i);
                if(!item.isEmpty()&&!stock.sellable(s,item))stock.slots.extractItem(i,1,false);
                if(empty<0&&stock.slots.getStackInSlot(i).isEmpty())empty=i;
            }
            if(empty<0||stock.slots.getStackInSlot(0).isEmpty()||stock.contract==null)return;
            var show=ShowBridge.find(s,stock.contract);
            if(show==null)return;
            var printed=ShowTickets.get(s).print(s,show);
            if(printed.isEmpty())return;
            stock.slots.extractItem(0,1,false);
            stock.slots.setStackInSlot(empty,printed);
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registry){
            super.loadAdditional(tag,registry);
            contract=tag.hasUUID("Contract")?tag.getUUID("Contract"):null;
            var inventory=tag.getCompound("Inventory").copy();
            inventory.putInt("Size",SLOTS); // Existing printers used two slots; keep their paper and first ticket.
            slots.deserializeNBT(registry,inventory);
        }
        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registry){
            super.saveAdditional(tag,registry);
            if(contract!=null)tag.putUUID("Contract",contract);
            tag.put("Inventory",slots.serializeNBT(registry));
        }
        private final class Port implements IItemHandler{
            private final boolean input,output;
            Port(boolean input,boolean output){this.input=input;this.output=output;}
            @Override public int getSlots(){return SLOTS;}
            @Override public ItemStack getStackInSlot(int slot){return slot==0&&input||slot>0&&slot<SLOTS&&output?slots.getStackInSlot(slot):ItemStack.EMPTY;}
            @Override public int getSlotLimit(int slot){return slot==0?64:1;}
            @Override public boolean isItemValid(int slot,ItemStack stack){return input&&slots.isItemValid(slot,stack);}
            @Override public ItemStack insertItem(int slot,ItemStack stack,boolean simulate){return input&&slot==0?slots.insertItem(slot,stack,simulate):stack;}
            @Override public ItemStack extractItem(int slot,int amount,boolean simulate){return output&&slot>0&&slot<SLOTS?slots.extractItem(slot,amount,simulate):ItemStack.EMPTY;}
        }
    }
}
