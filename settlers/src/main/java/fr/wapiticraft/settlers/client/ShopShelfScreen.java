package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.ShopShelfMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

final class ShopShelfScreen extends AbstractContainerScreen<ShopShelfMenu> {
    ShopShelfScreen(ShopShelfMenu menu,Inventory inventory,Component title) {
        super(menu,inventory,title);
        imageWidth=176;
        imageHeight=142;
        inventoryLabelY=48;
    }

    @Override protected void renderBg(GuiGraphics gfx,float partial,int mouseX,int mouseY) {
        int x=leftPos,y=topPos;
        gfx.fill(x,y,x+imageWidth,y+imageHeight,0xff181818);
        gfx.fill(x+1,y+1,x+imageWidth-2,y+imageHeight-2,0xffffffff);
        gfx.fill(x+3,y+3,x+imageWidth-3,y+imageHeight-3,0xffc6c6c6);
        gfx.fill(x+3,y+imageHeight-3,x+imageWidth-2,y+imageHeight-1,0xff555555);
        gfx.fill(x+imageWidth-3,y+3,x+imageWidth-1,y+imageHeight-1,0xff555555);
        for (int column=0;column<ShopShelfMenu.STOCK_SLOTS;column++) {
            recess(gfx, x+ShopShelfMenu.STOCK_X-1+column*ShopShelfMenu.SLOT_STEP, y+ShopShelfMenu.STOCK_Y-1);
        }
        for (int row=0;row<3;row++)
            for (int column=0;column<9;column++) recess(gfx,x+7+column*18,y+59+row*18);
        for (int column=0;column<9;column++) recess(gfx,x+7+column*18,y+117);
    }

    private static void recess(GuiGraphics gfx,int x,int y) {
        gfx.fill(x,y,x+18,y+18,0xffffffff);
        gfx.fill(x,y,x+17,y+17,0xff373737);
        gfx.fill(x+1,y+1,x+17,y+17,0xff8b8b8b);
    }

    @Override public void render(GuiGraphics gfx,int mouseX,int mouseY,float partial) {
        super.render(gfx,mouseX,mouseY,partial);
        renderTooltip(gfx,mouseX,mouseY);
    }
}
