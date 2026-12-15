package fr.wapiticraft.musicians.client;

import com.mojang.brigadier.CommandDispatcher;
import fr.wapiticraft.musicians.MusicianConfigNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Client adapter between the server-owned config payloads and the config screen DTO. */
@EventBusSubscriber(modid = "wapiticraft_musicians", value = Dist.CLIENT)
public final class MusicianConfigClientPayloads {
    private static boolean sessionOpen;
    private static boolean openRequestPending;
    private MusicianConfigClientPayloads() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
            .playToServer(MusicianConfigNetwork.Request.TYPE, MusicianConfigNetwork.Request.CODEC,
                (payload, context) -> context.enqueueWork(() -> MusicianConfigNetwork.handleRequest(context, payload)))
            .playToClient(MusicianConfigNetwork.Snapshot.TYPE, MusicianConfigNetwork.Snapshot.CODEC,
                (payload, context) -> context.enqueueWork(() -> receive(payload)));
    }

    @SubscribeEvent
    public static void registerClientCommands(RegisterClientCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("musiciansgroup")
                .then(Commands.literal("config").executes(context -> requestOpen())));
    }

    private static int requestOpen() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof MusicianConfigScreen) return 1;
        sessionOpen = false;
        openRequestPending = true;
        PacketDistributor.sendToServer(new MusicianConfigNetwork.Request(MusicianConfigNetwork.Operation.OPEN, ""));
        return 1;
    }

    public static void receive(MusicianConfigNetwork.Snapshot payload) {
        MusicianConfigScreen.Snapshot snapshot = new MusicianConfigScreen.Snapshot(
                payload.usernames(), payload.statusKey(), payload.editable(), payload.difficulty());
        java.util.function.Consumer<MusicianConfigScreen.Request> requestSender = request -> {
            MusicianConfigNetwork.Operation operation = MusicianConfigNetwork.Operation.valueOf(request.operation().name());
            if (operation == MusicianConfigNetwork.Operation.CLOSE) {
                sessionOpen = false;
                openRequestPending = false;
            }
            PacketDistributor.sendToServer(new MusicianConfigNetwork.Request(operation, request.username(), request.difficulty()));
        };
        if (Minecraft.getInstance().screen instanceof MusicianConfigScreen) {
            MusicianConfigScreen.applySnapshot(snapshot);
        } else if (openRequestPending) {
            openRequestPending = false;
            sessionOpen = true;
            MusicianConfigScreen.open(Minecraft.getInstance().screen, snapshot, requestSender);
        } else if (sessionOpen) {
            // Keep the current GUI in front; snapshots only update the config screen itself.
            return;
        }
    }
}
