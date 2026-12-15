package fr.wapiticraft.tools;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;

/** Partie commune, sûre à charger sur serveur dédié. */
@Mod(WapiticraftTools.MOD_ID)
public final class WapiticraftTools {
    public static final String MOD_ID = "wapiticraft_tools";
    public static final Logger LOGGER = LogUtils.getLogger();

    public WapiticraftTools(IEventBus modBus) {
        ModRegistry.register(modBus);
        InstrumentSeatRegistry.register(modBus);
        CreateContraptionCompatibility.register(modBus);
        MusicSpeakerNetwork.register(modBus);
        NeoForge.EVENT_BUS.addListener(GuitarAmpRouting::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(MusicSpeakerNetwork::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(FrequencyEvents::interact);
        NeoForge.EVENT_BUS.addListener(FrequencyEvents::broken);
        NeoForge.EVENT_BUS.addListener(FrequencyEvents::serverTick);
        NeoForge.EVENT_BUS.addListener(FrequencyNetwork::onEntityJoin);
        NeoForge.EVENT_BUS.addListener(FrequencyNetwork::onEntityLeave);
        NeoForge.EVENT_BUS.addListener(this::registerCommands);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            modBus.addListener(PianoBlockEntityRenderer::registerRenderers);
            ClientSoundKit.initialize();
            if (net.neoforged.fml.ModList.get().isLoaded("ponder")) {
                fr.wapiticraft.tools.client.DrumPonder.register();
            }
        }
        LOGGER.info("Wapiticraft Tools chargé");
    }

    private void registerCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("wapititools")
            .requires(source -> source.hasPermission(2))
            .then(Commands.literal("help").executes(context -> help(context.getSource())))
            .then(Commands.literal("zeppelin")
                .then(Commands.literal("status").executes(context -> zeppelinStatus(context.getSource())))
                .then(Commands.literal("help").executes(context -> zeppelinHelp(context.getSource()))))
            .then(Commands.literal("soundkit")
                .then(Commands.literal("help").executes(context -> soundKitHelp(context.getSource())))));
    }

    private static int help(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("message.wapiticraft_tools.command_help"), false);
        return 1;
    }

    private static int zeppelinStatus(CommandSourceStack source) {
        boolean sableLoaded = ModList.get().isLoaded("sable");
        boolean aeronauticsLoaded = ModList.get().isLoaded("aeronautics");
        source.sendSuccess(() -> Component.translatable("message.wapiticraft_tools.zeppelin_status", sableLoaded, aeronauticsLoaded), false);
        return 1;
    }

    private static int zeppelinHelp(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("message.wapiticraft_tools.zeppelin_help"), false);
        return 1;
    }

    private static int soundKitHelp(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("message.wapiticraft_tools.soundkit_help"), false);
        return 1;
    }
}
