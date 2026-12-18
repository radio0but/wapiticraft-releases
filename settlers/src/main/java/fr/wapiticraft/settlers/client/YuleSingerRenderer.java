package fr.wapiticraft.settlers.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.wapiticraft.settlers.Settlers;
import fr.wapiticraft.settlers.YuleSinger;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

final class YuleSingerRenderer extends HumanoidMobRenderer<YuleSinger,PlayerModel<YuleSinger>> {
    YuleSingerRenderer(EntityRendererProvider.Context c){
        super(c,new PlayerModel<YuleSinger>(festiveModel(),false){
            @Override public void setupAnim(YuleSinger e,float swing,float amount,float age,float yaw,float pitch){
                super.setupAnim(e,swing,amount,age,yaw,pitch);
                if(e.singing()){
                    float sway=Mth.sin(age*.22f+e.clothes());
                    head.xRot=-.13f+.07f*sway;head.zRot=.13f*sway;hat.copyFrom(head);
                    rightArm.xRot=-.73f+.12f*sway;leftArm.xRot=-.73f-.12f*sway;
                    rightSleeve.copyFrom(rightArm);leftSleeve.copyFrom(leftArm);
                }
            }
        },.32f);
    }
    private static net.minecraft.client.model.geom.ModelPart festiveModel(){
        var mesh=PlayerModel.createMesh(CubeDeformation.NONE,false);
        var head=mesh.getRoot().getChild("head");
        head.addOrReplaceChild("yule_cap",CubeListBuilder.create()
            .texOffs(64,0).addBox(-4.6f,-9.1f,-4.6f,9,2,9)
            .texOffs(64,16).addBox(-4,-11.7f,-4,8,3,8)
            .texOffs(64,33).addBox(-3,-13.7f,-3,5,2,5)
            .texOffs(64,46).addBox(-3.4f,-15.7f,-2.4f,3,2,3)
            .texOffs(64,55).addBox(-4,-17,-2,2,2,2),
            net.minecraft.client.model.geom.PartPose.ZERO);
        return LayerDefinition.create(mesh,128,64).bakeRoot();
    }
    @Override protected void scale(YuleSinger e,PoseStack pose,float partial){pose.scale(.68f,.68f,.68f);}
    @Override public ResourceLocation getTextureLocation(YuleSinger e){
        return ResourceLocation.fromNamespaceAndPath(Settlers.ID,"textures/entity/winter_visitor_"+Math.floorMod(e.clothes(),3)+".png");
    }
}
