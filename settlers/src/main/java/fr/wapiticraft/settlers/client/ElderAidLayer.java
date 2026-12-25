package fr.wapiticraft.settlers.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.wapiticraft.settlers.Resident;
import fr.wapiticraft.settlers.Settlers;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Decorative aids keyed to the inherited posture severity; no inventory, collisions or path speed changes. */
final class ElderAidLayer extends RenderLayer<Resident, PlayerModel<Resident>> {
    private static final ResourceLocation CANE=ResourceLocation.fromNamespaceAndPath(Settlers.ID,"textures/entity/elder_cane.png");
    private static final ResourceLocation WALKER=ResourceLocation.fromNamespaceAndPath(Settlers.ID,"textures/entity/elder_walker.png");
    private final ModelPart cane,walker;
    ElderAidLayer(RenderLayerParent<Resident,PlayerModel<Resident>> parent){super(parent);cane=makeCane();walker=makeWalker();}
    static boolean visible(Resident r){
        return r.bentBackSeverity()>=2&&r.isAlive()&&!r.isInvisible()&&!r.isSleeping()&&!r.isPassenger()
            &&r.createSeatPosition()==null&&!r.isUsingItem()&&!r.swinging&&r.getMainHandItem().isEmpty()&&r.getOffhandItem().isEmpty()
            &&!r.isApplauding()&&!r.liftsYulePiece()&&!r.holdsYuleParcel()&&!r.yuleDancing()&&r.yuleGreeting()==0;
    }
    private static ModelPart makeCane(){
        var mesh=new MeshDefinition();
        mesh.getRoot().addOrReplaceChild("cane",CubeListBuilder.create()
            .texOffs(0,0).addBox(-6.1F,12.0F,-8.3F,.9F,11.3F,.9F)
            .texOffs(0,0).addBox(-6.2F,11.4F,-10.0F,1.1F,1.0F,3.0F)
            .texOffs(32,0).addBox(-6.25F,22.9F,-8.45F,1.2F,1.1F,1.2F),PartPose.ZERO);
        return LayerDefinition.create(mesh,64,64).bakeRoot();
    }
    private static ModelPart makeWalker(){
        var mesh=new MeshDefinition();var frame=CubeListBuilder.create();
        for(float x:new float[]{-6.5F,5.5F}){
            frame.texOffs(0,0).addBox(x,13,-11.5F,1,10.6F,1)
                .texOffs(0,0).addBox(x,13,-5.5F,1,10.6F,1)
                .texOffs(0,0).addBox(x,13,-11.5F,1,1,7)
                .texOffs(0,0).addBox(x,19,-11.5F,1,.8F,7)
                .texOffs(32,0).addBox(x-.15F,12.8F,-9.8F,1.3F,1.3F,4.0F);
            for(float z:new float[]{-11.5F,-5.5F})frame.texOffs(32,0).addBox(x-.2F,23,z-.2F,1.4F,1,1.4F);
        }
        frame.texOffs(0,0).addBox(-6.0F,14.0F,-11.5F,12,1,1)
            .texOffs(0,0).addBox(-6.0F,19.5F,-11.5F,12,.8F,.8F);
        mesh.getRoot().addOrReplaceChild("walker",frame,PartPose.ZERO);
        return LayerDefinition.create(mesh,64,64).bakeRoot();
    }
    @Override public void render(PoseStack pose,MultiBufferSource buffers,int light,Resident resident,float swing,float amount,float partial,float age,float yaw,float pitch){
        if(!visible(resident))return;
        boolean walkingFrame=resident.bentBackSeverity()==3;
        (walkingFrame?walker:cane).render(pose,buffers.getBuffer(RenderType.entityCutoutNoCull(walkingFrame?WALKER:CANE)),light,OverlayTexture.NO_OVERLAY);
    }
}
