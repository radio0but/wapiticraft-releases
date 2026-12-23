package fr.wapiticraft.settlers;

import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** Small, bounded journal on the living resident. At death it becomes an immutable civic portrait. */
final class LifeStory {
    static final int LIMIT=128;
    enum Kind {
        SHOP(16), OBJECT(24), SHOW(20), LOSS(16), MOURN(16), FAMILY(20);
        final int cap;
        Kind(int cap){this.cap=cap;}
    }
    record Event(Kind kind,String key,String name,String translation,long day,int count) {}
    record Archive(int look,long since,String love,long loveDay,List<String> artists,List<Event> events) {
        Archive { artists=List.copyOf(artists);events=List.copyOf(events); }
        CompoundTag save(){
            var out=new CompoundTag();
            out.putInt("Look",look);out.putLong("Since",since);
            out.putString("Love",love);out.putLong("LoveDay",loveDay);out.put("Events",write(events));
            var names=new ListTag();
            artists.forEach(a->names.add(StringTag.valueOf(a)));
            out.put("Artists",names);return out;
        }
        static Archive load(CompoundTag tag){
            var names=new ArrayList<String>();
            for(var raw:tag.getList("Artists",Tag.TAG_STRING)){
                if(names.size()==3)break;
                if(!raw.getAsString().isBlank())names.add(label(raw.getAsString()));
            }
            return new Archive(tag.contains("Look",Tag.TAG_INT)?tag.getInt("Look"):-1,tag.contains("Since",Tag.TAG_LONG)?tag.getLong("Since"):-1,
                label(tag.getString("Love")),tag.contains("LoveDay",Tag.TAG_LONG)?tag.getLong("LoveDay"):-1,names,read(tag));
        }
    }
    private long since=-1;
    private long encoreSeen=Long.MIN_VALUE;
    long encoreSeen(){return encoreSeen;}
    void witnessedEncore(long day){encoreSeen=Math.max(encoreSeen,day);}
    private final List<Event> events=new ArrayList<>();
    void track(long day){if(since<0)since=day;}
    void visited(ShopMarker shop,long day){
        record(Kind.SHOP,shop.shopId().toString(),shop.name(),"",day,true);
    }
    void collected(ItemStack stack,long day){
        if(stack.isEmpty())return;
        boolean custom=stack.has(DataComponents.CUSTOM_NAME);
        String key=stack.getDescriptionId();
        String name=custom?stack.getHoverName().getString():"";
        record(Kind.OBJECT,key+":"+name,name,custom?"":key,day,true);
    }
    void performance(ShowBridge.Show show,String venue,long day){
        String name=show.title()==null||show.title().isBlank()?venue:show.title();
        record(Kind.SHOW,show.id().toString(),name,"",day,false);
    }
    void mourn(UUID id,String name,long day){
        if(id!=null&&!name.isBlank())record(Kind.MOURN,id.toString(),name,"",day,false);
    }
    private void record(Kind kind,String id,String name,String translation,long day,boolean count){
        String key=label(id);
        for(int i=0;i<events.size();i++){
            var old=events.get(i);
            if(old.kind()==kind&&old.key().equals(key)){
                if(count){
                    events.remove(i);events.add(new Event(kind,key,label(name),label(translation),day,Math.min(9999,old.count()+1)));
                }
                return;
            }
        }
        append(events,new Event(kind,key,label(name),label(translation),day,1));
    }
    private static void append(List<Event> rows,Event row){
        int same=0,first=-1;
        for(int i=0;i<rows.size();i++)if(rows.get(i).kind()==row.kind()){same++;if(first<0)first=i;}
        if(same>=row.kind().cap)rows.remove(first);
        rows.add(row);
    }
    Archive freeze(Resident r,CivicBook book,CivicBook.Person who,ServerLevel level){
        var all=new ArrayList<>(events);
        var known=new HashSet<String>();
        for(var row:all)if(row.kind()==Kind.SHOP)known.add(row.key());
        for(var v:r.shopLife().knownVisits()){
            if(v.outcome()!=ResidentShopLife.Outcome.ENTERED&&v.outcome()!=ResidentShopLife.Outcome.TOOK)continue;
            if(known.add(v.shopId().toString())&&all.stream().filter(e->e.kind()==Kind.SHOP).count()<Kind.SHOP.cap)
                all.add(new Event(Kind.SHOP,v.shopId().toString(),label(v.name()),"",-1,0));
        }
        var id=who.id();
        var oldest=book.unions().stream().filter(u->id.equals(u.pair().a())||id.equals(u.pair().b()))
            .filter(u->!book.name(other(u,id)).isBlank())
            .min(Comparator.comparingLong((CivicBook.Union u)->u.start()<0?Long.MIN_VALUE:u.start())
                .thenComparing(u->other(u,id))).orElse(null);
        var partners=new HashSet<UUID>();
        for(var u:book.unions()){
            if(!u.pair().a().equals(id)&&!u.pair().b().equals(id))continue;
            var other=other(u,id);partners.add(other);
            var name=book.name(other);
            if(!name.isBlank())append(all,new Event(Kind.FAMILY,other.toString(),label(name),"union",u.start(),1));
        }
        var lost=new ArrayList<CivicBook.Person>();
        for(var p:book.people.values()){
            if(p.id().equals(id))continue;
            var adoption=book.adoption(p.id());
            if(id.equals(p.first())||id.equals(p.second())){
                append(all,new Event(Kind.FAMILY,p.id().toString(),label(p.name()),"birth",p.birth(),1));
            }
            if(adoption!=null&&(id.equals(adoption.first())||id.equals(adoption.second())))
                append(all,new Event(Kind.FAMILY,p.id().toString(),label(p.name()),"adopt",adoption.day(),1));
            long earliest=who.birth()>=0?who.birth():since;
            if(!p.alive()&&p.death()>=0&&earliest>=0&&p.death()>=earliest
                    &&(partners.contains(p.id())||CivicFunerals.kin(book,who,p)))lost.add(p);
        }
        lost.sort(Comparator.comparingLong(CivicBook.Person::death).thenComparing(CivicBook.Person::id));
        for(var p:lost)append(all,new Event(Kind.LOSS,p.id().toString(),label(p.name()),"",p.death(),1));
        return new Archive(r.lookCode(),since,oldest==null?"":label(book.name(other(oldest,id))),
            oldest==null?-1:oldest.start(),r.musicMemory().favoriteNames(),all);
    }
    private static UUID other(CivicBook.Union u,UUID id){return id.equals(u.pair().a())?u.pair().b():u.pair().a();}
    static String label(String s){if(s==null)return "";return s.length()>96?s.substring(0,96):s;}
    CompoundTag save(){
        var tag=new CompoundTag();
        tag.putLong("Since",since);if(encoreSeen!=Long.MIN_VALUE)tag.putLong("EncoreSeen",encoreSeen);
        tag.put("Events",write(events));return tag;
    }
    void load(CompoundTag tag){
        since=tag.contains("Since",Tag.TAG_LONG)?tag.getLong("Since"):-1;
        encoreSeen=tag.contains("EncoreSeen",Tag.TAG_LONG)?tag.getLong("EncoreSeen"):Long.MIN_VALUE;
        events.clear();events.addAll(read(tag));
    }
    static ListTag write(List<Event> entries){
        var out=new ListTag();
        for(var r:entries){
            var tag=new CompoundTag();tag.putString("Kind",r.kind().name());tag.putString("Key",r.key());
            tag.putString("Name",r.name());tag.putString("Translation",r.translation());tag.putLong("Day",r.day());tag.putInt("Count",r.count());
            out.add(tag);
        }
        return out;
    }
    static List<Event> read(CompoundTag tag){
        var rows=new ArrayList<Event>();
        for(var raw:tag.getList("Events",Tag.TAG_COMPOUND)){
            var t=(CompoundTag)raw;
            try {
                var kind=Kind.valueOf(t.getString("Kind"));
                append(rows,new Event(kind,label(t.getString("Key")),label(t.getString("Name")),label(t.getString("Translation")),
                    t.getLong("Day"),Math.clamp(t.getInt("Count"),0,9999)));
            }catch(IllegalArgumentException ignored){}
        }
        return rows;
    }
}
