package fr.wapiticraft.settlers.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import fr.wapiticraft.settlers.Resident;
import fr.wapiticraft.settlers.Settlers;
import fr.wapiticraft.settlers.domain.ResidentProfile.Look;
import fr.wapiticraft.settlers.domain.ResidentSkin;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/** Paint an individual's skin once per descriptor, not once per frame or per entity update. */
public final class SettlerRenderer extends HumanoidMobRenderer<Resident, PlayerModel<Resident>> {
    private static final ResourceLocation NEUTRAL_TEXTURE=ResourceLocation.fromNamespaceAndPath(Settlers.ID,
        "textures/entity/settler_neutral.png");
    private record Cached(ResourceLocation id,long seen) {}
    private static final LinkedHashMap<Integer,Cached> skins=new LinkedHashMap<>(128,.75f,true);
    private final PlayerModel<Resident> wide,slim;

    public SettlerRenderer(EntityRendererProvider.Context context) {
        super(context,new SettlerModel(context.bakeLayer(ModelLayers.PLAYER),false),.46F);
        wide=model;
        slim=new SettlerModel(context.bakeLayer(ModelLayers.PLAYER_SLIM),true);
        addLayer(new net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer<>(this,
            new net.minecraft.client.model.HumanoidModel<Resident>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
            new net.minecraft.client.model.HumanoidModel<Resident>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),context.getModelManager()));
        addLayer(new ElderAidLayer(this));
    }

    @Override public void render(Resident resident,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light) {
        var old=model;
        model=resident.lookCode()>=0 && ((resident.lookCode()>>>12)&1)==1 ? slim : wide;
        try {
            pose.pushPose();
            var chair=resident.createSeatPosition();
            if(chair!=null){
                // The cushion is 8/16 high; the seated thigh underside is ~0.62 above the model origin.
                // Correct the visual origin, not Create's collision, passenger, or ticket mechanics.
                double renderY=net.minecraft.util.Mth.lerp(partial,resident.yOld,resident.getY());
                pose.translate(0,resident.seatVisualOriginY(chair)-renderY,0);
            }
            try {super.render(resident,yaw,partial,pose,buffers,light);}
            finally {pose.popPose();}
            if(!Minecraft.getInstance().options.hideGui && resident==Minecraft.getInstance().crosshairPickEntity
                    && !resident.isInvisible() && this.entityRenderDispatcher.distanceToSqr(resident)<=64) {
                pose.pushPose();
                pose.translate(0,resident.getBbHeight()+.93+(resident.isPassenger()?.28:0),0);
                pose.mulPose(entityRenderDispatcher.cameraOrientation());
                pose.scale(.023F,-.023F,.023F);
                gauge("health",Math.round(resident.getHealth()),Math.round(resident.getMaxHealth()),0xfff9928b,-22,pose,buffers);
                gauge("food",resident.foodPoints(),20,0xfff4ca7d,-11,pose,buffers);
                gauge("interest",resident.interestPoints(),100,0xff80e4c2,0,pose,buffers);
                pose.popPose();
            }
        }
        finally { model=old; }
    }

    private void gauge(String key,int amount,int max,int color,int y,PoseStack pose,MultiBufferSource buffers){
        var font=getFont();
        int filled=Math.clamp(Math.round(amount*10f/Math.max(1,max)),0,10);
        var row=net.minecraft.network.chat.Component.translatable("settlers.gauge."+key).withStyle(net.minecraft.ChatFormatting.WHITE)
            .append(" ").append(net.minecraft.network.chat.Component.literal("|".repeat(filled))
                .withStyle(s->s.withColor(color&0xffffff)))
            .append(net.minecraft.network.chat.Component.literal("|".repeat(10-filled)).withStyle(net.minecraft.ChatFormatting.DARK_GRAY))
            .append(" "+amount+"/"+max);
        font.drawInBatch(row,-font.width(row)/2f,y,0xffffffff,true,pose.last().pose(),buffers,
            net.minecraft.client.gui.Font.DisplayMode.NORMAL,0,net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
    }

    @Override protected boolean shouldShowName(Resident resident) {
        return super.shouldShowName(resident) || (Minecraft.renderNames() && resident==this.entityRenderDispatcher.crosshairPickEntity
            && !resident.isInvisible() && this.entityRenderDispatcher.distanceToSqr(resident)<=64.0D);
    }

    @Override protected void scale(Resident resident,PoseStack pose,float partial) {
        var stage=resident.lifeStage();
        // Vanilla's young model already scales children; do not shrink that model twice.
        if(stage==fr.wapiticraft.settlers.domain.ResidentAge.Stage.TEEN
                ||stage==fr.wapiticraft.settlers.domain.ResidentAge.Stage.ELDER)
            pose.scale(stage.scale(),stage.scale(),stage.scale());
        super.scale(resident,pose,partial);
    }

    @Override public ResourceLocation getTextureLocation(Resident resident) {
        return portrait(resident.lookCode());
    }

    static ResourceLocation portrait(int code) {
        if(code<0) return NEUTRAL_TEXTURE;
        long now=Util.getMillis();
        var cached=skins.get(code);
        if(cached!=null) {
            if(now-cached.seen()>450) skins.put(code,new Cached(cached.id(),now));
            return cached.id();
        }
        var manager=Minecraft.getInstance().getTextureManager();
        if(skins.size()>=256) {
            var it=skins.entrySet().iterator();
            while(it.hasNext() && skins.size()>=224) {
                Map.Entry<Integer,Cached> entry=it.next();
                if(now-entry.getValue().seen()<2000) break;
                manager.release(entry.getValue().id());
                it.remove();
            }
        }
        var image=new NativeImage(64,64,false);
        int[] pixels=ResidentSkin.pixels(Look.unpack(code));
        for(int y=0;y<64;y++) for(int x=0;x<64;x++) {
            int p=pixels[y*64+x];
            image.setPixelRGBA(x,y,(p&0xff00ff00)|((p&255)<<16)|((p>>>16)&255));
        }
        var id=ResourceLocation.fromNamespaceAndPath(Settlers.ID,"dynamic/settler/"+Integer.toUnsignedString(code,16));
        manager.register(id,new DynamicTexture(image));
        skins.put(code,new Cached(id,now));
        return id;
    }
}
