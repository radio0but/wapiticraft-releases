package fr.wapiticraft.settlers.domain;

import fr.wapiticraft.settlers.domain.ResidentProfile.Look;
import fr.wapiticraft.settlers.domain.ResidentProfile.Outfit;

/** Draws the standard 64×64 PlayerModel UV layout from the small cosmetic descriptor; no external skin files are needed. */
public final class ResidentSkin {
    private static final int[] SKIN={0xf3ccaf,0xe5b89a,0xd5a17d,0xbc845d,0x9a6448,0x805039,0x67402e,0x4a2c22};
    private static final int[] HAIR={0x251c20,0x4a2b23,0x734938,0x997050,0xa7482c,0xd9a75e,0xb9b2a4,
        0xb94a7b,0x6d4aa0,0x297b84,0xb84a4a,0x446aaa,0xf2f1ec};
    private static final int[] EYES={0x423023,0x695343,0x3e6758,0x446881,0x5a5966,0x876238};
    private static final int[] COLORS={0xa44b55,0xb5547b,0x9665a4,0x587bab,0x32737b,0x478270,
        0x799253,0xb68c49,0xb97145,0x94735d,0x5b6179,0xb3a895};
    private static final int FRONT=0,SIDE=1,BACK=2,OTHER=3,UP=4,DOWN=5;
    private static final int[] LIGHT={100,89,83,94,115,76};

    private ResidentSkin() {}

    public static int[] pixels(Look look) {
        var out=new Canvas(new int[64*64]);
        int skin=SKIN[look.skin()], hair=HAIR[look.hair()], iris=EYES[look.eyes()], accent=COLORS[look.color()];
        int coat=switch (look.outfit()) {
            case WORKER -> mix(0x70513e,accent,36);
            case TAILORED -> mix(0x31374a,accent,49);
            case ROCK -> mix(0x242632,accent,20);
            case KNIT -> mix(0xb7a284,accent,65);
            case SPORT -> mix(0x32555a,accent,73);
            case BRIGHT -> accent;
            case CASUAL -> mix(0x657389,accent,68);
        };
        int trousers=switch (look.outfit()) {
            case TAILORED -> shade(coat,70);
            case WORKER -> 0x526370;
            case ROCK -> 0x373d4b;
            case SPORT -> mix(0x4a4e60,accent,25);
            case BRIGHT -> mix(0x423a58,accent,42);
            default -> mix(0x56647b,accent,23);
        };
        int shirt=readable(accent);
        cube(out,0,0,8,8,8,(side,x,y)->paintHead(look,skin,hair,iris,side,x,y));
        cube(out,16,16,8,12,4,(side,x,y)->paintTorso(look,skin,coat,shirt,side,x,y));
        int arm=look.frame()==1?3:4;
        cube(out,40,16,arm,12,4,(side,x,y)->paintArm(look,skin,coat,shirt,side,x,y,arm));
        cube(out,32,48,arm,12,4,(side,x,y)->paintArm(look,skin,coat,shirt,side,x,y,arm));
        cube(out,0,16,4,12,4,(side,x,y)->paintLeg(look,trousers,shirt,side,x,y));
        cube(out,16,48,4,12,4,(side,x,y)->paintLeg(look,trousers,shirt,side,x,y));
        if (look.accessory()==2 || look.accessory()==4)
            cube(out,32,0,8,8,8,(side,x,y)->paintHat(look,coat,shirt,side,x,y));
        return out.pixels();
    }

