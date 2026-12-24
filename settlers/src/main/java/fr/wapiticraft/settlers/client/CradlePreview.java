package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.CradleReservationNetwork;
import fr.wapiticraft.settlers.Settlers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Local wireframe cradle and future foot extension, never a real placed block. */
@EventBusSubscriber(modid=Settlers.ID,value=Dist.CLIENT)
public final class CradlePreview {
    private static CradleReservationNetwork.Preview view;
    private static ClientLevel level;
    private static long expires;
    private CradlePreview(){}
    public static boolean active(){var mc=Minecraft.getInstance();if(mc.level!=level||(level!=null&&level.getGameTime()>expires)){view=null;level=null;}return view!=null;}
    public static void receive(CradleReservationNetwork.Preview p){var mc=Minecraft.getInstance();if(!p.active()||mc.level==null){view=null;level=null;return;}view=p;level=mc.level;expires=level.getGameTime()+6000;}
    @SubscribeEvent public static void key(InputEvent.Key e){
        if(!active()||e.getAction()!=GLFW.GLFW_PRESS)return;
        var mc=Minecraft.getInstance();
        if(mc.screen!=null&&!(mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen))return;
        int command=switch(e.getKey()){case GLFW.GLFW_KEY_R->CradleReservationNetwork.ROTATE;case GLFW.GLFW_KEY_ESCAPE->CradleReservationNetwork.CANCEL;case GLFW.GLFW_KEY_DELETE->CradleReservationNetwork.CLEAR;default->-1;};
        if(command<0)return;PacketDistributor.sendToServer(new CradleReservationNetwork.Action(command));
        if(command!=CradleReservationNetwork.ROTATE){view=null;level=null;if(mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen)mc.setScreen(null);}
    }
    @SubscribeEvent public static void hints(RenderGuiEvent.Post e){
        var mc=Minecraft.getInstance();if(!active()||mc.screen!=null||mc.options.hideGui)return;
        var g=e.getGuiGraphics();int x=g.guiWidth()/2,y=g.guiHeight()-58;
        g.drawCenteredString(mc.font,Component.translatable(CradleReservationNetwork.KEY+"preview"),x,y,0xffffe9ae);
        g.drawCenteredString(mc.font,Component.translatable(CradleReservationNetwork.KEY+"controls"),x,y+13,0xffe0e0e0);
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES||!active())return;
        var mc=Minecraft.getInstance();if(!(mc.hitResult instanceof BlockHitResult hit)||hit.getDirection()!=Direction.UP)return;
        BlockPos p=hit.getBlockPos().above(),foot=p.relative(view.facing().getOpposite());
        if(p.getY()!=view.first().getY()||Math.min(p.distSqr(view.first()),p.distSqr(view.second()))>10)return;
        boolean clear=level.getBlockState(p).isAir()&&level.getBlockState(p.above()).isAir()&&level.getBlockState(foot).isAir()&&level.getBlockState(foot.above()).isAir();
        var poses=e.getPoseStack();var camera=e.getCamera().getPosition();var buffers=mc.renderBuffers().bufferSource();var lines=buffers.getBuffer(RenderType.lines());
        float r=clear?.35F:1F,g=clear?1F:.23F,b=.4F;poses.pushPose();poses.translate(-camera.x,-camera.y,-camera.z);
        // Cradle's base and rail silhouette plus footprint of the future adolescent bed.
        LevelRenderer.renderLineBox(poses,lines,new AABB(p.getX()+.06,p.getY()+.05,p.getZ()+.06,p.getX()+.94,p.getY()+.66,p.getZ()+.94),r,g,b,.9F);
        LevelRenderer.renderLineBox(poses,lines,new AABB(p.getX()+.06,p.getY()+.05,p.getZ()+.06,p.getX()+.94,p.getY()+.14,p.getZ()+.94),r,g,b,.9F);
        LevelRenderer.renderLineBox(poses,lines,new AABB(foot.getX()+.06,foot.getY()+.02,foot.getZ()+.06,foot.getX()+.94,foot.getY()+.08,foot.getZ()+.94),.33F,.8F,1F,.9F);
        poses.popPose();buffers.endBatch(RenderType.lines());
    }
}
