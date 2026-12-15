package fr.wapiticraft.settlers;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** A short, daytime family outing. Reservations aren't persistent and never load chunks. */
final class FamilyTable {
    private static final Map<ServerLevel,Map<UUID,FamilyTable>> TABLES=new WeakHashMap<>();
    private final java.lang.ref.WeakReference<ShopMarker> venueRef;
    ShopMarker venue(){return venueRef.get();}
    final Map<UUID,BlockPos> seats;
    private final Set<UUID> seated=new HashSet<>();
    private final UUID child;
    private final long deadline;
    long ready;
    private boolean finished;
    private FamilyTable(ShopMarker venue,Map<UUID,BlockPos> seats,UUID child,long deadline){
        this.venueRef=new java.lang.ref.WeakReference<>(venue);this.seats=Map.copyOf(seats);this.child=child;this.deadline=deadline;
    }

    static FamilyTable find(ServerLevel level,Resident r){
        var tables=TABLES.computeIfAbsent(level,s->new HashMap<>());
        var prior=tables.get(r.getUUID());
        if(prior!=null){
            if(prior.active(level)){
                prior.seats.forEach((who,pos)->VenueDirectory.get(level).reserve(pos,who,level.getGameTime()));
                return prior;
            }
            prior.finish(level);
        }
        long dayTick=Math.floorMod(level.getDayTime(),24_000);
        if(r.isBaby()||dayTick<2200||dayTick>10000||!available(r)
            ||r.hunger().points()>15||r.interest().nextMeal()>level.getGameTime())return null;
        var families=SettlerFamilies.get(level);
        var child=families.childOf(level,r);
        var other=SettlerCouples.get(level).nearbyPartner(r,level);
        var nursery=families.nurseryOf(level,r);
        if(child==null||other==null||nursery==null||!available(child)||!available(other)
            ||r.getUUID().compareTo(other.getUUID())>0||tables.containsKey(other.getUUID())||tables.containsKey(child.getUUID())
            ||r.interest().returningHome()||other.interest().returningHome()
            ||!nursery.closerThan(r.blockPosition(),9)||!nursery.closerThan(other.blockPosition(),9)
            ||!nursery.closerThan(child.blockPosition(),9)
            ||other.hunger().urgent()||child.hunger().urgent()||r.hunger().urgent()
            ||!r.shopLife().familyMealDue(level.getGameTime())||!other.shopLife().familyMealDue(level.getGameTime()))return null;
        var venues=VenueDirectory.get(level);
        var restaurants=ShopDirectory.get(level).nearby(level,nursery,32).stream()
            .filter(s->s.category()==ShopCategory.RESTAURANT).limit(3).toList();
        for(var restaurant:restaurants){
            int portions=ShopDirectory.get(level).shelves(level,restaurant,nursery).stream().limit(12)
                .mapToInt(s->s.portions(stack->stack.has(DataComponents.FOOD))).sum();
            if(portions<3)continue;
            var seats=venues.seats(level,restaurant,nursery,false).stream()
                .filter(p->!venues.reserved(p,level.getGameTime())
                    &&!com.simibubi.create.content.contraptions.actors.seat.SeatBlock.isSeatOccupied(level,p)).limit(18).toList();
            for(var first:seats){
                var group=seats.stream().filter(p->p.getY()==first.getY()&&p.closerThan(first,4)).limit(3).toList();
                if(group.size()<3)continue;
                if(!reachable(r,level,restaurant)||!reachable(other,level,restaurant)||!reachable(child,level,restaurant))break;
                var table=new FamilyTable(restaurant,Map.of(r.getUUID(),group.get(0),
                    other.getUUID(),group.get(1),child.getUUID(),group.get(2)),child.getUUID(),level.getGameTime()+950);
                table.seats.forEach((who,pos)->{venues.reserve(pos,who,level.getGameTime());tables.put(who,table);});
                r.shopLife().familyMeal(level.getGameTime());other.shopLife().familyMeal(level.getGameTime());
                return table;
            }
        }
        return null;
    }
    private static boolean reachable(Resident r,ServerLevel level,ShopMarker venue){
        if(venue.inside(r.blockPosition())||r.position().distanceToSqr(Vec3.atBottomCenterOf(venue.entry()))<1.25)return true;
        var path=SettlerTravel.route(r,venue.entry());return path!=null&&path.canReach();
    }
    private static boolean available(Resident r){
        return r.isAlive()&&!r.isSleeping()&&!r.isTalking()&&!r.isPassenger()&&!r.isInWaterOrBubble();
    }
    boolean active(ServerLevel level){
        var venue=venue();
        if(venue==null)return false;
        if(finished||level.getGameTime()>=deadline||SettlerBedGoal.bedtime(level)
            ||!level.hasChunkAt(venue.getBlockPos())||level.getBlockEntity(venue.getBlockPos())!=venue||!venue.enabled())return false;
        for(var who:seats.keySet()){
            if(!(level.getEntity(who) instanceof Resident r)||!r.isAlive()||r.isSleeping()||r.isInWaterOrBubble()
                ||who.equals(child)!=r.isBaby())return false;
        }
        return true;
    }
    void arrive(Resident r,long now){
        seated.add(r.getUUID());
        if(seated.size()==seats.size()&&ready==0)ready=now;
    }
    void finish(ServerLevel level){
        if(finished)return;
        finished=true;
        var index=TABLES.get(level);
        var venue=venue();
        seats.forEach((who,pos)->{
            if(index!=null)index.remove(who,this);
            VenueDirectory.get(level).release(pos,who);
            if(level.getEntity(who) instanceof Resident r&&r.isAlive()){
                if(who.equals(child)&&r.isBaby()&&r.childhood()!=null)r.beginCradleArrival();
                else if(!r.isBaby()&&venue!=null)r.interest().returnFrom(venue);
            }
        });
    }
}
