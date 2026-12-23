package fr.wapiticraft.settlers;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.saveddata.SavedData;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;

final class ShowTickets extends SavedData {
    record Run(UUID contract,long date,boolean real,long stage){
        static Run of(ShowBridge.Show show){return new Run(show.id(),show.date(),show.real(),show.stage().asLong());}
        Key seat(BlockPos p){return new Key(contract,date,real,stage,p.asLong());}
    }
    record Key(UUID contract,long date,boolean real,long stage,long seat){
        Run run(){return new Run(contract,date,real,stage);}
    }
    record Ticket(Key key,UUID serial){
        BlockPos pos(){return BlockPos.of(key.seat);}
        static Ticket read(ItemStack item){
            if(!item.is(Settlers.SHOW_TICKET.get()))return null;
            return decode(item.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag());
        }
        static Ticket decode(CompoundTag t){
            if(!t.hasUUID("Contract")||!t.hasUUID("Serial")||!t.contains("Date",Tag.TAG_LONG)
                ||!t.contains("Seat",Tag.TAG_LONG)||!t.contains("Stage",Tag.TAG_LONG))return null;
            return new Ticket(new Key(t.getUUID("Contract"),t.getLong("Date"),t.getBoolean("Real"),t.getLong("Stage"),t.getLong("Seat")),t.getUUID("Serial"));
        }
        CompoundTag encode(){
            var tag=new CompoundTag();tag.putUUID("Contract",key.contract);tag.putUUID("Serial",serial);
            tag.putLong("Date",key.date);tag.putBoolean("Real",key.real);tag.putLong("Stage",key.stage);tag.putLong("Seat",key.seat);
            return tag;
        }
        ShowBridge.Show show(ServerLevel s){
            var show=ShowBridge.find(s,key.contract);
            return show!=null&&show.date()==key.date&&show.real()==key.real&&show.stage().asLong()==key.stage?show:null;
        }
    }
    private record Row(UUID serial,boolean used){}
    private final Map<Run,Long> firstPrint=new HashMap<>();
    private static final Factory<ShowTickets> FACTORY=new Factory<>(ShowTickets::new,ShowTickets::load,null);
    private final Map<Key,Row> issued=new HashMap<>();
    private final java.util.Set<UUID> ephemeralRuns=new java.util.HashSet<>();
    private final Map<UUID,Ticket> spectators=new HashMap<>();
    static ShowTickets get(ServerLevel level){return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,"wapiticraft_show_tickets");}
    static ShowTickets load(CompoundTag tag,HolderLookup.Provider p){
        var book=new ShowTickets();
        for(var value:tag.getList("Tickets",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)value;var ticket=Ticket.decode(row);
            if(ticket!=null){
                book.issued.put(ticket.key,new Row(ticket.serial,row.getBoolean("Used")));
                if(row.contains("SaleOpened",Tag.TAG_LONG))
                    book.firstPrint.merge(ticket.key.run(),row.getLong("SaleOpened"),Math::min);
            }
        }
        return book;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider p){
        var out=new ListTag();
        issued.forEach((key,row)->{
            if(ephemeralRuns.contains(key.contract))return;
            var t=new Ticket(key,row.serial).encode();t.putBoolean("Used",row.used);
            var opened=firstPrint.get(key.run());if(opened!=null)t.putLong("SaleOpened",opened);
            out.add(t);
        });
        tag.put("Tickets",out);return tag;
    }
    ItemStack print(ServerLevel level,ShowBridge.Show show){
        var hall=ShowBridge.venue(level,show);
        if(hall==null||show.encore()||!show.scheduled()||show.remaining(level)<=0)return ItemStack.EMPTY;
        var run=Run.of(show);
        for(var seat:VenueDirectory.get(level).seats(level,hall,show.stage(),true)){
            var key=run.seat(seat);
            if(issued.containsKey(key))continue;
            var id=UUID.randomUUID();
            var ticket=new Ticket(key,id);
            var item=new ItemStack(Settlers.SHOW_TICKET.get());
            item.set(DataComponents.CUSTOM_DATA,CustomData.of(ticket.encode()));
            item.set(DataComponents.CUSTOM_NAME,Component.translatable("settlers.ticket.named",hall.name(),seat.getX(),seat.getY(),seat.getZ()));
            issued.put(key,new Row(id,false));firstPrint.putIfAbsent(run,level.getGameTime());setDirty();
            return item;
        }
        return ItemStack.EMPTY;
    }
    Ticket invite(ServerLevel level, ShowBridge.Show show, ShopMarker hall, java.util.List<BlockPos> seats, UUID resident) {
        var run=Run.of(show);
        for (var seat : seats) {
            var key=run.seat(seat);
            if (issued.containsKey(key) || !hall.inside(seat) || SeatBlock.isSeatOccupied(level,seat)
                || VenueDirectory.get(level).reservedByOther(seat,resident,level.getGameTime())) continue;
            var serial=UUID.randomUUID();
            issued.put(key,new Row(serial,false));ephemeralRuns.add(show.id());setDirty();
            return new Ticket(key,serial);
        }
        return null;
    }
    void clearInvitations(UUID contract){
        if(!ephemeralRuns.remove(contract))return;
        issued.keySet().removeIf(key->key.contract.equals(contract));
        firstPrint.keySet().removeIf(key->key.contract.equals(contract));
        setDirty();
    }
    int redeemed(ShowBridge.Show show,java.util.List<BlockPos> seats) {
        var run=Run.of(show);
        return (int)seats.stream().map(run::seat).map(issued::get).filter(row->row!=null&&row.used).count();
    }
    int issued(ShowBridge.Show show,java.util.List<BlockPos> seats){
        var run=Run.of(show);return (int)seats.stream().map(run::seat).filter(issued::containsKey).count();
    }
    boolean mayJoinSale(ServerLevel level,Ticket ticket,UUID resident,int tier){
        var run=ticket.key.run();
        var opened=firstPrint.get(run);
        if(opened==null)return true; // Legacy tickets were already on sale before the update.
        return level.getGameTime()-opened>=TicketRush.delay(resident,run.contract,run.date,tier);
    }
    boolean valid(Ticket ticket){
        if(ticket==null)return false;
        var row=issued.get(ticket.key);
        return row!=null&&!row.used&&row.serial.equals(ticket.serial);
    }
    // Renew the bearer serial on a handoff: stale copies cannot redeem or be returned again.
    Ticket transfer(Ticket ticket){
        if(!valid(ticket))return null;
        var next=new Ticket(ticket.key,UUID.randomUUID());
        issued.put(ticket.key,new Row(next.serial,false));setDirty();return next;
    }
    boolean release(Ticket ticket){
        if(!valid(ticket))return false;
        issued.remove(ticket.key);setDirty();return true;
    }
    static boolean give(ServerLevel level,Resident resident,ItemStack stack){
        var book=get(level);var ticket=Ticket.read(stack);
        if(!book.valid(ticket)||resident.isBaby()||resident.interest().migrant())return false;
        var old=resident.interest().ticket();
        if(book.valid(old)){var prior=old.show(level);if(prior!=null&&(prior.scheduled()||prior.started()))return false;}
        var show=ticket.show(level);
        if(show==null||!show.started()&&(!show.scheduled()||show.remaining(level)<=0))return false;
        var hall=ShowBridge.venue(level,show);
        if(hall==null||!hall.inside(ticket.pos())||!VenueDirectory.exists(level,ticket.pos(),true))return false;
        var received=book.transfer(ticket);
        if(received==null)return false;
        resident.interest().ticket(received);stack.shrink(1);return true;
    }
    boolean redeem(Ticket ticket){
        if(!valid(ticket))return false;
        issued.put(ticket.key,new Row(ticket.serial,true));setDirty();
        return true;
    }
    static boolean admitPlayer(ServerLevel level,BlockPos pos,Player player,ItemStack item){
        var book=get(level);var ticket=Ticket.read(item);
        if(!book.valid(ticket)||!ticket.pos().equals(pos))return false;
        var show=ticket.show(level);
        if(show==null||!show.admission(level)||!VenueDirectory.exists(level,pos,true))return false;
        var hall=ShowBridge.venue(level,show);
        if(hall==null||!hall.inside(pos))return false;
        SeatBlock.sitDown(level,pos,player);
        if(!player.isPassenger())return false;
        book.redeem(ticket);
        book.spectators.put(player.getUUID(),ticket);
        item.shrink(1);
        return true;
    }
    static void watch(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event){
        if(!(event.getEntity().level() instanceof ServerLevel level)||!ShowBridge.available()||event.getEntity().tickCount%10!=0)return;
        var player=event.getEntity();var tickets=get(level);
        var ticket=tickets.spectators.get(player.getUUID());
        if(ticket==null)return;
        var show=ticket.show(level);
        var vehicle=player.getVehicle();
        if(vehicle==null||!vehicle.blockPosition().equals(ticket.pos())){
            tickets.spectators.remove(player.getUUID());return;
        }
        if(show==null||!show.admission(level)){
            player.stopRiding();tickets.spectators.remove(player.getUUID());
        }
    }
    static void leave(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event){
        if(ShowBridge.available()&&event.getEntity().level() instanceof ServerLevel level)get(level).spectators.remove(event.getEntity().getUUID());
    }
}
