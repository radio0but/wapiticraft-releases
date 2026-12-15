package fr.wapiticraft.tools.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import fr.wapiticraft.tools.DrumHitAnimationPayload;
import fr.wapiticraft.tools.DrumPlayerAnimation;
import fr.wapiticraft.tools.InstrumentSeatRegistry;
import fr.wapiticraft.tools.PianoNoteAnimationPayload;
import fr.wapiticraft.tools.PianoPlayerAnimation;
import fr.wapiticraft.tools.WapiticraftTools;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;

import java.util.IdentityHashMap;
import java.util.Collections;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Client-only arm pulses and visual offhand stick for valid seated drum players. */
@EventBusSubscriber(modid = WapiticraftTools.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class DrumPlayerAnimationClient {
    private static final long PULSE_NANOS = 220_000_000L;
    private static final Map<UUID, Pulse> DRUM_PULSES = new ConcurrentHashMap<>();
    private static final Map<UUID, PianoPulse> PIANO_PULSES = new ConcurrentHashMap<>();
    private static final java.util.Set<PlayerRenderer> INSTALLED_RENDERERS =
        Collections.newSetFromMap(new IdentityHashMap<>());
    private static final IdentityHashMap<Player, Snapshot> SNAPSHOTS = new IdentityHashMap<>();

    private DrumPlayerAnimationClient() {}

    public static void receive(DrumHitAnimationPayload payload) {
        DRUM_PULSES.compute(payload.performer(), (id, current) -> current == null || payload.sequence() > current.sequence()
            ? new Pulse(payload.sequence(), payload.drumIndex(), payload.velocity(), System.nanoTime()) : current);
    }

    public static void receivePiano(PianoNoteAnimationPayload payload) {
        PIANO_PULSES.compute(payload.performer(), (id, current) -> current == null || payload.sequence() > current.sequence()
            ? new PianoPulse(payload.sequence(), payload.pitchClass(), payload.velocity(), System.nanoTime()) : current);
    }

    @SubscribeEvent
    public static void addLayers(EntityRenderersEvent.AddLayers event) {
        addLayer(event.getSkin(PlayerSkin.Model.WIDE));
        addLayer(event.getSkin(PlayerSkin.Model.SLIM));
    }

    private static void addLayer(PlayerRenderer renderer) {
        if (renderer == null) return;
        DrumArmLayer layer = new DrumArmLayer(renderer);
        if (renderer.addLayer(layer)) {
            INSTALLED_RENDERERS.add(renderer);
            orderBeforeEquipment(renderer, layer);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void orderBeforeEquipment(PlayerRenderer renderer, DrumArmLayer layer) {
        try {
            for (Class<?> type = renderer.getClass(); type != null; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (!List.class.isAssignableFrom(field.getType()) || !field.trySetAccessible()) continue;
                    Object value = field.get(renderer);
                    if (!(value instanceof List<?> layers) || !layers.contains(layer)) continue;
                    for (int index = 0; index < layers.size(); index++) {
                        if (layers.get(index) instanceof ItemInHandLayer<?, ?>
                                || layers.get(index) instanceof HumanoidArmorLayer<?, ?, ?>) {
                            List mutable = layers;
                            mutable.remove(layer);
                            mutable.add(index, layer);
                            return;
                        }
                    }
                    return;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // The animation layer remains valid if renderer internals change.
        }
    }

    @EventBusSubscriber(modid = WapiticraftTools.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
    public static final class RenderEvents {
        private RenderEvents() {}

        @SubscribeEvent
        public static void renderVirtualOffhandDrumstick(RenderHandEvent event) {
            Minecraft minecraft = Minecraft.getInstance();
            AbstractClientPlayer player = minecraft.player;
            if (event.getHand() != InteractionHand.OFF_HAND || player == null
                    || !player.getOffhandItem().isEmpty()
                    || !player.getMainHandItem().is(InstrumentSeatRegistry.DRUMSTICKS.get())) return;

            // Render a second visual stick in the offhand without adding or changing an inventory stack.
            // Match vanilla's held-item transforms because RenderHandEvent fires before that hand is transformed.
            HumanoidArm arm = player.getMainArm().getOpposite();
            float side = arm == HumanoidArm.RIGHT ? 1.0F : -1.0F;
            PoseStack poseStack = event.getPoseStack();
            poseStack.pushPose();
            poseStack.translate(side * 0.56F, -0.52F - event.getEquipProgress() * 0.6F, -0.72F);
            float swing = event.getSwingProgress();
            float swingSin = Mth.sin(swing * swing * Mth.PI);
            poseStack.mulPose(Axis.YP.rotationDegrees(side * (45.0F - 20.0F * swingSin)));
            float rootSwingSin = Mth.sin(Mth.sqrt(swing) * Mth.PI);
            poseStack.mulPose(Axis.ZP.rotationDegrees(side * rootSwingSin * -20.0F));
            poseStack.mulPose(Axis.XP.rotationDegrees(rootSwingSin * -80.0F));
            poseStack.mulPose(Axis.YP.rotationDegrees(side * -45.0F));

            ItemStack visualStick = new ItemStack(InstrumentSeatRegistry.DRUMSTICKS.get());
            ItemDisplayContext context = arm == HumanoidArm.RIGHT
                    ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
            minecraft.getItemRenderer().renderStatic(player, visualStick, context, arm == HumanoidArm.RIGHT,
                    poseStack, event.getMultiBufferSource(), player.level(), event.getPackedLight(),
                    OverlayTexture.NO_OVERLAY, player.getId() + context.ordinal());
            poseStack.popPose();
        }

        @SubscribeEvent
        public static void before(RenderPlayerEvent.Pre event) {
            restorePending();
            Player player = event.getEntity();
            if (!INSTALLED_RENDERERS.contains(event.getRenderer()) || activePulse(player) == null
                    || !(event.getRenderer().getModel() instanceof PlayerModel<?> model)) return;
            SNAPSHOTS.put(player, Snapshot.capture(model));
            model.leftArm.visible = model.rightArm.visible = false;
            model.leftSleeve.visible = model.rightSleeve.visible = false;
        }

        @SubscribeEvent
        public static void after(RenderPlayerEvent.Post event) {
            Snapshot snapshot = SNAPSHOTS.remove(event.getEntity());
            if (snapshot != null) snapshot.restore();
        }

        private static void restorePending() {
            for (Snapshot snapshot : SNAPSHOTS.values()) snapshot.restore();
            SNAPSHOTS.clear();
        }
    }

    private static ActivePulse activePulse(Player player) {
        long now = System.nanoTime();
        Pulse drum = DRUM_PULSES.get(player.getUUID());
        PianoPulse piano = PIANO_PULSES.get(player.getUUID());
        ActivePulse activeDrum = null, activePiano = null;
        if (drum != null && now - drum.startedNanos() <= PULSE_NANOS && DrumPlayerAnimation.isDrumming(player)) {
            activeDrum = new ActivePulse(false, drum.sequence(), drum.drumIndex(), -1, drum.velocity(), drum.startedNanos());
        } else if (drum != null && now - drum.startedNanos() > PULSE_NANOS) {
            DRUM_PULSES.remove(player.getUUID(), drum);
        }
        if (piano != null && now - piano.startedNanos() <= PULSE_NANOS && PianoPlayerAnimation.isPianist(player)) {
            activePiano = new ActivePulse(true, piano.sequence(), -1, piano.pitchClass(), piano.velocity(), piano.startedNanos());
        } else if (piano != null && now - piano.startedNanos() > PULSE_NANOS) {
            PIANO_PULSES.remove(player.getUUID(), piano);
        }
        if (activeDrum == null) return activePiano;
        if (activePiano == null) return activeDrum;
        return activePiano.startedNanos() > activeDrum.startedNanos() ? activePiano : activeDrum;
    }

    static boolean shouldRenderArmPulse(boolean seatedDrums, boolean seatedPianoPulse) {
        return seatedDrums || seatedPianoPulse;
    }

    private record Pulse(long sequence, int drumIndex, int velocity, long startedNanos) {}
    private record PianoPulse(long sequence, int pitchClass, int velocity, long startedNanos) {}
    private record ActivePulse(boolean piano, long sequence, int drumIndex, int pitchClass,
                               int velocity, long startedNanos) {}

    private static final class DrumArmLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        DrumArmLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) { super(parent); }

        @Override
        public void render(PoseStack poseStack, MultiBufferSource buffers, int packedLight,
                           AbstractClientPlayer player, float limbSwing, float limbSwingAmount,
                           float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            ActivePulse pulse = activePulse(player);
            boolean seatedDrums = DrumPlayerAnimation.isDrumming(player);
            boolean seatedPiano = pulse != null && pulse.piano() && PianoPlayerAnimation.isPianist(player);
            if (!shouldRenderArmPulse(seatedDrums, seatedPiano)) return;
            PlayerModel<AbstractClientPlayer> model = getParentModel();
            // Drumsticks remain exclusive to the drum interaction. Piano notes
            // animate the arms while seated without drawing a second item.
            if (seatedDrums && player.getOffhandItem().isEmpty())
                renderOffhandStick(poseStack, buffers, packedLight, player, model);

            if (pulse == null) return;
            float elapsed = Math.max(0.0F, Math.min(1.0F,
                (System.nanoTime() - pulse.startedNanos()) / (float) PULSE_NANOS));
            float strength = pulse.velocity() / 127.0F;
            float downstroke = (float) Math.sin(elapsed * Math.PI) * (0.25F + strength * 0.55F);

            if (pulse.piano()) {
                model.leftArm.xRot -= 0.9F;
                model.rightArm.xRot -= 0.9F;
                if ((pulse.pitchClass() & 1) == 0) model.rightArm.xRot += downstroke;
                else model.leftArm.xRot += downstroke;
            } else {
                boolean rightHand = (pulse.sequence() & 1L) == 0L;
                if (rightHand) model.rightArm.xRot += downstroke;
                else model.leftArm.xRot += downstroke;
            }
            model.leftSleeve.copyFrom(model.leftArm);
            model.rightSleeve.copyFrom(model.rightArm);
            model.leftArm.visible = model.rightArm.visible = true;
            model.leftSleeve.visible = model.rightSleeve.visible = true;
            var consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(player.getSkin().texture()));
            model.leftArm.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.rightArm.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.leftSleeve.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.rightSleeve.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
        }

        private static void renderOffhandStick(PoseStack poseStack, MultiBufferSource buffers, int packedLight,
                                               AbstractClientPlayer player, PlayerModel<AbstractClientPlayer> model) {
            ItemStack visualStick = new ItemStack(InstrumentSeatRegistry.DRUMSTICKS.get());
            poseStack.pushPose();
            model.translateToHand(HumanoidArm.LEFT, poseStack);
            Minecraft.getInstance().getItemRenderer().renderStatic(visualStick,
                ItemDisplayContext.THIRD_PERSON_LEFT_HAND, packedLight, OverlayTexture.NO_OVERLAY,
                poseStack, buffers, player.level(), player.getId());
            poseStack.popPose();
        }
    }

    private record Snapshot(PlayerModel<?> model, boolean leftVisible, boolean rightVisible,
                            boolean leftSleeveVisible, boolean rightSleeveVisible,
                            float leftX, float leftY, float leftZ, float rightX, float rightY, float rightZ) {
        static Snapshot capture(PlayerModel<?> model) {
            return new Snapshot(model, model.leftArm.visible, model.rightArm.visible,
                model.leftSleeve.visible, model.rightSleeve.visible,
                model.leftArm.xRot, model.leftArm.yRot, model.leftArm.zRot,
                model.rightArm.xRot, model.rightArm.yRot, model.rightArm.zRot);
        }

        void restore() {
            model.leftArm.visible = leftVisible; model.rightArm.visible = rightVisible;
            model.leftSleeve.visible = leftSleeveVisible; model.rightSleeve.visible = rightSleeveVisible;
            model.leftArm.xRot = leftX; model.leftArm.yRot = leftY; model.leftArm.zRot = leftZ;
            model.rightArm.xRot = rightX; model.rightArm.yRot = rightY; model.rightArm.zRot = rightZ;
        }
    }
}
