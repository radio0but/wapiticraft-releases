package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.MusicianEntity;
import fr.wapiticraft.musicians.MusicianRegistry;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

public final class MusicianRenderer extends HumanoidMobRenderer<MusicianEntity, PlayerModel<MusicianEntity>> {
    private static final ResourceLocation SKIN = ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
    private static final ResourceLocation LOCAL_FALLBACK = ResourceLocation.fromNamespaceAndPath("wapiticraft_musicians", "textures/entity/musician/cyan_hoodie.png");
    private final PlayerModel<MusicianEntity> classicModel;
    private final PlayerModel<MusicianEntity> slimModel;
    public MusicianRenderer(EntityRendererProvider.Context context) {
        this(context, new MusicianSeatedModel(context.bakeLayer(ModelLayers.PLAYER), false),
                new MusicianSeatedModel(context.bakeLayer(ModelLayers.PLAYER_SLIM), true));
    }
    private MusicianRenderer(EntityRendererProvider.Context context, PlayerModel<MusicianEntity> classic, PlayerModel<MusicianEntity> slim) {
        super(context, classic, 0.5f);
        classicModel = classic;
        slimModel = slim;
        for (int i = 0; i < layers.size(); i++) {
            if (layers.get(i) instanceof net.minecraft.client.renderer.entity.layers.ItemInHandLayer<?, ?>) {
                layers.set(i, new ToolkitGuitarHoldingLayer(this, context.getItemInHandRenderer()));
                break;
            }
        }
        addLayer(new MusicianInstrumentLayer(this));
    }
    @Override public void render(MusicianEntity entity, float yRot, float partialTick, PoseStack poseStack,
                                 MultiBufferSource buffer, int packedLight) {
        boolean remoteTextureReady = !fr.wapiticraft.musicians.SkinIdentity.isPublicationId(entity.getSkinId())
                || CommunitySkinTextureCache.isLoaded(entity.getSkinId());
        model = entity.isSlimSkin() && remoteTextureReady ? slimModel : classicModel;
        boolean practiceArms = MusicianInstrumentLayer.hasPracticeArms(entity);
        boolean leftArm = model.leftArm.visible, rightArm = model.rightArm.visible;
        boolean leftSleeve = model.leftSleeve.visible, rightSleeve = model.rightSleeve.visible;
        if (practiceArms) {
            model.leftArm.visible = model.rightArm.visible = false;
            model.leftSleeve.visible = model.rightSleeve.visible = false;
        }
        poseStack.pushPose();
        try {
            super.render(entity, yRot, partialTick, poseStack, buffer, packedLight);
        } finally {
            model.leftArm.visible = leftArm; model.rightArm.visible = rightArm;
            model.leftSleeve.visible = leftSleeve; model.rightSleeve.visible = rightSleeve;
            poseStack.popPose();
        }
    }

    /** Uses the instrument bench to orient the seated model, then applies local calibration. */
    @Override
    protected void setupRotations(MusicianEntity entity, PoseStack poseStack, float ageInTicks,
                                  float bodyYaw, float rotationYaw, float partialTick) {
        SeatPoseCalibration.Pose pose = SeatPoseCalibration.renderPose(entity);
        if (pose != null && entity.getVehicle() != null) {
            var seat = entity.level().getBlockState(entity.getVehicle().blockPosition());
            // Create's seat keeps the rider's last walking orientation. The bench, not that
            // orientation, determines the keyboard/kit side; this works for all four rotations.
            if (seat.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                bodyYaw = seat.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot();
            }
        }
        super.setupRotations(entity, poseStack, ageInTicks, bodyYaw, rotationYaw, partialTick);
        if (pose == null) return;
        poseStack.translate(pose.x(), pose.y(), pose.z());
        poseStack.mulPose(Axis.YP.rotationDegrees((float) pose.yaw()));
    }
    @Override public ResourceLocation getTextureLocation(MusicianEntity entity) {
        if (fr.wapiticraft.musicians.SkinIdentity.isPublicationId(entity.getSkinId())) {
            return CommunitySkinTextureCache.textureOrFallback(entity.getSkinId(), entity.getSkinName(),
                    entity.getSkinLicense(), entity.getSkinCreditName(), entity.getSkinCreditUrl(), entity.getSkinPage(), LOCAL_FALLBACK);
        }
        ResourceLocation texture = ResourceLocation.fromNamespaceAndPath("wapiticraft_musicians", "textures/entity/musician/" + entity.getSkinId() + ".png");
        return Minecraft.getInstance().getResourceManager().getResource(texture).isPresent() ? texture : SKIN;
    }
    public static void register(IEventBus bus) { bus.addListener(MusicianRenderer::registerRenderers); }
    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) { event.registerEntityRenderer(MusicianRegistry.MUSICIAN.get(), MusicianRenderer::new); }
}
