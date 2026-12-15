package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Server-side link between a musician and the speaker they last connected to. */
public final class GuitarAmpRouting {
    private static final Map<UUID, AmpLink> LINKS = new ConcurrentHashMap<>();

    private GuitarAmpRouting() {}

    public static void bind(ServerPlayer player, BlockPos speaker) {
        bind(player, StudioTarget.world(speaker));
    }

    public static void bind(ServerPlayer player, StudioTarget speaker) {
        AmpLink previous = LINKS.put(player.getUUID(), new AmpLink(player.serverLevel().dimension(), speaker));
        if (previous != null && !previous.target().equals(speaker) && !previous.target().isContraption()) {
            refresh(previous.dimension(), previous.position(), player.getServer());
        }
        GuitaristAnimation.onInstrumentLinked(player, true);
        if (!speaker.isContraption()) GuitarAmplifierBlock.refreshMode(player.serverLevel(), speaker.position());
    }

    /** Right-clicking the already selected speaker with a guitar disconnects it. */
    public static boolean toggle(ServerPlayer player, StudioTarget speaker) {
        AmpLink current = LINKS.get(player.getUUID());
        if (current != null && current.dimension().equals(player.serverLevel().dimension())
            && current.target().equals(speaker)) {
            clear(player);
            return false;
        }
        bind(player, speaker);
        return true;
    }

    static AmpLink linkFor(UUID playerId) {
        return LINKS.get(playerId);
    }

    private static void clear(ServerPlayer player) {
        UUID playerId = player.getUUID();
        AmpLink previous = LINKS.remove(playerId);
        if (previous != null) {
            // Use the player from the interaction directly: resolving them through the
            // lifecycle singleton can fail during edge cases and leave clients in the
            // Connected pose after the amp has already been unlinked.
            GuitaristAnimation.onPlayerUnlinked(player);
            refresh(previous.dimension(), previous.position(), player.getServer());
        }
    }

    static boolean isBound(ServerLevel level, BlockPos pos) {
        return LINKS.values().stream().anyMatch(link -> link.dimension().equals(level.dimension())
            && !link.target().isContraption() && link.position().equals(pos));
    }

    static boolean isBound(ServerLevel level, StudioTarget target) {
        return LINKS.values().stream().anyMatch(link -> link.dimension().equals(level.dimension())
            && link.target().equals(target));
    }

    static java.util.Set<BlockPos> boundAmplifiers(ServerLevel level) {
        java.util.Set<BlockPos> positions = new java.util.HashSet<>();
        LINKS.values().stream().filter(link -> link.dimension().equals(level.dimension()))
            .map(AmpLink::position).forEach(positions::add);
        return positions;
    }

    static void unbindAmplifier(ServerLevel level, BlockPos pos) {
        net.minecraft.server.MinecraftServer server = level.getServer();
        LINKS.entrySet().removeIf(entry -> {
            boolean removed = entry.getValue().dimension().equals(level.dimension())
                && entry.getValue().position().equals(pos);
            if (removed && server != null) {
                ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                if (player != null) GuitaristAnimation.onPlayerUnlinked(player);
            }
            return removed;
        });
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        AmpLink previous = LINKS.remove(event.getEntity().getUUID());
        if (previous != null && event.getEntity().getServer() != null) {
            refresh(previous.dimension(), previous.position(), event.getEntity().getServer());
        }
    }

    private static void refresh(ResourceKey<Level> dimension, BlockPos pos,
                                net.minecraft.server.MinecraftServer server) {
        ServerLevel level = server.getLevel(dimension);
        if (level != null && level.hasChunkAt(pos)) GuitarAmplifierBlock.refreshMode(level, pos);
    }

    record AmpLink(ResourceKey<Level> dimension, StudioTarget target) {
        BlockPos position() { return target.position(); }
    }
}
