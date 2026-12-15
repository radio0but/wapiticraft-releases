package fr.wapiticraft.settlers.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import fr.wapiticraft.settlers.ShopMarker;
import fr.wapiticraft.settlers.ShopNetwork;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

final class ShopMarkerRenderer implements BlockEntityRenderer<ShopMarker> {
    private final Font font;
    ShopMarkerRenderer(BlockEntityRendererProvider.Context context) { font=context.getFont(); }

    @Override public void render(ShopMarker sign,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var face=sign.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        pose.pushPose();
        pose.translate(.5,.5,.5);
        pose.mulPose(Axis.YP.rotationDegrees(-face.toYRot()));
        // The north-facing model is mounted at z=1; this coordinate is the front of its inset.
        pose.translate(0,0,-.332);
        line(pose,buffers,sign.name().isEmpty() ? Component.translatable(ShopNetwork.KEY+"sign.unnamed")
            : Component.literal(sign.name()),.075,0xfffeefd2,light,.015);
        if (!sign.name().isEmpty()) line(pose,buffers,Component.translatable(ShopNetwork.KEY+"sign."+sign.category().key()),
            -.105,0xffe5bf86,light,.0135);
        pose.popPose();
    }

    private void line(PoseStack pose,MultiBufferSource buffers,Component text,double y,int color,int light,double base) {
        int width=font.width(text);
        float scale=(float)Math.min(base,.83/Math.max(1,width));
        pose.pushPose();
        pose.translate(0,y,0);
        pose.scale(scale,-scale,scale);
        font.drawInBatch(text,-width/2.0f,0,color,false,pose.last().pose(),buffers,Font.DisplayMode.POLYGON_OFFSET,0,light);
        pose.popPose();
    }
}
