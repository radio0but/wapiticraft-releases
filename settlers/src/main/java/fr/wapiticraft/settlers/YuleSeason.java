package fr.wapiticraft.settlers;

import com.mojang.brigadier.arguments.StringArgumentType;
import fr.wapiticraft.settlers.domain.YuleCalendar;
import java.time.*;
import java.util.OptionalInt;
import java.util.WeakHashMap;
import net.minecraft.commands.Commands;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class YuleSeason {
    private static final WeakHashMap<MinecraftServer,State> STATES = new WeakHashMap<>();
    private static final int OFF = Integer.MIN_VALUE;
    private static final class State {
        LocalDate simulated;
        Boolean force;
        int lastSent = OFF;
    }
    private static State state(MinecraftServer server) {
        return STATES.computeIfAbsent(server, s -> new State());
    }
    static LocalDate date(MinecraftServer server) {
        return YuleCalendar.date(Instant.now(), ZoneId.systemDefault(), state(server).simulated);
    }
    static OptionalInt current(MinecraftServer server) {
        var state = state(server);
        var date = date(server);
        var season = YuleCalendar.season(date);
        if (Boolean.FALSE.equals(state.force)) return OptionalInt.empty();
        if (Boolean.TRUE.equals(state.force) && season.isEmpty()) return OptionalInt.of(date.getYear());
        return season;
    }
    record SeasonView(boolean active, boolean prompt) implements CustomPacketPayload {
        static final Type<SeasonView> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Settlers.ID, "yule_season"));
        static final StreamCodec<RegistryFriendlyByteBuf,SeasonView> CODEC = StreamCodec.of(
            (b,p) -> { b.writeBoolean(p.active()); b.writeBoolean(p.prompt()); }, b -> new SeasonView(b.readBoolean(),b.readBoolean()));
        @Override public Type<SeasonView> type() { return TYPE; }
    }
    static void registerNetwork(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(SeasonView.TYPE, SeasonView.CODEC, (view, context) -> context.enqueueWork(() -> {
            if (FMLEnvironment.dist == Dist.CLIENT) fr.wapiticraft.settlers.client.YuleClient.update(view.active(),view.prompt());
        }));
    }
    static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p)
            notifyPlayer(p, current(p.server).orElse(OFF));
    }
    static void tick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 == 0) sync(event.getServer());
    }
    private static void sync(MinecraftServer server) {
        int season = current(server).orElse(OFF);
        var state = state(server);
        if (season != state.lastSent) {
            state.lastSent = season;
            for (var p:server.getPlayerList().getPlayers()) notifyPlayer(p,season);
        }
    }
    static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if(event.getEntity() instanceof ServerPlayer p) notifyPlayer(p,current(p.server).orElse(OFF));
    }
    private static void notifyPlayer(ServerPlayer p,int season) {
        var tag=p.getPersistentData();
        boolean prompt=season!=OFF && p.serverLevel().dimensionType().hasSkyLight()
            && !TownCenters.get(p.serverLevel()).hasSite()
            && (!tag.contains("WapitiYuleNoticeSeason")||tag.getInt("WapitiYuleNoticeSeason")!=season);
        if(prompt)tag.putInt("WapitiYuleNoticeSeason",season);
        PacketDistributor.sendToPlayer(p,new SeasonView(season!=OFF,prompt));
    }
    private static int report(net.minecraft.commands.CommandSourceStack s) {
        var server = s.getServer();
        sync(server);
        var d = date(server);
        boolean active = current(server).isPresent();
        s.sendSuccess(() -> Component.translatable("settlers.yule.status", d.toString(),
            Component.translatable(active ? "settlers.yule.active" : "settlers.yule.inactive")), false);
        return 1;
    }
    static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("settlers").requires(s -> s.hasPermission(2))
            .then(Commands.literal("yule")
                .then(Commands.literal("status").executes(c -> report(c.getSource())))
                .then(Commands.literal("date")
                    .then(Commands.argument("iso", StringArgumentType.word()).executes(c -> {
                        try { state(c.getSource().getServer()).simulated = LocalDate.parse(StringArgumentType.getString(c, "iso")); }
                        catch (DateTimeException invalid) {
                            c.getSource().sendFailure(Component.translatable("settlers.yule.invalid_date")); return 0;
                        }
                        state(c.getSource().getServer()).force = null;
                        return report(c.getSource());
                    })))
                .then(Commands.literal("real").executes(c -> {
                    var state = state(c.getSource().getServer()); state.simulated = null; state.force = null;
                    return report(c.getSource());
                }))
                .then(Commands.literal("start").executes(c -> {
                    state(c.getSource().getServer()).force = true; return report(c.getSource());
                }))
                .then(Commands.literal("stop").executes(c -> {
                    state(c.getSource().getServer()).force = false; return report(c.getSource());
                }))));
    }
}
