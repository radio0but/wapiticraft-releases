package fr.wapiticraft.musicians;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.api.distmarker.Dist;
import fr.wapiticraft.musicians.client.MusicianRenderer;
import net.neoforged.neoforge.common.NeoForge;

@Mod(Musicians.ID)
public final class Musicians {
    public static final String ID = "wapiticraft_musicians";
    public Musicians(IEventBus bus, net.neoforged.fml.ModContainer container) {
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER,
            fr.wapiticraft.musicians.production.MusicLibraryCommands.CONFIG,
            "wapiticraft-music-server.toml");
        NeoForge.EVENT_BUS.addListener(fr.wapiticraft.musicians.production.MusicLibraryCommands::register);
        NeoForge.EVENT_BUS.addListener(fr.wapiticraft.musicians.production.MusicLibraryCommands::prepare);
        if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT
                && net.neoforged.fml.ModList.get().isLoaded("ponder")) {
            fr.wapiticraft.musicians.client.MusiciansPonder.register();
        }
        MusicianRegistry.register(bus);
        bus.addListener(fr.wapiticraft.musicians.production.MusicPreview::register);
        bus.addListener(BedAssignmentNetwork::register);
        bus.addListener(SettlersAudienceBridge::offer);
        bus.addListener(ContractBureauNetwork::register);
        bus.addListener(ProducerDeskNetwork::register);
        bus.addListener(VinylEngraverNetwork::register);
        bus.addListener(SeatPoseCalibrationNetwork::register);
        bus.addListener(MusicianConversation::register);
        NeoForge.EVENT_BUS.addListener(Concerts::registerCommands);
        NeoForge.EVENT_BUS.addListener(SecretEncore::commands);
        NeoForge.EVENT_BUS.addListener(Concerts::tick);
        NeoForge.EVENT_BUS.addListener(ContractBureauNetwork::onLogout);
        NeoForge.EVENT_BUS.addListener(DemoWorldOwnership::login);
        NeoForge.EVENT_BUS.addListener(CommunitySkinCatalog::onStartTracking);
        NeoForge.EVENT_BUS.addListener(GroupRegistry::registerCommands);
        NeoForge.EVENT_BUS.addListener(BandCommands::register);
        NeoForge.EVENT_BUS.addListener(MusicianConfigNetwork::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(MusicianConfigNetwork::onServerStarted);
        NeoForge.EVENT_BUS.register(MusicianNeeds.class);
        NeoForge.EVENT_BUS.register(MusicianDialogue.class);
        NeoForge.EVENT_BUS.register(MusicianInstrumentEvents.class);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            bus.addListener(fr.wapiticraft.musicians.client.CommunitySkinClientPayloads::register);
            bus.addListener(fr.wapiticraft.musicians.client.MusicianConfigClientPayloads::register);
            MusicianRenderer.register(bus);
            bus.addListener(fr.wapiticraft.musicians.client.AntlerCreative::addUnlockedItem);
            fr.wapiticraft.musicians.client.SeatPoseTunerKey.register(bus);
        } else {
            bus.addListener(CommunitySkinCatalog::registerPayloads);
            bus.addListener(MusicianConfigNetwork::registerServer);
        }
    }
}
