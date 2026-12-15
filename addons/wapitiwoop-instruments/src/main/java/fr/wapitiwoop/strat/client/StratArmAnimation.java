package fr.wapitiwoop.strat.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.wapiticraft.tools.GuitarAudioClient;
import fr.wapiticraft.tools.GuitaristAnimationClient;
import fr.wapiticraft.tools.api.GuitarPerformer;
import fr.wapitiwoop.strat.WapitiStrat;
import fr.wapitiwoop.strat.pose.StratPoseConfig;
import fr.wapitiwoop.strat.pose.StratPoseSettings;
import fr.wapitiwoop.strat.pose.InstrumentPoseProfile;
import fr.wapitiwoop.strat.pose.InstrumentPoseProfiles;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

import java.lang.reflect.Field;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Server-configured Wapiti-Strat poses. The original Toolkit guitar is never animated here. */
@EventBusSubscriber(modid = WapitiStrat.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class StratArmAnimation {
    private static final Logger LOGGER = LoggerFactory.getLogger(StratArmAnimation.class);
    private static final ResourceLocation MUSICIAN_ENTITY_ID = ResourceLocation.fromNamespaceAndPath("wapiticraft_musicians", "musician");
    private static final ConcurrentHashMap<UUID, Motion> MOTION = new ConcurrentHashMap<>();
    private static final Set<UUID> REPORTED_PERFORMERS = ConcurrentHashMap.newKeySet();
    private static final Set<LivingEntityRenderer<?, ?>> NPC_LAYER_RENDERERS =
        Collections.newSetFromMap(new IdentityHashMap<>());
    private static final IdentityHashMap<Player, Snapshot> SNAPSHOTS = new IdentityHashMap<>();
    private static final IdentityHashMap<LivingEntity, HumanoidSnapshot> NPC_SNAPSHOTS = new IdentityHashMap<>();
    private static final ThreadLocal<ActiveTransform> ACTIVE_GUITAR_TRANSFORM = new ThreadLocal<>();
    private static volatile boolean calibrationActive;

    private StratArmAnimation() {}

    static void setCalibrationActive(boolean active) { calibrationActive = active; }
    static void setRenderGuitarTransform(net.minecraft.resources.ResourceLocation instrument, float[] transform) {
        ACTIVE_GUITAR_TRANSFORM.set(transform == null ? null : new ActiveTransform(instrument, transform.clone()));
    }
    static float[] renderGuitarTransform(net.minecraft.resources.ResourceLocation instrument) {
        ActiveTransform active = ACTIVE_GUITAR_TRANSFORM.get();
        return active == null || !active.instrument.equals(instrument) ? null : active.values.clone();
    }
    private record ActiveTransform(net.minecraft.resources.ResourceLocation instrument, float[] values) {}

    @SubscribeEvent public static void addLayers(EntityRenderersEvent.AddLayers event) {
        add(event, net.minecraft.client.resources.PlayerSkin.Model.WIDE);
        add(event, net.minecraft.client.resources.PlayerSkin.Model.SLIM);
        addMusicianLayer(event);
    }

    private static void add(EntityRenderersEvent.AddLayers event, net.minecraft.client.resources.PlayerSkin.Model skin) {
        PlayerRenderer renderer = event.getSkin(skin);
        if (renderer == null) return;
        GuitarArmLayer layer = new GuitarArmLayer(renderer);
        if (renderer.addLayer(layer)) orderBeforeEquipment(renderer, layer);
    }

    private static void addMusicianLayer(EntityRenderersEvent.AddLayers event) {
        for (EntityType<?> entityType : event.getEntityTypes()) {
            if (!MUSICIAN_ENTITY_ID.equals(BuiltInRegistries.ENTITY_TYPE.getKey(entityType))) continue;
            EntityRenderer<?> renderer = event.getRenderer(entityType);
            if (!(renderer instanceof LivingEntityRenderer<?, ?> livingRenderer)
                    || !(livingRenderer.getModel() instanceof PlayerModel<?>)) {
                LOGGER.warn("Wapiti-Strat could not attach the guitarist pose layer: {} is not rendered with PlayerModel",
                    MUSICIAN_ENTITY_ID);
                return;
            }
            addPerformerLayer(livingRenderer);
            return;
        }
        LOGGER.debug("Musician entity type is not registered; skipping Wapiti-Strat NPC pose layer");
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void addPerformerLayer(LivingEntityRenderer<?, ?> renderer) {
        PerformerGuitarArmLayer layer = new PerformerGuitarArmLayer(renderer);
        if (renderer.addLayer(layer)) {
            NPC_LAYER_RENDERERS.add(renderer);
            orderBeforeEquipment(renderer, layer);
            LOGGER.debug("Installed Wapiti-Strat guitarist pose layer on the Musicians renderer");
        } else {
            NPC_LAYER_RENDERERS.remove(renderer);
            LOGGER.warn("Could not install Wapiti-Strat guitarist pose layer on the Musicians renderer");
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void orderBeforeEquipment(LivingEntityRenderer<?, ?> renderer, RenderLayer<?, ?> layer) {
        try {
            for (Class<?> type = renderer.getClass(); type != null; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (!List.class.isAssignableFrom(field.getType()) || !field.trySetAccessible()) continue;
                    Object value = field.get(renderer);
                    if (!(value instanceof List<?> layers) || !layers.contains(layer)) continue;
                    int target = -1;
                    for (int index = 0; index < layers.size(); index++) {
                        if (layers.get(index) instanceof HumanoidArmorLayer<?, ?, ?>
                            || layers.get(index) instanceof ItemInHandLayer<?, ?>) { target = index; break; }
                    }
                    if (target < 0) return;
                    List mutable = layers;
                    mutable.remove(layer);
                    mutable.add(target, layer);
                    return;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Appended layer remains functional if renderer internals differ.
        }
    }

    @EventBusSubscriber(modid = WapitiStrat.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
    public static final class PlayerEvents {
        private PlayerEvents() {}

        @SubscribeEvent public static void before(RenderPlayerEvent.Pre event) {
            restorePending();
            Player player = event.getEntity();
            // The Idle guitar transform belongs to the per-state pose config even when
            // the user leaves the body in its vanilla pose (idleOverride is disabled).
            InstrumentPoseProfile profile = profileHeldBy(player);
            if (profile != null) {
                StratPoseConfig config = StratPoseSettings.get(profile.id());
                if (!GuitaristAnimationClient.connected(player.getUUID()))
                    setRenderGuitarTransform(profile.id(), config.guitarTransform(StratPoseConfig.IDLE));
            }
            if (!shouldAnimate(player) || !(event.getRenderer().getModel() instanceof PlayerModel<?> model)) return;
            SNAPSHOTS.put(player, Snapshot.capture(model));
            model.leftArm.visible = model.rightArm.visible = false;
            model.leftSleeve.visible = model.rightSleeve.visible = false;
            model.head.visible = model.hat.visible = false;
        }

        @SubscribeEvent public static void after(RenderPlayerEvent.Post event) {
            Snapshot snapshot = SNAPSHOTS.remove(event.getEntity());
            if (snapshot != null) snapshot.restore();
            ACTIVE_GUITAR_TRANSFORM.remove();
        }
    }

    private static boolean shouldAnimate(Player player) {
        // The calibrated Idle pose is the resting state of the Wapiti-Strat. Keep the
        // custom rig active while it is held so disconnecting from an amp transitions
        // back to Idle instead of snapping to vanilla arms.
        return !calibrationActive && profileHeldBy(player) != null;
    }

    private static InstrumentPoseProfile profileHeldBy(Player player) {
        if (player == null) return null;
        return InstrumentPoseProfiles.find(player.getMainHandItem())
            .or(() -> InstrumentPoseProfiles.find(player.getOffhandItem())).orElse(null);
    }

    private static void restorePending() {
        for (Snapshot snapshot : SNAPSHOTS.values()) snapshot.restore();
        SNAPSHOTS.clear();
        for (HumanoidSnapshot snapshot : NPC_SNAPSHOTS.values()) snapshot.restore();
        NPC_SNAPSHOTS.clear();
    }

    /**
     * Reuses the exact per-instrument Strat pose profile for non-player humanoids.
     * Musicians depends only on Toolkit's neutral GuitarPerformer contract, so
     * Wapiti-Strat has no class dependency on the Musicians mod.
     */
    @EventBusSubscriber(modid = WapitiStrat.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
    public static final class HumanoidEvents {
        private HumanoidEvents() {}

        @SubscribeEvent public static void before(RenderLivingEvent.Pre<?, ?> event) {
            restorePendingHumanoid();
            ACTIVE_GUITAR_TRANSFORM.remove();
            LivingEntity entity = event.getEntity();
            if (entity instanceof Player || !(entity instanceof GuitarPerformer performer)) return;
            if (!NPC_LAYER_RENDERERS.contains(event.getRenderer())) return;
            InstrumentPoseProfile profile = profileHeldBy(entity);
            if (profile == null || !(event.getRenderer().getModel() instanceof PlayerModel<?> model)) return;

            NPC_SNAPSHOTS.put(entity, HumanoidSnapshot.capture(model));
            // This event runs before EntityModel.setupAnim. The later performer
            // layer applies rotations after setupAnim; here we hide the normal
            // body parts so the layer can draw one animated copy instead.
            hidePerformerBody(model);
        }

        @SubscribeEvent public static void after(RenderLivingEvent.Post<?, ?> event) {
            HumanoidSnapshot snapshot = NPC_SNAPSHOTS.remove(event.getEntity());
            if (snapshot != null) snapshot.restore();
            if (event.getEntity() instanceof GuitarPerformer) {
                if (profileHeldBy(event.getEntity()) == null) {
                    MOTION.remove(event.getEntity().getUUID());
                    REPORTED_PERFORMERS.remove(event.getEntity().getUUID());
                }
                ACTIVE_GUITAR_TRANSFORM.remove();
            }
        }
    }

    private static void restorePendingHumanoid() {
        for (HumanoidSnapshot snapshot : NPC_SNAPSHOTS.values()) snapshot.restore();
        NPC_SNAPSHOTS.clear();
    }

    private static InstrumentPoseProfile profileHeldBy(LivingEntity entity) {
        if (entity == null) return null;
        return InstrumentPoseProfiles.find(entity.getMainHandItem())
            .or(() -> InstrumentPoseProfiles.find(entity.getOffhandItem())).orElse(null);
    }

    private static void hidePerformerBody(HumanoidModel<?> model) {
        model.leftArm.visible = false;
        model.rightArm.visible = false;
        model.head.visible = false;
        if (model instanceof PlayerModel<?> playerModel) {
            playerModel.leftSleeve.visible = false;
            playerModel.rightSleeve.visible = false;
            playerModel.hat.visible = false;
        }
    }

    private record HumanoidSnapshot(HumanoidModel<?> model, float lx, float ly, float lz, float rx, float ry, float rz,
                                    float hx, float hy, float hz, float lsx, float lsy, float lsz,
                                    float rsx, float rsy, float rsz, float htx, float hty, float htz,
                                    boolean leftArmVisible, boolean rightArmVisible, boolean headVisible,
                                    boolean leftSleeveVisible, boolean rightSleeveVisible, boolean hatVisible) {
        static HumanoidSnapshot capture(HumanoidModel<?> model) {
            PlayerModel<?> player = model instanceof PlayerModel<?> p ? p : null;
            return new HumanoidSnapshot(model, model.leftArm.xRot, model.leftArm.yRot, model.leftArm.zRot,
                model.rightArm.xRot, model.rightArm.yRot, model.rightArm.zRot,
                model.head.xRot, model.head.yRot, model.head.zRot,
                player == null ? 0.0F : player.leftSleeve.xRot, player == null ? 0.0F : player.leftSleeve.yRot,
                player == null ? 0.0F : player.leftSleeve.zRot, player == null ? 0.0F : player.rightSleeve.xRot,
                player == null ? 0.0F : player.rightSleeve.yRot, player == null ? 0.0F : player.rightSleeve.zRot,
                player == null ? 0.0F : player.hat.xRot, player == null ? 0.0F : player.hat.yRot,
                player == null ? 0.0F : player.hat.zRot,
                model.leftArm.visible, model.rightArm.visible, model.head.visible,
                player == null || player.leftSleeve.visible, player == null || player.rightSleeve.visible,
                player == null || player.hat.visible);
        }
        void restore() {
            model.leftArm.xRot = lx; model.leftArm.yRot = ly; model.leftArm.zRot = lz;
            model.rightArm.xRot = rx; model.rightArm.yRot = ry; model.rightArm.zRot = rz;
            model.head.xRot = hx; model.head.yRot = hy; model.head.zRot = hz;
            model.leftArm.visible = leftArmVisible; model.rightArm.visible = rightArmVisible;
            model.head.visible = headVisible;
            if (model instanceof PlayerModel<?> player) {
                player.leftSleeve.xRot = lsx; player.leftSleeve.yRot = lsy; player.leftSleeve.zRot = lsz;
                player.rightSleeve.xRot = rsx; player.rightSleeve.yRot = rsy; player.rightSleeve.zRot = rsz;
                player.hat.xRot = htx; player.hat.yRot = hty; player.hat.zRot = htz;
                player.leftSleeve.visible = leftSleeveVisible; player.rightSleeve.visible = rightSleeveVisible;
                player.hat.visible = hatVisible;
            }
        }
    }

    private static float poseRadians(float degrees) { return (float) Math.toRadians(degrees); }

    private static float poseInterpolateAngle(float from, float to, float amount) {
        float difference = ((to - from + 540.0F) % 360.0F) - 180.0F;
        return from + difference * amount;
    }

    /** Runs after setupAnim and before ItemInHandLayer, matching the player guitar rig's ordering. */
    private static final class PerformerGuitarArmLayer<T extends LivingEntity> extends RenderLayer<T, PlayerModel<T>> {
        PerformerGuitarArmLayer(RenderLayerParent<T, PlayerModel<T>> parent) { super(parent); }

        @Override public void render(PoseStack poseStack, MultiBufferSource buffers, int packedLight,
                                     T entity, float limbSwing, float limbSwingAmount,
                                     float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            if (!(entity instanceof GuitarPerformer performer)) return;
            InstrumentPoseProfile profile = profileHeldBy(entity);
            if (profile == null) return;

            long now = System.nanoTime();
            boolean practicing = performer.isGuitarPracticing();
            float requestedActivity = practicing ? performer.guitarPracticeActivity() : 0.0F;
            float activity = Float.isFinite(requestedActivity)
                ? Math.max(0.0F, Math.min(1.0F, requestedActivity)) : 0.0F;
            Motion motion;
            float blend;
            if (practicing) {
                motion = MOTION.computeIfAbsent(entity.getUUID(), ignored -> new Motion());
                blend = motion.blend(activity, now);
            } else {
                MOTION.remove(entity.getUUID());
                motion = null;
                blend = 0.0F;
            }
            boolean playing = practicing && (activity > 0.0001F || (motion != null && motion.amount > 0.001F));
            int fromState = !practicing ? StratPoseConfig.IDLE
                : playing ? StratPoseConfig.PLAYING_POS1 : StratPoseConfig.CONNECTED;
            int toState = playing ? StratPoseConfig.PLAYING_POS2 : fromState;
            StratPoseConfig config = StratPoseSettings.get(profile.id());
            float[] values = new float[StratPoseConfig.VALUE_COUNT];
            for (int index = 0; index < values.length; index++) {
                float from = config.get(fromState, index), to = config.get(toState, index);
                values[index] = index <= StratPoseConfig.HEAD_Z
                    ? poseInterpolateAngle(from, to, blend) : from + (to - from) * blend;
            }

            PlayerModel<T> model = getParentModel();
            model.leftArm.xRot = poseRadians(values[StratPoseConfig.LEFT_X]);
            model.leftArm.yRot = poseRadians(values[StratPoseConfig.LEFT_Y]);
            model.leftArm.zRot = poseRadians(values[StratPoseConfig.LEFT_Z]);
            model.rightArm.xRot = poseRadians(values[StratPoseConfig.RIGHT_X]);
            model.rightArm.yRot = poseRadians(values[StratPoseConfig.RIGHT_Y]);
            model.rightArm.zRot = poseRadians(values[StratPoseConfig.RIGHT_Z]);
            model.head.xRot = poseRadians(values[StratPoseConfig.HEAD_X]);
            model.head.yRot = poseRadians(values[StratPoseConfig.HEAD_Y]);
            model.head.zRot = poseRadians(values[StratPoseConfig.HEAD_Z]);
            model.leftSleeve.copyFrom(model.leftArm);
            model.rightSleeve.copyFrom(model.rightArm);
            model.hat.copyFrom(model.head);
            model.leftArm.visible = model.rightArm.visible = true;
            model.leftSleeve.visible = model.rightSleeve.visible = true;
            model.head.visible = model.hat.visible = true;

            setRenderGuitarTransform(profile.id(), new float[]{values[StratPoseConfig.GUITAR_RX], values[StratPoseConfig.GUITAR_RY],
                values[StratPoseConfig.GUITAR_RZ], values[StratPoseConfig.GUITAR_X], values[StratPoseConfig.GUITAR_Y],
                values[StratPoseConfig.GUITAR_Z], values[StratPoseConfig.GUITAR_SCALE]});
            var consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(getTextureLocation(entity)));
            model.head.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.hat.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.leftArm.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.rightArm.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.leftSleeve.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.rightSleeve.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            if (REPORTED_PERFORMERS.add(entity.getUUID())) {
                LOGGER.debug("Rendered Wapiti-Strat musician pose for {} (practicing={}, activity={})",
                    entity.getUUID(), practicing, activity);
            }
        }
    }

    private record Snapshot(PlayerModel<?> model, boolean leftVisible, boolean rightVisible,
                           boolean leftSleeveVisible, boolean rightSleeveVisible, boolean headVisible, boolean hatVisible,
                           float lx, float ly, float lz, float rx, float ry, float rz, float hx, float hy, float hz) {
        static Snapshot capture(PlayerModel<?> model) {
            return new Snapshot(model, model.leftArm.visible, model.rightArm.visible,
                model.leftSleeve.visible, model.rightSleeve.visible, model.head.visible, model.hat.visible,
                model.leftArm.xRot, model.leftArm.yRot, model.leftArm.zRot,
                model.rightArm.xRot, model.rightArm.yRot, model.rightArm.zRot,
                model.head.xRot, model.head.yRot, model.head.zRot);
        }
        void restore() {
            model.leftArm.visible = leftVisible; model.rightArm.visible = rightVisible;
            model.leftSleeve.visible = leftSleeveVisible; model.rightSleeve.visible = rightSleeveVisible;
            model.head.visible = headVisible; model.hat.visible = hatVisible;
            model.leftArm.xRot = lx; model.leftArm.yRot = ly; model.leftArm.zRot = lz;
            model.rightArm.xRot = rx; model.rightArm.yRot = ry; model.rightArm.zRot = rz;
            model.head.xRot = hx; model.head.yRot = hy; model.head.zRot = hz;
        }
    }

    private static final class Motion {
        long lastNanos;
        double phase;
        float amount;
        float blend(float activity, long now) {
            if (lastNanos == 0) lastNanos = now;
            double dt = Math.max(0.0, Math.min(0.1, (now - lastNanos) / 1_000_000_000.0));
            lastNanos = now;
            boolean signal = activity > 0.0001F;
            if (signal) {
                double cyclesPerSecond = 0.28 + Math.sqrt(activity) * 1.45;
                phase += dt * Math.PI * 2.0 * cyclesPerSecond;
                amount += (1.0F - amount) * (float) (1.0 - Math.exp(-dt * 3.0));
            } else {
                amount *= (float) Math.exp(-dt * 2.8);
                if (amount < 0.001F) { amount = 0.0F; phase = 0.0; }
            }
            float swing = (float) ((1.0 - Math.cos(phase)) * 0.5);
            return swing * amount;
        }
    }

    private static final class GuitarArmLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        GuitarArmLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) { super(parent); }

        @Override public void render(PoseStack poseStack, MultiBufferSource buffers, int packedLight,
                                     AbstractClientPlayer player, float limbSwing, float limbSwingAmount,
                                     float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            if (!shouldAnimate(player)) return;
            PlayerModel<AbstractClientPlayer> model = getParentModel();
            long now = System.nanoTime();
            InstrumentPoseProfile profile = profileHeldBy(player);
            if (profile == null) return;
            StratPoseConfig config = StratPoseSettings.get(profile.id());
            boolean connected = GuitaristAnimationClient.connected(player.getUUID());
            float activity = connected ? GuitaristAnimationClient.activity(player.getUUID(), now) : 0.0F;
            if (connected && player == net.minecraft.client.Minecraft.getInstance().player)
                activity = Math.max(activity, GuitarAudioClient.localGuitarInputActivity());
            Motion motion = connected ? MOTION.computeIfAbsent(player.getUUID(), ignored -> new Motion()) : null;
            float blend = motion == null ? 0.0F : motion.blend(activity, now);
            boolean playing = connected && (activity > 0.0001F || motion.amount > 0.001F);
            int fromState = !connected ? StratPoseConfig.IDLE : playing ? StratPoseConfig.PLAYING_POS1 : StratPoseConfig.CONNECTED;
            int toState = playing ? StratPoseConfig.PLAYING_POS2 : fromState;
            float[] values = new float[StratPoseConfig.VALUE_COUNT];
            for (int index = 0; index < values.length; index++) {
                float a = config.get(fromState, index), b = config.get(toState, index);
                values[index] = index <= StratPoseConfig.HEAD_Z ? interpolateAngle(a, b, blend) : a + (b - a) * blend;
            }
            model.leftArm.xRot = radians(values[StratPoseConfig.LEFT_X]);
            model.leftArm.yRot = radians(values[StratPoseConfig.LEFT_Y]);
            model.leftArm.zRot = radians(values[StratPoseConfig.LEFT_Z]);
            model.rightArm.xRot = radians(values[StratPoseConfig.RIGHT_X]);
            model.rightArm.yRot = radians(values[StratPoseConfig.RIGHT_Y]);
            model.rightArm.zRot = radians(values[StratPoseConfig.RIGHT_Z]);
            model.head.xRot = radians(values[StratPoseConfig.HEAD_X]);
            model.head.yRot = radians(values[StratPoseConfig.HEAD_Y]);
            model.head.zRot = radians(values[StratPoseConfig.HEAD_Z]);
            setRenderGuitarTransform(profile.id(), new float[]{values[StratPoseConfig.GUITAR_RX], values[StratPoseConfig.GUITAR_RY],
                values[StratPoseConfig.GUITAR_RZ], values[StratPoseConfig.GUITAR_X], values[StratPoseConfig.GUITAR_Y],
                values[StratPoseConfig.GUITAR_Z], values[StratPoseConfig.GUITAR_SCALE]});
            model.leftSleeve.copyFrom(model.leftArm);
            model.rightSleeve.copyFrom(model.rightArm);
            model.hat.copyFrom(model.head);
            model.leftArm.visible = model.rightArm.visible = true;
            model.leftSleeve.visible = model.rightSleeve.visible = true;
            model.head.visible = model.hat.visible = true;
            var consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(player.getSkin().texture()));
            model.head.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.hat.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.leftArm.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.rightArm.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.leftSleeve.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.rightSleeve.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
        }

        private static float radians(float degrees) { return (float) Math.toRadians(degrees); }
        private static float interpolateAngle(float from, float to, float amount) {
            float difference = ((to - from + 540.0F) % 360.0F) - 180.0F;
            return from + difference * amount;
        }
    }
}
