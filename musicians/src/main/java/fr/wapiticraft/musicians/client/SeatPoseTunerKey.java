package fr.wapiticraft.musicians.client;

import com.mojang.blaze3d.platform.InputConstants;
import fr.wapiticraft.musicians.Musicians;
import fr.wapiticraft.musicians.SeatPoseCalibrationNetwork;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** J-key request path for the local, server-authorized piano/drum seat calibration preview. */
public final class SeatPoseTunerKey {
    private static final KeyMapping OPEN_TUNER = new KeyMapping(
            "key.wapiticraft_musicians.seat_pose_tuner", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_J, "key.categories.wapiticraft_musicians");
    private static boolean requestPending;
    private static int pendingTicks;
    private static int nextRequestId;
    private static int activeRequestId;
    private static final int REQUEST_TIMEOUT_TICKS = 60;
    private SeatPoseTunerKey() {}

    public static void register(IEventBus modBus) { modBus.addListener(SeatPoseTunerKey::registerKey); }

    private static void registerKey(RegisterKeyMappingsEvent event) { event.register(OPEN_TUNER); }

    @EventBusSubscriber(modid = Musicians.ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
    public static final class ClientEvents {
        private ClientEvents() {}

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            Minecraft minecraft = Minecraft.getInstance();
            if (requestPending && ++pendingTicks >= REQUEST_TIMEOUT_TICKS) {
                requestPending = false;
                pendingTicks = 0;
                if (minecraft.player != null) minecraft.player.displayClientMessage(Component.translatable(
                        "screen.wapiticraft_musicians.seat_pose.request_timeout"), true);
            }
            while (OPEN_TUNER.consumeClick()) {
                if (minecraft.player == null || minecraft.level == null || minecraft.screen != null || requestPending) continue;
                requestPending = true;
                pendingTicks = 0;
                activeRequestId = ++nextRequestId;
                PacketDistributor.sendToServer(new SeatPoseCalibrationNetwork.Request(activeRequestId));
            }
        }
    }

    public static void receive(int requestId, boolean allowed) {
        if (!requestPending || requestId != activeRequestId) return;
        requestPending = false;
        pendingTicks = 0;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != null) return;
        if (!allowed) {
            minecraft.player.displayClientMessage(Component.translatable(
                    "screen.wapiticraft_musicians.seat_pose.not_operator"), true);
            return;
        }
        SeatPoseTunerScreen tuner = SeatPoseTunerScreen.forAimedMusician();
        if (tuner == null) {
            minecraft.player.displayClientMessage(Component.translatable(
                    "screen.wapiticraft_musicians.seat_pose.aim_at_seated"), true);
            return;
        }
        minecraft.setScreen(tuner);
    }
}