    private static int paintHead(Look look,int skin,int hair,int iris,int side,int x,int y) {
        if(side==UP) return lit(shade(hair,103+fleck(x,y,5)),side);
        if(side==DOWN) return lit(skin,side);
        if(hairAt(look.cut(),side,x,y)) {
            int stripe=(x+2*y)%5;
            return lit(shade(hair,stripe==0?123:stripe==1?92:106),side);
        }
        int c=lit(shade(skin, x==0 || x==7 ? 94 : 103),side);
        if(side!=FRONT) {
            if (side!=BACK && y==4 && (x==4 || x==5)) c=lit(mix(skin,0x9e604d,19),side);
            if (side!=BACK && y==5 && x==5 && look.accessory()==1) c=0xe2b665;
            return c;
        }
        if (y==3 && (x==1 || x==2 || x==5 || x==6) && (look.face()!=2 || x==2 || x==5))
            return mix(hair,skin,look.face()==1?47:35);
        if (y==4 && (x==1 || x==6)) return 0xf2e6d9;
        if (y==4 && (x==2 || x==5)) return iris;
        if (y==5 && (x==3 || x==4)) c=mix(skin,0x92553d,x==3?20:9);
        if (y==6 && (x==3 || x==4 || look.face()==3 && x==5)) c=mix(skin,0x804338,43);
        if ((look.face()==0 && y==5 && (x==1||x==6)) || (look.face()==1 && y==6 && (x==1||x==5)))
            c=mix(skin,look.face()==1?0x8e5333:0xc87973,33);
        if (look.face()==2 && x==6 && y==6) c=mix(skin,0x573123,58);
        if (look.accessory()==3 && (y==3 && x>0 && x<7 || y==4 && (x==0 || x==3 || x==4 || x==7))) c=0x433c3d;
        return c;
    }

    private static boolean hairAt(int cut,int side,int x,int y) {
        if (side==FRONT) {
            return switch(cut) {
                case 0 -> y<=1 || y==2 && (x==0||x>=6);
                case 1 -> y<=1 || y==2 && x<=5 || y==3 && x<=1;
                case 2 -> y<=2 || y==3 && (x==0||x==7) || y==4 && x==7;
                case 3 -> y<=1 || y==2 && x>=3 || (x==0||x==7) && y<=6;
                case 4 -> y==0 || y<=2 && x>=2 && x<=5 || y==3 && x==4;
                case 5 -> y==0 || y==1 && x>=2 && x<=6;
                case 6 -> y<=1 || y==2 && (x%3!=1) || y==3 && (x==0||x==7);
                default -> y<=2 || y==3 && x<=2 || y<=5 && (x==0||x==7);
            };
        }
        int bottom=switch(cut) {case 2,7 -> 5; case 3 -> 7; case 5 -> 1; case 4 -> 2; default -> 3;};
        if(side==BACK && cut!=5) bottom+=1;
        return y<=bottom || y==bottom+1 && ((x+y)%4==0);
    }

    private static int paintHat(Look look,int coat,int trim,int side,int x,int y) {
        if (side==DOWN) return 0;
        if (side==UP) return opaque(lit(shade(coat,104+fleck(x,y,7)),side));
        int h=look.accessory()==2 ? 2 : 1;
        if (y<=h) return opaque(lit(shade(y==h?trim:coat,100+fleck(x,y,6)),side));
        if (look.accessory()==4 && side==FRONT && y==2 && x>0&&x<7) return opaque(shade(coat,72));
        return 0;
    }

    private static int paintTorso(Look look,int skin,int coat,int trim,int side,int x,int y) {
        int c=shade(coat,100+fleck(x,y,6));
        if(side==FRONT) {
            boolean center=x>=2 && x<=5;
            switch(look.outfit()) {
                case WORKER -> {
                    if(y>=4 && y<=7 && (x==1||x==6)) c=shade(trim,y==4?123:69);
                    if(y>=4 && y<=9 && center) c=mix(coat,trim,24);
                    if(y==9 && (x==1||x==6)) c=0xc6a46f;
                }
                case TAILORED -> {
                    if (y<6 && center && (y<2 || Math.abs(2*x-7)<9-y)) c=shade(0xe6ddcd,99+fleck(x,y,6));
                    if ((x==3||x==4)&&y>=3&&y<8) c=shade(trim,x==3?83:104);
                    if (x==4 && y>=8 && y%2==0) c=0xa8a08d;
                }
                case ROCK -> {
                    if (center && y>=1 && y<=9) c=shade(0x171d25,97+fleck(x,y,7));
                    if (y>=3&&y<=7&&center&&(x+y)%3==0) c=shade(trim,140);
                    if (y>=2&&y<=6&&(x==1||x==6)) c=shade(coat,150);
                    if(y==8 && x==6) c=0xc19470;
                }
                case KNIT -> {
                    if(y==4||y==8) c=shade(trim,61);
                    if(y>=5&&y<=7 && (x+y)%3==0) c=mix(0xe2c7a1,trim,26);
                }
                case SPORT -> {
                    if (y==4||y==5) c=shade(trim,136);
                    if (y==6 && x==5) c=0xe1d4ad;
                }
                case BRIGHT -> { if(y>=3 && y<=9 && (x+y)%6<=1) c=mix(0xf0ce8a,trim,30); }
                case CASUAL -> { if(y>=1 && x==3) c=shade(coat,62); if(y==5 && x>=5 && x<=6) c=shade(trim,121); }
            }
            if (y==0 && (x==3||x==4)) c=skin;
            if (look.accessory()==5 && x==6 && y==3) c=0xe2b86c;
        } else if ((look.outfit()==Outfit.KNIT || look.outfit()==Outfit.SPORT) && (y==4||y==8) && side<UP) {
            c=mix(coat,trim,44);
        }
        if (side<UP && y==11) c=shade(c,82);
        return lit(c,side);
    }

