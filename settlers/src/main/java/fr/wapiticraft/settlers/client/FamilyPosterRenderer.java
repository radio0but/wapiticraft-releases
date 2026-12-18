package fr.wapiticraft.settlers.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import fr.wapiticraft.settlers.FamilyPosterBlock;
import fr.wapiticraft.settlers.FamilyPosterData;
import java.util.*;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;

final class FamilyPosterRenderer implements BlockEntityRenderer<FamilyPosterBlock.Data> {
    private final Font font;
    private final Map<FamilyPosterData,List<FamilyPosterData.Position>> cache=new WeakHashMap<>();
    FamilyPosterRenderer(BlockEntityRendererProvider.Context ctx){font=ctx.getFont();}
    @Override public boolean shouldRenderOffScreen(FamilyPosterBlock.Data data){return true;}
    @Override public int getViewDistance(){return 32;}
    @Override public void render(FamilyPosterBlock.Data frame,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var art=frame.poster();
        if(art.cards().isEmpty())return;
        var block=(FamilyPosterBlock)frame.getBlockState().getBlock();
        pose.pushPose();
        pose.translate(.5,.5,.5);
        pose.mulPose(Axis.YP.rotationDegrees(-FamilyPosterBlock.facing(frame.getBlockState()).toYRot()));
        pose.translate(0,0,-.365);
        if(block.photo()){
            var c=art.cards().getFirst();
            if(art.cards().size()==1){
                portrait(c.face(),pose,buffers,-.37f,-.24f,.74f,light);
                label(Component.literal(c.first()),pose,buffers,0,-.43f,.72f,.017f,0xff4c321e,light);
            }else{
                var image=buffers.getBuffer(RenderType.entityCutoutNoCull(YulePortraitArt.texture(art)));
                float x=block.wide()?-.375f:-.365f,right=block.wide()?1.375f:.365f;
                float h=block.wide()?.375f:.168f;
                int photoLight=net.minecraft.client.renderer.LightTexture.pack(
                    Math.max(12,net.minecraft.client.renderer.LightTexture.block(light)),
                    net.minecraft.client.renderer.LightTexture.sky(light));
                vertex(image,pose.last(),x,-h,.004f,0,1,photoLight);
                vertex(image,pose.last(),right,-h,.004f,1,1,photoLight);
                vertex(image,pose.last(),right,h,.004f,1,0,photoLight);
                vertex(image,pose.last(),x,h,.004f,0,0,photoLight);
            }
        }else{
            // The controller is the lower-left corner; the image spans the four-by-four frame.
            pose.translate(1.5,1.5,0);
            var cards=cache.computeIfAbsent(art,FamilyPosterData::layout);
            var root=art.cards().getFirst();
            var family=root.spouse().isBlank()?Component.literal(root.first()):CivicScreen.k("story_and",root.first(),root.spouse());
            label(CivicScreen.k("poster_item",family),pose,buffers,0,1.73f,3.6f,.039f,0xff482810,light);
            for(var edge:art.links()){
                var a=cards.get(edge.parent());var b=cards.get(edge.child());
                float aX=fx(a.x()),bX=fx(b.x())+(edge.incoming()==1?-.25f:edge.incoming()==2?.25f:0)*b.width()*3.65f;
                float aY=fy(a.y()+a.height()/2),bY=fy(b.y()-b.height()/2);
                if(aY>bY){
                    float mid=(aY+bY)/2;
                    stroke(pose,buffers,aX,aY,aX,mid,light);
                    stroke(pose,buffers,aX,mid,bX,mid,light);
                    stroke(pose,buffers,bX,mid,bX,bY,light);
                }
            }
            for(int i=0;i<cards.size();i++){
                var p=cards.get(i);var c=art.cards().get(i);var x=fx(p.x());var y=fy(p.y());
                var width=p.width()*3.7f;var hi=p.height()*3.5f;
                stroke(pose,buffers,x-width/2,y+hi/2,x+width/2,y+hi/2,light);
                stroke(pose,buffers,x-width/2,y-hi/2,x+width/2,y-hi/2,light);
                stroke(pose,buffers,x-width/2,y-hi/2,x-width/2,y+hi/2,light);
                stroke(pose,buffers,x+width/2,y-hi/2,x+width/2,y+hi/2,light);
                if(c.spouse().isBlank())member(c.first(),c.face(),c.firstAlive(),pose,buffers,x,y,width,hi,light);
                else {
                    stroke(pose,buffers,x,y-hi/2,x,y+hi/2,light);
                    member(c.first(),c.face(),c.firstAlive(),pose,buffers,x-width/4,y,width/2,hi,light);
                    member(c.spouse(),c.spouseFace(),c.spouseAlive(),pose,buffers,x+width/4,y,width/2,hi,light);
                }
            }
            if(art.more())label(CivicScreen.k("poster_more"),pose,buffers,0,-1.80f,3.6f,.023f,0xff5b3d28,light);
        }
        pose.popPose();
    }
    private static float fx(float x){return (x-.5f)*3.7f;}
    private static float fy(float y){return 1.60f-y*3.45f;}
    private void member(String who,int face,boolean alive,PoseStack p,MultiBufferSource b,float x,float y,float w,float h,int l){
        float size=face>=0?Math.min(h*.48f,w*.55f):0;
        if(size>.04f)portrait(face,p,b,x-size/2,y-h*.06f,size,l);
        label(Component.literal(who),p,b,x,y-(size>0?.24f:.10f)*h,w*.94f,Math.min(.030f,h*.18f),alive?0xff3c2618:0xff786047,l);
    }
    private void label(Component t,PoseStack p,MultiBufferSource b,float x,float y,float max,float size,int color,int light){
        float s=Math.min(size,max/Math.max(1,font.width(t)));
        p.pushPose();p.translate(x,y,.001);p.scale(s,-s,s);
        font.drawInBatch(t,-font.width(t)/2f,0,color,false,p.last().pose(),b,Font.DisplayMode.POLYGON_OFFSET,0,light);
        p.popPose();
    }
    private void stroke(PoseStack p,MultiBufferSource b,float x,float y,float xx,float yy,int light){
        if(Math.abs(x-xx)+Math.abs(y-yy)<.007f)return;
        p.pushPose();p.translate(Math.min(x,xx),Math.max(y,yy),.0005);
        if(y==yy){
            var dash="─";p.scale(Math.abs(xx-x)/font.width(dash),-.006f,1);
            font.drawInBatch(dash,0,-4,0xff8b5936,false,p.last().pose(),b,Font.DisplayMode.POLYGON_OFFSET,0,light);
        }else{
            var bar="│";p.scale(.006f,-Math.abs(yy-y)/8,1);
            font.drawInBatch(bar,-font.width(bar)*.5f,0,0xff8b5936,false,p.last().pose(),b,Font.DisplayMode.POLYGON_OFFSET,0,light);
        }
        p.popPose();
    }
    private void portrait(int code,PoseStack pose,MultiBufferSource buffers,float x,float y,float size,int light){
        if(code<0)return;
        var tex=SettlerRenderer.portrait(code);
        var layer=buffers.getBuffer(RenderType.entityCutoutNoCull(tex));
        square(layer,pose.last(),x,y,size,.002f,8,light);
        square(layer,pose.last(),x,y,size,.003f,40,light);
    }
    private static void square(VertexConsumer v,PoseStack.Pose p,float x,float y,float s,float z,int u,int light){
        float min=u/64f,max=(u+8)/64f;
        vertex(v,p,x,y,z,min,.25f,light);
        vertex(v,p,x+s,y,z,max,.25f,light);
        vertex(v,p,x+s,y+s,z,max,.125f,light);
        vertex(v,p,x,y+s,z,min,.125f,light);
    }
    private static void vertex(VertexConsumer v,PoseStack.Pose p,float x,float y,float z,float u,float t,int light){
        v.addVertex(p,x,y,z).setColor(255,255,255,255).setUv(u,t).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p,0,0,1);
    }
}
