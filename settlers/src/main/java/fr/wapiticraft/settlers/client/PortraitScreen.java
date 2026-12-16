package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.CivicNetwork;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

final class PortraitScreen extends Screen {
    private final CivicScreen back;
    private final CivicNetwork.Portrait data;
    private final List<Line> lines=new ArrayList<>();
    private int x,y,w,h,offset,page;
    private boolean details;
    private record Line(FormattedCharSequence text,int color){}
    private static final int TITLE=0xffefc285,TEXT=0xfff0e5d4,MUTED=0xffcbb7a6;

    PortraitScreen(CivicScreen back,CivicNetwork.Portrait data){super(k("life_portrait"));this.back=back;this.data=data;}
    private static Component k(String name,Object...args){return CivicScreen.k(name,args);}
    private static Component day(long at){return at<0?k("unknown"):k("day",at+1);}
    private void line(Component t,int color){
        font.split(t,w-32).forEach(s->lines.add(new Line(s,color)));
    }
    private void gap(){lines.add(new Line(FormattedCharSequence.EMPTY,TEXT));}
    private void group(String key,java.util.stream.Stream<CivicNetwork.Memory> found,boolean dated,boolean counted){
        var rows=found.toList();if(rows.isEmpty())return;
        gap();line(k(key),TITLE);
        for(var entry:rows){
            Component name=PortraitNarrative.name(entry);
            if(counted&&entry.count()>1)name=k("memory_count",name,entry.count());
            if(dated&&entry.day()>=0)name=k("memory_day",day(entry.day()),name);
            line(Component.literal("• ").append(name),TEXT);
        }
    }
    private java.util.stream.Stream<CivicNetwork.Memory> kind(String k){
        return data.memories().stream().filter(e->e.kind().equals(k));
    }
    @Override protected void init(){
        w=Math.min(380,width-12);h=Math.min(310,height-10);x=(width-w)/2;y=(height-h)/2;
        page=Math.max(1,(h-95)/12);lines.clear();
        if(data.archived()&&!details){
            boolean first=true;
            for(var paragraph:PortraitNarrative.prose(data)){
                if(!first)gap();
                line(paragraph,TEXT);
                first=false;
            }
        }else details();
        if(data.archived()){
            addRenderableWidget(Button.builder(k(details?"portrait_story":"portrait_facts"),b->{
                details=!details;offset=0;clearWidgets();init();
            }).bounds(x+117,y+h-23,80,18).build());
        }
        addRenderableWidget(Button.builder(k("back_to_tree"),b->onClose()).bounds(x+9,y+h-23,105,18).build());
        addRenderableWidget(Button.builder(Component.literal("▲"),b->scroll(-page)).bounds(x+w-62,y+h-23,24,18).build());
        addRenderableWidget(Button.builder(Component.literal("▼"),b->scroll(page)).bounds(x+w-34,y+h-23,24,18).build());
        scroll(0);
    }
    private void details(){
        var r=data.person();
        line(k("born",day(r.birth()),k("died",day(r.death()),CivicScreen.deathCause(r.cause()))),MUTED);
        if(r.age()>=0)line(k("age_at_death",r.age()),MUTED);
        if(!data.archived()){
            gap();line(k("portrait_legacy"),MUTED);
        }else{
            if(data.since()>=0)line(k("portrait_since",day(data.since())),MUTED);
            if(!data.love().isBlank()){
                gap();line(k("first_love",data.love(),day(data.loveDay())),TITLE);
            }
            if(!data.artists().isEmpty()){
                gap();line(k("favorite_artists"),TITLE);
                line(Component.literal(String.join(" • ",data.artists())),TEXT);
            }
            group("memory_shops",kind("SHOP").sorted(Comparator.comparingInt(CivicNetwork.Memory::count).reversed()),true,true);
            group("memory_objects",kind("OBJECT"),true,true);
            group("memory_shows",kind("SHOW").sorted(Comparator.comparingLong(CivicNetwork.Memory::day)),true,false);
            group("memory_family",kind("FAMILY").map(e->new CivicNetwork.Memory(e.kind(),
                k("family_"+e.translation(),e.name()).getString(),"",e.day(),e.count())).sorted(Comparator.comparingLong(CivicNetwork.Memory::day)),true,false);
            group("memory_losses",kind("LOSS").sorted(Comparator.comparingLong(CivicNetwork.Memory::day)),true,false);
            group("memory_mourning",kind("MOURN"),true,false);
            if(data.memories().isEmpty()&&data.love().isBlank()&&data.artists().isEmpty()){gap();line(k("portrait_empty"),MUTED);}
        }
    }
    private void scroll(int amount){offset=Math.clamp(offset+amount,0,Math.max(0,lines.size()-page));}
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){scroll(dy>0?-3:3);return true;}
    @Override public void onClose(){if(minecraft!=null)minecraft.setScreen(back);}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float time){
        super.renderBackground(g,mx,my,time);
        g.fill(x,y,x+w,y+h,0xff241d19);g.fill(x,y,x+w,y+2,0xffbd8e60);
        int textX=x+13;
        if(data.look()>=0){
            var skin=SettlerRenderer.portrait(data.look());g.fill(x+10,y+10,x+49,y+49,0xff73573d);
            g.blit(skin,x+13,y+13,32,32,8,8,8,8,64,64);
            g.blit(skin,x+13,y+13,32,32,40,8,8,8,64,64);textX=x+57;
        }
        g.drawString(font,k("life_portrait"),textX,y+13,TITLE,false);
        g.drawString(font,font.plainSubstrByWidth(data.person().name(),x+w-10-textX),textX,y+29,TEXT,false);
        g.fill(x+8,y+55,x+w-8,y+h-32,0xff302721);
        for(int i=offset;i<Math.min(lines.size(),offset+page);i++){
            var row=lines.get(i);g.drawString(font,row.text(),x+14,y+60+(i-offset)*12,row.color(),false);
        }
    }
}
