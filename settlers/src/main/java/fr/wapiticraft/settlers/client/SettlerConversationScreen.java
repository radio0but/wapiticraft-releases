package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.SettlerConversation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Same portrait, warm panel and two-column choice layout as Musicians, with Settlers-only content. */
public final class SettlerConversationScreen extends Screen {
    private SettlerConversation.View view;
    private int x,y,w,h,buttonsY,textY;
    private int waiting;
    private boolean closeFromServer;

    private SettlerConversationScreen(SettlerConversation.View view) {
        super(key("title"));this.view=view;
    }

    public static void receive(SettlerConversation.View view) {
        var mc=Minecraft.getInstance();
        if(mc.screen instanceof SettlerConversationScreen screen && screen.view.session()==view.session()) {
            if(!view.active()) {
                screen.closeFromServer=true;
                screen.onClose();
                if(mc.player!=null) mc.player.displayClientMessage(view.reply(),true);
            } else if(view.revision()>=screen.view.revision()) {
                screen.view=view;
                screen.waiting=0;
                screen.rebuildWidgets();
            }
        } else if(view.active() && view.revision()==0 && mc.player!=null) {
            mc.setScreen(new SettlerConversationScreen(view));
        }
    }

    @Override protected void init() {
        w=Math.min(310,width-12);
        h=Math.min(225,height-12);
        x=(width-w)/2; y=(height-h)/2;
        int inset=w<265?10:19, gap=8, buttonW=(w-2*inset-gap)/2;
        int rows=(view.options().size()+2)/2;
        buttonsY=y+h-12-rows*22;
        textY=y+(h<170?52:71);
        for(int j=0;j<view.options().size();j++) {
            var option=view.options().get(j);
            button(option.label(),option.target(),j,inset,gap,buttonW);
        }
        button(key("leave"),SettlerConversation.LEAVE,view.options().size(),inset,gap,buttonW);
    }

    private void button(Component label,int target,int i,int inset,int gap,int buttonW) {
        int px=x+inset+i%2*(buttonW+gap), py=buttonsY+i/2*22;
        var b=Button.builder(label,btn->choose(target)).bounds(px,py,buttonW,20).build();
        if(font.width(label)>buttonW-10) b.setTooltip(Tooltip.create(label));
        b.active=waiting==0 || target==SettlerConversation.LEAVE;
        addRenderableWidget(b);
    }

    private void choose(int target) {
        if(target==SettlerConversation.LEAVE) { onClose(); return; }
        if(waiting!=0) return;
        waiting=24;
        PacketDistributor.sendToServer(new SettlerConversation.Request(view.session(),view.revision(),target));
        rebuildWidgets();
    }

    @Override public void tick() {
        if(waiting>0 && --waiting==0) rebuildWidgets();
    }

    @Override public void removed() {
        if(!closeFromServer && Minecraft.getInstance().getConnection()!=null)
            PacketDistributor.sendToServer(new SettlerConversation.Request(view.session(),view.revision(),SettlerConversation.LEAVE));
        super.removed();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics graphics,int mouseX,int mouseY,float partial) {}

    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float partial) {
        g.fill(x,y,x+w,y+h,0xf0202020);
        g.fill(x+1,y+1,x+w-1,y+h-1,0xf02f2a23);
        g.fill(x,y,x+w,y+2,0xff8a6842);
        int margin=w<265?10:19;
        var portrait=SettlerRenderer.portrait(view.look());
        g.blit(portrait,x+margin,y+17,32,32,8,8,8,8,64,64);
        g.blit(portrait,x+margin,y+17,32,32,40,8,8,8,64,64);
        int titleX=x+margin+41;
        g.drawString(font,font.plainSubstrByWidth(view.name(),w-2*margin-41),titleX,y+18,0xfff5d58a,false);
        g.drawString(font,key("resident"),titleX,y+32,0xffb8b8b8,false);
        g.fill(x+margin,textY-9,x+w-margin,textY-8,0xff584937);
        var lines=font.split(view.reply(),w-2*margin);
        int cap=Math.max(1,(buttonsY-textY-4)/10);
        for(int i=0;i<Math.min(lines.size(),cap);i++)
            g.drawString(font,lines.get(i),x+margin,textY+i*10,0xfff6f0e5,false);
        if(lines.size()>cap && mouseX>=x+margin && mouseX<=x+w-margin && mouseY>=textY && mouseY<buttonsY)
            g.renderTooltip(font,view.reply(),mouseX,mouseY);
        super.render(g,mouseX,mouseY,partial);
    }

    private static Component key(String name) { return Component.translatable(SettlerConversation.KEY+name); }
}
