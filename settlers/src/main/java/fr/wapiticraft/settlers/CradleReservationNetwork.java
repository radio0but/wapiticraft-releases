package fr.wapiticraft.settlers;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class CradleReservationNetwork {
    public static final String KEY="settlers.cradle.reservation.";
    public static final int ROTATE=0,CANCEL=1,CLEAR=2;
    private static final Map<ServerPlayer,Draft> DRAFTS=new WeakHashMap<>();
    private record Draft(ServerLevel level,SettlerBeds.SlotPair pair,Direction facing,long expires){}
    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String name){return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Settlers.ID,name));}
    public record Preview(boolean active,BlockPos first,BlockPos second,Direction facing) implements CustomPacketPayload {
        static final Type<Preview> TYPE=CradleReservationNetwork.type("cradle_reservation_preview");
        static final StreamCodec<RegistryFriendlyByteBuf,Preview> CODEC=StreamCodec.of((b,p)->{b.writeBoolean(p.active);b.writeBlockPos(p.first);b.writeBlockPos(p.second);b.writeByte(p.facing.get2DDataValue());},b->new Preview(b.readBoolean(),b.readBlockPos(),b.readBlockPos(),Direction.from2DDataValue(b.readUnsignedByte()&3)));
        @Override public Type<Preview> type(){return TYPE;}
    }
    public record Action(int action) implements CustomPacketPayload {
        static final Type<Action> TYPE=CradleReservationNetwork.type("cradle_reservation_action");
        static final StreamCodec<RegistryFriendlyByteBuf,Action> CODEC=StreamCodec.of((b,p)->b.writeByte(p.action),b->new Action(b.readUnsignedByte()));
        @Override public Type<Action> type(){return TYPE;}
    }
    static void register(RegisterPayloadHandlersEvent event){
        event.registrar("2").playToServer(Action.TYPE,Action.CODEC,(request,ctx)->{if(ctx.player() instanceof ServerPlayer p)ctx.enqueueWork(()->action(p,request.action));})
            .playToClient(Preview.TYPE,Preview.CODEC,(view,ctx)->ctx.enqueueWork(()->{if(FMLEnvironment.dist==Dist.CLIENT)fr.wapiticraft.settlers.client.CradlePreview.receive(view);}));
    }
    private static void tell(ServerPlayer p,Draft d){PacketDistributor.sendToPlayer(p,new Preview(d!=null,d==null?BlockPos.ZERO:d.pair.first(),d==null?BlockPos.ZERO:d.pair.second(),d==null?Direction.NORTH:d.facing));}
    private static void message(ServerPlayer p,String key){p.displayClientMessage(Component.translatable(KEY+key),true);}
    private static void close(ServerPlayer p){DRAFTS.remove(p);tell(p,null);}
    private static boolean editable(ServerPlayer p,BlockPos pos){return !p.isSpectator()&&p.getAbilities().mayBuild&&p.serverLevel().hasChunkAt(pos)&&p.serverLevel().mayInteract(p,pos);}
    private static Draft current(ServerPlayer p){
        var d=DRAFTS.get(p);if(d==null)return null;
        if(d.level!=p.serverLevel()||d.level.getGameTime()>d.expires||!editable(p,d.pair.first())||!editable(p,d.pair.second())
            ||p.distanceToSqr(Vec3.atCenterOf(d.pair.first()))>64||!d.pair.equals(SettlerBeds.get(d.level).reservationPair(d.level,d.pair.first()))){close(p);return null;}
        return d;
    }
    private static void action(ServerPlayer p,int action){
        var d=current(p);if(d==null)return;
        if(action==CANCEL){close(p);return;}
        if(action==CLEAR){CradleReservations.get(d.level).clear(d.level,d.pair);close(p);message(p,"cleared");return;}
        if(action==ROTATE){d=new Draft(d.level,d.pair,d.facing.getClockWise(),d.level.getGameTime()+6000);DRAFTS.put(p,d);tell(p,d);}
    }
    static void pick(PlayerInteractEvent.RightClickBlock event){
        if(event.getHand()!=InteractionHand.MAIN_HAND||!event.getItemStack().isEmpty()||event.getEntity().isSpectator())return;
        if(event.getLevel().isClientSide){if(fr.wapiticraft.settlers.client.CradlePreview.active())consume(event);return;}
        if(!(event.getEntity() instanceof ServerPlayer p))return;
        var l=p.serverLevel();var at=event.getPos();var d=current(p);
        if(d!=null){
            consume(event);
            if(event.getFace()!=Direction.UP||!p.canInteractWithBlock(at,1)){message(p,"invalid");return;}
            var spot=new CradleReservations.Spot(at.above(),d.facing);
            if(!editable(p,spot.pos())||!editable(p,spot.foot())||!CradleReservations.get(l).reserve(l,d.pair,spot)){message(p,"invalid");return;}
            close(p);message(p,"saved");return;
        }
        var state=l.getBlockState(at);
        if(!state.is(Settlers.BED.get())||!editable(p,at)||!p.canInteractWithBlock(at,1))return;
        var pair=SettlerBeds.get(l).reservationPair(l,SettlerBed.head(at,state));
        if(pair==null||!editable(p,pair.first())||!editable(p,pair.second()))return;
        consume(event);
        var old=CradleReservations.get(l).forPair(l,pair.first(),pair.second());
        var orientation=old==null?state.getValue(SettlerBed.FACING):old.facing();
        d=new Draft(l,pair,orientation,l.getGameTime()+6000);DRAFTS.put(p,d);tell(p,d);
    }
    private static void consume(PlayerInteractEvent.RightClickBlock event){event.setCancellationResult(InteractionResult.SUCCESS);event.setCanceled(true);}
}
