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
    public Musicians(IEventBus bus) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT
                && net.neoforged.fml.ModList.get().isLoaded("ponder")) {
            fr.wapiticraft.musicians.client.MusiciansPonder.register();
        }
        MusicianRegistry.register(bus);
        bus.addListener(BedAssignmentNetwork::register);
        bus.addListener(SettlersAudienceBridge::offer);
        bus.addListener(ContractBureauNetwork::register);
        bus.addListener(SeatPoseCalibrationNetwork::register);
        bus.addListener(MusicianConversation::register);
        NeoForge.EVENT_BUS.addListener(Concerts::registerCommands);
        NeoForge.EVENT_BUS.addListener(Concerts::tick);
        NeoForge.EVENT_BUS.addListener(ContractBureauNetwork::onLogout);
        NeoForge.EVENT_BUS.addListener(CommunitySkinCatalog::onStartTracking);
        NeoForge.EVENT_BUS.addListener(GroupRegistry::registerCommands);
        NeoForge.EVENT_BUS.addListener(MusicianConfigNetwork::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(MusicianConfigNetwork::onServerStarted);
        NeoForge.EVENT_BUS.register(MusicianNeeds.class);
        NeoForge.EVENT_BUS.register(MusicianDialogue.class);
        NeoForge.EVENT_BUS.register(MusicianInstrumentEvents.class);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            bus.addListener(fr.wapiticraft.musicians.client.CommunitySkinClientPayloads::register);
            bus.addListener(fr.wapiticraft.musicians.client.MusicianConfigClientPayloads::register);
            MusicianRenderer.register(bus);
            fr.wapiticraft.musicians.client.SeatPoseTunerKey.register(bus);
        } else {
            bus.addListener(CommunitySkinCatalog::registerPayloads);
            bus.addListener(MusicianConfigNetwork::registerServer);
        }
    }
}
