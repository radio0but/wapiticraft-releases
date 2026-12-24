package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.ShopMarker;
import fr.wapiticraft.settlers.ShopNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import static fr.wapiticraft.settlers.client.ShopScreen.key;

final class ShopConfirmScreen extends Screen {
    private final ShopNetwork.Selection draft;
    private int h,x,y,w;
    private Button lower,raise;

    ShopConfirmScreen(ShopNetwork.Selection draft,int height) {
        super(key("zone_title")); this.draft=draft; h=height;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        w=Math.min(width-10,270); x=(width-w)/2; y=Math.max(4,(height-156)/2); int half=(w-30)/2;
        lower=addRenderableWidget(Button.builder(net.minecraft.network.chat.Component.literal("−"),b -> change(-1))
            .bounds(x+12,y+47,24,19).build());
        raise=addRenderableWidget(Button.builder(net.minecraft.network.chat.Component.literal("+"),b -> change(1))
            .bounds(x+w-36,y+47,24,19).build());
        addRenderableWidget(Button.builder(key("confirm"),b -> {
            ShopPreview.send(ShopNetwork.CONFIRM,h);
            onClose();
        }).bounds(x+12,y+72, w-24,18).build());
        addRenderableWidget(Button.builder(key("preview"),b -> onClose()).bounds(x+12,y+98,half,18).build());
        addRenderableWidget(Button.builder(key("retry"),b -> {
            ShopPreview.send(ShopNetwork.RESTART,h);
            onClose();
        }).bounds(x+18+half,y+98,half,18).build());
        addRenderableWidget(Button.builder(key("undo"),b -> {
            ShopPreview.send(ShopNetwork.UNDO,h);
            onClose();
        }).bounds(x+12,y+121,w-24,18).build());
        buttons();
    }

    private void buttons() { lower.active=h>ShopMarker.MIN_HEIGHT; raise.active=h<ShopMarker.MAX_HEIGHT; }
    private void change(int delta) { h+=delta; ShopPreview.height(h); buttons(); }

    @Override public void renderBackground(GuiGraphics gfx,int mouseX,int mouseY,float partial) {
        renderTransparentBackground(gfx);
        ShopScreen.panel(gfx,x,y,w,146);
        gfx.drawCenteredString(font,title,width/2,y+8,0xfff3d5ad);
        int dx=Math.abs(draft.first().getX()-draft.second().getX())+1;
        int dz=Math.abs(draft.first().getZ()-draft.second().getZ())+1;
        gfx.drawCenteredString(font,net.minecraft.network.chat.Component.translatable(ShopNetwork.KEY+"size",dx,dz),width/2,y+21,0xffb4c997);
        if (!draft.status().isEmpty()) gfx.drawCenteredString(font,key(draft.status()),width/2,y+34,0xffff9970);
        gfx.drawCenteredString(font,net.minecraft.network.chat.Component.translatable(ShopNetwork.KEY+"height",h),width/2,y+53,0xfff3d5ad);
    }
}
