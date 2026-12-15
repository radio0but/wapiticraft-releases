package fr.wapiticraft.settlers;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class CivicNetwork {
    public static final String T="settlers.civic.";
    public static final int PAGE=0,SET_DAYS=1,ARM=2,RESET=3,SELECT=4;
    private static final int ROWS=7;
    private static final Map<ServerPlayer,Session> sessions=new WeakHashMap<>();
    private static final class Session {
        final ServerLevel level; final BlockPos panel; final long id;
        long expires,armed,last;
        BlockPos first;
        boolean selecting;
        Session(ServerPlayer p,BlockPos panel){
            level=p.serverLevel();this.panel=panel.immutable();id=p.getRandom().nextLong();
            expires=level.getGameTime()+4800;
        }
    }
    private static <D extends CustomPacketPayload> CustomPacketPayload.Type<D> key(String path){
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Settlers.ID,path));
    }
    public record Row(String name,String a,String b,String partner,String cause,String adoptedA,String adoptedB,long adoptionDay,int depth,long birth,long union,long death,boolean child,int age){
        static void encode(RegistryFriendlyByteBuf f,Row r){
            f.writeUtf(r.name,96);f.writeUtf(r.a,96);f.writeUtf(r.b,96);f.writeUtf(r.partner,96);f.writeUtf(r.cause,128);
            f.writeUtf(r.adoptedA,96);f.writeUtf(r.adoptedB,96);f.writeLong(r.adoptionDay);
            f.writeVarInt(r.depth);f.writeLong(r.birth);f.writeLong(r.union);f.writeLong(r.death);f.writeBoolean(r.child);f.writeVarInt(r.age);
        }
        static Row decode(RegistryFriendlyByteBuf f){
            return new Row(f.readUtf(96),f.readUtf(96),f.readUtf(96),f.readUtf(96),f.readUtf(128),f.readUtf(96),f.readUtf(96),f.readLong(),f.readVarInt(),f.readLong(),f.readLong(),f.readLong(),f.readBoolean(),f.readVarInt());
        }
    }
    public record View(BlockPos pos,long nonce,boolean admin,boolean grave,int local,int total,int flag,int page,int pages,String status,List<Row> rows)
            implements CustomPacketPayload {
        static final Type<View> TYPE=key("civic_view");
        static final StreamCodec<RegistryFriendlyByteBuf,View> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos);b.writeLong(p.nonce);b.writeBoolean(p.admin);b.writeBoolean(p.grave);
            b.writeVarInt(p.local);b.writeVarInt(p.total);b.writeVarInt(p.flag);b.writeVarInt(p.page);b.writeVarInt(p.pages);b.writeUtf(p.status,40);
            b.writeVarInt(p.rows.size());p.rows.forEach(r->Row.encode(b,r));
        },b->{
            var pos=b.readBlockPos();long nonce=b.readLong();boolean admin=b.readBoolean(),grave=b.readBoolean();
            int local=b.readVarInt(),total=b.readVarInt(),flag=b.readVarInt(),page=b.readVarInt(),pages=b.readVarInt();
            String status=b.readUtf(40);int size=b.readVarInt();
            if(size<0||size>ROWS)throw new IllegalArgumentException("Invalid civic page");
            var rows=new ArrayList<Row>();
            for(int i=0;i<size;i++)rows.add(Row.decode(b));
            return new View(pos,nonce,admin,grave,local,total,flag,page,pages,status,List.copyOf(rows));
        });
        @Override public Type<View> type(){return TYPE;}
    }
    public record Request(BlockPos pos,long nonce,int action,int number) implements CustomPacketPayload {
        static final Type<Request> TYPE=key("civic_request");
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos);b.writeLong(p.nonce);b.writeByte(p.action);b.writeVarInt(p.number);
        },b->new Request(b.readBlockPos(),b.readLong(),b.readUnsignedByte(),b.readVarInt()));
        @Override public Type<Request> type(){return TYPE;}
    }
    static void register(RegisterPayloadHandlersEvent e){
        e.registrar("4").playToServer(Request.TYPE,Request.CODEC,(p,c)->{
            if(c.player() instanceof ServerPlayer sp)c.enqueueWork(()->onRequest(sp,p));
        }).playToClient(View.TYPE,View.CODEC,(p,c)->c.enqueueWork(()->{
            if(FMLEnvironment.dist==Dist.CLIENT)fr.wapiticraft.settlers.client.CivicScreen.show(p);
        }));
    }
    static void open(ServerPlayer p,BlockPos pos){
        var s=new Session(p,pos);sessions.put(p,s);
        send(p,s,0,"");
    }
    private static Session check(ServerPlayer p,BlockPos pos,long nonce,boolean near){
        var s=sessions.get(p);
        if(s==null||s.id!=nonce||!s.panel.equals(pos)||p.serverLevel()!=s.level
            ||s.expires<s.level.getGameTime()||!s.level.hasChunkAt(pos)||!s.level.getBlockState(pos).is(Settlers.CIVIC_PANEL.get())
            ||near&&!p.canInteractWithBlock(pos,1))return null;
        return s;
    }
    private static String trim(String s,int max){return s.length()>max?s.substring(0,max):s;}
    private static void send(ServerPlayer player,Session s,int offset,String status){
        var b=CivicBook.get(s.level);
        boolean admin=player.hasPermissions(2);
        var tree=b.tree(s.level,s.panel,admin);
        int pages=Math.max(1,(tree.size()+ROWS-1)/ROWS);
        int page=Math.clamp(offset,0,pages-1);
        var list=new ArrayList<Row>();
        for(int i=page*ROWS;i<Math.min(tree.size(),(page+1)*ROWS);i++){
            var e=tree.get(i);var v=e.data();
            var adopted=b.adoption(v.id());
            list.add(new Row(trim(v.name(),96),trim(b.name(v.first()),96),trim(b.name(v.second()),96),
                trim(b.name(v.partner()),96),trim(v.cause(),128),
                adopted==null?"":trim(b.name(adopted.first()),96),adopted==null?"":trim(b.name(adopted.second()),96),
                adopted==null?-1:adopted.day(),e.indent(),v.birth(),v.union(),v.death(),v.child(),v.age()));
        }
        PacketDistributor.sendToPlayer(player,new View(s.panel,s.id,admin,b.cemetery(s.level,s.panel)!=null,
            b.localCount(s.level,s.panel),admin?b.aliveCount():-1,admin?b.flagDays():0,page,pages,status,list));
    }
    private static void onRequest(ServerPlayer p,Request req){
        var s=check(p,req.pos,req.nonce,true);
        if(s==null)return;
        long now=s.level.getGameTime();
        if(s.last!=0&&now-s.last<4)return;
        s.last=now;
        s.expires=now+4800;
        if(req.action==PAGE){s.armed=0;send(p,s,req.number,"");return;}
        if(!p.hasPermissions(2))return; // Never rely on the client hiding its buttons.
        var b=CivicBook.get(s.level);
        switch(req.action){
            case SET_DAYS -> {s.armed=0;send(p,s,0,b.setFlagDays(req.number)?"saved":"invalid_days");}
            case ARM -> {s.armed=now+240;send(p,s,0,"armed");}
            case RESET -> {
                if(s.armed==0||now>s.armed){send(p,s,0,"expired");return;}
                s.armed=0;b.reset(s.level);send(p,s,0,"reset_done");
            }
            case SELECT -> {
                s.armed=0;s.selecting=true;s.first=null;
                p.displayClientMessage(Component.translatable(T+"grave_start"),false);
            }
        }
    }
    static void pick(PlayerInteractEvent.RightClickBlock e){
        if(!(e.getEntity() instanceof ServerPlayer p)||e.getHand()!=InteractionHand.MAIN_HAND||!p.getMainHandItem().isEmpty())return;
        var s=sessions.get(p);
        if(s==null||!s.selecting)return;
        if(!p.hasPermissions(2)||check(p,s.panel,s.id,false)==null){sessions.remove(p);return;}
        var at=e.getPos();
        e.setCancellationResult(InteractionResult.SUCCESS);e.setCanceled(true);
        if(e.getFace()!=Direction.UP||!s.level.getBlockState(at).isFaceSturdy(s.level,at,Direction.UP)||!at.closerThan(s.panel,49)){
            p.displayClientMessage(Component.translatable(T+"grave_floor"),true);return;
        }
        s.level.sendParticles(ParticleTypes.HAPPY_VILLAGER,at.getX()+.5,at.getY()+1.2,at.getZ()+.5,10,.3,.2,.3,.02);
        if(s.first==null){s.first=at.immutable();p.displayClientMessage(Component.translatable(T+"grave_second"),true);return;}
        String reply=CivicBook.get(s.level).cemetery(s.level,s.panel,s.first,at.immutable());
        p.displayClientMessage(Component.translatable(T+reply),false);
        if(reply.equals("grave_saved")){s.selecting=false;s.first=null;}
    }
}
