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
    private static final int ROWS=1, BRANCH_PAGE=10;
    private static final Map<ServerPlayer,Session> sessions=new WeakHashMap<>();
    private static final class Session {
        final ServerLevel level; final BlockPos panel; final long id;
        long expires,armed,last;
        BlockPos first;
        boolean selecting;
        CivicLineage lineage;
        boolean lineageAdmin;
        Session(ServerPlayer p,BlockPos panel){
            level=p.serverLevel();this.panel=panel.immutable();id=p.getRandom().nextLong();
            expires=level.getGameTime()+4800;
        }
    }
    private static <D extends CustomPacketPayload> CustomPacketPayload.Type<D> key(String path){
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Settlers.ID,path));
    }
    public record Row(String name,String a,String b,String partner,String cause,String adoptedA,String adoptedB,long adoptionDay,int depth,long birth,long union,long unionEnd,long death,boolean child,int age){
        static void encode(RegistryFriendlyByteBuf f,Row r){
            f.writeUtf(r.name,96);f.writeUtf(r.a,96);f.writeUtf(r.b,96);f.writeUtf(r.partner,96);f.writeUtf(r.cause,128);
            f.writeUtf(r.adoptedA,96);f.writeUtf(r.adoptedB,96);f.writeLong(r.adoptionDay);
            f.writeVarInt(r.depth);f.writeLong(r.birth);f.writeLong(r.union);f.writeLong(r.unionEnd);f.writeLong(r.death);f.writeBoolean(r.child);f.writeVarInt(r.age);
        }
        static Row decode(RegistryFriendlyByteBuf f){
            return new Row(f.readUtf(96),f.readUtf(96),f.readUtf(96),f.readUtf(96),f.readUtf(128),f.readUtf(96),f.readUtf(96),f.readLong(),f.readVarInt(),f.readLong(),f.readLong(),f.readLong(),f.readLong(),f.readBoolean(),f.readVarInt());
        }
    }
    public record Node(UUID id,Row first,Row spouse,int children,int incoming){
        static void encode(RegistryFriendlyByteBuf b,Node node){
            b.writeUUID(node.id());Row.encode(b,node.first());
            b.writeBoolean(node.spouse()!=null);if(node.spouse()!=null)Row.encode(b,node.spouse());
            b.writeVarInt(node.children());b.writeByte(node.incoming());
        }
        static Node decode(RegistryFriendlyByteBuf b){
            var id=b.readUUID();var first=Row.decode(b);var other=b.readBoolean()?Row.decode(b):null;
            int count=b.readVarInt();if(count<0)throw new IllegalArgumentException("Invalid family size");
            int side=b.readUnsignedByte();if(side>2)throw new IllegalArgumentException("Invalid incoming branch");
            return new Node(id,first,other,count,side);
        }
    }
    public record BranchRequest(BlockPos pos,long nonce,UUID parent,int offset) implements CustomPacketPayload{
        static final Type<BranchRequest> TYPE=key("civic_branch_request");
        static final StreamCodec<RegistryFriendlyByteBuf,BranchRequest> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos());b.writeLong(p.nonce());b.writeUUID(p.parent());b.writeVarInt(p.offset());
        },b->new BranchRequest(b.readBlockPos(),b.readLong(),b.readUUID(),b.readVarInt()));
        @Override public Type<BranchRequest> type(){return TYPE;}
    }
    public record BranchView(BlockPos pos,long nonce,UUID parent,int offset,List<Node> children) implements CustomPacketPayload{
        static final Type<BranchView> TYPE=key("civic_branch_view");
        static final StreamCodec<RegistryFriendlyByteBuf,BranchView> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos());b.writeLong(p.nonce());b.writeUUID(p.parent());b.writeVarInt(p.offset());
            b.writeVarInt(p.children().size());
            p.children().forEach(n->Node.encode(b,n));
        },b->{
            var pos=b.readBlockPos();long nonce=b.readLong();var parent=b.readUUID();int offset=b.readVarInt();
            int size=b.readVarInt();
            if(offset<0||size<0||size>BRANCH_PAGE)throw new IllegalArgumentException("Invalid branch page");
            var children=new ArrayList<Node>(size);
            for(int i=0;i<size;i++)children.add(Node.decode(b));
            return new BranchView(pos,nonce,parent,offset,List.copyOf(children));
        });
        @Override public Type<BranchView> type(){return TYPE;}
    }
    public record View(BlockPos pos,long nonce,boolean admin,boolean grave,int local,int total,int flag,int page,int pages,String status,List<Node> rows)
            implements CustomPacketPayload {
        static final Type<View> TYPE=key("civic_view");
        static final StreamCodec<RegistryFriendlyByteBuf,View> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos);b.writeLong(p.nonce);b.writeBoolean(p.admin);b.writeBoolean(p.grave);
            b.writeVarInt(p.local);b.writeVarInt(p.total);b.writeVarInt(p.flag);b.writeVarInt(p.page);b.writeVarInt(p.pages);b.writeUtf(p.status,40);
            b.writeVarInt(p.rows.size());p.rows.forEach(r->Node.encode(b,r));
        },b->{
            var pos=b.readBlockPos();long nonce=b.readLong();boolean admin=b.readBoolean(),grave=b.readBoolean();
            int local=b.readVarInt(),total=b.readVarInt(),flag=b.readVarInt(),page=b.readVarInt(),pages=b.readVarInt();
            String status=b.readUtf(40);int size=b.readVarInt();
            if(size<0||size>ROWS)throw new IllegalArgumentException("Invalid civic page");
            var rows=new ArrayList<Node>();
            for(int i=0;i<size;i++)rows.add(Node.decode(b));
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
    public record PortraitRequest(BlockPos pos,long nonce,UUID node,boolean spouse) implements CustomPacketPayload {
        static final Type<PortraitRequest> TYPE=key("portrait_request");
        static final StreamCodec<RegistryFriendlyByteBuf,PortraitRequest> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos());b.writeLong(p.nonce());b.writeUUID(p.node());b.writeBoolean(p.spouse());
        },b->new PortraitRequest(b.readBlockPos(),b.readLong(),b.readUUID(),b.readBoolean()));
        @Override public Type<PortraitRequest> type(){return TYPE;}
    }
    public record Memory(String kind,String name,String translation,long day,int count) {}
    public record Portrait(BlockPos pos,long nonce,Row person,boolean archived,int look,long since,String love,long loveDay,
                           List<String> artists,List<Memory> memories) implements CustomPacketPayload {
        static final Type<Portrait> TYPE=key("portrait");
        static final StreamCodec<RegistryFriendlyByteBuf,Portrait> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos());b.writeLong(p.nonce());Row.encode(b,p.person());b.writeBoolean(p.archived());
            b.writeInt(p.look());b.writeLong(p.since());b.writeUtf(p.love(),96);b.writeLong(p.loveDay());
            b.writeVarInt(p.artists().size());for(var a:p.artists())b.writeUtf(a,96);
            b.writeVarInt(p.memories().size());
            for(var m:p.memories()){
                b.writeUtf(m.kind(),16);b.writeUtf(m.name(),96);b.writeUtf(m.translation(),96);
                b.writeLong(m.day());b.writeVarInt(m.count());
            }
        },b->{
            var at=b.readBlockPos();long nonce=b.readLong();var who=Row.decode(b);boolean archived=b.readBoolean();
            int look=b.readInt();long since=b.readLong();var love=b.readUtf(96);long loveDay=b.readLong();
            int artistCount=b.readVarInt();
            if(artistCount<0||artistCount>3)throw new IllegalArgumentException("Invalid portrait artists");
            var artists=new ArrayList<String>(artistCount);
            for(int i=0;i<artistCount;i++)artists.add(b.readUtf(96));
            int count=b.readVarInt();
            if(count<0||count>LifeStory.LIMIT)throw new IllegalArgumentException("Invalid portrait size");
            var memories=new ArrayList<Memory>(count);
            for(int i=0;i<count;i++)memories.add(new Memory(b.readUtf(16),b.readUtf(96),b.readUtf(96),b.readLong(),b.readVarInt()));
            return new Portrait(at,nonce,who,archived,look,since,love,loveDay,List.copyOf(artists),List.copyOf(memories));
        });
        @Override public Type<Portrait> type(){return TYPE;}
    }
    public record MakePoster(BlockPos pos,long nonce,UUID node,boolean photo,boolean spouse) implements CustomPacketPayload {
        static final Type<MakePoster> TYPE=key("make_poster");
        static final StreamCodec<RegistryFriendlyByteBuf,MakePoster> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.pos());b.writeLong(p.nonce());b.writeUUID(p.node());b.writeBoolean(p.photo());b.writeBoolean(p.spouse());
        },b->new MakePoster(b.readBlockPos(),b.readLong(),b.readUUID(),b.readBoolean(),b.readBoolean()));
        @Override public Type<MakePoster> type(){return TYPE;}
    }
    public record ViewPoster(FamilyPosterData data,boolean photo) implements CustomPacketPayload {
        static final Type<ViewPoster> TYPE=key("view_poster");
        static final StreamCodec<RegistryFriendlyByteBuf,ViewPoster> CODEC=StreamCodec.of((b,p)->{
            b.writeNbt(p.data().save());b.writeBoolean(p.photo());
        },b->new ViewPoster(FamilyPosterData.load(b.readNbt()),b.readBoolean()));
        @Override public Type<ViewPoster> type(){return TYPE;}
    }
    static void showPoster(ServerPlayer player,FamilyPosterData data,boolean photo){
        if(data.cards().isEmpty()){player.displayClientMessage(Component.translatable(T+"poster_blank"),true);return;}
        PacketDistributor.sendToPlayer(player,new ViewPoster(data,photo));
    }
    private static int materials(ServerPlayer p,net.minecraft.world.item.Item item,int by,boolean take){
        var items=p.getInventory();
        int found=0;
        for(int i=0;i<items.getContainerSize();i++){
            var stack=items.getItem(i);
            if(!stack.is(item))continue;
            int n=Math.min(stack.getCount(),by-found);
            found+=n;if(take)stack.shrink(n);
            if(found>=by)break;
        }
        if(take)items.setChanged();
        return found;
    }
    private static void makePoster(ServerPlayer p,MakePoster req){
        var s=check(p,req.pos(),req.nonce(),true);
        if(req.photo()||s==null||p.isSpectator()||s.lineage==null||s.lineageAdmin!=p.hasPermissions(2))return;
        long now=s.level.getGameTime();if(s.last!=0&&now-s.last<8)return;
        s.last=now;s.expires=now+4800;
        var chosen=s.lineage.family(req.node());
        if(chosen==null)return;
        var book=CivicBook.get(s.level);
        var art=FamilyPosterData.snapshot(s.level,book,s.lineage,req.node());
        if(art.cards().isEmpty()){p.displayClientMessage(Component.translatable(T+"photo_missing"),true);return;}
        int paper=4,sticks=4;
        if(!p.isCreative()){
            if(materials(p,net.minecraft.world.item.Items.PAPER,paper,false)<paper
                ||materials(p,net.minecraft.world.item.Items.STICK,sticks,false)<sticks){
                p.displayClientMessage(Component.translatable(T+"poster_materials",paper,sticks),true);return;
            }
            materials(p,net.minecraft.world.item.Items.PAPER,paper,true);
            materials(p,net.minecraft.world.item.Items.STICK,sticks,true);
        }
        var item=FamilyPosterBlock.printed(art,false);
        if(!p.getInventory().add(item))p.drop(item,false);
        p.displayClientMessage(Component.translatable(T+"poster_made"),true);
    }
    static void register(RegisterPayloadHandlersEvent e){
        e.registrar("8").playToServer(Request.TYPE,Request.CODEC,(p,c)->{
            if(c.player() instanceof ServerPlayer sp)c.enqueueWork(()->onRequest(sp,p));
        }).playToClient(View.TYPE,View.CODEC,(p,c)->c.enqueueWork(()->{
            if(FMLEnvironment.dist==Dist.CLIENT)fr.wapiticraft.settlers.client.CivicScreen.show(p);
        })).playToServer(BranchRequest.TYPE,BranchRequest.CODEC,(p,c)->{
            if(c.player() instanceof ServerPlayer sp)c.enqueueWork(()->branch(sp,p));
        }).playToClient(BranchView.TYPE,BranchView.CODEC,(p,c)->c.enqueueWork(()->{
            if(FMLEnvironment.dist==Dist.CLIENT)fr.wapiticraft.settlers.client.CivicScreen.branch(p);
        })).playToServer(PortraitRequest.TYPE,PortraitRequest.CODEC,(p,c)->{
            if(c.player() instanceof ServerPlayer sp)c.enqueueWork(()->portrait(sp,p));
        }).playToClient(Portrait.TYPE,Portrait.CODEC,(p,c)->c.enqueueWork(()->{
            if(FMLEnvironment.dist==Dist.CLIENT)fr.wapiticraft.settlers.client.CivicScreen.portrait(p);
        })).playToServer(MakePoster.TYPE,MakePoster.CODEC,(p,c)->{
            if(c.player() instanceof ServerPlayer sp)c.enqueueWork(()->makePoster(sp,p));
        }).playToClient(ViewPoster.TYPE,ViewPoster.CODEC,(p,c)->c.enqueueWork(()->{
            if(FMLEnvironment.dist==Dist.CLIENT)fr.wapiticraft.settlers.client.FamilyPosterScreen.open(p);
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
    private static Row row(CivicBook b,CivicBook.Person v,CivicBook.Person spouse,long start,long end){
        var a=b.adoption(v.id());
        return new Row(trim(v.name(),96),trim(b.name(v.first()),96),trim(b.name(v.second()),96),
            spouse==null?"":trim(spouse.name(),96),trim(v.cause(),128),a==null?"":trim(b.name(a.first()),96),
            a==null?"":trim(b.name(a.second()),96),a==null?-1:a.day(),0,v.birth(),start,end,v.death(),v.child(),v.age());
    }
    private static Node node(CivicBook b,CivicLineage tree,UUID id,UUID parent){
        var v=tree.family(id);
        return new Node(id,row(b,v.first(),v.spouse(),v.start(),v.end()),v.spouse()==null?null:row(b,v.spouse(),v.first(),v.start(),v.end()),tree.children(id).size(),parent==null?0:tree.incoming(parent,id));
    }
    private static void send(ServerPlayer player,Session s,int offset,String status){
        var b=CivicBook.get(s.level);
        boolean admin=player.hasPermissions(2);
        if(s.lineage==null||s.lineageAdmin!=admin){
            s.lineage=new CivicLineage(b.tree(s.level,s.panel,admin),b::adoption,b.unions());
            s.lineageAdmin=admin;
        }
        var roots=s.lineage.roots();
        int pages=Math.max(1,roots.size());
        int page=Math.clamp(offset,0,pages-1);
        var list=roots.isEmpty()?List.<Node>of():List.of(node(b,s.lineage,roots.get(page),null));
        PacketDistributor.sendToPlayer(player,new View(s.panel,s.id,admin,b.cemetery(s.level,s.panel)!=null,
            b.localCount(s.level,s.panel),admin?b.aliveCount():-1,admin?b.flagDays():0,page,pages,status,list));
    }
    private static void branch(ServerPlayer p,BranchRequest req){
        var s=check(p,req.pos(),req.nonce(),true);
        if(s==null||s.lineage==null||s.lineageAdmin!=p.hasPermissions(2)||req.offset()<0
           ||s.lineage.family(req.parent())==null)return;
        long now=s.level.getGameTime();
        if(s.last!=0&&now-s.last<4)return;
        s.last=now;s.expires=now+4800;
        var b=CivicBook.get(s.level);
        var children=s.lineage.children(req.parent());
        int at=req.offset();
        var payload=at>=children.size()?List.<Node>of():children.subList(at,at+Math.min(BRANCH_PAGE,children.size()-at))
            .stream().map(id->node(b,s.lineage,id,req.parent())).toList();
        PacketDistributor.sendToPlayer(p,new BranchView(s.panel,s.id,req.parent(),at,payload));
        if (!payload.isEmpty() && !s.lineage.roots().contains(req.parent()))
            NativeProgress.award(p,"three_generations");
    }
    private static void portrait(ServerPlayer player,PortraitRequest request){
        var session=check(player,request.pos(),request.nonce(),true);
        if(session==null||session.lineage==null||session.lineageAdmin!=player.hasPermissions(2))return;
        var family=session.lineage.family(request.node());
        if(family==null)return;
        var who=request.spouse()?family.spouse():family.first();
        if(who==null||who.alive())return;
        long now=session.level.getGameTime();
        if(session.last!=0&&now-session.last<4)return;
        session.last=now;session.expires=now+4800;
        var book=CivicBook.get(session.level);
        var archive=book.portrait(who.id());
        var person=row(book,who,request.spouse()?family.first():family.spouse(),family.start(),family.end());
        var memories=archive==null?List.<Memory>of():archive.events().stream()
            .map(m->new Memory(m.kind().name(),m.name(),m.translation(),m.day(),m.count())).toList();
        PacketDistributor.sendToPlayer(player,new Portrait(session.panel,session.id,person,archive!=null,archive==null?-1:archive.look(),
            archive==null?-1:archive.since(),archive==null?"":archive.love(),archive==null?-1:archive.loveDay(),
            archive==null?List.of():archive.artists(),memories));
    }
    private static void onRequest(ServerPlayer p,Request req){
        var s=check(p,req.pos,req.nonce,true);
        if(s==null)return;
        long now=s.level.getGameTime();
        if(s.last!=0&&now-s.last<4)return;
        s.last=now;
        s.expires=now+4800;
        if(req.action==PAGE){s.armed=0;send(p,s,req.number,"");return;}
        if(req.action==SELECT){
            if(p.isSpectator())return;
            s.armed=0;s.selecting=true;s.first=null;
            p.displayClientMessage(Component.translatable(T+"grave_start"),false);
            return;
        }
        if(!p.hasPermissions(2))return; // Never rely on the client hiding its buttons.
        var b=CivicBook.get(s.level);
        switch(req.action){
            case SET_DAYS -> {s.armed=0;send(p,s,0,b.setFlagDays(req.number)?"saved":"invalid_days");}
            case ARM -> {s.armed=now+240;send(p,s,0,"armed");}
            case RESET -> {
                if(s.armed==0||now>s.armed){send(p,s,0,"expired");return;}
                s.armed=0;b.reset(s.level);s.lineage=null;send(p,s,0,"reset_done");
            }
        }
    }
    static void pick(PlayerInteractEvent.RightClickBlock e){
        if(!(e.getEntity() instanceof ServerPlayer p)||e.getHand()!=InteractionHand.MAIN_HAND||!p.getMainHandItem().isEmpty())return;
        var s=sessions.get(p);
        if(s==null||!s.selecting)return;
        if(p.isSpectator()||check(p,s.panel,s.id,false)==null){sessions.remove(p);return;}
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