    private static int paintArm(Look look,int skin,int coat,int trim,int side,int x,int y,int width) {
        int len=switch(look.outfit()) {case SPORT,BRIGHT -> 4; case CASUAL -> 7; default -> 9;};
        int c=y>=len && side<UP || side==DOWN ? skin : coat;
        if(y==len-1 && side<UP) c=shade(trim,look.outfit()==Outfit.ROCK ? 76 : 100);
        if(y>=1 && y<=3 && look.outfit()==Outfit.SPORT && x==0) c=shade(trim,132);
        if(y>=10 && x==width-1 && side==FRONT) c=shade(skin,88);
        return lit(shade(c,100+fleck(x,y,5)),side);
    }

    private static int paintLeg(Look look,int trousers,int trim,int side,int x,int y) {
        int c=shade(trousers,100+fleck(x,y,7));
        if ((side==SIDE||side==OTHER) && x==0 && look.outfit()==Outfit.SPORT) c=shade(trim,117);
        if ((side==FRONT||side==BACK) && y==3 && x==1 && look.outfit()==Outfit.WORKER) c=shade(trousers,77);
        if (y==9 && look.outfit()!=Outfit.TAILORED) c=shade(trousers,68);
        if (side==DOWN || y>=10 && side<UP)
            c=y==11 || side==DOWN ? 0x261f25 : (look.outfit()==Outfit.BRIGHT || look.outfit()==Outfit.SPORT) ? mix(trim,0xe6d8bf,42) : 0x4e3a33;
        return lit(c,side);
    }

    @FunctionalInterface private interface Art { int pixel(int face,int x,int y); }
    private record Canvas(int[] pixels) {}
    private static void cube(Canvas image,int u,int v,int w,int h,int d,Art art) {
        face(image,u+d,v+d,w,h,FRONT,art); face(image,u,v+d,d,h,SIDE,art);
        face(image,u+d+w,v+d,d,h,OTHER,art); face(image,u+2*d+w,v+d,w,h,BACK,art);
        face(image,u+d,v,w,d,UP,art); face(image,u+d+w,v,w,d,DOWN,art);
    }
    private static void face(Canvas image,int u,int v,int w,int h,int side,Art art) {
        for (int y=0;y<h;y++) for(int x=0;x<w;x++) {
            int p=art.pixel(side,x,y);
            if(p!=0) image.pixels[(v+y)*64+u+x]=opaque(p);
        }
    }
    private static int fleck(int x,int y,int amount) { return Math.floorMod(x*19+y*13+x*y*7,2*amount+1)-amount; }
    private static int opaque(int rgb) { return 0xff000000|rgb; }
    private static int lit(int c,int side) { return shade(c,LIGHT[side]); }
    private static int shade(int c,int gain) {
        return (Math.min((c>>16&255)*gain/100,255)<<16)|(Math.min((c>>8&255)*gain/100,255)<<8)|Math.min((c&255)*gain/100,255);
    }
    private static int mix(int a,int b,int w) {
        int z=100-w;
        return (((a>>16&255)*z+(b>>16&255)*w)/100<<16)|(((a>>8&255)*z+(b>>8&255)*w)/100<<8)|((a&255)*z+(b&255)*w)/100;
    }
    private static int readable(int accent) { return mix(accent,0xf2d8aa,30); }
}
