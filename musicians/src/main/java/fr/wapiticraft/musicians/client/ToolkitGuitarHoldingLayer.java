package fr.wapiticraft.musicians.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import fr.wapiticraft.musicians.MusicianEntity;
import fr.wapiticraft.tools.ModRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Holds the Toolkit guitar against the body while the hands move, without changing standby or addon rigs. */
final class ToolkitGuitarHoldingLayer extends ItemInHandLayer<MusicianEntity, PlayerModel<MusicianEntity>> {
    ToolkitGuitarHoldingLayer(RenderLayerParent<MusicianEntity,PlayerModel<MusicianEntity>> renderer,
                              ItemInHandRenderer vanilla) {
        super(renderer, vanilla);
    }

    static boolean hasToolkitPerformance(MusicianEntity musician) {
        return musician.isGuitarPracticing() && musician.getMainHandItem().is(ModRegistry.ELECTRIC_GUITAR.get());
    }

    @Override
    protected void renderArmWithItem(LivingEntity entity, ItemStack stack, ItemDisplayContext display, HumanoidArm arm,
                                     PoseStack pose, MultiBufferSource buffers, int light) {
        if (!(entity instanceof MusicianEntity musician) || !hasToolkitPerformance(musician)
                || arm != musician.getMainArm() || !stack.is(ModRegistry.ELECTRIC_GUITAR.get())) {
            super.renderArmWithItem(entity,stack,display,arm,pose,buffers,light);
            return;
        }
        pose.pushPose();
        try {
            float facing=arm==HumanoidArm.RIGHT?1.0F:-1.0F;
            pose.translate(-.05F*facing,.65F,-.37F);
            pose.mulPose(Axis.ZP.rotationDegrees(57F*facing));
            pose.mulPose(Axis.XP.rotationDegrees(180F));
            pose.scale(1.12F,1.12F,1.12F);
            Minecraft.getInstance().getItemRenderer().renderStatic(stack,ItemDisplayContext.NONE,light,
                    OverlayTexture.NO_OVERLAY,pose,buffers,musician.level(),musician.getId());
        } finally {pose.popPose();}
    }
}
