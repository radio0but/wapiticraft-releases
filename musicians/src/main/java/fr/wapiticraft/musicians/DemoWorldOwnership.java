package fr.wapiticraft.musicians;

import java.nio.file.Files;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Claim the deliberately unowned example world's records, exclusively by its local host. */
final class DemoWorldOwnership {
    static final UUID UNCLAIMED = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private DemoWorldOwnership() {}

    static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var server = player.getServer();
        if (server == null || server.isDedicatedServer() || !server.isSingleplayer()
                || !server.isSingleplayerOwner(player.getGameProfile())) return;
        if (!Files.isRegularFile(server.getWorldPath(LevelResource.ROOT).resolve("wapiticraft-demo-ownership-v1"))) return;
        var level = server.overworld();
        UUID owner = player.getUUID();
        if (UNCLAIMED.equals(owner)) return;
        // Each claim is idempotent; a re-login safely finishes a partial save.
        ScheduledShowData.get(level).claimDemoOwner(owner);
        BandRegistry.get(level).claimDemoOwner(owner);
        BandSetlists.get(level).claimDemoOwner(owner);
        AlbumCatalog.get(level).claimDemoOwner(owner);
        GroupRegistry.get(level).claimDemoOwner(owner);
    }
}
