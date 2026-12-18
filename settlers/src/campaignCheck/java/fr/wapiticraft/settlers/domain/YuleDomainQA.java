package fr.wapiticraft.settlers.domain;

import java.time.*;
import java.util.*;
public class YuleDomainQA{
 public static void main(String[] args){
   for(String s:List.of("2026-12-19","2027-01-04","2027-03-06")) assert YuleCalendar.season(LocalDate.parse(s)).isEmpty();
   for(String s:List.of("2026-12-20","2026-12-31","2027-01-01","2027-01-03")) assert YuleCalendar.season(LocalDate.parse(s)).orElseThrow()==2026;
   var area=YuleFootprint.between(-4,-4,4,6); assert area.width()==9 && area.minZ()==-3 && area.height()==15;
   assert area.equals(YuleFootprint.between(4,6,-4,-4));
   assert YuleFootprint.between(0,0,5,40).width()==6;
   assert YuleFootprint.between(0,0,40,80).width()==15;
   assert YuleCalendar.date(Instant.parse("2026-12-20T02:00:00Z"),ZoneId.of("America/Toronto"),null).getDayOfMonth()==19;
   var random=new Random(4026);
   for(int run=0;run<1000;run++){
     var households=new ArrayList<YuleInvitations.Household>();
     for(int g=0;g<10;g++){
       var members=new ArrayList<UUID>();
       for(int n=random.nextInt(1,5);n>0;n--)members.add(new UUID(random.nextLong(),random.nextLong()));
       households.add(new YuleInvitations.Household(members.getFirst(),members,members.size()==1,members.size()==1&&random.nextInt(3)==0));
     }
     var parties=YuleInvitations.plan(households,run,(a,b)->true,h->h.host().getLeastSignificantBits()%3==0,(a,b)->10);
     var used=new HashSet<UUID>();
     long dining=parties.stream().filter(YuleInvitations.Party::prefersRestaurant).count();
     assert dining<=households.stream().filter(h->!h.solitary()).count()/3;
     for(var party:parties){
       if(party.prefersRestaurant()){
         assert party.host().getLeastSignificantBits()%3==0;
         assert party.guests().equals(households.stream().filter(h->h.host().equals(party.host())).findFirst().orElseThrow().guests());
       }
     }
     for(var p:parties){
       assert p.guests().size()<=6 && p.guests().contains(p.host());
       for(var who:p.guests())assert used.add(who);
       for(var house:households){
         if(!Collections.disjoint(house.guests(),p.guests()))assert !house.grumpy()&&p.guests().containsAll(house.guests());
       }
     }
   }
   assert YuleInvitations.grumpQuota(0)==0&&YuleInvitations.grumpQuota(1)==1&&YuleInvitations.grumpQuota(16)==1&&YuleInvitations.grumpQuota(17)==2;
   assert YuleInvitations.restaurantQuota(0)==0&&YuleInvitations.restaurantQuota(1)==0&&YuleInvitations.restaurantQuota(2)==1;
   UUID host=new UUID(0,1), spouse=new UUID(0,2), friend=new UUID(0,3), grump=new UUID(0,4), distant=new UUID(0,5);
   var family=new YuleInvitations.Household(host,List.of(host,spouse),false,false);
   var single=new YuleInvitations.Household(friend,List.of(friend),true,false);
   var refused=new YuleInvitations.Household(grump,List.of(grump),true,true);
   var stranger=new YuleInvitations.Household(distant,List.of(distant),true,false);
   var invitations=YuleInvitations.plan(List.of(family,single,refused,stranger),1,(a,b)->true,h->true,(a,b)->b.equals(stranger)?0:10);
   assert invitations.size()==1&&invitations.getFirst().guests().equals(List.of(host,spouse,friend));
   var converted=new YuleInvitations.Household(grump,List.of(grump),true,false);
   assert YuleInvitations.plan(List.of(family,single,converted),1,(a,b)->true,h->false,(a,b)->10).getFirst().guests().contains(grump);
   System.out.println("Yule: calendar, footprint and 1,000 party scenarios passed.");
 }
}
