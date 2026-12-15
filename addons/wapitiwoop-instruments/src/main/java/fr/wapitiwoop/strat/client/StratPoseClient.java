package fr.wapitiwoop.strat.client;

import fr.wapitiwoop.strat.network.StratPoseSyncPayload;
import fr.wapitiwoop.strat.pose.StratPoseSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Applies world pose syncs and reports administrator request/save results to the editor. */
public final class StratPoseClient {
    private StratPoseClient() {}

    public static void receive(StratPoseSyncPayload payload) {
        StratPoseSettings.set(payload.instrument(), payload.config());
        Minecraft minecraft = Minecraft.getInstance();
        if (payload.response() == 0) {
            if (minecraft.screen instanceof StratPoseTunerScreen screen) screen.receiveWorldConfig(payload.instrument(), payload.config());
            return;
        }
        if (payload.response() == 1) {
            if (payload.accepted() && minecraft.screen instanceof StratPoseTunerScreen screen) {
                screen.openForAdmin(payload.instrument(), payload.config());
            } else {
                if (minecraft.player != null) minecraft.player.displayClientMessage(
                    Component.translatable("screen.wapiti_strat.pose.admin_only"), false);
                if (minecraft.screen instanceof StratPoseTunerScreen) minecraft.setScreen(null);
            }
            return;
        }
        if (minecraft.screen instanceof StratPoseTunerScreen screen) {
            if (payload.accepted()) screen.saveAccepted(payload.instrument(), payload.config());
            else screen.saveRejected(payload.instrument(), payload.config());
        }
    }
}
