package fr.wapiticraft.settlers.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.function.ToIntBiFunction;
import java.util.Comparator;
import java.util.LinkedHashMap;

/** Small, deterministic capacity planner. A household travels as one unit. */
public final class YuleInvitations {
    public static final int CAPACITY=6;
    private YuleInvitations() {}
    public record Household(UUID host,List<UUID> guests,boolean solitary,boolean grumpy){
        public Household { guests=List.copyOf(guests); }
        public boolean valid(){
            return !guests.isEmpty() && guests.size()<=CAPACITY && guests.contains(host)
                && new HashSet<>(guests).size()==guests.size()&&(!solitary||guests.size()==1);
        }
    }
    public record Party(UUID host,List<UUID> guests,boolean prefersRestaurant){
        public Party { guests=List.copyOf(guests); }
    }
    public static int grumpQuota(int singles){return singles==0?0:1+(singles-1)/16;}
    public static int restaurantQuota(int homes){return homes/2;}
    public static List<Party> plan(List<Household> households,long evening,BiPredicate<Household,Household> compatible,
            Predicate<Household> regularDiner,ToIntBiFunction<Household,Household> friendship){
        var parties=new ArrayList<Party>();Set<UUID> assigned=new HashSet<>();
        var candidates=households.stream().filter(Household::valid).filter(h->!h.grumpy()).toList();
        var hosts=candidates.stream().filter(h->!h.solitary()).toList();
        var restaurant=new HashSet<UUID>();
        hosts.stream().filter(regularDiner)
            .sorted(Comparator.comparingLong(h->Long.rotateLeft(h.host().getLeastSignificantBits()^evening*0x9e3779b97f4a7c15L,23)))
            .limit(hosts.size()/3).forEach(h->restaurant.add(h.host()));
        var homes=new LinkedHashMap<Household,ArrayList<UUID>>();
        for(var host:hosts){
            if(restaurant.contains(host.host()))continue;
            homes.put(host,new ArrayList<>(host.guests()));assigned.addAll(host.guests());
        }
        // One round for every family before anyone takes a second single guest.
        for(int round=0;round<CAPACITY;round++){
            for(var entry:homes.entrySet()){
                var invite=entry.getValue();if(invite.size()>=CAPACITY)continue;
                var home=entry.getKey();
                candidates.stream().filter(h->h.solitary()&&!assigned.contains(h.host())&&compatible.test(home,h))
                    .filter(h->friendship.applyAsInt(home,h)>0)
                    .max(Comparator.<Household>comparingInt(h->friendship.applyAsInt(home,h))
                        .thenComparingLong(h->Long.rotateLeft(h.host().getMostSignificantBits()^evening,11)))
                    .ifPresent(h->{invite.add(h.host());assigned.add(h.host());});
            }
        }
        // Keep the familiar option for two small families to celebrate together,
        // but only after giving their single friends the available places.
        for(var home:homes.keySet()){
            var invited=homes.get(home);
            if(invited.isEmpty()||Math.floorMod(home.host().getMostSignificantBits()+evening,3)!=0)continue;
            boolean later=false;
            for(var other:homes.keySet()){
                if(!later){later=other.equals(home);continue;}
                var otherMembers=homes.get(other);
                if(otherMembers.isEmpty()||invited.size()+otherMembers.size()>CAPACITY||!compatible.test(home,other))continue;
                invited.addAll(otherMembers);otherMembers.clear();break;
            }
        }
        homes.forEach((home,members)->{if(!members.isEmpty())parties.add(new Party(home.host(),members,false));});
        hosts.stream().filter(h->restaurant.contains(h.host())).forEach(h->parties.add(new Party(h.host(),h.guests(),true)));
        return List.copyOf(parties);
    }
}
