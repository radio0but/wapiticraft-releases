package fr.wapiticraft.musicians;

import fr.wapiticraft.musicians.production.TrackStore;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class BandBookingMenu {
    private static final Set<UUID> PENDING = new HashSet<>();
    private static final String KEY = "screen.wapiticraft_musicians.contract_bureau.";
    private BandBookingMenu() {}
    public record Row(UUID id,String name){}
    public record View(BlockPos pos,int menu,UUID contract,UUID band,List<Row> rows) implements CustomPacketPayload {
        static final Type<View> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID,"band_booking_menu"));
        static final StreamCodec<RegistryFriendlyByteBuf,View> CODEC=StreamCodec.of((buf,p)->{
            buf.writeBlockPos(p.pos);buf.writeVarInt(p.menu);buf.writeUUID(p.contract);
            buf.writeBoolean(p.band!=null);
            if(p.band!=null)buf.writeUUID(p.band);
            buf.writeVarInt(p.rows.size());
            for(var row:p.rows){buf.writeUUID(row.id());buf.writeUtf(row.name(),96);}
        },buf->{
            BlockPos pos=buf.readBlockPos();int menu=buf.readVarInt();UUID contract=buf.readUUID();
            UUID band=buf.readBoolean()?buf.readUUID():null;
            int size=buf.readVarInt();
            if(size<0||size>32)throw new IllegalArgumentException("band menu size");
            var rows=new ArrayList<Row>();
            for(int i=0;i<size;i++)rows.add(new Row(buf.readUUID(),buf.readUtf(96)));
            return new View(pos,menu,contract,band,List.copyOf(rows));
        });
        @Override public Type<View> type(){return TYPE;}
    }
    static void register(PayloadRegistrar registrar){
        registrar.playToClient(View.TYPE,View.CODEC,(view,ctx)->ctx.enqueueWork(()->
            fr.wapiticraft.musicians.client.ContractBureauScreen.showBands(view)));
    }
    static void handle(ServerPlayer player,ContractBureauMenu menu,ContractBureauBlockEntity bureau,
                       ContractBureauNetwork.Request request){
        var level=player.serverLevel();
        UUID owner=player.getUUID();
        var id=ContractIdentity.canonicalId(bureau.original()).orElse(null);
        var data=ScheduledShowData.get(level);
        var event=id==null?null:data.findByContract(id).orElse(null);
        if(event==null||!event.ownerId().equals(owner)||event.status()!=ScheduledShowData.Status.SCHEDULED
                ||data.stage(id)==null||data.bandPlan(id).isPresent()){
            ContractBureauNetwork.sendSnapshot(player,request.pos(),KEY+"band_prerequisites");return;
        }
        var bands=BandRegistry.get(level);
        if(request.action()==ContractBureauNetwork.Action.LIST_BANDS){
            var rows=bands.owned(owner).stream().filter(b->!b.archived()).map(b->new Row(b.id(),b.name())).toList();
            PacketDistributor.sendToPlayer(player,new View(request.pos(),menu.containerId,id,null,rows));return;
        }
        if(!id.equals(request.contract()))return;
        UUID band;
        try{band=UUID.fromString(request.localDate());}catch(IllegalArgumentException e){return;}
        if(bands.find(owner,band).filter(b->!b.archived()).isEmpty())return;
        if(request.action()==ContractBureauNetwork.Action.LIST_BAND_SETLISTS){
            var rows=BandSetlists.get(level).forBand(owner,band).stream().filter(l->!l.main().isEmpty())
                .map(l->new Row(l.id(),l.title())).toList();
            PacketDistributor.sendToPlayer(player,new View(request.pos(),menu.containerId,id,band,rows));return;
        }
        UUID setlist;
        try{setlist=UUID.fromString(request.zone());}catch(IllegalArgumentException e){return;}
        if(BandSetlists.get(level).find(owner,band,setlist).isEmpty()||PENDING.size()>=4||!PENDING.add(owner))return;
        var server=level.getServer();
        var store=new TrackStore(server.getWorldPath(LevelResource.ROOT).resolve("wapiticraft-music"));
        CompletableFuture.supplyAsync(()->{
            try{return store.snapshot();}catch(java.io.IOException ignored){return null;}
        },Util.ioPool()).whenComplete((tracks,failure)->server.execute(()->{
            PENDING.remove(owner);
            if(player.hasDisconnected()||player.serverLevel()!=level||player.containerMenu!=menu||!menu.stillValid(player)
               ||!ContractBureauNetwork.isValidBureau(player,level,request.pos())
               ||level.getBlockEntity(request.pos())!=bureau
               ||ContractIdentity.canonicalId(bureau.original()).filter(id::equals).isEmpty())return;
            String status=KEY+"band_audio_missing";
            if(tracks!=null&&failure==null){
                Map<String,Long> index=new HashMap<>();
                for(var track:tracks.tracks())index.put(track.id(),track.milliseconds());
                try{
                    BandContractBooking.bind(level,owner,id,band,setlist,t->Objects.equals(index.get(t.hash()),t.duration()));
                    status=KEY+"band_saved";
                }catch(IllegalArgumentException ex){
                    status=KEY+switch(ex.getMessage()==null?"":ex.getMessage()){
                        case "booking_conflict","individual_booking" -> "band_conflict";
                        case "stage_capacity","unavailable_member" -> "band_capacity";
                        case "unavailable_track" -> "band_audio_missing";
                        default -> "band_prerequisites";
                    };
                }
            }
            ContractBureauNetwork.sendSnapshot(player,request.pos(),status);
        }));
    }
}
