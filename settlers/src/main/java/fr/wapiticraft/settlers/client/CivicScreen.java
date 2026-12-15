package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.CivicNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class CivicScreen extends Screen {
    private final CivicNetwork.View data;
    private int x,y,w,h,selected=-1;
    private EditBox duration;
    private CivicScreen(CivicNetwork.View data){super(k("title"));this.data=data;}
    static Component k(String s,Object...args){return Component.translatable(CivicNetwork.T+s,args);}
    public static void show(CivicNetwork.View data){Minecraft.getInstance().setScreen(new CivicScreen(data));}
    private void send(int action,int arg){PacketDistributor.sendToServer(new CivicNetwork.Request(data.pos(),data.nonce(),action,arg));}
    private Button button(int xx,int yy,int ww,String label,Button.OnPress act){
        return addRenderableWidget(Button.builder(k(label),act).bounds(xx,yy,ww,18).build());
    }
    @Override protected void init(){
        w=Math.min(width-12,400);h=Math.min(248,height-10);
        x=(width-w)/2;y=(height-h)/2;
        int foot=y+h-23, listBottom=foot-66;
        int rowHeight=Math.max(11,Math.min(15,(listBottom-(y+42))/7));
        int rowWidth=w-20;
        for(int i=0;i<data.rows().size();i++){
            final int at=i;
            var r=data.rows().get(i);
            int inset=Math.min(r.depth(),6)*9;
            String label=(r.depth()>0?"↳ ":"")+r.name();
            var b=Button.builder(Component.literal(font.plainSubstrByWidth(label,rowWidth-inset-10))
                .withStyle(r.death()>=0?ChatFormatting.GRAY:r.child()?ChatFormatting.GREEN:ChatFormatting.WHITE),
                ignore->selected=at).bounds(x+10+inset,y+40+i*rowHeight,rowWidth-inset,rowHeight-1).build();
            addRenderableWidget(b);
        }
        var prev=button(x+8,foot,23,"prev",b->send(CivicNetwork.PAGE,data.page()-1));prev.active=data.page()>0;
        var next=button(x+34,foot,23,"next",b->send(CivicNetwork.PAGE,data.page()+1));next.active=data.page()+1<data.pages();
        if(data.admin()){
            int start=x+w-240;
            duration=new EditBox(font,start,foot,32,18,k("flag_days"));
            duration.setMaxLength(2);duration.setFilter(s->s.isEmpty()||s.chars().allMatch(Character::isDigit));
            duration.setValue(Integer.toString(data.flag()));
            addRenderableWidget(duration);
            button(start+35,foot,45,"apply",b->{
                if(!duration.getValue().isEmpty())send(CivicNetwork.SET_DAYS,Integer.parseInt(duration.getValue()));
            });
            button(start+83,foot,75,"cemetery",b->{send(CivicNetwork.SELECT,0);onClose();});
            button(start+161,foot,71,data.status().equals("armed")?"confirm":"reset",
                b->send(data.status().equals("armed")?CivicNetwork.RESET:CivicNetwork.ARM,0));
        }
    }
    @Override public boolean isPauseScreen(){return false;}
    private void line(GuiGraphics g,Component c,int xx,int yy,int color){
        g.drawString(font,font.plainSubstrByWidth(c.getString(),w-20),xx,yy,color,false);
    }
    private Component when(long day){return day<0?k("unknown"):k("day",day+1);}
    private String relation(String s){return s.isBlank()?"•":s;}
    @Override public void renderBackground(GuiGraphics gfx,int mouseX,int mouseY,float t){
        super.renderBackground(gfx,mouseX,mouseY,t);
        gfx.fill(x,y,x+w,y+h,0xff25211d);
        gfx.fill(x,y,x+w,y+2,0xffc89a60);
        line(gfx,title,x+9,y+7,0xfff7d9ad);
        line(gfx,data.admin()?k("counts_admin",data.local(),data.total()):k("counts",data.local()),x+9,y+20,0xffd3e0b3);
        if(selected>=0&&selected<data.rows().size()){
            var row=data.rows().get(selected);
            int detailY=y+h-(row.adoptionDay()>=0?92:82);
            line(gfx,k(row.adoptionDay()>=0?"birth_parents":"parents",relation(row.a()),relation(row.b())),x+10,detailY,0xffe8dfc9);
            if(row.adoptionDay()>=0){
                detailY+=10;
                line(gfx,k("adoptive_parents",relation(row.adoptedA()),relation(row.adoptedB()),when(row.adoptionDay())),x+10,detailY,0xffe8dfc9);
            }
            line(gfx,k("partner",relation(row.partner()),when(row.union())),x+10,detailY+10,0xffe8dfc9);
            var death=row.death()<0?k("alive"):k("died",when(row.death()),deathCause(row.cause()));
            line(gfx,k("born",when(row.birth()),death),x+10,detailY+20,0xffe8dfc9);
            line(gfx,row.age()<0?k("age_unknown"):k(row.death()<0?"age":"age_at_death",row.age()),
                x+10,detailY+30,0xffe8dfc9);
        }
        if(!data.status().isBlank())line(gfx,k(data.status()),x+8,y+30,data.status().equals("armed")?0xffffaa72:0xffe6d9ab);
        else if(data.rows().isEmpty())line(gfx,k("empty"),x+8,y+42,0xffddd0bc);
        gfx.drawString(font,(data.page()+1)+"/"+data.pages(),x+61,y+h-17,0xfff3ddbf,false);
        if(data.admin())line(gfx,k("settings_hint",data.flag(),data.grave()?k("yes"):k("no")),x+8,y+h-34,0xfff3ddbf);
    }
    private static Component deathCause(String cause){
        if(cause.isBlank())return k("unknown");
        return switch(cause){
            case "wapiticraft_settlers:old_age"->k("old_age");
            case "minecraft:starve"->k("starvation");
            case "minecraft:fall"->k("fall");
            case "minecraft:mob_attack","minecraft:mob_attack_no_aggro"->k("monster");
            case "minecraft:in_fire","minecraft:on_fire","minecraft:lava"->k("fire");
            case "minecraft:drown"->k("drown");
            default->Component.literal(cause.substring(cause.indexOf(':')+1).replace('_',' '));
        };
    }
}
