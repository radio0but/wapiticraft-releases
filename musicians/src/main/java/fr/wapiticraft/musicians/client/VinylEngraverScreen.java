package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.VinylEngraverNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class VinylEngraverScreen extends Screen {
    private VinylEngraverNetwork.View view;
    private int x,y;
    private VinylEngraverScreen(VinylEngraverNetwork.View view){super(k("title"));this.view=view;}
    private static Component k(String s,Object...args){return Component.translatable(VinylEngraverNetwork.KEY+s,args);}
    public static void show(VinylEngraverNetwork.View view){
        var mc=Minecraft.getInstance();
        if(mc.screen instanceof VinylEngraverScreen current&&current.view.pos().equals(view.pos())){
            current.view=view;current.rebuildWidgets();
        }else mc.setScreen(new VinylEngraverScreen(view));
    }
    private void go(int page,VinylEngraverNetwork.Release r){
        PacketDistributor.sendToServer(new VinylEngraverNetwork.Action(view.pos(),page,r==null?null:r.id(),r==null?0:r.edition()));
    }
    @Override protected void init(){
        x=(width-272)/2;y=(height-208)/2;
        for(int i=0;i<view.rows().size();i++){
            var release=view.rows().get(i);
            String text=release.title()+" • "+release.artist()+" (v"+release.edition()+")";
            addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(text,243)),b->go(view.page(),release))
                .bounds(x+9,y+52+i*17,254,16).build()).active=view.canEdit();
        }
        addRenderableWidget(Button.builder(Component.literal("<"),b->go(view.page()-1,null)).bounds(x+9,y+158,26,16).build()).active=view.page()>0;
        addRenderableWidget(Button.builder(Component.literal(">"),b->go(view.page()+1,null)).bounds(x+41,y+158,26,16).build()).active=view.page()+1<view.pages();
        addRenderableWidget(Button.builder(k("refresh"),b->go(view.page(),null)).bounds(x+169,y+158,94,16).build());
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial){
        super.renderBackground(g,mx,my,partial);
        g.fill(x,y,x+272,y+208,0xff302720);
        g.fill(x,y,x+272,y+2,0xffc69663);
        g.drawString(font,title,x+9,y+8,0xfff9d29c,false);
        g.drawString(font,font.plainSubstrByWidth((view.version()==0?k("choose"):k("edition",view.current(),view.version())).getString(),250),
            x+9,y+23,0xffe5cfb2,false);
        g.drawString(font,k("meter",view.input(),view.output(),view.rpm()),x+9,y+38,0xffe5cfb2,false);
        g.fill(x+9,y+177,x+263,y+182,0xff544438);
        g.fill(x+9,y+177,x+9+254*view.progress()/100,y+182,0xffd3a86d);
        g.drawString(font,k("help"),x+9,y+190,0xffefdabc,false);
        if(view.rows().isEmpty())g.drawString(font,k("empty"),x+9,y+70,0xffdeb381,false);
    }
    @Override public boolean isPauseScreen(){return false;}
}
