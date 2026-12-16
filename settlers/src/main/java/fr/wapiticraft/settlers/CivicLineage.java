package fr.wapiticraft.settlers;

import java.util.*;

/** Presentation graph for the civic panel. It never mutates the family registry. */
final class CivicLineage {
    record Family(UUID id, CivicBook.Person first, CivicBook.Person spouse,long start,long end) {}
    private final Map<UUID,Family> units=new LinkedHashMap<>();
    private final Map<UUID,List<UUID>> branches=new HashMap<>();
    private final Map<UUID,Map<UUID,Integer>> entries=new HashMap<>();
    private final List<UUID> roots=new ArrayList<>();

    CivicLineage(List<CivicBook.Entry> entries, java.util.function.Function<UUID,CivicBook.Adoption> adoption,Collection<CivicBook.Union> unions) {
        var ordering=Comparator.comparingLong((CivicBook.Person p)->p.birth()<0?Long.MAX_VALUE:p.birth())
            .thenComparing(CivicBook.Person::name,String.CASE_INSENSITIVE_ORDER).thenComparing(CivicBook.Person::id);
        var people=new HashMap<UUID,CivicBook.Person>();
        for(var entry:entries)people.put(entry.data().id(),entry.data());
        var sorted=people.values().stream().sorted(ordering).toList();
        var groupOf=new HashMap<UUID,UUID>();
        var exact=new HashMap<CivicBook.UnionKey,UUID>();
        var partners=new HashMap<UUID,List<CivicBook.Union>>();
        for(var u:unions.stream().sorted(Comparator.comparingLong(CivicBook.Union::start)
                .thenComparing(u->u.pair().a()).thenComparing(u->u.pair().b())).toList()){
            var a=people.get(u.pair().a());var b=people.get(u.pair().b());
            if(a==null||b==null)continue;
            partners.computeIfAbsent(a.id(),k->new ArrayList<>()).add(u);
            partners.computeIfAbsent(b.id(),k->new ArrayList<>()).add(u);
        }
        for(var person:sorted){
            var history=partners.get(person.id());
            if(history==null){
                units.put(person.id(),new Family(person.id(),person,null,-1,-1));groupOf.put(person.id(),person.id());
                continue;
            }
            for(var u:history){
                var a=people.get(u.pair().a());var b=people.get(u.pair().b());
                var id=exact.computeIfAbsent(u.pair(),key->UUID.nameUUIDFromBytes(
                    ("wapiticraft:union:"+key.a()+":"+key.b()).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                if(ordering.compare(a,b)>0){var swap=a;a=b;b=swap;}
                units.putIfAbsent(id,new Family(id,a,b,u.start(),u.end()));
                groupOf.putIfAbsent(person.id(),id);
            }
        }
        var parent=new HashMap<UUID,Set<UUID>>();
        for(var family:units.values()){
            var mine=family.id();
            var first=new LinkedHashSet<UUID>();var other=new LinkedHashSet<UUID>();
            findParents(first,family.first(),adoption,groupOf,exact,mine);
            if(family.spouse()!=null)findParents(other,family.spouse(),adoption,groupOf,exact,mine);
            var options=new LinkedHashSet<>(first);options.addAll(other);
            for(UUID possible:options){
                // Corrupt saved parent chains can't make a family disappear or cause recursion loops.
                if(!reaches(possible,mine,parent)){
                    parent.computeIfAbsent(mine,k->new LinkedHashSet<>()).add(possible);
                    int side=family.spouse()==null||first.contains(possible)&&other.contains(possible)
                        ?0:first.contains(possible)?1:2;
                    this.entries.computeIfAbsent(possible,k->new HashMap<>()).put(mine,side);
                }
            }
        }
        for(UUID id:units.keySet()){
            var parents=parent.get(id);
            if(parents==null)roots.add(id);
            else for(UUID p:parents)branches.computeIfAbsent(p,k->new ArrayList<>()).add(id);
        }
    }
    private static boolean reaches(UUID start,UUID target,Map<UUID,Set<UUID>> parents){
        var seen=new HashSet<UUID>();
        var next=new ArrayDeque<UUID>();next.add(start);
        while(!next.isEmpty()){
            var id=next.removeFirst();
            if(id.equals(target))return true;
            if(seen.add(id))next.addAll(parents.getOrDefault(id,Set.of()));
        }
        return false;
    }
    private static void findParents(Set<UUID> out,CivicBook.Person p,java.util.function.Function<UUID,CivicBook.Adoption> adoption,
                                    Map<UUID,UUID> groups,Map<CivicBook.UnionKey,UUID> exact,UUID self){
        addParents(out,p.first(),p.second(),groups,exact,self);
        var adopted=adoption.apply(p.id());
        if(adopted!=null)addParents(out,adopted.first(),adopted.second(),groups,exact,self);
    }
    private static void addParents(Set<UUID> out,UUID a,UUID b,Map<UUID,UUID> groups,
                                   Map<CivicBook.UnionKey,UUID> exact,UUID self){
        var pair=a==null||b==null?null:exact.get(CivicBook.UnionKey.of(a,b));
        if(pair!=null){if(!self.equals(pair))out.add(pair);return;}
        var left=groups.get(a);var right=groups.get(b);
        if(left!=null&&!left.equals(self))out.add(left);
        if(right!=null&&!right.equals(self))out.add(right);
    }
    List<UUID> roots(){return Collections.unmodifiableList(roots);}
    int incoming(UUID parent,UUID child){return entries.getOrDefault(parent,Map.of()).getOrDefault(child,0);}
    Family family(UUID id){return units.get(id);}
    List<UUID> children(UUID id){return branches.getOrDefault(id,List.of());}
}
