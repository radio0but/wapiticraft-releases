package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.GuitarAudioPayload;
import fr.wapiticraft.tools.MasterSequencerAudioFramePayload;
import fr.wapiticraft.tools.MasterSequencerAudioStopPayload;
import fr.wapiticraft.tools.MusicSpeakerNetwork;
import fr.wapiticraft.tools.StudioTarget;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@EventBusSubscriber(modid = Musicians.ID)
final class ShowLiveInput {
    private static final Map<MinecraftServer, Map<UUID, ShowLiveInput>> SESSIONS = new WeakHashMap<>();
    private final UUID owner;
    private final UUID contract;
    private final BlockPos bureau;
    private final List<BlockPos> outputs;
    private final Map<UUID, BlockPos> listeners = new HashMap<>();
    private long nextFrame = System.nanoTime();

    private ShowLiveInput(ServerPlayer player, UUID contract, BlockPos bureau, List<BlockPos> outputs) {
        owner = player.getUUID();
        this.contract = contract;
        this.bureau = bureau.immutable();
        this.outputs = outputs;
    }

    static void register(PayloadRegistrar registrar) {
        MusicSpeakerNetwork.registerShowInput(ShowLiveInput::receive);
        registrar.playToClient(Control.TYPE, Control.CODEC, (packet, context) -> context.enqueueWork(() -> {
            if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
                fr.wapiticraft.tools.GuitarAudioClient.setShowInput(packet.bureau(), packet.enabled());
        }));
    }

    static boolean begin(ServerPlayer player, UUID contract, BlockPos bureau) {
        var level = player.serverLevel();
        var data = ScheduledShowData.get(level);
        if (level != level.getServer().overworld() || !data.isLive(contract)
                || data.findByContract(contract).filter(show -> show.ownerId().equals(player.getUUID())
                        && show.status() == ScheduledShowData.Status.STARTED).isEmpty()) return false;
        var stage = data.stage(contract);
        if (stage == null) return false;
        var outputs=StageAudioOutputs.find(level,stage);
        var sessions = SESSIONS.computeIfAbsent(level.getServer(), server -> new HashMap<>());
        if (sessions.containsKey(player.getUUID())||!StageAudioOutputs.claim(level.getServer(),contract,outputs))
            return false;

        sessions.put(player.getUUID(), new ShowLiveInput(player, contract, bureau, outputs));
        PacketDistributor.sendToPlayer(player, new Control(bureau, true));
        return true;
    }

    static boolean end(ServerPlayer player, UUID contract) {
        var level = player.serverLevel();
        var data = ScheduledShowData.get(level);
        if (!data.isLive(contract) || data.findByContract(contract).filter(show ->
                show.ownerId().equals(player.getUUID()) && show.status() == ScheduledShowData.Status.STARTED).isEmpty())
            return false;
        data.finishPlayback(contract);
        var sessions = SESSIONS.get(level.getServer());
        if (sessions != null) sessions.computeIfPresent(player.getUUID(), (id, live) -> {
            if (!live.contract.equals(contract)) return live;
            live.close(level.getServer());
            return null;
        });
        return true;
    }

    private static boolean receive(ServerPlayer player, GuitarAudioPayload packet) {
        var sessions = SESSIONS.get(player.serverLevel().getServer());
        var live = sessions == null ? null : sessions.get(player.getUUID());
        if (live == null || !StudioTarget.world(live.bureau).equals(packet.target())) return false;
        if (live.valid(player)) live.broadcast(player.serverLevel(), packet.pcm());
        return true;
    }

    private boolean valid(ServerPlayer player) {
        var world = player.serverLevel();
        return world == world.getServer().overworld()
                && ScheduledShowData.get(world).findByContract(contract).filter(show ->
                    show.ownerId().equals(owner) && show.status() == ScheduledShowData.Status.STARTED).isPresent();
    }

    private void broadcast(ServerLevel world, byte[] pcm) {
        long now = System.nanoTime();
        if (nextFrame > now + 60_000_000L) return;
        nextFrame = Math.max(nextFrame, now - 60_000_000L) + 20_000_000L;
        var loaded=StageAudioOutputs.loaded(world,outputs);
        for (var player : world.players()) {
            if (player.getUUID().equals(owner)) continue;
            var nearest=StageAudioOutputs.nearest(loaded,player.position(),32);
            var previous = listeners.remove(player.getUUID());
            if (previous != null && !previous.equals(nearest))
                PacketDistributor.sendToPlayer(player, new MasterSequencerAudioStopPayload(previous));
            if (nearest != null) {
                listeners.put(player.getUUID(), nearest);
                PacketDistributor.sendToPlayer(player, new MasterSequencerAudioFramePayload(nearest, pcm));
            }
        }
    }

    private void close(MinecraftServer server) {
        var organizer = server.getPlayerList().getPlayer(owner);
        if (organizer != null) PacketDistributor.sendToPlayer(organizer, new Control(bureau, false));
        listeners.forEach((id, pos) -> {
            var listener = server.getPlayerList().getPlayer(id);
            if (listener != null) PacketDistributor.sendToPlayer(listener, new MasterSequencerAudioStopPayload(pos));
        });
        listeners.clear();
        StageAudioOutputs.release(server,contract);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var sessions = SESSIONS.get(server);
        if (sessions == null) return;
        sessions.values().removeIf(live -> {
            var player = server.getPlayerList().getPlayer(live.owner);
            if (player != null && live.valid(player)) return false;
            live.close(server);
            ScheduledShowData.get(server.overworld()).failPlayback(live.contract);
            return true;
        });
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var server = player.serverLevel().getServer();
        var sessions = SESSIONS.get(server);
        if (sessions == null) return;
        var live = sessions.remove(player.getUUID());
        if (live != null) {
            live.close(server);
            ScheduledShowData.get(server.overworld()).failPlayback(live.contract);
        }
        sessions.values().forEach(session -> session.listeners.remove(player.getUUID()));
    }

    private record Control(BlockPos bureau, boolean enabled) implements CustomPacketPayload {
        static final Type<Control> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID, "show_live_control"));
        static final StreamCodec<RegistryFriendlyByteBuf, Control> CODEC = StreamCodec.of(
                (buf, value) -> { buf.writeBlockPos(value.bureau()); buf.writeBoolean(value.enabled()); },
                buf -> new Control(buf.readBlockPos(), buf.readBoolean()));
        @Override public Type<Control> type() { return TYPE; }
    }
}
