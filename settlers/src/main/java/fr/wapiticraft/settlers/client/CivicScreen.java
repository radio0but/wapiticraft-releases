package fr.wapiticraft.settlers.client;

import fr.wapiticraft.settlers.CivicNetwork;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class CivicScreen extends Screen {
    private static final int PERSON=96, PAIR_GAP=14, CARD_H=19, STEP_Y=64, PAD=16, MAX_DRAW=256;
    private static final int EDGE=0xffa98358, CARD=0xff45372c;
    private final CivicNetwork.View data;
    private final Map<UUID,List<CivicNetwork.Node>> leaves=new HashMap<>();
    private final Set<UUID> expanded=new HashSet<>();
    private final List<Box> boxes=new ArrayList<>();
    private final List<Line> lines=new ArrayList<>();
    private final List<Hit> hits=new ArrayList<>();
    private CivicNetwork.Row selected;
    private UUID selectedNode;
    private boolean selectedSpouse;
    private Button lifePortrait;
    private int x,y,w,h,top,bottom,panX,panY;
    private boolean dragging;
    private EditBox duration;
    private record Branch(CivicNetwork.Node node,int width,List<Branch> children,boolean more){}
    private record Box(CivicNetwork.Node node,int cx,int at,boolean more){}
    private record Line(int x1,int y1,int x2,int y2){}
    private record Hit(int x,int y,int w,int h,Runnable action){
        boolean contains(double mx,double my){return mx>=x&&mx<x+w&&my>=y&&my<y+h;}
    }

    private CivicScreen(CivicNetwork.View data){super(k("title"));this.data=data;}
    static Component k(String s,Object...args){return Component.translatable(CivicNetwork.T+s,args);}
    public static void show(CivicNetwork.View data){Minecraft.getInstance().setScreen(new CivicScreen(data));}
    public static void portrait(CivicNetwork.Portrait portrait){
        if(Minecraft.getInstance().screen instanceof CivicScreen s&&s.data.nonce()==portrait.nonce()
            &&s.data.pos().equals(portrait.pos()))Minecraft.getInstance().setScreen(new PortraitScreen(s,portrait));
    }
    public static void branch(CivicNetwork.BranchView view){
        if(!(Minecraft.getInstance().screen instanceof CivicScreen s)||s.data.nonce()!=view.nonce()||
            !s.data.pos().equals(view.pos())||!s.expanded.contains(view.parent()))return;
        var current=s.leaves.computeIfAbsent(view.parent(),ignored->new ArrayList<>());
        if(current.size()==view.offset()){
            current.addAll(view.children());
            s.layout();
        }
    }
    private void send(int action,int arg){PacketDistributor.sendToServer(new CivicNetwork.Request(data.pos(),data.nonce(),action,arg));}
    private void fetch(UUID id,int offset){
        PacketDistributor.sendToServer(new CivicNetwork.BranchRequest(data.pos(),data.nonce(),id,offset));
    }
    private Button button(int xx,int yy,int ww,String label,Button.OnPress act){
        return addRenderableWidget(Button.builder(k(label),act).bounds(xx,yy,ww,18).build());
    }

    @Override protected void init(){
        w=Math.min(width-10,510);h=Math.min(height-10,310);
        x=(width-w)/2;y=(height-h)/2;
        top=y+45;bottom=y+h-94;
        int foot=y+h-23;
        var prev=button(x+8,foot,23,"prev",b->send(CivicNetwork.PAGE,data.page()-1));prev.active=data.page()>0;
        var next=button(x+34,foot,23,"next",b->send(CivicNetwork.PAGE,data.page()+1));next.active=data.page()+1<data.pages();
        if(!data.rows().isEmpty()){
            button(x+w-96,y+5,86,"poster_make",b->{
                UUID id=selectedNode==null?data.rows().getFirst().id():selectedNode;
                PacketDistributor.sendToServer(new CivicNetwork.MakePoster(data.pos(),data.nonce(),id,false,false));
            }).setTooltip(net.minecraft.client.gui.components.Tooltip.create(k("poster_tip")));

        }
        int cemetery=w>=375?75:54;
        if(data.admin()){
            int size=w>=375?240:190;
            int start=x+w-size;int reset=w>=375?71:51;int apply=w>=375?45:37;
            duration=new EditBox(font,start,foot,27,18,k("flag_days"));
            duration.setMaxLength(2);duration.setFilter(s->s.isEmpty()||s.chars().allMatch(Character::isDigit));
            duration.setValue(Integer.toString(data.flag()));
            addRenderableWidget(duration);
            button(start+29,foot,apply,"apply",b->{
                if(!duration.getValue().isEmpty())send(CivicNetwork.SET_DAYS,Integer.parseInt(duration.getValue()));
            });
            cemeteryButton(start+32+apply,foot,cemetery);
            button(start+35+apply+cemetery,foot,reset,data.status().equals("armed")?"confirm":"reset",
                b->send(data.status().equals("armed")?CivicNetwork.RESET:CivicNetwork.ARM,0));
        }else cemeteryButton(x+w-14-cemetery,foot,cemetery);
        lifePortrait=button(x+w-114,bottom+5,104,"life_portrait",b->{
            if(selected!=null&&selected.death()>=0&&selectedNode!=null)
                PacketDistributor.sendToServer(new CivicNetwork.PortraitRequest(data.pos(),data.nonce(),selectedNode,selectedSpouse));
        });
        lifePortrait.visible=selected!=null&&selected.death()>=0;
        layout();
    }

    private void cemeteryButton(int x,int y,int width){
        button(x,y,width,"cemetery",b->{send(CivicNetwork.SELECT,0);onClose();});
    }

    private void toggle(CivicNetwork.Node n){
        if(!expanded.remove(n.id())){
            expanded.add(n.id());
            if(!leaves.containsKey(n.id()))fetch(n.id(),0);
        }
        layout();
    }
    private static int width(CivicNetwork.Node n){return n.spouse()==null?PERSON:2*PERSON+PAIR_GAP;}
    private Branch dimension(CivicNetwork.Node n,int[] budget){
        int own=width(n), sum=0;
        var branches=new ArrayList<Branch>();
        var list=leaves.get(n.id());
        if(expanded.contains(n.id())&&list!=null){
            for(var k:list)if(--budget[0]>=0){
                var child=dimension(k,budget);
                branches.add(child);sum+=child.width()+PAD;
            }
        }
        boolean more=expanded.contains(n.id())&&list!=null&&list.size()<n.children();
        return new Branch(n,Math.max(own,sum==0?0:sum-PAD),List.copyOf(branches),more);
    }
    private void layout(){
        boxes.clear();lines.clear();
        if(data.rows().isEmpty())return;
        var tree=dimension(data.rows().getFirst(),new int[]{MAX_DRAW});
        place(tree,0,12);
    }
    private void place(Branch b,int cx,int at){
        boxes.add(new Box(b.node(),cx,at,b.more()));
        var kids=b.children();
        if(kids.isEmpty())return;
        int span=kids.stream().mapToInt(Branch::width).sum()+PAD*(kids.size()-1);
        int next=cx-span/2;
        int bar=at+49;
        lines.add(new Line(cx,at+CARD_H,cx,bar));
        int left=cx,right=cx;
        for(var k:kids){
            int center=next+k.width()/2;
            int offset=(PERSON+PAIR_GAP)/2;
            int entry=center+(k.node().incoming()==1?-offset:k.node().incoming()==2?offset:0);
            left=Math.min(left,entry);right=Math.max(right,entry);
            lines.add(new Line(entry,bar,entry,at+STEP_Y));
            place(k,center,at+STEP_Y);next+=k.width()+PAD;
        }
        lines.add(new Line(left,bar,right,bar));
    }
    private void small(GuiGraphics g,Component c,int xx,int yy,int color,int space){
        g.drawString(font,font.plainSubstrByWidth(c.getString(),space),xx,yy,color,false);
    }
    private void card(GuiGraphics g,CivicNetwork.Row row,int xx,int yy,UUID node,boolean spouse){
        g.fill(xx,yy,xx+PERSON,yy+CARD_H,selected==row?0xff806042:CARD);
        g.fill(xx,yy,xx+PERSON,yy+1,EDGE);
        small(g,Component.literal(row.name()),xx+5,yy+5,row.death()>=0?0xffbdb3a8:row.child()?0xffc9df9e:0xffffe4bc,PERSON-10);
        hits.add(new Hit(xx,yy,PERSON,CARD_H,()->{
            selected=row;selectedNode=node;selectedSpouse=spouse;
            if(lifePortrait!=null)lifePortrait.visible=row.death()>=0;
        }));
    }
    private void box(GuiGraphics g,Box box,int ox,int oy){
        int cx=ox+box.cx(),yy=oy+box.at();
        var n=box.node();
        if(yy+50<top||yy>bottom||cx+110<x||cx-110>x+w)return;
        if(n.spouse()==null)card(g,n.first(),cx-PERSON/2,yy,n.id(),false);
        else {
            int offset=PAIR_GAP/2;
            g.fill(cx-offset,yy+9,cx+offset,yy+11,EDGE);
            g.fill(cx-2,yy+7,cx+2,yy+13,n.first().unionEnd()<0?0xfff1bb82:0xff9e9489);
            card(g,n.first(),cx-offset-PERSON,yy,n.id(),false);card(g,n.spouse(),cx+offset,yy,n.id(),true);
        }
        if(n.children()>0){
            var open=expanded.contains(n.id());
            var label=(open?"− ":"+ ")+n.children();
            int size=Math.max(25,font.width(label)+10), bx=cx-size/2;
            g.fill(bx,yy+24,bx+size,yy+39,0xff725439);
            g.drawCenteredString(font,label,cx,yy+28,0xfff9e1bc);
            hits.add(new Hit(bx,yy+24,size,15,()->toggle(n)));
            if(box.more()){
                g.fill(bx+size+3,yy+24,bx+size+21,yy+39,0xff725439);
                g.drawCenteredString(font,"…",bx+size+12,yy+28,0xfff9e1bc);
                hits.add(new Hit(bx+size+3,yy+24,18,15,()->fetch(n.id(),leaves.get(n.id()).size())));
            }
        }
    }

    @Override public boolean isPauseScreen(){return false;}
    private Component when(long day){return day<0?k("unknown"):k("day",day+1);}
    private String relation(String s){return s.isBlank()?"•":s;}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float t){
        super.renderBackground(g,mx,my,t);
        g.fill(x,y,x+w,y+h,0xff25211d);
        g.fill(x,y,x+w,y+2,0xffc89a60);
        small(g,title,x+9,y+7,0xfff7d9ad,w-18);
        small(g,data.admin()?k("counts_admin",data.local(),data.total()):k("counts",data.local()),x+9,y+20,0xffd3e0b3,w-18);
        String notice=data.status();
        small(g,notice.isBlank()?k("tree_hint"):k(notice),x+9,y+32,notice.equals("armed")?0xffffaa72:0xffe6d9ab,w-18);
        g.fill(x+7,top,x+w-7,bottom,0xff302923);
        g.enableScissor(x+7,top,x+w-7,bottom);
        hits.clear();
        int ox=x+w/2+panX,oy=top+panY;
        for(var l:lines)g.fill(ox+l.x1(),oy+l.y1(),ox+l.x2()+1,oy+l.y2()+1,EDGE);
        for(var box:boxes)box(g,box,ox,oy);
        if(data.rows().isEmpty())small(g,k("empty"),x+11,top+12,0xffddd0bc,w-24);
        g.disableScissor();
        if(selected!=null){
            int yy=bottom+4;
            var r=selected;
            small(g,Component.literal(r.name()),x+8,yy,0xfff7d9ad,w-16);
            small(g,k(r.adoptionDay()>=0?"birth_parents":"parents",relation(r.a()),relation(r.b())),x+8,yy+10,0xffe8dfc9,w-16);
            if(r.adoptionDay()>=0){
                small(g,k("adoptive_parents",relation(r.adoptedA()),relation(r.adoptedB()),when(r.adoptionDay())),x+8,yy+20,0xffe8dfc9,w-16);
            }
            if(!r.partner().isBlank()){
                var union=r.unionEnd()>=0?k("union_ended",r.partner(),when(r.union()),when(r.unionEnd()))
                    :k("partner",r.partner(),when(r.union()));
                small(g,union,x+8,yy+(r.adoptionDay()>=0?30:20),0xffe8dfc9,w-16);
            }
            int offset=r.adoptionDay()>=0 ? 10 : 0;
            var death=r.death()<0?k("alive"):k("died",when(r.death()),deathCause(r.cause()));
            small(g,k("born",when(r.birth()),death),x+8,yy+30+offset,0xffe8dfc9,w-16);
            small(g,r.age()<0?k("age_unknown"):k(r.death()<0?"age":"age_at_death",r.age()),x+8,yy+40+offset,0xffe8dfc9,w-16);
        }else if(!data.rows().isEmpty())small(g,k("tree_details"),x+8,bottom+9,0xffe8dfc9,w-16);
        g.drawString(font,(data.page()+1)+"/"+data.pages(),x+61,y+h-17,0xfff3ddbf,false);
        var graveStatus=data.grave()?k("yes"):k("no");
        small(g,data.admin()?k("settings_hint",data.flag(),graveStatus):k("cemetery_status",graveStatus),
            x+8,y+h-33,0xfff3ddbf,w-16);
    }
    private boolean graph(double mx,double my){return mx>=x+7&&mx<x+w-7&&my>=top&&my<bottom;}
    @Override public boolean mouseClicked(double mx,double my,int key){
        if(key==0&&graph(mx,my)){
            for(int n=hits.size()-1;n>=0;n--)if(hits.get(n).contains(mx,my)){hits.get(n).action().run();return true;}
            dragging=true;return true;
        }
        return super.mouseClicked(mx,my,key);
    }
    @Override public boolean mouseDragged(double mx,double my,int button,double dx,double dy){
        if(button==0&&dragging){panX+=(int)Math.round(dx);panY+=(int)Math.round(dy);return true;}
        return super.mouseDragged(mx,my,button,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button){
        if(button==0&&dragging){dragging=false;return true;}
        return super.mouseReleased(x,y,button);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        if(graph(mx,my)){
            if(hasShiftDown())panX+=(int)Math.round(dy*23);else panY+=(int)Math.round(dy*23);
            return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }
    static Component deathCause(String cause){
        if(cause.isBlank())return k("unknown");
        return switch(cause){
            case "wapiticraft_settlers:old_age"->k("old_age");
            case "minecraft:starve"->k("starvation");
            case "minecraft:generic_kill"->k("death_command");
            case "minecraft:fall"->k("fall");
            case "minecraft:mob_attack","minecraft:mob_attack_no_aggro"->k("monster");
            case "minecraft:in_fire","minecraft:on_fire","minecraft:lava"->k("fire");
            case "minecraft:drown"->k("drown");
            default->Component.literal(cause.substring(cause.indexOf(':')+1).replace('_',' '));
        };
    }
}
