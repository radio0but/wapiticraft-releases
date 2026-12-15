package fr.wapiticraft.settlers.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import fr.wapiticraft.settlers.ShopDisplay;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

final class ShopDisplayRenderer implements BlockEntityRenderer<ShopDisplay> {
    private final net.minecraft.client.renderer.entity.ItemRenderer items;

    ShopDisplayRenderer(BlockEntityRendererProvider.Context context) { items = context.getItemRenderer(); }

    @Override public void render(ShopDisplay display, float partial, PoseStack stack, MultiBufferSource buffer,
                                 int light, int overlay) {
        var stock = display.visibleItems();
        if (stock.isEmpty()) return;
        var facing = display.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        stack.pushPose();
        stack.translate(.5D + facing.getStepX()*.10D, .66D, .5D + facing.getStepZ()*.10D);
        stack.mulPose(Axis.YP.rotationDegrees(180F - facing.toYRot()));
        for (int i = 0; i < stock.size(); i++) {
            stack.pushPose();
            stack.translate((i - (stock.size() - 1) * .5D) * .245D, 0, 0);
            float scale = stock.size() == 1 ? .8F : .57F;
            stack.scale(scale, scale, scale);
            items.renderStatic(stock.get(i), ItemDisplayContext.GROUND, light, overlay, stack, buffer,
                display.getLevel(), (int)display.getBlockPos().asLong() + i);
            stack.popPose();
        }
        stack.popPose();
    }
}
