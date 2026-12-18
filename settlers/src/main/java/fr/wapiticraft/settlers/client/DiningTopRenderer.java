package fr.wapiticraft.settlers.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import fr.wapiticraft.settlers.DiningTop;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemDisplayContext;

final class DiningTopRenderer implements BlockEntityRenderer<DiningTop.Data> {
    private final ItemRenderer items;
    DiningTopRenderer(BlockEntityRendererProvider.Context c){items=c.getItemRenderer();}
    @Override public void render(DiningTop.Data top,float delta,PoseStack pose,MultiBufferSource buffer,int light,int overlay){
        for(var side:Direction.values()){
            var food=top.servedAt(side);
            if(food.isEmpty())continue;
            pose.pushPose();
            pose.translate(.5+.27*side.getStepX(),.20,.5+.27*side.getStepZ());
            pose.mulPose(Axis.YP.rotationDegrees(-side.toYRot()));
            if(!items.getModel(food,top.getLevel(),null,0).isGui3d())pose.mulPose(Axis.XP.rotationDegrees(-75));
            float scale=side==Direction.UP?.70f:.46f;
            pose.scale(scale,scale,scale);
            items.renderStatic(food,ItemDisplayContext.FIXED,light,overlay,pose,buffer,top.getLevel(),(int)top.getBlockPos().asLong());
            pose.popPose();
        }
    }
}
