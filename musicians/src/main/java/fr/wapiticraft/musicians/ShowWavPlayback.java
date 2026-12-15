package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.MasterSequencerAudioFramePayload;
import fr.wapiticraft.tools.MasterSequencerAudioStopPayload;
import fr.wapiticraft.tools.MasterSequencerPlayback.ShowWavStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = Musicians.ID)
final class ShowWavPlayback {
    private static final long FRAME_NANOS = 20_000_000L;
    private static final Map<MinecraftServer, Map<UUID, ShowWavPlayback>> SESSIONS = new WeakHashMap<>();
    private final ShowWavStream input;
    private final UUID contract;
    private final List<BlockPos> outputs;
    private final Map<UUID, BlockPos> listeners = new HashMap<>();
    private long nextFrame = System.nanoTime();
    private long drainUntil;

    private ShowWavPlayback(ShowWavStream input, List<BlockPos> outputs, UUID contract) {
        this.input = input;
        this.contract = contract;
        this.outputs = List.copyOf(outputs);
    }

    static boolean start(ServerLevel level, UUID contract, Path path, List<BlockPos> outputs) {
        var sessions = SESSIONS.computeIfAbsent(level.getServer(), server -> new HashMap<>());
        if (sessions.containsKey(contract)||!StageAudioOutputs.claim(level.getServer(),contract,outputs))
            return false;
        try {
            sessions.put(contract, new ShowWavPlayback(ShowWavStream.open(path), outputs, contract));
            return true;
        } catch (java.io.IOException | javax.sound.sampled.UnsupportedAudioFileException | IllegalArgumentException invalid) {
            StageAudioOutputs.release(level.getServer(),contract);
            return false;
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var sessions = SESSIONS.get(event.getServer());
        if (sessions == null) return;
        var level = event.getServer().overworld();
        var data = ScheduledShowData.get(level);
        sessions.entrySet().removeIf(entry -> {
            var stream = entry.getValue();
            var show = data.findByContract(entry.getKey()).orElse(null);
            if (show == null || show.status() != ScheduledShowData.Status.STARTED) {
                stream.close(level);
                return true;
            }
            try {
                if (!stream.tick(level)) return false;
                data.finishPlayback(entry.getKey());
            } catch (java.io.IOException failure) {
                data.failPlayback(entry.getKey());
            }
            stream.close(level);
            return true;
        });
    }

    private boolean tick(ServerLevel level) throws java.io.IOException {
        long now = System.nanoTime();
        if (drainUntil != 0) return now >= drainUntil;
        var loaded = StageAudioOutputs.loaded(level,outputs);
        if (loaded.isEmpty()) throw new java.io.IOException("No stage amplifier or legacy speaker is loaded");

        Map<UUID, BlockPos> routes = new HashMap<>();
        for (var player : level.players()) {
            var nearest=StageAudioOutputs.nearest(loaded,player.position(),32);
            BlockPos previous = listeners.remove(player.getUUID());
            if (previous != null && !previous.equals(nearest))
                PacketDistributor.sendToPlayer(player, new MasterSequencerAudioStopPayload(previous));
            if (nearest != null) routes.put(player.getUUID(), nearest);
        }
        stopListeners(level);
        listeners.putAll(routes);

        for (int sent = 0; sent < 5 && nextFrame <= now; sent++, nextFrame += FRAME_NANOS) {
            byte[] frame = input.readFrame();
            if (frame == null) {
                input.close();
                drainUntil = now + 500_000_000L;
                break;
            }
            for (var player : level.players()) {
                BlockPos output = listeners.get(player.getUUID());
                if (output != null) PacketDistributor.sendToPlayer(player, new MasterSequencerAudioFramePayload(output, frame));
            }
        }
        // On a lag spike, keep the next sample and rebase the clock instead of dropping audio.
        if (drainUntil == 0 && nextFrame < now - FRAME_NANOS) nextFrame = now;
        return false;
    }

    private void stopListeners(ServerLevel level) {
        listeners.forEach((id, pos) -> {
            var player = level.getServer().getPlayerList().getPlayer(id);
            if (player != null) PacketDistributor.sendToPlayer(player, new MasterSequencerAudioStopPayload(pos));
        });
        listeners.clear();
    }

    private void close(ServerLevel level) {
        input.close();
        stopListeners(level);
        StageAudioOutputs.release(level.getServer(),contract);
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        var sessions = SESSIONS.remove(event.getServer());
        if (sessions != null) sessions.values().forEach(stream -> stream.close(event.getServer().overworld()));
    }
}
