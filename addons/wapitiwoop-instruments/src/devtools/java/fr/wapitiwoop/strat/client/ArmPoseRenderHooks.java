package fr.wapitiwoop.strat.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.wapitiwoop.strat.WapitiStrat;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;

import java.lang.reflect.Field;
import java.util.IdentityHashMap;
import java.util.List;

/** Development-only post-vanilla arm preview; shoulder pivots stay untouched. */
@EventBusSubscriber(modid = WapitiStrat.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ArmPoseRenderHooks {
    private static final IdentityHashMap<Player, ModelSnapshot> PREVIEWS = new IdentityHashMap<>();

    private ArmPoseRenderHooks() {}

    @SubscribeEvent public static void addLayers(EntityRenderersEvent.AddLayers event) {
        add(event, net.minecraft.client.resources.PlayerSkin.Model.WIDE);
        add(event, net.minecraft.client.resources.PlayerSkin.Model.SLIM);
    }

    private static void add(EntityRenderersEvent.AddLayers event, net.minecraft.client.resources.PlayerSkin.Model skin) {
        PlayerRenderer renderer = event.getSkin(skin);
        if (renderer == null) return;
        PreviewLayer layer = new PreviewLayer(renderer);
        if (renderer.addLayer(layer)) placeBeforeEquipment(renderer, layer);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void placeBeforeEquipment(PlayerRenderer renderer, PreviewLayer layer) {
        try {
            for (Class<?> type = renderer.getClass(); type != null; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (!List.class.isAssignableFrom(field.getType()) || !field.trySetAccessible()) continue;
                    Object value = field.get(renderer);
                    if (!(value instanceof List<?> layers) || !layers.contains(layer)) continue;
                    int target = -1;
                    for (int i = 0; i < layers.size(); i++) {
                        if (layers.get(i) instanceof HumanoidArmorLayer<?, ?, ?> || layers.get(i) instanceof ItemInHandLayer<?, ?>) {
                            target = i;
                            break;
                        }
                    }
                    if (target < 0) return;
                    List mutable = layers;
                    mutable.remove(layer);
                    mutable.add(target, layer);
                    return;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Appending is still a usable fallback for the temporary development tool.
        }
    }

    @EventBusSubscriber(modid = WapitiStrat.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
    public static final class PlayerEvents {
        private PlayerEvents() {}
        @SubscribeEvent public static void before(RenderPlayerEvent.Pre event) {
            restorePending();
            Player player = event.getEntity();
            if (!ArmPoseCalibration.preview || player != net.minecraft.client.Minecraft.getInstance().player
                || !(event.getRenderer().getModel() instanceof PlayerModel<?> model)) return;
            if (ArmPoseCalibration.captureStartingPose && !ArmPoseCalibration.initialized) {
                ArmPoseCalibration.LEFT.x = degrees(model.leftArm.xRot);
                ArmPoseCalibration.LEFT.y = degrees(model.leftArm.yRot);
                ArmPoseCalibration.LEFT.z = degrees(model.leftArm.zRot);
                ArmPoseCalibration.RIGHT.x = degrees(model.rightArm.xRot);
                ArmPoseCalibration.RIGHT.y = degrees(model.rightArm.yRot);
                ArmPoseCalibration.RIGHT.z = degrees(model.rightArm.zRot);
                ArmPoseCalibration.HEAD.x = degrees(model.head.xRot);
                ArmPoseCalibration.HEAD.y = degrees(model.head.yRot);
                ArmPoseCalibration.HEAD.z = degrees(model.head.zRot);
                ArmPoseCalibration.initialized = true;
            }
            PREVIEWS.put(player, ModelSnapshot.capture(model));
            model.rightArm.visible = false;
            model.leftArm.visible = false;
            model.head.visible = false;
            model.hat.visible = false;
            model.rightSleeve.visible = false;
            model.leftSleeve.visible = false;
        }

        private static float degrees(float radians) { return (float) Math.toDegrees(radians); }

        @SubscribeEvent public static void after(RenderPlayerEvent.Post event) {
            ModelSnapshot snapshot = PREVIEWS.remove(event.getEntity());
            if (snapshot != null) snapshot.restore();
        }
    }

    private static void restorePending() {
        for (ModelSnapshot snapshot : PREVIEWS.values()) snapshot.restore();
        PREVIEWS.clear();
    }

    private record ModelSnapshot(PlayerModel<?> model,
                                 boolean leftVisible, boolean rightVisible, boolean headVisible,
                                 boolean leftSleeveVisible, boolean rightSleeveVisible, boolean hatVisible,
                                 float leftX, float leftY, float leftZ, float rightX, float rightY, float rightZ,
                                 float headX, float headY, float headZ) {
        static ModelSnapshot capture(PlayerModel<?> model) {
            return new ModelSnapshot(model, model.leftArm.visible, model.rightArm.visible, model.head.visible,
                model.leftSleeve.visible, model.rightSleeve.visible, model.hat.visible,
                model.leftArm.xRot, model.leftArm.yRot, model.leftArm.zRot,
                model.rightArm.xRot, model.rightArm.yRot, model.rightArm.zRot,
                model.head.xRot, model.head.yRot, model.head.zRot);
        }
        void restore() {
            model.leftArm.visible = leftVisible; model.rightArm.visible = rightVisible;
            model.head.visible = headVisible; model.hat.visible = hatVisible;
            model.leftSleeve.visible = leftSleeveVisible; model.rightSleeve.visible = rightSleeveVisible;
            model.leftArm.xRot = leftX; model.leftArm.yRot = leftY; model.leftArm.zRot = leftZ;
            model.rightArm.xRot = rightX; model.rightArm.yRot = rightY; model.rightArm.zRot = rightZ;
            model.head.xRot = headX; model.head.yRot = headY; model.head.zRot = headZ;
        }
    }

    private static final class PreviewLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        PreviewLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) { super(parent); }

        @Override public void render(PoseStack poseStack, MultiBufferSource buffers, int packedLight,
                                     AbstractClientPlayer player, float limbSwing, float limbSwingAmount,
                                     float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            if (!ArmPoseCalibration.preview || player != net.minecraft.client.Minecraft.getInstance().player) return;
            PlayerModel<AbstractClientPlayer> model = getParentModel();
            ArmPoseCalibration.Arm left = ArmPoseCalibration.LEFT;
            ArmPoseCalibration.Arm right = ArmPoseCalibration.RIGHT;
            // PlayerModel has rigid arms attached at the vanilla shoulder pivots. Set only rotations.
            model.leftArm.xRot = radians(left.x); model.leftArm.yRot = radians(left.y); model.leftArm.zRot = radians(left.z);
            model.rightArm.xRot = radians(right.x); model.rightArm.yRot = radians(right.y); model.rightArm.zRot = radians(right.z);
            ArmPoseCalibration.Arm head = ArmPoseCalibration.HEAD;
            model.head.xRot = radians(head.x); model.head.yRot = radians(head.y); model.head.zRot = radians(head.z);
            model.leftSleeve.copyFrom(model.leftArm);
            model.rightSleeve.copyFrom(model.rightArm);
            model.hat.copyFrom(model.head);
            model.leftArm.visible = model.rightArm.visible = true;
            model.leftSleeve.visible = model.rightSleeve.visible = true;
            model.head.visible = model.hat.visible = true;
            StratArmAnimation.setRenderGuitarTransform(StratPoseTunerScreen.previewInstrument(), StratPoseTunerScreen.previewGuitarTransform());
            var skin = player.getSkin().texture();
            var consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(skin));
            model.leftArm.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.rightArm.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.leftSleeve.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.rightSleeve.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.head.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.hat.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
        }

        private static float radians(float degrees) { return (float) Math.toRadians(degrees); }
    }
}
