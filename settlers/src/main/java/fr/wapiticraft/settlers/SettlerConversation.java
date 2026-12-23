package fr.wapiticraft.settlers;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import fr.wapiticraft.settlers.SettlerDialogueGraph.Node;

public final class SettlerConversation {
    public static final int LEAVE=-1;
    public static final String KEY="settlers.conversation.";
    private static final Map<ServerPlayer,Session> sessions=new WeakHashMap<>();
    private static final int IDLE_TICKS=1200;
    private static long nextId;

    private static final class Session {
        final long id, started;
        final WeakReference<Resident> resident;
        long lastAction;
        int revision;
        boolean sidetracked;
        Node page=Node.ROOT;
        Session(Resident resident,long now) {
            id=++nextId; started=now; lastAction=now-4; this.resident=new WeakReference<>(resident);
        }
    }

    private SettlerConversation() {}

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Request.TYPE,Request.CODEC,(msg,ctx) -> {
            if(ctx.player() instanceof ServerPlayer p) ctx.enqueueWork(()->accept(p,msg));
        }).playToClient(View.TYPE,View.CODEC,(msg,ctx) -> ctx.enqueueWork(()->{
            if(FMLEnvironment.dist==Dist.CLIENT) fr.wapiticraft.settlers.client.SettlerConversationScreen.receive(msg);
        }));
    }

    /** Intercept the entity click itself, before a held item's vanilla use can consume it. */
    static void interact(PlayerInteractEvent.EntityInteract event) {
        if(event.getHand()!=InteractionHand.MAIN_HAND || !(event.getTarget() instanceof Resident resident)
                || event.getEntity().isSpectator()) return;
        event.setCanceled(true); event.setCancellationResult(InteractionResult.sidedSuccess(resident.level().isClientSide));
        if(event.getEntity() instanceof ServerPlayer player){
            if(event.getItemStack().is(Settlers.SHOW_TICKET.get())){
                boolean given=valid(player,resident)&&ShowTickets.give(player.serverLevel(),resident,event.getItemStack());
                player.displayClientMessage(Component.translatable(given?"settlers.ticket.gifted":"settlers.ticket.gift_refused"),true);
                return;
            }
            if(event.getItemStack().is(Settlers.YULE_PARCEL.get())){
                if(valid(player,resident))YuleGifts.give(player,resident,event.getItemStack());
                else if(resident.isSleeping())player.displayClientMessage(Component.translatable(KEY+"sleeping"),true);
                return;
            }
            open(player,resident);
        }
    }

    private static boolean valid(ServerPlayer player,Resident resident) {
        return resident!=null && resident.isAlive() && !resident.isRemoved() && !resident.isSleeping()
            && !resident.isInWaterOrBubble() && player.isAlive() && !player.isSpectator() && !player.isRemoved()
            && resident.level()==player.level() && player.distanceToSqr(resident)<=36.0D;
    }

    private static void open(ServerPlayer p,Resident r) {
        if(!valid(p,r)) {
            if(r.isSleeping()) p.displayClientMessage(Component.translatable(KEY+"sleeping"),true);
            return;
        }
        finish(p,false,"");
        var session=new Session(r,p.serverLevel().getGameTime());
        sessions.put(p,session);
        r.pauseFor(p.getUUID());
        send(p,r,session,r.shopLife().observation(r,p.serverLevel()));
    }

    private static void accept(ServerPlayer p,Request request) {
        var session=sessions.get(p);
        if(session==null || session.id!=request.session) return;
        if(request.target==LEAVE) { finish(p,false,""); return; }
        Resident r=session.resident.get();
        if(!valid(p,r)) { finish(p,true,"gone"); return; }
        long now=p.serverLevel().getGameTime();
        if(session.revision!=request.revision || now<session.lastAction+4) return;
        var observed=r.shopLife().observation(r,p.serverLevel());
        var selected=SettlerDialogueGraph.choices(session.page,observed).stream().filter(q->q.target().ordinal()==request.target).findFirst().orElse(null);
        session.lastAction=now;
        session.revision++;
        if(selected!=null) session.page=selected.target();
        send(p,r,session,observed);
    }

    private static void send(ServerPlayer p,Resident r,Session session,ResidentShopLife.Observation observed) {
        var options=SettlerDialogueGraph.choices(session.page,observed).stream()
            .map(q->new Option(q.target().ordinal(),Component.translatable(q.key()))).toList();
        var visit=observed.visit();
        Component reply=switch(session.page) {
            case ROOT -> {
                if(r.hunger().hungry())yield line(p,r,ResidentHungerSpeech.topic(r));
                if(session.revision==0){
                    var surprise=WapitiFanRecognition.greeting(r,p);
                    if(surprise!=null)yield surprise;
                }
                long now=p.serverLevel().getGameTime();
                if(session.revision==0&&r.musicMemory().leadWithIt(r,now))yield r.musicMemory().greeting(r,p.getUUID());
                if(session.revision==0&&r.musicMemory().suggestBooking(r,now))yield r.musicMemory().bookingLine(r,p.getUUID());
                yield line(p,r,"intro",r.getName());
            }
            case BOOK_ARTIST -> r.musicMemory().canRequestBooking(r)?r.musicMemory().bookingLine(r,p.getUUID()):line(p,r,"intro",r.getName());
            case MUSICIAN -> r.musicMemory().hasMemory()?r.musicMemory().line(r,p.getUUID()):line(p,r,"intro",r.getName());
            case HERE -> observed.here().isEmpty() ? line(p,r,"intro",r.getName()) : line(p,r,"inside",observed.here());
            case VISIT -> visit==null ? line(p,r,"intro",r.getName()) :
                line(p,r,visit.outcome().name().toLowerCase(Locale.ROOT),visit.name(),
                    visit.item().isEmpty() ? Component.empty() : visit.item().getHoverName());
            case PARTNER -> observed.partner().isEmpty() ? line(p,r,"intro",r.getName()) : line(p,r,"partner",observed.partner());
            case OTHER_TASTE -> line(p,r,"other_taste",Component.translatable(KEY+"interest."+observed.secondary().key()));
            case TASTES -> line(p,r,"tastes",Component.translatable(KEY+"interest."+observed.interest().key()));
            case FOOD_REQUEST, COLLECTION_REQUEST -> {
                boolean meal=session.page==Node.FOOD_REQUEST;
                String style=switch(r.profile().tone()) {
                    case WARM, RESERVED, CAUTIOUS, HELPFUL -> "gentle";
                    case DRY, PRACTICAL, GRUMPY -> "direct";
                    case PLAYFUL, CURIOUS, BUBBLY, DREAMY, ROCKER -> "enthusiastic";
                };
                yield Component.translatable(KEY+"request."+(meal?"meal.":"collection.")+style,
                    ResidentShopLife.specialRequest(r,meal));
            }
            case INTEREST -> r.interest().describe(r,p.serverLevel(),p.getUUID());
            case FEELING -> visit==null ? line(p,r,"intro",r.getName()) : line(p,r,"liked",visit.name());
            case NEXT -> visit==null ? line(p,r,"intro",r.getName()) : line(p,r,"next_"+visit.outcome().name().toLowerCase(Locale.ROOT),visit.name());
        };
        if(session.revision>0){
            var aside=EncoreRumors.digression(r,p,session.page,session.sidetracked);
            if(aside!=null){
                session.sidetracked=true;
                // Put the aside in the chat, not in the limited-height answer box.
                p.sendSystemMessage(Component.translatable("settlers.resident.talk.speaker",r.getName(),aside));
            }
        }
        PacketDistributor.sendToPlayer(p,new View(session.id,session.revision,true,r.getName().getString(),r.lookCode(),reply,options));
    }

    private static Component line(ServerPlayer p,Resident r,String topic,Object... facts) {
        return r.dialogue().line(r,p.getUUID(),topic,facts);
    }

    static void heartbeat(PlayerTickEvent.Post event) {
        if(!(event.getEntity() instanceof ServerPlayer player)) return;
        var session=sessions.get(player);
        if(session==null || player.tickCount%10!=0) return;
        Resident r=session.resident.get();
        if(!valid(player,r)) { finish(player,true,"gone"); return; }
        ServerLevel level=player.serverLevel();
        long now=level.getGameTime();
        if(now-session.lastAction>=IDLE_TICKS) { finish(player,true,"timeout"); return; }
        if (now-session.started>110 && !r.isBaby() && r.hunger().points() == 0) {
            finish(player,true,"find_food");
            return;
        }
        if(now-session.started>110 && SettlerBedGoal.bedtime(level) && (r.isBaby()||SettlerBeds.get(level).claimOf(r.getUUID())!=null))
            finish(player,true,"bedtime");
    }

    static void loggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if(event.getEntity() instanceof ServerPlayer p) finish(p,false,"");
    }

    static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if(event.getEntity() instanceof ServerPlayer p) finish(p,true,"gone");
    }

    private static void finish(ServerPlayer p,boolean notify,String reason) {
        var session=sessions.remove(p);
        if(session==null) return;
        var resident=session.resident.get();
        if(resident!=null) resident.resumeFor(p.getUUID());
        if(notify) PacketDistributor.sendToPlayer(p,new View(session.id,session.revision,false,"",-1,
            Component.translatable(KEY+reason),List.of()));
    }

    public record Option(int target,Component label) {}
    public record Request(long session,int revision,int target) implements CustomPacketPayload {
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(Settlers.ID,"settler_conversation_request"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((b,p)->{
            b.writeLong(p.session);b.writeVarInt(p.revision);b.writeByte(p.target);
        },b->new Request(b.readLong(),b.readVarInt(),b.readByte()));
        @Override public Type<Request> type(){return TYPE;}
    }
    public record View(long session,int revision,boolean active,String name,int look,Component reply,List<Option> options)
            implements CustomPacketPayload {
        static final Type<View> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(Settlers.ID,"settler_conversation_view"));
        static final StreamCodec<RegistryFriendlyByteBuf,View> CODEC=StreamCodec.of((b,v)->{
            b.writeLong(v.session);b.writeVarInt(v.revision);b.writeBoolean(v.active);b.writeUtf(v.name,160);b.writeVarInt(v.look);
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b,v.reply);
            b.writeByte(v.options.size());
            for(var op:v.options) {
                b.writeByte(op.target);ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b,op.label);
            }
        },b->{
            long id=b.readLong();int revision=b.readVarInt();boolean active=b.readBoolean();String name=b.readUtf(160);int look=b.readVarInt();
            Component reply=ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
            int count=b.readUnsignedByte();
            if(count>6) throw new IllegalArgumentException("Invalid conversation options");
            var options=new ArrayList<Option>(count);
            for(int i=0;i<count;i++) options.add(new Option(b.readByte(),ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b)));
            return new View(id,revision,active,name,look,reply,List.copyOf(options));
        });
        @Override public Type<View> type(){return TYPE;}
    }
}
