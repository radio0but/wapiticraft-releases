package fr.wapiticraft.settlers;

import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;

public record FamilyPosterData(long day,List<Card> cards,List<Link> links,boolean more,int childrenMask) {
    public static final int MAX_CARDS=56,MAX_DEPTH=9,MAX_LINKS=112;
    public static final FamilyPosterData EMPTY=new FamilyPosterData(-1,List.of(),List.of(),false);
    public record Card(String first,int face,String spouse,int spouseFace,int depth,boolean firstAlive,boolean spouseAlive){}
    public record Link(int parent,int child,int incoming){}
    public record Position(float x,float y,float width,float height){}
    private record Branch(UUID id,int index){}
    public FamilyPosterData(long day,List<Card> cards,List<Link> links,boolean more){this(day,cards,links,more,0);}
    public boolean child(int index){return index>=0&&index<6&&(childrenMask&(1<<index))!=0;}
    public FamilyPosterData{cards=List.copyOf(cards);links=List.copyOf(links);}
    static FamilyPosterData snapshot(ServerLevel level,CivicBook book,CivicLineage tree,UUID root){
        var first=tree.family(root);
        if(first==null)return EMPTY;
        var cards=new ArrayList<Card>();var links=new ArrayList<Link>();
        var indices=new HashMap<UUID,Integer>();var pending=new ArrayDeque<Branch>();boolean more=false;
        cards.add(card(level,book,first,0));indices.put(root,0);pending.add(new Branch(root,0));
        while(!pending.isEmpty()){
            var parent=pending.removeFirst();
            int depth=cards.get(parent.index).depth()+1;
            for(var kid:tree.children(parent.id)){
                Integer slot=indices.get(kid);
                if(slot==null){
                    if(cards.size()>=MAX_CARDS||depth>MAX_DEPTH){more=true;continue;}
                    slot=cards.size();indices.put(kid,slot);
                    cards.add(card(level,book,tree.family(kid),depth));pending.add(new Branch(kid,slot));
                }
                if(links.size()<MAX_LINKS)links.add(new Link(parent.index,slot,tree.incoming(parent.id,kid)));
                else more=true;
            }
        }
        return new FamilyPosterData(CivicBook.day(level),cards,links,more);
    }
    static FamilyPosterData photo(ServerLevel level,CivicBook book,CivicBook.Person who){
        int look=face(level,book,who);
        return look<0?EMPTY:new FamilyPosterData(CivicBook.day(level),
            List.of(new Card(LifeStory.label(who.name()),look,"",-1,0,who.alive(),false)),List.of(),false);
    }
    private static Card card(ServerLevel world,CivicBook book,CivicLineage.Family unit,int depth){
        var p=unit.first();var q=unit.spouse();
        return new Card(LifeStory.label(p.name()),face(world,book,p),q==null?"":LifeStory.label(q.name()),
            q==null?-1:face(world,book,q),depth,p.alive(),q!=null&&q.alive());
    }
    private static int face(ServerLevel world,CivicBook book,CivicBook.Person who){
        var saved=book.portrait(who.id());if(saved!=null)return saved.look();
        for(var level:world.getServer().getAllLevels()){
            if(level.getEntity(who.id()) instanceof Resident r)return r.lookCode();
        }
        return -1;
    }
    public List<Position> layout(){
        if(cards.isEmpty())return List.of();
        float[] subtree=new float[cards.size()];
        var primary=new HashMap<Integer,List<Integer>>();
        var parents=new HashSet<Integer>();
        for(var edge:links){
            if(edge.parent()<edge.child()&&parents.add(edge.child()))
                primary.computeIfAbsent(edge.parent(),k->new ArrayList<>()).add(edge.child());
        }
        int maxDepth=cards.stream().mapToInt(Card::depth).max().orElse(0);
        for(int i=cards.size()-1;i>=0;i--){
            float childSum=0;
            for(int c:primary.getOrDefault(i,List.of()))childSum+=subtree[c];
            subtree[i]=Math.max(cards.get(i).spouse().isBlank()?1.7f:2.65f,childSum);
        }
        float total=0;for(int i=0;i<cards.size();i++)if(!parents.contains(i))total+=subtree[i];
        // A single family uses comfortable cards; busy generations shrink naturally.
        var result=new ArrayList<Position>(Collections.nCopies(cards.size(),null));
        float left=0f;
        for(int i=0;i<cards.size();i++)if(!parents.contains(i)){position(i,left,total,maxDepth,subtree,primary,result);left+=subtree[i];}
        return List.copyOf(result);
    }
    private void position(int i,float left,float total,int deepest,float[] sizes,Map<Integer,List<Integer>> primary,List<Position> out){
        var c=cards.get(i);float width=Math.min(.56f,(c.spouse().isBlank()?1.53f:2.44f)/Math.max(total,1));
        float row=.79f/Math.max(2,deepest+1);
        out.set(i,new Position((left+sizes[i]/2)/total,.11f+c.depth()*row,width,Math.min(.135f,row*.66f)));
        var kids=primary.getOrDefault(i,List.of());float used=0;for(int child:kids)used+=sizes[child];
        float current=left+(sizes[i]-used)/2;
        for(int child:kids){position(child,current,total,deepest,sizes,primary,out);current+=sizes[child];}
    }
    public CompoundTag save(){
        var out=new CompoundTag();out.putLong("Day",day);out.putBoolean("More",more);if(childrenMask!=0)out.putInt("Children",childrenMask&63);
        var rows=new ListTag();
        for(var c:cards){
            var t=new CompoundTag();t.putString("First",c.first);t.putInt("Face",c.face);t.putString("Spouse",c.spouse);
            t.putInt("SpouseFace",c.spouseFace);t.putInt("Depth",c.depth);
            t.putBoolean("FirstAlive",c.firstAlive);t.putBoolean("SpouseAlive",c.spouseAlive);rows.add(t);
        }
        out.put("Cards",rows);
        var edges=new ListTag();
        for(var l:links){
            var t=new CompoundTag();t.putInt("Parent",l.parent);t.putInt("Child",l.child);t.putInt("Incoming",l.incoming);edges.add(t);
        }
        out.put("Links",edges);return out;
    }
    public static FamilyPosterData load(CompoundTag in){
        if(in==null)return EMPTY;
        var rows=new ArrayList<Card>();var edges=new ArrayList<Link>();
        for(var raw:in.getList("Cards",Tag.TAG_COMPOUND)){
            if(rows.size()==MAX_CARDS)break;
            var t=(CompoundTag)raw;
            rows.add(new Card(LifeStory.label(t.getString("First")),t.getInt("Face"),LifeStory.label(t.getString("Spouse")),
                t.getInt("SpouseFace"),Math.clamp(t.getInt("Depth"),0,MAX_DEPTH),t.getBoolean("FirstAlive"),t.getBoolean("SpouseAlive")));
        }
        for(var raw:in.getList("Links",Tag.TAG_COMPOUND)){
            if(edges.size()==MAX_LINKS)break;
            var t=(CompoundTag)raw;
            int a=t.getInt("Parent"),b=t.getInt("Child");
            if(a>=0&&b>=0&&a<rows.size()&&b<rows.size()&&a!=b)
                edges.add(new Link(a,b,Math.clamp(t.getInt("Incoming"),0,2)));
        }
        return rows.isEmpty()?EMPTY:new FamilyPosterData(in.getLong("Day"),rows,edges,in.getBoolean("More"),in.getInt("Children")&63);
    }
}
