package fr.wapiticraft.settlers.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import fr.wapiticraft.settlers.Settlers;
import fr.wapiticraft.settlers.ShopMarker;
import fr.wapiticraft.settlers.ShopNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid=Settlers.ID,value=Dist.CLIENT)
public final class ShopPreview {
    private static ShopNetwork.Selection selection;
    private static ClientLevel level;
    private static int height;
    private static long until;

    private ShopPreview() {}
    static void clear() { selection=null; level=null; }
    public static boolean active() {
        var current=Minecraft.getInstance().level;
        if (current!=level || (current!=null && current.getGameTime()>until)) clear();
        return selection!=null;
    }

    public static void receive(ShopNetwork.Selection update) {
        var mc=Minecraft.getInstance();
        if (!update.active() || mc.level==null) {
            clear();
            if (mc.screen instanceof ShopConfirmScreen) mc.setScreen(null);
            if (mc.player!=null && !update.status().isEmpty())
                mc.player.displayClientMessage(ShopScreen.key(update.status()),true);
            return;
        }
        boolean returning=active() && selection.count()==3 && update.count()==3
            && selection.sign().equals(update.sign()) && update.status().isEmpty();
        selection=update; level=mc.level; until=level.getGameTime()+6000;
        if (!returning) height=update.height();
        if (update.count()==3) mc.setScreen(new ShopConfirmScreen(update,height));
        else if (mc.screen instanceof ShopConfirmScreen) mc.setScreen(null);
    }

    static void send(int action,int value) {
        if (active()) PacketDistributor.sendToServer(new ShopNetwork.Update(selection.sign(),"","",action,value));
    }
    static void height(int value) { height=value; }

    @SubscribeEvent public static void keyboard(InputEvent.Key event) {
        // Escape in the review screen returns to the preview; in the world it
        // undoes one picked point. Only an empty draft is cancelled.
        var mc=Minecraft.getInstance();
        if (active() && (mc.screen==null || mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen)
                && event.getAction()==GLFW.GLFW_PRESS && event.getKey()==GLFW.GLFW_KEY_ESCAPE) {
            if (selection.count()>0) send(ShopNetwork.UNDO,height);
            else { send(ShopNetwork.CANCEL,0); clear(); }
            if (mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen) mc.setScreen(null);
        }
    }

    @SubscribeEvent public static void hints(RenderGuiEvent.Post event) {
        var mc=Minecraft.getInstance();
        if (!active() || mc.screen!=null || mc.options.hideGui) return;
        var gui=event.getGuiGraphics();
        int x=gui.guiWidth()/2, y=gui.guiHeight()-56;
        gui.drawCenteredString(mc.font,ShopScreen.key("hint."+selection.count()),x,y,0xffffdfa8);
        gui.drawCenteredString(mc.font,ShopScreen.key(selection.count()>0?"hint.undo":"hint.cancel"),x,y+12,0xffd0d0d0);
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES || !active()) return;
        var mc=Minecraft.getInstance();
        BlockPos hover=null;
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType()==HitResult.Type.BLOCK && hit.getDirection()==Direction.UP) {
            var floor=hit.getBlockPos();
            if (floor.above().closerThan(selection.sign(),selection.maxDistance()+0.01)
                    && level.getBlockState(floor).isFaceSturdy(level,floor,Direction.UP)
                    && level.getBlockState(floor.above()).getCollisionShape(level,floor.above()).isEmpty())
                hover=floor.above();
        }

        var camera=event.getCamera().getPosition();
        var poses=event.getPoseStack();
        var buffers=mc.renderBuffers().bufferSource();
        VertexConsumer lines=buffers.getBuffer(RenderType.lines());
        poses.pushPose();
        poses.translate(-camera.x,-camera.y,-camera.z);
        BlockPos a=selection.first(), b=selection.second(), entry=selection.entrance();
        if (a!=null && b==null && hover!=null && hover.getY()==a.getY()
                && Math.abs(a.getX()-hover.getX())<selection.maxSide() && Math.abs(a.getZ()-hover.getZ())<selection.maxSide())
            b=hover;
        if (a!=null && b!=null) {
            var box=new AABB(Math.min(a.getX(),b.getX())+.012,a.getY()+.012,Math.min(a.getZ(),b.getZ())+.012,
                Math.max(a.getX(),b.getX())+.988,a.getY()+height-.012,Math.max(a.getZ(),b.getZ())+.988);
            boolean error=!selection.status().isEmpty();
            LevelRenderer.renderLineBox(poses,lines,box,error ? 1f : .32f,error ? .33f : 1f,.36f,.92f);
        }
        if (a!=null) tile(poses,lines,a,.33f,1f,.35f);
        if (selection.second()!=null) tile(poses,lines,selection.second(),.33f,1f,.35f);
        if (hover!=null && selection.count()<3) {
            boolean entrance=selection.count()==2;
            tile(poses,lines,hover,entrance ? .26f : 1f,entrance ? .78f : .77f,entrance ? 1f : .25f);
        }
        if (entry!=null) tile(poses,lines,entry,.24f,.8f,1f);
        poses.popPose();
        buffers.endBatch(RenderType.lines());
    }

    private static void tile(PoseStack poses,VertexConsumer lines,BlockPos p,float r,float g,float b) {
        LevelRenderer.renderLineBox(poses,lines,new AABB(p.getX()+.05,p.getY()+.022,p.getZ()+.05,
            p.getX()+.95,p.getY()+.086,p.getZ()+.95),r,g,b,1f);
    }
}
