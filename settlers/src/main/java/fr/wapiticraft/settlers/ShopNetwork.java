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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class ShopNetwork {
    public static final String KEY = "settlers.shop.";
    public static final int SAVE = 0, START = 1, CONFIRM = 2, RESTART = 3, CANCEL = 4, UNDO = 5;
    private static final Map<ServerPlayer, Draft> DRAFTS = new WeakHashMap<>();

    static final class Draft {
        final ServerLevel level;
        final ShopMarker sign;
        final String name;
        final ShopCategory category;
        long expires;
        BlockPos first, second, entrance;
        Draft(ServerLevel level, ShopMarker sign, String name, ShopCategory category) {
            this.level=level; this.sign=sign; this.name=name; this.category=category;
            touch();
        }
        void touch() { expires=level.getGameTime()+6000; }
        int count() { return entrance!=null ? 3 : second!=null ? 2 : first!=null ? 1 : 0; }
        void reset() { first=second=entrance=null; touch(); }
        void undo() {
            if (entrance!=null) entrance=null;
            else if (second!=null) second=null;
            else first=null;
            touch();
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2")
            .playToServer(Update.TYPE, Update.CODEC, (request, ctx) -> {
                if (ctx.player() instanceof ServerPlayer p) ctx.enqueueWork(() -> update(p, request));
            })
            .playToClient(View.TYPE, View.CODEC, (data, ctx) -> ctx.enqueueWork(() -> {
                if (FMLEnvironment.dist == Dist.CLIENT) fr.wapiticraft.settlers.client.ShopScreen.open(data);
            }))
            .playToClient(Selection.TYPE, Selection.CODEC, (data, ctx) -> ctx.enqueueWork(() -> {
                if (FMLEnvironment.dist == Dist.CLIENT) fr.wapiticraft.settlers.client.ShopPreview.receive(data);
            }));
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String name) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Settlers.ID, name));
    }

    public record View(BlockPos pos, String name, String category, boolean ready, String status) implements CustomPacketPayload {
        static final Type<View> TYPE = ShopNetwork.type("shop_view");
        static final StreamCodec<RegistryFriendlyByteBuf, View> CODEC = StreamCodec.of((b,p) -> {
            b.writeBlockPos(p.pos); b.writeUtf(p.name,80); b.writeUtf(p.category,16);
            b.writeBoolean(p.ready); b.writeUtf(p.status,32);
        }, b -> new View(b.readBlockPos(),b.readUtf(80),b.readUtf(16),b.readBoolean(),b.readUtf(32)));
        @Override public Type<View> type() { return TYPE; }
    }

    public record Update(BlockPos pos, String name, String category, int action, int height) implements CustomPacketPayload {
        static final Type<Update> TYPE = ShopNetwork.type("shop_update");
        static final StreamCodec<RegistryFriendlyByteBuf, Update> CODEC = StreamCodec.of((b,p) -> {
            b.writeBlockPos(p.pos); b.writeUtf(p.name,80); b.writeUtf(p.category,16); b.writeByte(p.action); b.writeByte(p.height);
        }, b -> new Update(b.readBlockPos(),b.readUtf(80),b.readUtf(16),b.readUnsignedByte(),b.readUnsignedByte()));
        @Override public Type<Update> type() { return TYPE; }
    }

    public record Selection(BlockPos sign, boolean active, BlockPos first, BlockPos second, BlockPos entrance,
                            int height, String status, int maxSide, int maxDistance) implements CustomPacketPayload {
        static final Type<Selection> TYPE = ShopNetwork.type("shop_selection");
        static final StreamCodec<RegistryFriendlyByteBuf, Selection> CODEC = StreamCodec.of((b,p) -> {
            b.writeBlockPos(p.sign); b.writeBoolean(p.active);
            point(b,p.first); point(b,p.second); point(b,p.entrance);
            b.writeByte(p.height); b.writeUtf(p.status,32); b.writeByte(p.maxSide); b.writeByte(p.maxDistance);
        }, b -> new Selection(b.readBlockPos(),b.readBoolean(),point(b),point(b),point(b),b.readUnsignedByte(),b.readUtf(32),b.readUnsignedByte(),b.readUnsignedByte()));
        private static void point(RegistryFriendlyByteBuf b, BlockPos p) {
            b.writeBoolean(p!=null);
            if (p!=null) b.writeBlockPos(p);
        }
        private static BlockPos point(RegistryFriendlyByteBuf b) { return b.readBoolean() ? b.readBlockPos() : null; }
        public int count() { return entrance!=null ? 3 : second!=null ? 2 : first!=null ? 1 : 0; }
        @Override public Type<Selection> type() { return TYPE; }
    }

    static void open(ServerPlayer player, ShopMarker marker, String status) {
        if (!marker.canEdit(player)) {
            player.displayClientMessage(Component.translatable(KEY+"read_only", marker.name()), true);
            return;
        }
        DRAFTS.remove(player);
        PacketDistributor.sendToPlayer(player,new View(marker.getBlockPos(),marker.name(),marker.category().key(),marker.enabled(),status));
    }

    private static Draft current(ServerPlayer p) {
        var draft = DRAFTS.get(p);
        if (draft==null) return null;
        var pos = draft.sign.getBlockPos();
        if (p.serverLevel()!=draft.level || draft.expires<draft.level.getGameTime()
                || !draft.level.hasChunkAt(pos) || draft.sign.isRemoved()
                || draft.level.getBlockEntity(pos)!=draft.sign || !draft.sign.canEdit(p)) {
            clear(p,pos,"selection_expired");
            return null;
        }
        return draft;
    }

    private static void clear(ServerPlayer p, BlockPos pos, String status) {
        DRAFTS.remove(p);
        PacketDistributor.sendToPlayer(p,new Selection(pos,false,null,null,null,ShopMarker.DEFAULT_HEIGHT,status,ShopMarker.MAX_SIDE,ShopMarker.MAX_DISTANCE));
    }

    private static void tell(ServerPlayer p, Draft d, int height, String status) {
        PacketDistributor.sendToPlayer(p,new Selection(d.sign.getBlockPos(),true,d.first,d.second,d.entrance,height,status,ShopMarker.maxSide(d.category),ShopMarker.maxDistance(d.category)));
    }

    private static void update(ServerPlayer p, Update request) {
        if (request.action >= CONFIRM) {
            Draft d=current(p);
            if (d==null || !d.sign.getBlockPos().equals(request.pos)) {
                if (d==null && request.action!=CANCEL) clear(p,request.pos,"selection_expired");
                return;
            }
            if (request.action==CANCEL) clear(p,request.pos,"");
            else if (request.action==RESTART) {
                d.reset(); tell(p,d,ShopMarker.DEFAULT_HEIGHT,"");
            } else if (request.action==UNDO) {
                d.undo(); tell(p,d,Math.clamp(request.height,ShopMarker.MIN_HEIGHT,ShopMarker.MAX_HEIGHT),"");
            } else if (request.action==CONFIRM && d.count()==3) {
                String error=d.sign.commit(d.name,d.category,d.first,d.second,d.entrance,request.height);
                if (error.isEmpty()) clear(p,request.pos,"saved");
                else tell(p,d,Math.clamp(request.height,ShopMarker.MIN_HEIGHT,ShopMarker.MAX_HEIGHT),error);
            }
            return;
        }
        var level=p.serverLevel();
        if (!level.hasChunkAt(request.pos) || !p.canInteractWithBlock(request.pos,1)
                || !(level.getBlockEntity(request.pos) instanceof ShopMarker sign) || !sign.canEdit(p)) return;
        String name=ShopMarker.trimName(request.name);
        if (name.isEmpty()) { open(p,sign,"empty_name"); return; }
        var group=ShopCategory.parse(request.category);
        if(!group.enabled()){open(p,sign,"unavailable");return;}
        if (request.action==SAVE) {
            String error=sign.saveDetails(name,group);
            p.displayClientMessage(Component.translatable(KEY+(error.isEmpty() ? "saved" : error)),true);
        } else if (request.action==START) {
            var draft=new Draft(level,sign,name,group);
            DRAFTS.put(p,draft);
            tell(p,draft,ShopMarker.DEFAULT_HEIGHT,"");
        }
    }

    static void pick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand()!=InteractionHand.MAIN_HAND || !event.getItemStack().isEmpty() || event.getEntity().isSpectator()) return;
        var pos=event.getPos();
        if (event.getEntity().level().isClientSide) {
            if (fr.wapiticraft.settlers.client.ShopPreview.active() ||
                (event.getEntity().isShiftKeyDown() && event.getLevel().getBlockState(pos).is(Settlers.SHOP_MARKER.get())))
                consume(event);
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        var level=p.serverLevel();
        if (p.isShiftKeyDown() && level.getBlockEntity(pos) instanceof ShopMarker sign) {
            consume(event); open(p,sign,""); return;
        }
        var d=current(p);
        if (d==null) return;
        consume(event);
        if (d.count()==3) { tell(p,d,ShopMarker.DEFAULT_HEIGHT,""); return; }
        if (event.getFace()!=Direction.UP || !d.sign.usableFloor(pos.above(),d.category)) { message(p,"floor_required"); return; }
        String error=recordPick(d,pos.above());
        if (!error.isEmpty()) { message(p,error); return; }
        tell(p,d,ShopMarker.DEFAULT_HEIGHT,"");
    }

    static String recordPick(Draft d, BlockPos p) {
        if (!d.sign.usableFloor(p,d.category)) return "floor_required";
        if (d.first==null) d.first=p.immutable();
        else if (d.second==null) {
            String error=d.sign.checkCorners(d.first,p,d.category);
            if (!error.isEmpty()) return error;
            d.second=p.immutable();
        } else if (d.entrance==null) {
            if (p.getY()!=d.first.getY() || !ShopMarker.Area.from(d.first,d.second,ShopMarker.DEFAULT_HEIGHT).contains(p))
                return "entrance_outside";
            if (!d.level.getBlockState(p.above()).getCollisionShape(d.level,p.above()).isEmpty()) return "entrance_blocked";
            d.entrance=p.immutable();
        }
        d.touch();
        return "";
    }

    private static void message(ServerPlayer p,String status) { p.displayClientMessage(Component.translatable(KEY+status),true); }

    private static void consume(PlayerInteractEvent.RightClickBlock event) {
        event.setCanceled(true); event.setCancellationResult(InteractionResult.SUCCESS);
    }
}
