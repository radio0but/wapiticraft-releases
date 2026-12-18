package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.CivicNetwork;
import fr.wapiticraft.settlers.FamilyPosterData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class FamilyPosterScreen extends Screen {
    private static final int INK=0xff402a19,LINE=0xff9e6845;
    private final CivicNetwork.ViewPoster view;
    private final java.util.List<FamilyPosterData.Position> positions;
    private int x,y,w,h,top,bottom;
    private double zoom=1,dx,dy;
    private boolean drag;
    private FamilyPosterScreen(CivicNetwork.ViewPoster packet){super(heading(packet));view=packet;positions=packet.data().layout();}
    public static void open(CivicNetwork.ViewPoster packet){Minecraft.getInstance().setScreen(new FamilyPosterScreen(packet));}
    private static Component names(FamilyPosterData.Card root){
        return root.spouse().isBlank()?Component.literal(root.first()):CivicScreen.k("story_and",root.first(),root.spouse());
    }
    private static Component heading(CivicNetwork.ViewPoster packet){
        if(packet.data().cards().isEmpty())return CivicScreen.k("poster_empty");
        if(packet.photo()&&packet.data().cards().size()>1)return Component.translatable("settlers.yule.group_photo");
        return CivicScreen.k(packet.photo()?"photo_item":"poster_item",names(packet.data().cards().getFirst()));
    }
    @Override protected void init(){
        w=Math.min(560,width-10);h=Math.min(380,height-10);x=(width-w)/2;y=(height-h)/2;top=y+36;bottom=y+h-28;
        addRenderableWidget(Button.builder(Component.translatable("gui.done"),b->onClose()).bounds(x+8,y+h-21,68,16).build());
        if(!view.photo()){
            addRenderableWidget(Button.builder(Component.literal("−"),b->scale(1/1.30)).bounds(x+w-88,y+h-21,22,16).build());
            addRenderableWidget(Button.builder(Component.literal("100%"),b->{zoom=1;dx=dy=0;}).bounds(x+w-64,y+h-21,34,16).build());
            addRenderableWidget(Button.builder(Component.literal("+"),b->scale(1.30)).bounds(x+w-28,y+h-21,22,16).build());
        }
    }
    private int tx(float u){return (int)Math.round(x+w/2.0+dx+(u-.5)*(w-28)*zoom);}
    private int ty(float v){return (int)Math.round((top+bottom)/2.0+dy+(v-.5)*(bottom-top-12)*zoom);}
    private int cardWidth(FamilyPosterData.Position p){return Math.max(4,(int)(p.width()*(w-28)*zoom));}
    private int cardHeight(FamilyPosterData.Position p){return Math.max(6,(int)(p.height()*(bottom-top-12)*zoom));}
    private void face(GuiGraphics g,int code,int left,int top,int size){
        if(code<0)return;
        var texture=SettlerRenderer.portrait(code);
        g.blit(texture,left,top,size,size,8,8,8,8,64,64);
        g.blit(texture,left,top,size,size,40,8,8,8,64,64);
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float t){
        super.renderBackground(g,mx,my,t);
        g.fill(x,y,x+w,y+h,0xff51351f);g.fill(x+4,y+4,x+w-4,y+h-4,0xffa26a3c);
        g.fill(x+7,y+7,x+w-7,y+h-26,0xfff4deb0);
        g.drawCenteredString(font,font.plainSubstrByWidth(title.getString(),w-26),x+w/2,y+15,INK);
        if(view.photo()&&!view.data().cards().isEmpty()){
            var cards=view.data().cards();
            if(cards.size()==1){
                int size=Math.min(w-44,bottom-top-31);
                face(g,cards.getFirst().face(),x+(w-size)/2,top+1,size);
            }else{
                int width=Math.min(w-28,(bottom-top-19)*YulePortraitArt.W/YulePortraitArt.H);
                int height=width*YulePortraitArt.H/YulePortraitArt.W;
                int left=x+(w-width)/2,upper=top+(bottom-top-14-height)/2;
                g.fill(left-2,upper-2,left+width+2,upper+height+2,0xff63422e);
                g.blit(YulePortraitArt.texture(view.data()),left,upper,width,height,
                    0,0,YulePortraitArt.W,YulePortraitArt.H,YulePortraitArt.W,YulePortraitArt.H);
                String names=String.join("  ·  ",cards.stream().map(FamilyPosterData.Card::first).toList());
                g.drawCenteredString(font,font.plainSubstrByWidth(names,w-25),x+w/2,upper+height+5,INK);
            }
        }else{
            g.enableScissor(x+9,top,x+w-9,bottom);
            for(var link:view.data().links()){
                var a=positions.get(link.parent());var b=positions.get(link.child());
                int aX=tx(a.x()),bX=tx(b.x())+(link.incoming()==0?0:(link.incoming()==1?-1:1)*cardWidth(b)/4);
                int aY=ty(a.y())+cardHeight(a)/2,bY=ty(b.y())-cardHeight(b)/2;
                if(bY>aY){
                    int split=(aY+bY)/2;g.vLine(aX,aY,split,LINE);g.hLine(aX,bX,split,LINE);g.vLine(bX,split,bY,LINE);
                }
            }
            for(int i=0;i<positions.size();i++){
                var p=positions.get(i);var c=view.data().cards().get(i);
                int cw=cardWidth(p),ch=cardHeight(p),left=tx(p.x())-cw/2,up=ty(p.y())-ch/2;
                g.fill(left,up,left+cw,up+ch,LINE);g.fill(left+1,up+1,left+cw-1,up+ch-1,0xfff8e7c3);
                if(c.spouse().isBlank())member(g,c.first(),c.face(),c.firstAlive(),left,up,cw,ch);
                else{
                    int half=cw/2;g.vLine(left+half,up+1,up+ch-2,LINE);
                    member(g,c.first(),c.face(),c.firstAlive(),left,up,half,ch);
                    member(g,c.spouse(),c.spouseFace(),c.spouseAlive(),left+half,up,cw-half,ch);
                }
            }
            g.disableScissor();
        }
        var note=view.data().more()?CivicScreen.k("poster_more"):CivicScreen.k("poster_date",view.data().day()+1);
        g.drawCenteredString(font,font.plainSubstrByWidth(note.getString(),Math.max(20,w-180)),x+w/2,y+h-16,0xffffe4bc);
    }
    private void member(GuiGraphics g,String who,int code,boolean alive,int left,int top,int w,int h){
        int size=code>=0&&w>=31&&h>=13?Math.min(12,h-4):0;
        if(size>0)face(g,code,left+3,top+(h-size)/2,size);
        int x=left+(size>0?size+5:3);
        var t=font.plainSubstrByWidth(who,Math.max(0,left+w-x-2));
        if(h>=9)g.drawString(font,t,x,top+(h-8)/2,alive?INK:0xff725244,false);
    }
    private boolean inside(double mx,double my){return !view.photo()&&mx>=x+7&&mx<x+w-7&&my>=top&&my<bottom;}
    private void scale(double factor){zoom=Math.clamp(zoom*factor,.55,8);}
    @Override public boolean mouseClicked(double mx,double my,int button){if(button==0&&inside(mx,my)){drag=true;return true;}return super.mouseClicked(mx,my,button);}
    @Override public boolean mouseDragged(double x,double y,int b,double mx,double my){
        if(drag&&b==0){dx=Math.clamp(dx+mx,-w*zoom,w*zoom);dy=Math.clamp(dy+my,-h*zoom,h*zoom);return true;}return super.mouseDragged(x,y,b,mx,my);
    }
    @Override public boolean mouseReleased(double x,double y,int b){if(b==0&&drag){drag=false;return true;}return super.mouseReleased(x,y,b);}
    @Override public boolean mouseScrolled(double x,double y,double sideways,double vert){
        if(inside(x,y)&&vert!=0){scale(Math.pow(1.25,vert));return true;}return super.mouseScrolled(x,y,sideways,vert);
    }
    @Override public boolean isPauseScreen(){return false;}
}
