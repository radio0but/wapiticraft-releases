package fr.wapiticraft.settlers;

import java.util.*;
import fr.wapiticraft.settlers.domain.ResidentProfile;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;

final class CivicBook extends SavedData {
    static final int FLAG_DEFAULT=10,FLAG_MAX=90,VILLAGE_RANGE=128;
    static final String ADMIN="administrative_reset";
    private static final Factory<CivicBook> FACTORY=new Factory<>(CivicBook::new,CivicBook::load);
    final LinkedHashMap<UUID,Person> people=new LinkedHashMap<>();
    final Map<String,Cemetery> cemeteries=new LinkedHashMap<>();
    private final Map<UUID,LifeStory.Archive> portraits=new HashMap<>();
    LifeStory.Archive portrait(UUID id){return portraits.get(id);}
    private final Map<UUID,Adoption> adoptions=new LinkedHashMap<>();
    private final Map<UnionKey,Union> unions=new LinkedHashMap<>();
    record UnionKey(UUID a,UUID b){
        static UnionKey of(UUID a,UUID b){return a.compareTo(b)<0?new UnionKey(a,b):new UnionKey(b,a);}
    }
    record Union(UnionKey pair,long start,long end){}
    Collection<Union> unions(){return Collections.unmodifiableCollection(unions.values());}
    record Adoption(UUID first,UUID second,long day) {}
    private long epoch;
    private int days=FLAG_DEFAULT;
    record Person(UUID id,String name,UUID first,UUID second,UUID partner,long birth,long union,
                  long death,String cause,String dim,BlockPos home,BlockPos grave,boolean child,int age) {
        boolean alive(){return death<0;}
        Person dead(long date,String why){return new Person(id,name,first,second,partner,birth,union,date,why,dim,home,grave,child,age);}
        Person graveAt(BlockPos pos){return new Person(id,name,first,second,partner,birth,union,death,cause,dim,home,pos,child,age);}
    }
    record Entry(int indent,Person data){}
    record Cemetery(String dim,BlockPos panel,BlockPos a,BlockPos b){
        BlockPos center(){return new BlockPos((a.getX()+b.getX())/2,a.getY(),(a.getZ()+b.getZ())/2);}
        boolean contains(BlockPos p){return p.getX()>=Math.min(a.getX(),b.getX())&&p.getX()<=Math.max(a.getX(),b.getX())
            &&p.getZ()>=Math.min(a.getZ(),b.getZ())&&p.getZ()<=Math.max(a.getZ(),b.getZ());}
        boolean sameSite(Cemetery o){return dim.equals(o.dim)&&panel.equals(o.panel);}
        boolean overlaps(Cemetery o){
            return dim.equals(o.dim)&&a.getY()==o.a.getY()&&
                Math.max(Math.min(a.getX(),b.getX()),Math.min(o.a.getX(),o.b.getX()))<=Math.min(Math.max(a.getX(),b.getX()),Math.max(o.a.getX(),o.b.getX()))&&
                Math.max(Math.min(a.getZ(),b.getZ()),Math.min(o.a.getZ(),o.b.getZ()))<=Math.min(Math.max(a.getZ(),b.getZ()),Math.max(o.a.getZ(),o.b.getZ()));
        }
    }
    static CivicBook get(ServerLevel level){return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,"wapiticraft_settlers_civic");}
    long epoch(){return epoch;}
    int flagDays(){return days;}
    boolean setFlagDays(int n){
        if(n<1||n>FLAG_MAX)return false;
        days=n;setDirty();return true;
    }
    static long day(ServerLevel level){return Math.max(0,Math.floorDiv(level.getServer().overworld().getDayTime(),24000L));}
    private static String dim(ServerLevel level){return level.dimension().location().toString();}

    void seen(ServerLevel level,Resident r,boolean knownBirth){
        var profile=r.profile();
        var id=r.getUUID();
        var previous=people.get(id);
        if(previous!=null&&!previous.alive())return;
        var bond=SettlerCouples.get(level).bond(id);
        var bed=SettlerBeds.get(level).claimOf(id);
        BlockPos at=bed!=null&&bed.dimension().equals(level.dimension())?bed.pos():r.blockPosition();
        if(bed==null&&previous!=null&&previous.dim.equals(dim(level))&&previous.home.distSqr(at)<64)at=previous.home;
        var row=new Person(id,r.getName().getString(),profile.parentA(),profile.parentB(),
            bond!=null?bond.partner():previous==null?null:previous.partner,
            previous==null?(knownBirth?day(level):-1):previous.birth,
            previous==null?-1:previous.union,-1,"",dim(level),at.immutable(),null,r.isBaby(),r.age().days());
        if(!row.equals(previous)){people.put(id,row);setDirty();}
    }
    void union(ServerLevel level,Resident a,Resident b){
        var key=UnionKey.of(a.getUUID(),b.getUUID());
        unions.putIfAbsent(key,new Union(key,day(level),-1));setDirty();
        for(var r:List.of(a,b)){
            seen(level,r,false);
            var v=people.get(r.getUUID());
            if(v!=null&&v.alive()){
                people.put(v.id,new Person(v.id,v.name,v.first,v.second,v.partner,v.birth,day(level),v.death,v.cause,v.dim,v.home,v.grave,v.child,v.age));
                setDirty();
            }
        }
    }
    void death(ServerLevel level,Resident r,DamageSource source){
        seen(level,r,false);
        var row=people.get(r.getUUID());
        if(row!=null&&row.alive()){
            String cause=source.typeHolder().unwrapKey().map(k->k.location().toString()).orElse("minecraft:generic");
            long date=day(level);
            people.put(row.id,row.dead(date,cause));
            if(row.partner!=null&&!row.id.equals(row.partner)){
                var key=UnionKey.of(row.id,row.partner);
                var union=unions.get(key);
                if(union==null||union.end<0)unions.put(key,new Union(key,union==null?row.union:union.start,date));
            }
            portraits.put(row.id,r.lifeStory().freeze(r,this,row,level));
            setDirty();
        }
    }
    int reset(ServerLevel level){
        // The epoch is the authoritative tombstone for unloaded residents, without loading a single chunk.
        int known=aliveCount();
        epoch++;
        var old=new ArrayList<>(people.values());
        people.clear();
        adoptions.clear();
        portraits.clear();
        unions.clear();
        Colony.get(level).retireFlags();
        SettlerBeds.get(level).clearClaims();
        SettlerCouples.get(level).clearRecords();
        SettlerFamilies.get(level).clearRecords();
        setDirty();
        for(var record:old)if(record.grave()!=null)
            for(ServerLevel world:level.getServer().getAllLevels())
                if(dim(world).equals(record.dim())&&world.hasChunkAt(record.grave())
                    &&world.getBlockEntity(record.grave()) instanceof GraveMarker.Data data&&record.id().equals(data.owner))
                    world.removeBlock(record.grave(),false);
        for(ServerLevel world:level.getServer().getAllLevels()){
            List<Resident> living=new ArrayList<>();
            for(Entity e:world.getAllEntities())if(e instanceof Resident r&&r.isAlive())living.add(r);
            living.forEach(r->r.adminRemove(world));
            HouseholdStock.clearLoadedForEpoch(world);
        }
        return known;
    }
    int aliveCount(){return (int)people.values().stream().filter(Person::alive).count();}
    private Predicate<Person> local(ServerLevel level,BlockPos at){
        return r->r.dim.equals(dim(level))&&r.home.distSqr(at)<=VILLAGE_RANGE*VILLAGE_RANGE;
    }
    int localCount(ServerLevel level,BlockPos panel){return (int)people.values().stream().filter(local(level,panel)).filter(Person::alive).count();}
    Person person(UUID id){return id==null?null:people.get(id);}
    String name(UUID id){var p=person(id);return p==null?"":p.name;}
    Adoption adoption(UUID id){return adoptions.get(id);}
    void adopt(ServerLevel level,Resident child,Resident a,Resident b){
        seen(level,a,false);seen(level,b,false);seen(level,child,false);
        adoptions.put(child.getUUID(),new Adoption(a.getUUID(),b.getUUID(),day(level)));
        setDirty();
    }
    private Set<UUID> parents(UUID id,UUID one,UUID two){
        var all=new HashSet<UUID>();
        if(one!=null)all.add(one);if(two!=null)all.add(two);
        var adoption=adoption(id);
        if(adoption!=null){all.add(adoption.first);all.add(adoption.second);}
        return all;
    }
    boolean parentRelated(UUID a,UUID b,ResidentProfile aa,ResidentProfile bb){
        return parentRelated(a,b,parents(a,aa.parentA(),aa.parentB()),parents(b,bb.parentA(),bb.parentB()));
    }
    boolean parentRelated(Person a,Person b){
        return parentRelated(a.id,b.id,parents(a.id,a.first,a.second),parents(b.id,b.first,b.second));
    }
    private boolean parentRelated(UUID a,UUID b,Set<UUID> pa,Set<UUID> pb){
        return pa.contains(b)||pb.contains(a)||!Collections.disjoint(pa,pb);
    }
    List<Entry> tree(ServerLevel level,BlockPos panel,boolean admin){
        Map<UUID,Person> visible=new HashMap<>();
        people.values().stream().filter(admin?r->true:local(level,panel)).forEach(p->visible.put(p.id,p));
        var queue=new ArrayDeque<>(visible.values());
        while(!queue.isEmpty()){
            var v=queue.remove();
            for(UUID id:parents(v.id,v.first,v.second)){
                var parent=person(id);
                if(parent!=null&&visible.putIfAbsent(parent.id,parent)==null)queue.add(parent);
            }
        }
        var roots=new ArrayList<Person>();
        Map<UUID,List<Person>> children=new HashMap<>();
        for(var p:visible.values()){
            var adopted=adoption(p.id);
            UUID chosen=adopted!=null&&visible.containsKey(adopted.first)?adopted.first
                :adopted!=null&&visible.containsKey(adopted.second)?adopted.second
                :visible.containsKey(p.first)?p.first:p.second;
            if(chosen==null||chosen.equals(p.id)||!visible.containsKey(chosen))roots.add(p);
            else children.computeIfAbsent(chosen,k->new ArrayList<>()).add(p);
        }
        Comparator<Person> order=Comparator.comparing(Person::name,String.CASE_INSENSITIVE_ORDER).thenComparing(Person::id);
        roots.sort(order);children.values().forEach(list->list.sort(order));
        var result=new ArrayList<Entry>();var done=new HashSet<UUID>();
        for(var p:roots)visit(p,0,children,done,result);
        visible.values().stream().sorted(order).forEach(p->visit(p,0,children,done,result));
        return result;
    }
    private static void visit(Person p,int indent,Map<UUID,List<Person>> branches,Set<UUID> done,List<Entry> out){
        if(!done.add(p.id))return;
        out.add(new Entry(indent,p));
        if(indent>=64)return;
        for(var q:branches.getOrDefault(p.id,List.of()))visit(q,indent+1,branches,done,out);
    }
    Cemetery cemetery(ServerLevel level,BlockPos panel){return cemeteries.get(dim(level)+"/"+panel.asLong());}
    String cemetery(ServerLevel level,BlockPos panel,BlockPos a,BlockPos b){
        if(a.getY()!=b.getY())return "grave_floor";
        int w=Math.abs(a.getX()-b.getX())+1,d=Math.abs(a.getZ()-b.getZ())+1;
        if(w<2||d<2||w>24||d>24||!a.closerThan(panel,49)||!b.closerThan(panel,49))return "grave_size";
        var zone=new Cemetery(dim(level),panel.immutable(),a.immutable(),b.immutable());
        if(cemeteries.values().stream().anyMatch(o->!o.sameSite(zone)&&o.overlaps(zone)))return "grave_overlap";
        cemeteries.put(dim(level)+"/"+panel.asLong(),zone);setDirty();return "grave_saved";
    }
    void setGrave(Person p,BlockPos pos){people.put(p.id,p.graveAt(pos.immutable()));setDirty();}
    private static UUID uuid(CompoundTag tag,String key){return tag.hasUUID(key)?tag.getUUID(key):null;}
    private static void uuid(CompoundTag tag,String key,UUID id){if(id!=null)tag.putUUID(key,id);}
    static CivicBook load(CompoundTag tag,HolderLookup.Provider provider){
        var book=new CivicBook();
        book.epoch=Math.max(0,tag.getLong("Epoch"));
        if(tag.contains("FlagDays",Tag.TAG_INT))book.days=Math.clamp(tag.getInt("FlagDays"),1,FLAG_MAX);
        for(Tag raw:tag.getList("People",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;
            if(!row.hasUUID("ID"))continue;
            var id=row.getUUID("ID");
            book.people.put(id,new Person(id,row.getString("Name"),uuid(row,"First"),uuid(row,"Second"),uuid(row,"Partner"),
                row.getLong("Birth"),row.getLong("Union"),row.getLong("Death"),row.getString("Cause"),row.getString("Dimension"),
                BlockPos.of(row.getLong("Home")),row.contains("Grave",Tag.TAG_LONG)?BlockPos.of(row.getLong("Grave")):null,row.getBoolean("Child"),
                row.contains("Age",Tag.TAG_INT)?row.getInt("Age"):-1));
        }
        for(Tag raw:tag.getList("Portraits",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;
            var owner=row.hasUUID("Owner")?book.person(row.getUUID("Owner")):null;
            if(owner!=null&&!owner.alive())book.portraits.putIfAbsent(owner.id,LifeStory.Archive.load(row));
        }
        for(Tag raw:tag.getList("Unions",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;
            var a=uuid(row,"First");var b=uuid(row,"Second");
            if(a==null||b==null||a.equals(b))continue;
            var key=UnionKey.of(a,b);
            book.unions.putIfAbsent(key,new Union(key,row.getLong("Start"),row.getLong("End")));
        }
        // Existing worlds only saved the partner on each person's card.
        for(var r:book.people.values()){
            var q=book.person(r.partner);
            if(q==null||q.id.equals(r.id))continue;
            var key=UnionKey.of(r.id,q.id);
            long end=r.alive()?q.death:q.alive()?r.death:Math.min(r.death,q.death);
            book.unions.putIfAbsent(key,new Union(key,r.union,end));
        }
        for(Tag raw:tag.getList("Adoptions",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;
            if(!row.hasUUID("Child")||!row.hasUUID("First")||!row.hasUUID("Second"))continue;
            UUID child=row.getUUID("Child"),a=row.getUUID("First"),b=row.getUUID("Second");
            if(!child.equals(a)&&!child.equals(b)&&!a.equals(b))book.adoptions.put(child,new Adoption(a,b,row.getLong("Day")));
        }
        for(Tag raw:tag.getList("Cemeteries",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;
            var zone=new Cemetery(row.getString("Dimension"),BlockPos.of(row.getLong("Panel")),BlockPos.of(row.getLong("A")),BlockPos.of(row.getLong("B")));
            book.cemeteries.put(zone.dim+"/"+zone.panel.asLong(),zone);
        }
        return book;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider provider){
        tag.putLong("Epoch",epoch);tag.putInt("FlagDays",days);
        var rows=new ListTag();
        for(var r:people.values()){
            var row=new CompoundTag();row.putUUID("ID",r.id);row.putString("Name",r.name);
            uuid(row,"First",r.first);uuid(row,"Second",r.second);uuid(row,"Partner",r.partner);
            row.putLong("Birth",r.birth);row.putLong("Union",r.union);row.putLong("Death",r.death);row.putString("Cause",r.cause);
            row.putString("Dimension",r.dim);row.putLong("Home",r.home.asLong());row.putBoolean("Child",r.child);
            if(r.age>=0)row.putInt("Age",r.age);
            if(r.grave!=null)row.putLong("Grave",r.grave.asLong());
            rows.add(row);
        }
        tag.put("People",rows);
        var memorials=new ListTag();
        portraits.forEach((id,p)->{var row=p.save();row.putUUID("Owner",id);memorials.add(row);});
        tag.put("Portraits",memorials);
        var history=new ListTag();
        for(var u:unions.values()){
            var row=new CompoundTag();row.putUUID("First",u.pair.a);row.putUUID("Second",u.pair.b);
            row.putLong("Start",u.start);row.putLong("End",u.end);history.add(row);
        }
        tag.put("Unions",history);
        var adopted=new ListTag();
        adoptions.forEach((child,a)->{
            var row=new CompoundTag();row.putUUID("Child",child);row.putUUID("First",a.first);
            row.putUUID("Second",a.second);row.putLong("Day",a.day);adopted.add(row);
        });
        tag.put("Adoptions",adopted);
        var cem=new ListTag();
        for(var c:cemeteries.values()){
            var row=new CompoundTag();row.putString("Dimension",c.dim);row.putLong("Panel",c.panel.asLong());
            row.putLong("A",c.a.asLong());row.putLong("B",c.b.asLong());cem.add(row);
        }
        tag.put("Cemeteries",cem);
        return tag;
    }
}
