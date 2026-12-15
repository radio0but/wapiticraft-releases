package fr.wapiticraft.tools;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Renders addon guitar item models stored on the stand. The built-in guitar keeps its legacy block model. */
@EventBusSubscriber(modid = WapiticraftTools.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class GuitarStandBlockEntityRenderer implements BlockEntityRenderer<InstrumentStorageBlockEntity> {
    public GuitarStandBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(InstrumentStorageBlockEntity storage, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        BlockState state = storage.getBlockState();
        if (!state.is(ModRegistry.GUITAR_STAND.get())
            || state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.LOWER
            || !state.getValue(GuitarStandBlock.CUSTOM_INSTRUMENT)) return;

        var stack = storage.instrument();
        if (stack.isEmpty()) return;

        Direction facing = state.getValue(GuitarStandBlock.FACING);
        float rotation = switch (facing) {
            case NORTH -> 0.0F;
            case EAST -> -90.0F;
            case SOUTH -> 180.0F;
            case WEST -> 90.0F;
            default -> 0.0F;
        };

        poseStack.pushPose();
        poseStack.translate(0.5, 0.25, 0.5);
        poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(rotation));
        Minecraft.getInstance().getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED,
            packedLight, OverlayTexture.NO_OVERLAY, poseStack, buffers, storage.getLevel(), 0);
        poseStack.popPose();
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModRegistry.INSTRUMENT_STORAGE_ENTITY.get(), GuitarStandBlockEntityRenderer::new);
    }
}
