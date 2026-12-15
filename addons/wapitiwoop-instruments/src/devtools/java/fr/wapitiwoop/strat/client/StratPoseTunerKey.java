package fr.wapitiwoop.strat.client;

import fr.wapitiwoop.strat.WapitiStrat;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.glfw.GLFW;
import net.neoforged.neoforge.network.PacketDistributor;
import fr.wapitiwoop.strat.network.StratPoseRequestPayload;
import fr.wapitiwoop.strat.pose.InstrumentPoseProfiles;

@EventBusSubscriber(modid = WapitiStrat.MOD_ID, value = Dist.CLIENT)
public final class StratPoseTunerKey {
    private static final KeyMapping OPEN_TUNER = new KeyMapping(
        "key.wapiti_strat.pose_tuner",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_K,
        "key.categories.wapiti_strat"
    );

    private StratPoseTunerKey() {}

    @SubscribeEvent
    public static void registerKey(RegisterKeyMappingsEvent event) {
        event.register(OPEN_TUNER);
    }

    @EventBusSubscriber(modid = WapitiStrat.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
    public static final class ClientEvents {
        private ClientEvents() {}

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            while (OPEN_TUNER.consumeClick()) {
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft.player != null && minecraft.screen == null) {
                    var profile = InstrumentPoseProfiles.find(minecraft.player.getMainHandItem())
                        .or(() -> InstrumentPoseProfiles.find(minecraft.player.getOffhandItem()))
                        .orElseGet(() -> InstrumentPoseProfiles.get(InstrumentPoseProfiles.defaultId()).orElseThrow());
                    minecraft.setScreen(new StratPoseTunerScreen(profile.id()));
                    PacketDistributor.sendToServer(new StratPoseRequestPayload(profile.id()));
                } else if (minecraft.screen instanceof StratPoseTunerScreen) {
                    minecraft.setScreen(null);
                }
            }
        }
    }
}
