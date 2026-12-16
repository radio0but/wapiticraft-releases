package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.ProducerDeskNetwork;
import fr.wapiticraft.musicians.ProducerDeskNetwork.View;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class ProducerDeskScreen extends Screen {
    private static final String KEY=ProducerDeskNetwork.KEY;
    private View view;
    private int top,left,first,selected=-1;
    private String band="";
    private String bandName="";
    private String draft="",draftName="";
    private String setlist="",setlistName="";
    private boolean pickingSetlist;
    private EditBox name,genre;
    private ProducerDeskScreen(View view){super(Component.translatable(KEY+"title"));this.view=view;}
    public static void receive(View view){
        var mc=Minecraft.getInstance();
        if(mc.screen instanceof ProducerDeskScreen current&&current.view.desk().equals(view.desk())){
            if(current.view.page()!=view.page()){current.selected=-1;current.first=0;}
            current.view=view;current.rebuildWidgets();
        } else if(view.page()==0) mc.setScreen(new ProducerDeskScreen(view));
    }
    private void send(int page,int verb,String selected,String title,String genre){
        PacketDistributor.sendToServer(new ProducerDeskNetwork.Action(view.desk(),page,verb,selected,title,genre));
    }
    private void button(String key,int x,int y,int w,Runnable code){
        addRenderableWidget(Button.builder(Component.translatable(KEY+key),b->code.run()).bounds(left+x,top+y,w,18).build());
    }
    @Override protected void init(){
        left=(width-274)/2;top=(height-192)/2;
        button("bands",8,26,83,()->send(0,0,"","",""));
        button("library",95,26,83,()->{pickingSetlist=false;send(1,0,"","","");});
        button("albums",182,26,83,()->send(2,0,"","",""));
        button("prev",8,121,24,()->{first=Math.max(0,first-5);rebuildWidgets();});
        button("next",36,121,24,()->{first=Math.min(Math.max(0,view.rows().size()-5),first+5);rebuildWidgets();});
        if(view.page()==0||view.page()==2){
            name=addRenderableWidget(new EditBox(font,left+8,top+150,view.page()==0?116:176,18,Component.translatable(KEY+"name")));
            name.setMaxLength(view.page()==0?48:80);name.setHint(Component.translatable(KEY+"name"));
            if(view.page()==0){
                genre=addRenderableWidget(new EditBox(font,left+129,top+150,57,18,Component.translatable(KEY+"genre")));
                genre.setMaxLength(32);genre.setHint(Component.translatable(KEY+"genre"));
            }
            button("create",191,150,74,()->send(view.page(),1,band,name.getValue(),view.page()==0?genre.getValue():""));
            if(view.page()==0){
                button("roster",181,121,84,()->{if(!band.isEmpty())send(4,0,"",band,"");});
                button("setlists",85,121,92,()->{if(!band.isEmpty()){setlist="";send(5,0,band,"","");}});
            }
            if(view.page()==2)button("edit",188,121,77,()->{if(!draft.isEmpty())send(3,0,"",draft,"");});
        } else if(view.page()==1) {
            if(pickingSetlist&&!setlist.isEmpty()){
                button("add_main",65,121,102,()->setlistTrack(8));
                button("add_encore",173,121,92,()->setlistTrack(9));
            }
            if(!pickingSetlist&&!draft.isEmpty())button("add",66,121,105,()->{if(validSelection())send(1,3,view.rows().get(selected).id(),draft,"");});
            if(view.operator())button("preview",176,pickingSetlist?148:121,89,()->{
                if(validSelection())send(1,2,view.rows().get(selected).id(),"","");
            });
        } else if(view.page()==4) {
            button("guitar",64,121,48,()->role(1));
            button("vocals",115,121,48,()->role(2));
            button("piano",166,121,48,()->role(3));
            button("drums",217,121,48,()->role(4));
            button("remove",177,150,88,()->role(5));
        } else if(view.page()==5){
            name=addRenderableWidget(new EditBox(font,left+8,top+150,176,18,Component.translatable(KEY+"name")));
            name.setMaxLength(64);name.setHint(Component.translatable(KEY+"name"));
            button("create",191,150,74,()->send(5,1,band,name.getValue(),""));
            button("edit",188,121,77,()->{if(!setlist.isEmpty())send(6,0,"",setlist,"");});
        } else if(view.page()==6){
            button("remove",63,121,76,()->setlistTrack(4));
            button("up",143,121,59,()->setlistTrack(5));
            button("down",206,121,59,()->setlistTrack(6));
            button("library",8,148,105,()->{pickingSetlist=true;send(1,0,"","","");});
            button("setlists",164,148,101,()->send(5,0,band,"",""));
        } else {
            button("remove",63,121,76,()->editTrack(4));
            button("up",143,121,59,()->editTrack(5));
            button("down",206,121,59,()->editTrack(6));
            button("library",8,148,105,()->send(1,0,"","",""));
            if(view.operator())button("publish",168,148,97,()->send(3,7,"",draft,""));
        }
    }
    private void setlistTrack(int verb){
        if(validSelection())send(verb>=8?1:6,verb,view.rows().get(selected).id(),setlist,"");
    }
    private void role(int verb){if(validSelection())send(4,verb,view.rows().get(selected).id(),band,"");}
    private boolean validSelection(){return selected>=0&&selected<view.rows().size();}
    private void editTrack(int verb){if(validSelection())send(3,verb,view.rows().get(selected).id(),draft,"");}
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        super.render(g,mx,my,partial);
        g.drawString(font,title,left+10,top+9,0xffedca,false);
        String desc=view.page()==6?setlistName:view.page()==4?Component.translatable(KEY+"for_band",bandName).getString():view.page()==3?draftName:view.page()==2&&!bandName.isEmpty()
            ?Component.translatable(KEY+"for_band",bandName).getString()
            :Component.translatable(KEY+"help"+view.page()).getString();
        g.drawString(font,font.plainSubstrByWidth(desc,252),left+9,top+48,0xd6c3ad,false);
        if(view.page()==4&&view.notice().getString().isEmpty())
            g.drawString(font,font.plainSubstrByWidth(Component.translatable(KEY+"role_legend").getString(),251),
                left+8,top+175,0xe5b56a,false);
        if(!view.notice().getString().isEmpty()){
            g.drawString(font,font.plainSubstrByWidth(view.notice().getString(),252),left+8,top+174,0xe5b56a,false);
        }
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial) {
        g.fill(0,0,width,height,0x90000000);
        g.fill(left-1,top-1,left+275,top+193,0xffc68a4d);
        g.fill(left,top,left+274,top+192,0xff473025);
        g.fill(left+5,top+5,left+269,top+22,0xff281e19);
        for(int i=0;i<5;i++){
            int idx=first+i,y=top+59+i*12;
            g.fill(left+8,y,left+265,y+11,idx==selected?0xff815b33:0xff322720);
            if(idx>=view.rows().size())continue;
            var row=view.rows().get(idx);
            int nameWidth=view.page()==4?108:150;
            int detailStart=view.page()==4?124:170;
            String detail=row.detail().replace("#unloaded",Component.translatable(KEY+"unloaded").getString());
            if(view.page()==4)for(String role:new String[]{"GUITAR","SINGING","PIANO","DRUMS"})
                detail=detail.replace(role,Component.translatable(KEY+role.toLowerCase(java.util.Locale.ROOT)).getString());
            g.drawString(font,font.plainSubstrByWidth(row.name(),nameWidth),left+12,y+2,0xffe2bd,false);
            g.drawString(font,font.plainSubstrByWidth(detail,260-detailStart),left+detailStart,y+2,0xd0b895,false);
        }
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(button==0&&x>=left+8&&x<left+265&&y>=top+59&&y<top+119){
            int idx=first+(int)(y-top-59)/12;
            if(idx<view.rows().size()){
                selected=idx;
                if(view.page()==0){band=view.rows().get(idx).id();bandName=view.rows().get(idx).name();}
                if(view.page()==5){setlist=view.rows().get(idx).id();setlistName=view.rows().get(idx).name();}
                if(view.page()==2){draft=view.rows().get(idx).id();draftName=view.rows().get(idx).name();}
            }
            return true;
        }
        return super.mouseClicked(x,y,button);
    }
    @Override public boolean isPauseScreen(){return false;}
}
