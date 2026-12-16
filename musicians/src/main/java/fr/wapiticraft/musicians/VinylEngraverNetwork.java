package fr.wapiticraft.musicians;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class VinylEngraverNetwork {
    public static final String KEY="screen.wapiticraft_musicians.vinyl_engraver.";
    private static final int PAGE=6;
    private static final Map<ServerPlayer,Long> LAST=new WeakHashMap<>();
    private VinylEngraverNetwork(){}
    private static <T extends CustomPacketPayload> TypeName<T> name(String s){
        return new TypeName<>(new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID,s)));
    }
    private record TypeName<T extends CustomPacketPayload>(CustomPacketPayload.Type<T> value){}
    public record Release(UUID id,int edition,String title,String artist){}
    public record Action(BlockPos pos,int page,UUID release,int edition) implements CustomPacketPayload{
        static final Type<Action> TYPE=VinylEngraverNetwork.<Action>name("vinyl_engraver_action").value();
        static final StreamCodec<RegistryFriendlyByteBuf,Action> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos());b.writeVarInt(p.page());b.writeBoolean(p.release()!=null);
            if(p.release()!=null){b.writeUUID(p.release());b.writeVarInt(p.edition());}
        },b->{
            var pos=b.readBlockPos();int page=b.readVarInt();boolean select=b.readBoolean();
            return new Action(pos,page,select?b.readUUID():null,select?b.readVarInt():0);
        });
        @Override public Type<Action> type(){return TYPE;}
    }
    public record View(BlockPos pos,int page,int pages,boolean canEdit,int rpm,int progress,int input,int output,
                       String current,int version,List<Release> rows) implements CustomPacketPayload {
        static final Type<View> TYPE=VinylEngraverNetwork.<View>name("vinyl_engraver_view").value();
        static final StreamCodec<RegistryFriendlyByteBuf,View> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos);b.writeVarInt(p.page);b.writeVarInt(p.pages);b.writeBoolean(p.canEdit);
            b.writeVarInt(p.rpm);b.writeVarInt(p.progress);b.writeVarInt(p.input);b.writeVarInt(p.output);
            b.writeUtf(p.current,80);b.writeVarInt(p.version);b.writeVarInt(p.rows.size());
            for(var r:p.rows){b.writeUUID(r.id());b.writeVarInt(r.edition());b.writeUtf(r.title(),80);b.writeUtf(r.artist(),48);}
        },b->{
            var pos=b.readBlockPos();int page=b.readVarInt(),pages=b.readVarInt();boolean edit=b.readBoolean();
            int rpm=b.readVarInt(),progress=b.readVarInt(),input=b.readVarInt(),output=b.readVarInt();
            String current=b.readUtf(80);int version=b.readVarInt(),count=b.readVarInt();
            if(count<0||count>PAGE)throw new IllegalArgumentException("Invalid engraving page");
            var rows=new ArrayList<Release>();
            for(int i=0;i<count;i++)rows.add(new Release(b.readUUID(),b.readVarInt(),b.readUtf(80),b.readUtf(48)));
            return new View(pos,page,pages,edit,rpm,progress,input,output,current,version,List.copyOf(rows));
        });
        @Override public Type<View> type(){return TYPE;}
    }
    static void register(RegisterPayloadHandlersEvent event){
        event.registrar("1").playToServer(Action.TYPE,Action.CODEC,(p,c)->c.enqueueWork(()->{
            if(!(c.player() instanceof ServerPlayer player))return;
            var machine=machine(player,p.pos());if(machine==null)return;
            long tick=player.serverLevel().getGameTime();var last=LAST.get(player);
            if(last!=null&&tick>=last&&tick-last<4)return;LAST.put(player,tick);
            if(p.release()!=null)machine.configure(player,p.release(),p.edition());
            open(player,p.pos(),p.page());
        })).playToClient(View.TYPE,View.CODEC,(p,c)->c.enqueueWork(()->{
            if(FMLEnvironment.dist==Dist.CLIENT)fr.wapiticraft.musicians.client.VinylEngraverScreen.show(p);
        }));
    }
    private static VinylEngraverEntity machine(ServerPlayer player,BlockPos pos){
        var level=player.serverLevel();
        return player.canInteractWithBlock(pos,1)&&level.hasChunkAt(pos)&&level.getBlockEntity(pos) instanceof VinylEngraverEntity e?e:null;
    }
    static void open(ServerPlayer player,BlockPos pos,int at){
        var e=machine(player,pos);if(e==null)return;
        var albums=AlbumCatalog.get(player.serverLevel()).publishedCopies();
        int pages=Math.max(1,(albums.size()+PAGE-1)/PAGE),page=Math.clamp(at,0,pages-1);
        var rows=albums.stream().skip((long)page*PAGE).limit(PAGE)
            .map(a->new Release(a.id(),a.version(),a.title(),a.artist())).toList();
        var album=e.album().orElse(null);
        PacketDistributor.sendToPlayer(player,new View(pos,page,pages,e.canConfigure(player),(int)Math.abs(e.getSpeed()),
            e.progress()*100/VinylEngraverEntity.WORK,e.inputCount(),e.outputCount(),album==null?"":album.title(),
            album==null?0:album.version(),rows));
    }
}
