package fr.wapiticraft.musicians.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import fr.wapiticraft.musicians.MusicianEntity;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Client-only virtual sticks and hit-driven arm pulses for NPC performers. */
final class MusicianInstrumentLayer extends RenderLayer<MusicianEntity, PlayerModel<MusicianEntity>> {
    private static final long PULSE_NANOS = 220_000_000L;
    private static final ResourceLocation DRUM_MAT = ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drum_mat");
    private static final ResourceLocation PIANO = ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "piano");
    private static final Map<UUID, Pulse> PULSES = new ConcurrentHashMap<>();
    private final MusicianRenderer renderer;
    private final ModelPart stick = bakeStick();
    private static final ResourceLocation STICK_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/block/oak_planks.png");

    private static ModelPart bakeStick() {
        MeshDefinition mesh = new MeshDefinition();
        mesh.getRoot().addOrReplaceChild("stick", CubeListBuilder.create()
                .texOffs(0, 0).addBox(-0.5F, -1.0F, -0.5F, 1.0F, 7.0F, 1.0F)
                .texOffs(4, 0).addBox(-0.35F, 6.0F, -0.35F, 0.7F, 2.0F, 0.7F)
                .texOffs(8, 0).addBox(-0.43F, 8.0F, -0.43F, 0.86F, 0.75F, 0.86F),
                PartPose.ZERO);
        return LayerDefinition.create(mesh, 16, 16).bakeRoot().getChild("stick");
    }

    MusicianInstrumentLayer(MusicianRenderer renderer) {
        super(renderer);
        this.renderer = renderer;
    }

    static boolean hasPracticeArms(MusicianEntity musician) {
        if (!musician.isVisiblySeatedInstrumentPassenger()) {
            PULSES.remove(musician.getUUID());
            return false;
        }
        ResourceLocation instrument = musician.performanceInstrument();
        boolean supported = DRUM_MAT.equals(instrument) || PIANO.equals(instrument);
        if (!supported) PULSES.remove(musician.getUUID());
        return supported;
    }

    private static Pulse pulse(MusicianEntity musician) {
        if (!musician.isPerforming()) {
            PULSES.remove(musician.getUUID());
            return null;
        }
        long now = System.nanoTime();
        Pulse current = PULSES.get(musician.getUUID());
        if (current == null || current.sequence() != musician.performanceSequence()) {
            if (musician.performanceSequence() == 0L) return null;
            current = new Pulse(musician.performanceSequence(), musician.performancePitchClass(),
                    musician.performanceVelocity(), now);
            PULSES.put(musician.getUUID(), current);
        }
        if (now - current.startedNanos() > PULSE_NANOS) return null;
        return current;
    }

    @Override public void render(PoseStack poseStack, MultiBufferSource buffers, int packedLight,
            MusicianEntity musician, float limbSwing, float limbSwingAmount, float partialTick,
            float ageInTicks, float netHeadYaw, float headPitch) {
        if (!hasPracticeArms(musician)) return;
        ResourceLocation instrument = musician.performanceInstrument();
        boolean drums = DRUM_MAT.equals(instrument);
        boolean piano = PIANO.equals(instrument);
        if (!drums && !piano) return;

        PlayerModel<MusicianEntity> model = getParentModel();
        Pulse pulse = pulse(musician);
        renderArms(poseStack, buffers, packedLight, musician, model, pulse, drums, ageInTicks);
    }

    private void renderArms(PoseStack poseStack, MultiBufferSource buffers, int packedLight,
            MusicianEntity musician, PlayerModel<MusicianEntity> model, Pulse pulse, boolean drums,
            float ageInTicks) {
        // Continuous alternating motion keeps a seated practice session visibly active even
        // when no sequencer is playing. Sequencer hits add a short accent but never drive XP.
        float phaseOffset = (musician.getUUID().hashCode() & 0xFF) * (float) (Math.PI / 128.0D);
        float phase = ageInTicks * 0.48F + phaseOffset;
        float leftBeat = Math.max(0.0F, (float) Math.sin(phase));
        float rightBeat = Math.max(0.0F, (float) Math.sin(phase + Math.PI));
        float leftStroke = leftBeat * (drums ? 0.36F : 0.045F);
        float rightStroke = rightBeat * (drums ? 0.36F : 0.045F);
        float keySweep = 0.0F;
        if (pulse != null) {
            float decay = 1.0F - (System.nanoTime() - pulse.startedNanos()) / (float) PULSE_NANOS;
            float accent = (0.46F + pulse.velocity() / 254.0F) * decay;
            if (drums) {
                if ((pulse.sequence() & 1L) == 0L) rightStroke = Math.max(rightStroke, 0.56F * accent);
                else leftStroke = Math.max(leftStroke, 0.56F * accent);
            } else {
                if (pulse.pitchClass() < 6) rightStroke = Math.max(rightStroke, 0.12F * accent);
                else leftStroke = Math.max(leftStroke, 0.12F * accent);
                keySweep = (pulse.pitchClass() - 5.5F) * 0.009F * decay;
            }
        }
        float leftX = model.leftArm.xRot, leftY = model.leftArm.yRot, leftZ = model.leftArm.zRot;
        float rightX = model.rightArm.xRot, rightY = model.rightArm.yRot, rightZ = model.rightArm.zRot;
        float leftSleevePosX = model.leftSleeve.x, leftSleevePosY = model.leftSleeve.y, leftSleevePosZ = model.leftSleeve.z;
        float rightSleevePosX = model.rightSleeve.x, rightSleevePosY = model.rightSleeve.y, rightSleevePosZ = model.rightSleeve.z;
        float leftSleeveX = model.leftSleeve.xRot, leftSleeveY = model.leftSleeve.yRot, leftSleeveZ = model.leftSleeve.zRot;
        float rightSleeveX = model.rightSleeve.xRot, rightSleeveY = model.rightSleeve.yRot, rightSleeveZ = model.rightSleeve.zRot;
        boolean leftVisible = model.leftArm.visible, rightVisible = model.rightArm.visible;
        boolean leftSleeveVisible = model.leftSleeve.visible, rightSleeveVisible = model.rightSleeve.visible;
        try {
            // Fixed reach measured from the shoulder pivot, not added to the moving/riding
            // arm. Both piano hands stay at the keys; drumsticks get a larger lift and rebound.
            if (drums) {
                model.leftArm.xRot = -1.58F + leftStroke;
                model.rightArm.xRot = -1.58F + rightStroke;
                model.leftArm.yRot = -0.17F - 0.17F * leftBeat;
                model.rightArm.yRot = 0.17F + 0.17F * rightBeat;
            } else {
                model.leftArm.xRot = -0.925F + leftStroke;
                model.rightArm.xRot = -0.925F + rightStroke;
                model.leftArm.yRot = 0.18F + keySweep;
                model.rightArm.yRot = -0.18F + keySweep;
            }
            model.leftArm.zRot = model.rightArm.zRot = 0.0F;
            model.leftArm.visible = model.rightArm.visible = true;
            model.leftSleeve.copyFrom(model.leftArm);
            model.rightSleeve.copyFrom(model.rightArm);
            model.leftSleeve.visible = model.rightSleeve.visible = true;
            var consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(renderer.getTextureLocation(musician)));
            model.leftArm.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.rightArm.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.leftSleeve.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            model.rightSleeve.render(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY);
            if (drums) {
                renderStick(poseStack, buffers, packedLight, musician, model.rightArm, false);
                renderStick(poseStack, buffers, packedLight, musician, model.leftArm, true);
            }
        } finally {
            model.leftArm.xRot = leftX; model.leftArm.yRot = leftY; model.leftArm.zRot = leftZ;
            model.rightArm.xRot = rightX; model.rightArm.yRot = rightY; model.rightArm.zRot = rightZ;
            model.leftSleeve.x = leftSleevePosX; model.leftSleeve.y = leftSleevePosY; model.leftSleeve.z = leftSleevePosZ;
            model.rightSleeve.x = rightSleevePosX; model.rightSleeve.y = rightSleevePosY; model.rightSleeve.z = rightSleevePosZ;
            model.leftSleeve.xRot = leftSleeveX; model.leftSleeve.yRot = leftSleeveY; model.leftSleeve.zRot = leftSleeveZ;
            model.rightSleeve.xRot = rightSleeveX; model.rightSleeve.yRot = rightSleeveY; model.rightSleeve.zRot = rightSleeveZ;
            model.leftArm.visible = leftVisible; model.rightArm.visible = rightVisible;
            model.leftSleeve.visible = leftSleeveVisible; model.rightSleeve.visible = rightSleeveVisible;
        }
    }

    private void renderStick(PoseStack poseStack, MultiBufferSource buffers, int packedLight,
            MusicianEntity musician, ModelPart arm, boolean left) {
        poseStack.pushPose();
        try {
            arm.translateAndRotate(poseStack);
            SeatPoseCalibration.StickPose grip = SeatPoseCalibration.renderStickPose(musician, left);
            poseStack.translate(grip.x(), grip.y(), grip.z());
            poseStack.mulPose(Axis.XP.rotationDegrees((float) grip.pitch()));
            poseStack.mulPose(Axis.YP.rotationDegrees((float) grip.yaw()));
            poseStack.mulPose(Axis.ZP.rotationDegrees((float) grip.roll()));
            stick.render(poseStack, buffers.getBuffer(RenderType.entityCutoutNoCull(STICK_TEXTURE)),
                    packedLight, OverlayTexture.NO_OVERLAY);
        } finally {
            poseStack.popPose();
        }
    }

    private record Pulse(long sequence, int pitchClass, int velocity, long startedNanos) {}
}
