package fr.wapiticraft.settlers.domain;

import fr.wapiticraft.settlers.domain.ResidentProfile.Look;
import java.util.List;

/** Composes an original scene using the same cosmetic skin atlas as the resident. */
public final class YulePhotoPixels {
    public static final int W=192,H=88;
    public record Subject(int look,boolean child){}
    private final int[] image=new int[W*H];
    private YulePhotoPixels(){}
    public static int[] render(List<Subject> group){
        var scene=new YulePhotoPixels();scene.draw(group);return scene.image;
    }
    private void draw(List<Subject> people){
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            int glow=Math.max(0,21-(Math.abs(x-91)+Math.abs(y-47))/6);
            int grain=Math.floorMod(x*39+y*17+x*y*5,9)-4;
            pixel(x,y,y<65?shade(0x966744,glow+grain-(x%23<2?10:0))
                         :shade(0x603e2e,glow+grain-((y-65)%6==0?9:0)));
        }
        rect(0,63,W,2,0x422b25);rect(0,64,W,1,0xbb854e);
        for(int y=65;y<H;y+=6)for(int x=(y%12==5?8:29);x<W;x+=29)rect(x,y,1,5,0x4b2c26);
        window();
        rug(92,78,64,9,0x88423a);rug(91,78,58,7,0xb36145);
        for(int x=42;x<144;x+=9)rect(x,82,3,1,0xe4a169);
        tree();
        parcel(140,80,12,10,0x974e52,0xe9b969);parcel(160,81,14,9,0x496d77,0xedd9a0);
        parcel(176,80,10,13,0xb16c42,0xf5d079);
        rect(8,65,23,3,0x49332a);rect(10,68,2,7,0x51382d);rect(27,68,2,7,0x51382d);
        rect(13,61,3,4,0xf3c477);rect(14,59,1,2,0xffe1a2);
        rect(22,59,3,6,0xf3c477);rect(23,57,1,2,0xffe1a2);
        for(int x=53;x<139;x++)if((x+1)%3!=0)pixel(x,15+(int)(6*Math.sin((x-53)*Math.PI/86)),0x294a42);
        for(int x=55;x<139;x+=9){int y=16+(int)(6*Math.sin((x-53)*Math.PI/86));rect(x,y,2,2,x%2==0?0xe09757:0xe5c278);}
        var grown=people.stream().filter(p->!p.child).toList();
        var kids=people.stream().filter(Subject::child).toList();
        for(int i=0;i<grown.size();i++){
            double scale=grown.size()>4?1.24:grown.size()==4?1.43:1.63;
            int x=93+Math.round((i-(grown.size()-1)*.5f)*(grown.size()>4?19:grown.size()==4?23:29));
            portrait(grown.get(i),x,76+((i&1)==1?1:0),scale,i,false);
        }
        for(int i=0;i<kids.size();i++){
            int x=93+Math.round((i-(kids.size()-1)*.5f)*21);
            portrait(kids.get(i),x,82,1.08,i+2,true);
        }
        // Small grain at the edges suggests a framed print rather than a floating portrait icon.
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            int edge=Math.min(Math.min(x,W-1-x),Math.min(y,H-1-y));
            if(edge<7)pixel(x,y,shade(image[y*W+x],-(7-edge)*3));
        }
    }
    private void window(){
        rect(12,14,44,43,0x52362d);rect(15,16,38,38,0xd6ae75);rect(18,19,32,32,0x587883);
        for(int y=20;y<50;y++)rect(19,y,30,1,shade(0x536e86,(y-20)/2));
        for(int i=0;i<19;i++){int x=19+(i*23+2)%30,y=21+(i*i*3+7*i)%25;pixel(x,y,i%3==0?0xffe4ad:0xd2e4e3);}
        rect(20,44,28,6,0xb0c4c1);rect(21,43,22,2,0xd0d8ca);rect(16,34,37,2,0xe0bb7d);
        rect(32,17,3,37,0xe0bb7d);rect(9,54,49,3,0xc99760);
        rect(17,12,35,2,0x375447);for(int i=18;i<52;i+=7){rect(i,12,2,2,0xd37960);rect(i+3,13,1,1,0x8b9a57);}
    }
    private void tree(){
        int cx=159;rect(cx-3,68,6,12,0x684631);
        for(int tier=0;tier<3;tier++)for(int row=0;row<24;row++){
            int y=21+tier*15+row,halfw=2+row/2+tier*3;
            for(int x=cx-halfw;x<=cx+halfw;x++){
                int light=Math.floorMod(x*x+y*13+x*y*11,19)-9+(x<cx?4:-6);
                pixel(x,y,shade(row>20?0x244936:0x3e6745,light));
                if(row>6&&row<21&&(2*x+y*3+tier)%29==0)rect(x,y,2,2,row%2==0?0xf2c978:0xbd6354);
            }
        }
        rect(cx-1,12,3,10,0xe5ac52);rect(cx-4,15,9,3,0xffd786);pixel(cx,16,0xffeab7);
    }
    private void portrait(Subject person,int center,int floor,double scale,int pose,boolean child){
        if(person.look<0)return;
        var look=Look.unpack(person.look);
        var s=ResidentSkin.pixels(look);
        int sw=look.frame()==1?3:4;
        int sz=(int)Math.round(8*scale), hip=floor-(int)Math.round(12*scale), shoulder=hip-(int)Math.round(12*scale);
        int leg=(int)Math.round(4*scale), arm=(int)Math.round(sw*scale);
        int offset=(pose%3)-1;
        rug(center+1,floor,sz/2+4,2,0x59312a);
        drawPiece(s,4,20,4,12,center-leg-1,hip,leg,floor-hip,offset,-13);
        drawPiece(s,20,52,4,12,center+1,hip,leg,floor-hip,-offset,-6);
        drawPiece(s,44,20,sw,12,center-sz/2-arm+1,shoulder+1,arm,hip-shoulder,pose%2==0?-2:1,-8);
        drawPiece(s,36,52,sw,12,center+sz/2-1,shoulder+1,arm,hip-shoulder,pose%2==0?1:2,-12);
        drawPiece(s,20,20,8,12,center-sz/2,shoulder,sz,hip-shoulder,0,-2);
        int head=center-sz/2+offset,top=shoulder-sz+1;
        drawPiece(s,8,8,8,8,head,top,sz,sz,0,3);
        drawPiece(s,40,8,8,8,head,top,sz,sz,0,3);
        if(child&&pose%2==0)parcel(center+sz/2-3,hip+5,9,7,0x994552,0xf2cc76);
    }
    private void drawPiece(int[] skin,int u,int v,int tw,int th,int x,int y,int w,int h,int sway,int light){
        for(int dy=0;dy<h;dy++)for(int dx=0;dx<w;dx++){
            int c=skin[(v+dy*th/h)*64+u+dx*tw/w];
            if((c>>>24)>0)pixel(x+dx+sway*dy/h,y+dy,shade(c,light+(dx==w-1?-15:dx==0?-6:0)));
        }
    }
    private void parcel(int x,int floor,int w,int h,int color,int ribbon){
        int y=floor-h;
        rect(x,y,w,h,color);rect(x+w-2,y,2,h,shade(color,-22));rect(x,y,w,2,shade(color,19));
        rect(x+w/2-1,y,2,h,ribbon);rect(x,y+3,w,1,ribbon);
        rect(x+w/2-3,y-2,6,2,shade(ribbon,12));pixel(x+w/2,y-2,0x633e36);
    }
    private void rug(int x,int y,int rx,int ry,int c){
        for(int dy=-ry;dy<=ry;dy++){int ww=(int)(rx*Math.sqrt(1-dy*dy/(double)(ry*ry)));rect(x-ww,y+dy,2*ww+1,1,c);}
    }
    private void rect(int x,int y,int w,int h,int c){for(int j=0;j<h;j++)for(int i=0;i<w;i++)pixel(x+i,y+j,c);}
    private void pixel(int x,int y,int c){if(x>=0&&x<W&&y>=0&&y<H)image[y*W+x]=c;}
    private static int shade(int c,int d){
        return Math.clamp((c>>16&255)+d,0,255)<<16|Math.clamp((c>>8&255)+d,0,255)<<8|Math.clamp((c&255)+d,0,255);
    }
}
