package fr.wapiticraft.settlers;

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import fr.wapiticraft.settlers.domain.YuleInvitations;
import fr.wapiticraft.settlers.domain.YuleHours;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.phys.AABB;

final class YuleParties {
    private static final WeakHashMap<ServerLevel,YuleParties> INDEX=new WeakHashMap<>();
    private static final boolean TRACE=Boolean.getBoolean("wapiticraft.yule.trace");
    private static void trace(String line){if(TRACE)com.mojang.logging.LogUtils.getLogger().info("[Yule QA] {}",line);}
    private final Map<UUID,Party> byGuest=new HashMap<>();
    private final Set<Party> active=Collections.newSetFromMap(new IdentityHashMap<>());
    private long day=Long.MIN_VALUE;
    private int season=Integer.MIN_VALUE;
    private long retryGathering;
    private int homeParties, restaurantParties;
    private long mealDay=Long.MIN_VALUE;
    private int ordinaryMask;
    static YuleParties get(ServerLevel level){return INDEX.computeIfAbsent(level,l->new YuleParties());}
    record Place(BlockPos aim,BlockPos seat){}
    record HomeSeat(BlockPos seat,BlockPos approach){}
    static Direction front(ServerLevel l,BlockPos seat){
        return l.getBlockState(seat).getValue(BlockStateProperties.HORIZONTAL_FACING);
    }
    static DiningTop.Data tabletop(ServerLevel l,BlockPos seat){
        if(!VenueDirectory.exists(l,seat,false))return null;
        var next=seat.relative(front(l,seat));
        for(var at:List.of(next.above(),next)){
            if(l.hasChunkAt(at)&&l.getBlockEntity(at) instanceof DiningTop.Data top)return top;
        }
        return null;
    }
    private static boolean openFloor(ServerLevel l,BlockPos at){
        return l.hasChunkAt(at)&&l.getBlockState(at).getCollisionShape(l,at).isEmpty()
            &&l.getBlockState(at.above()).getCollisionShape(l,at.above()).isEmpty();
    }
    static List<HomeSeat> homeSeats(ServerLevel l,Set<BlockPos> room,BlockPos anchor){
        var seats=new LinkedHashMap<BlockPos,HomeSeat>();
        var venues=VenueDirectory.get(l);
        for(var at:room.stream().sorted(Comparator.comparingDouble((BlockPos k)->k.distSqr(anchor)).thenComparing(BlockPos::compareTo)).toList()){
            if(!openFloor(l,at))continue;
            for(var dir:Direction.Plane.HORIZONTAL){
                var seat=at.relative(dir);
                if(seats.containsKey(seat)||tabletop(l,seat)==null||dir==front(l,seat).getOpposite()
                    ||venues.reserved(seat,l.getGameTime())||SeatBlock.isSeatOccupied(l,seat))continue;
                seats.put(seat,new HomeSeat(seat,at));
            }
        }
        return List.copyOf(seats.values());
    }
    private record HelloPair(UUID first,UUID second){}
    record Group(Resident host,List<Resident> guests,BlockPos home,HouseholdStock fridge,List<BlockPos> floor){}
    static final class Party {
        final int season;
        final boolean festive;
        final UUID host;
        final BlockPos anchor;
        final BlockPos venue,fridge;
        final Map<UUID,Place> guests;
        final Map<UUID,UUID> escorts;
        final Set<BlockPos> room;
        final double focusX,focusZ;
        final Set<UUID> present=new HashSet<>(),fed=new HashSet<>(),offered=new HashSet<>();
        final Set<HelloPair> greeted=new HashSet<>();
        ItemStack roast=ItemStack.EMPTY;
        final long arriveBy,maxEnd;
        long dinner=-1;
        int roastServings;
        boolean playbackTried,parcelsShown,photoTaken;
        final Set<UUID> childrenGifted=new HashSet<>(),adultsGifted=new HashSet<>(),cheered=new HashSet<>();
        final Map<UUID,Integer> restLogged=new HashMap<>();
        long evening;
        BlockPos recordsAt,jukeboxAt;
        UUID recordOwner;
        ItemStack loan=ItemStack.EMPTY;
        Party(int season,UUID host,BlockPos anchor,BlockPos venue,BlockPos fridge,Map<UUID,Place> guests,Map<UUID,UUID> escorts,Set<BlockPos> room,long now){
            this.season=season;this.festive=season!=Integer.MIN_VALUE;this.host=host;this.anchor=anchor;this.venue=venue;this.fridge=fridge;
            this.guests=new LinkedHashMap<>(guests);this.escorts=new HashMap<>(escorts);this.room=Set.copyOf(room);
            this.focusX=guests.values().stream().mapToDouble(p->p.aim().getX()+.5).average().orElse(anchor.getX()+.5);
            this.focusZ=guests.values().stream().mapToDouble(p->p.aim().getZ()+.5).average().orElse(anchor.getZ()+.5);this.arriveBy=now+(festive?1000:470);this.maxEnd=now+(festive?3000:680);
        }
        boolean alive(ServerLevel level){return get(level).active.contains(this);}
        boolean isDiningOut(){return venue!=null;}
    }
    Party forGuest(Resident r){return byGuest.get(r.getUUID());}
    void register(Party p){active.add(p);for(var id:p.guests.keySet())byGuest.put(id,p);}
    static boolean holdsBed(ServerLevel l,Resident r){
        var p=get(l).forGuest(r);
        return p!=null&&p.guests.containsKey(r.getUUID())&&!r.hunger().urgent()&&p.alive(l)&&!childRest(l,r);
    }
    private static void releaseChildSeat(ServerLevel l,Resident r,Place place){
        var chair=place.seat();
        r.stopRiding();
        if(!VenueDirectory.exists(l,chair,false))return;
        var face=front(l,chair);
        // The dining approach can be beside a table leg, where a child gets wedged.
        // Prefer the free aisle behind the chair, then try either side.
        var candidates=List.of(chair.relative(face.getOpposite()),chair.relative(face.getClockWise()),
            chair.relative(face.getCounterClockWise()),place.aim());
        for(var step:candidates){
            if(!SettlerFamilies.walkable(l,step)||!l.getBlockState(step).getCollisionShape(l,step).isEmpty()
                    ||!step.closerThan(chair,1.6))continue;
            var centre=net.minecraft.world.phys.Vec3.atBottomCenterOf(step);
            var shape=r.getBoundingBox().move(centre.subtract(r.position()));
            if(!l.noCollision(r,shape))continue;
            r.getNavigation().stop();r.setPos(centre.x,centre.y,centre.z);
            trace("child dismounts into aisle: "+r.getName().getString()+" at "+step);
            return;
        }
    }
    static boolean childRest(ServerLevel l,Resident r){
        var p=get(l).forGuest(r);
        return r.isBaby()&&p!=null&&p.festive&&YuleHours.childRest(YuleHours.hour(l.getDayTime()));
    }
    static boolean childMaySleep(ServerLevel l,Resident r){
        var p=get(l).forGuest(r);
        return p!=null&&p.festive?childRest(l,r):SettlerBedGoal.bedtime(l);
    }
    static boolean cheered(Resident r,int year){
        var tag=r.getPersistentData();
        return tag.contains("WapitiYuleSpirit")&&tag.getInt("WapitiYuleSpirit")==year;
    }
    static void listenCheer(Resident r,int year){
        r.getPersistentData().putInt("WapitiYuleSpirit",year);
        r.interest().yuleCheer(15);
    }
    static boolean available(Resident r){
        return r.isAlive()&&!r.isSleeping()&&!r.isInWaterOrBubble()&&!r.hunger().urgent()
            &&!r.interest().migrant()&&!r.isTalking()&&r.getTarget()==null;
    }
    private static boolean canPlan(Resident r){return available(r)&&!r.isPassenger()&&!r.isVehicle();}
    static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event){
        var server=event.getServer();
        if(server.getTickCount()%20!=0)return;
        int season=YuleSeason.current(server).orElse(Integer.MIN_VALUE);
        for(var level:server.getAllLevels())get(level).tick(level,season);
    }
    private void tick(ServerLevel l,int nowSeason){
        long now=l.getGameTime();
        long worldTime=l.getDayTime();int hour=YuleHours.hour(worldTime);
        for(var p:List.copyOf(active)) {
            if((p.festive?(p.season!=nowSeason||worldTime<p.evening+YuleHours.ARRIVAL||worldTime>=p.evening+YuleHours.END):now>=p.maxEnd)||p.isDiningOut()&&venue(l,p)==null){
                finish(l,p);continue;
            }
            for(var id:p.guests.keySet())if(l.getEntity(id) instanceof Resident r&&p.festive&&r.isBaby()&&childRest(l,r)){
                var place=p.guests.get(id);
                if(r.isPassenger()&&place.seat()!=null&&r.getVehicle().blockPosition().distSqr(place.seat())<=2){
                    releaseChildSeat(l,r,place);
                }
                if(!r.isSleeping()&&!r.joiningCradle())r.beginCradleArrival();
                int phase=hour<YuleHours.CHILD_GIFTS?1:2;
                if(!Objects.equals(p.restLogged.put(id,phase),phase))trace("child leaves for the cradle: "+r.getName().getString()+" from "+r.blockPosition());
            }
            if(!reserve(l,p)){finish(l,p);continue;}
            if(!p.isDiningOut()){
                // A toddler in the room, or a guest blocked by furniture, is still at the gathering.
                for(var who:p.guests.keySet())if(l.getEntity(who) instanceof Resident guest&&available(guest)){
                    if(inRoom(l,p,guest)){
                        if(guest.isBaby()||now>=p.arriveBy)p.present.add(who);
                    }else if(now>=p.arriveBy&&!YuleVisitors.awayWithChoir(l,guest)&&!childRest(l,guest))p.present.remove(who);
                }
            }
            if(p.dinner<0&&now<p.arriveBy&&p.present.size()<p.guests.size())continue;
            // A late visitor should not cancel dinner for the family that is already there.
            for(var who:List.copyOf(p.guests.keySet())){
                if(p.festive&&l.getEntity(who) instanceof Resident r&&r.isBaby()&&hour>=YuleHours.NAP)continue;
                if(!p.present.contains(who)||!loaded(l,who))drop(l,p,who);
            }
            for(var link:List.copyOf(p.escorts.entrySet())){
                if(!p.guests.containsKey(link.getKey())){p.escorts.remove(link.getKey());continue;}
                if(p.guests.containsKey(link.getValue()))continue;
                UUID backup=null;
                for(var guest:p.present)if(l.getEntity(guest) instanceof Resident adult&&!adult.isBaby()){
                    var dependent=SettlerFamilies.get(l).childOf(l,adult);
                    if(dependent!=null&&dependent.getUUID().equals(link.getKey())){backup=guest;break;}
                }
                if(backup==null){drop(l,p,link.getKey());p.escorts.remove(link.getKey());}
                else p.escorts.put(link.getKey(),backup);
            }
            if(p.present.size()<(p.festive?2:1)||p.festive&&!p.present.contains(p.host)){finish(l,p);continue;}
            if(p.festive)for(var id:p.present)if(p.cheered.add(id)&&l.getEntity(id) instanceof Resident r)
                r.interest().yuleCheer(12);
            if(p.festive&&hour<YuleHours.DINNER)continue;
            if(p.dinner<0&&!p.isDiningOut()&&p.present.stream().anyMatch(id->l.getEntity(id) instanceof Resident r&&r.yuleGreeting()!=0))continue;
            if(p.dinner<0){p.dinner=now;trace("dinner at "+p.anchor+" with "+p.present.size()+" guests");}
            if(now-p.dinner>=(p.festive?60:35))feed(l,p);
            if(!p.festive){
                if(now-p.dinner>=120)finish(l,p);
                continue;
            }
            if(hour<YuleHours.NAP&&now-p.dinner>=70&&!p.photoTaken&&l.getEntity(p.host) instanceof Resident host){
                    var guests=p.present.stream().map(l::getEntity).filter(e->e instanceof Resident r&&together(l,p,r))
                        .map(e->(Resident)e).toList();
                    if(guests.size()==p.present.size()&&guests.size()>1)
                        p.photoTaken=FamilyPortraitWalls.get(l).groupPhoto(l,host,guests,p.room,p.venue);
                }
            if(hour>=YuleHours.CHILD_GIFTS&&hour<YuleHours.CHILD_BED){
                gifts(l,p);
                if(hour>=YuleHours.ADULT_GIFTS&&p.escorts.keySet().stream().allMatch(p.childrenGifted::contains))adultGifts(l,p);

            }
            if(hour>=YuleHours.CHILD_BED&&p.adultsGifted.isEmpty())adultGifts(l,p);
            if(hour>=YuleHours.ADULT_GIFTS&&!p.playbackTried){
                p.playbackTried=true;startRecord(l,p);
            }
        }
        if(!l.dimensionType().hasSkyLight()||l.players().isEmpty())return;
        long t=Math.floorMod(l.getDayTime(),24000), today=Math.floorDiv(l.getDayTime(),24000);
        if(mealDay!=today){mealDay=today;ordinaryMask=0;}
        int slot=mealSlot(t);
        if(slot>=0&&(ordinaryMask&(1<<slot))==0){
            ordinaryMask|=1<<slot;
            if(slot!=2||nowSeason==Integer.MIN_VALUE)plan(l,Integer.MIN_VALUE,today,slot);
        }
        if(nowSeason==Integer.MIN_VALUE||t<YuleHours.ARRIVAL||t>=YuleHours.DINNER)return;
        if(day==today&&this.season==nowSeason&&now<retryGathering)return;
        if(day!=today||this.season!=nowSeason){homeParties=0;restaurantParties=0;}
        day=today;this.season=nowSeason;retryGathering=now+300;
        plan(l,nowSeason,today,-1);
    }
    private static boolean loaded(ServerLevel l,UUID id){
        return l.getEntity(id) instanceof Resident r&&available(r);
    }
    private static ShopMarker venue(ServerLevel l,Party p){
        return l.hasChunkAt(p.venue)&&l.getBlockEntity(p.venue) instanceof ShopMarker s&&s.enabled()&&s.category()==ShopCategory.RESTAURANT?s:null;
    }
    private boolean reserve(ServerLevel l,Party p){
        if(!p.isDiningOut()){
            for(var e:p.guests.entrySet()){
                var seat=e.getValue().seat();
                if(seat!=null&&tabletop(l,seat)!=null&&(p.dinner<0||l.getGameTime()-p.dinner<150))
                    VenueDirectory.get(l).reserve(seat,e.getKey(),l.getGameTime());
            }
            return true;
        }
        var venues=VenueDirectory.get(l);long now=l.getGameTime();
        for(var entry:p.guests.entrySet())if(!VenueDirectory.exists(l,entry.getValue().seat(),false)
            ||!venues.reserve(entry.getValue().seat(),entry.getKey(),now))return false;
        return true;
    }
    static int mealSlot(long time){
        if(time>=2000&&time<2550)return 0;
        if(time>=6000&&time<6550)return 1;
        if(time>=11000&&time<11550)return 2;
        return -1;
    }
    private void plan(ServerLevel l,int year,long tonight,int mealSlot){
        boolean festive=mealSlot<0;
        var residents=new TreeMap<UUID,Resident>();
        for(var watcher:l.players()){
            var range=AABB.ofSize(watcher.position(),144,27,144);
            for(var r:l.getEntitiesOfClass(Resident.class,range,Resident::isAlive)){
                if(residents.size()>=144)break;
                residents.putIfAbsent(r.getUUID(),r);
            }
        }
        var grumps=festive?grumps(l,residents.values()):Set.<UUID>of();
        residents.values().removeIf(r->!canPlan(r));
        var groups=new HashMap<UUID,Group>();var used=new HashSet<UUID>();var inputs=new ArrayList<YuleInvitations.Household>();
        for(var host:residents.values()){
            if(host.isBaby()||used.contains(host.getUUID())||spentMeal(host,year,tonight,mealSlot)||byGuest.containsKey(host.getUUID()))continue;
            var bed=SettlerBeds.get(l).validClaim(l,host.getUUID());
            if(bed==null||!bed.dimension().equals(l.dimension())||!l.hasChunkAt(bed.pos()))continue;
            var look=SettlerCouples.get(l).partner(host.getUUID());
            var members=new ArrayList<Resident>();members.add(host);
            if(look!=null) {
                var partner=residents.get(look);
                if(partner==null||used.contains(look)||byGuest.containsKey(look)||spentMeal(partner,year,tonight,mealSlot))continue;
                var other=SettlerBeds.get(l).validClaim(l,look);
                if(other==null||!other.dimension().equals(l.dimension())||!SettlerBeds.get(l).sameDouble(l,bed.pos(),other.pos()))continue;
                members.add(partner);
            }
            var children=new LinkedHashSet<Resident>();
            boolean missing=false;
            for(var adult:List.copyOf(members)){
                var n=SettlerFamilies.get(l);
                if(!n.hasDependent(l,adult.getUUID()))continue;
                var child=n.childOf(l,adult);
                if(child==null||!residents.containsKey(child.getUUID())||used.contains(child.getUUID())
                        ||spentMeal(child,year,tonight,mealSlot)||byGuest.containsKey(child.getUUID())){missing=true;break;}
                children.add(child);
            }
            if(missing)continue;
            members.addAll(children);
            if(members.size()>YuleInvitations.CAPACITY)continue;
            var fridge=host.homeLife().fridge(l,host);
            var floor=fridge==null?ResidentHome.approaches(l,bed.pos(),false):ResidentHome.room(l,fridge.getBlockPos());
            var seats=floor.stream().filter(p->openFloor(l,p)&&p.distSqr(bed.pos())<=14*14).sorted(Comparator.comparingDouble(p->p.distSqr(bed.pos()))).limit(28).toList();
            boolean alone=members.size()==1;
            if(!festive&&(alone||fridge==null||fridge.foodCount()==0))continue;
            if(!alone&&seats.size()<members.size())continue;
            boolean grumpy=alone&&grumps.contains(host.getUUID())&&!cheered(host,year);
            var present=members.stream().map(Resident::getUUID).toList();used.addAll(present);
            inputs.add(new YuleInvitations.Household(host.getUUID(),present,alone,grumpy));
            groups.put(host.getUUID(),new Group(host,List.copyOf(members),bed.pos(),fridge,seats));
        }
        var pending=festive?YuleInvitations.plan(inputs,tonight,(a,b)->groups.get(a.host()).home.distSqr(groups.get(b.host()).home)<=60*60,
                h->groups.get(h.host()).guests.stream().anyMatch(r->!r.isBaby()&&FamilyTable.regularDiner(r,tonight)),
                (a,b)->friendship(groups.get(a.host()),groups.get(b.host())))
            :inputs.stream().map(g->new YuleInvitations.Party(g.host(),g.guests(),
                mealSlot==2&&FamilyTable.restaurantChoice(groups.get(g.host()).guests,tonight,0x737570706572L))).toList();
        for(var planned:pending){
            var group=groups.get(planned.host());var members=planned.guests().stream().map(residents::get).toList();
            Map<UUID,UUID> escorts=new HashMap<>();
            for(var g:groups.values())if(planned.guests().contains(g.host.getUUID())){
                for(var child:g.guests)if(child.isBaby())escorts.put(child.getUUID(),g.host.getUUID());
            }
            if(active.stream().anyMatch(p->!p.isDiningOut()&&p.anchor.distSqr(group.home)<8*8))continue;
            boolean prefersRestaurant=planned.prefersRestaurant()&&(!festive||restaurantParties<YuleInvitations.restaurantQuota(homeParties));
            Party p=prefersRestaurant?restaurant(l,year,group,members,escorts):null;
            if(p==null)p=home(l,year,group,members,escorts);
            if(p==null)continue;
            p.evening=tonight*24000L;register(p);
            if(festive){if(p.isDiningOut())restaurantParties++;else homeParties++;}
            trace("planned "+(p.festive?"Yule ":"family ")+(p.venue==null?"home":"restaurant")+" at "+p.anchor+" for "+p.guests.size()+" guests; host="+group.host().getName().getString());for(var r:members){
                if(!p.guests.containsKey(r.getUUID()))continue;
                if(festive){
                    r.getPersistentData().putInt("WapitiYuleEveningSeason",year);
                    r.getPersistentData().putLong("WapitiYuleEveningDay",tonight);
                }else r.getPersistentData().putLong("WapitiFamilyMeal"+mealSlot,tonight);
            }
        }
    }
    private static Set<UUID> grumps(ServerLevel level,Collection<Resident> population){
        var singles=population.stream().filter(r->!r.isBaby()&&SettlerCouples.get(level).partner(r.getUUID())==null
            &&!SettlerFamilies.get(level).hasDependent(level,r.getUUID())).toList();
        var ranked=Comparator.comparing((Resident r)->!r.getPersistentData().getBoolean("WapitiYuleGrump"))
            .thenComparingInt(r->r.profile().personality().sociability()+Math.floorMod(r.getUUID().hashCode(),37))
            .thenComparing(Resident::getUUID);
        Set<UUID> chosen=new HashSet<>();
        singles.stream().sorted(ranked).limit(YuleInvitations.grumpQuota(singles.size())).forEach(r->{
            r.getPersistentData().putBoolean("WapitiYuleGrump",true);chosen.add(r.getUUID());
        });
        // Previously established grumps do not suddenly accept when another chunk loads.
        singles.stream().filter(r->r.getPersistentData().getBoolean("WapitiYuleGrump")).forEach(r->chosen.add(r.getUUID()));
        return chosen;
    }
    private static int friendship(Group home,Group guest){
        var r=guest.host();
        if(r.getPersistentData().hasUUID("WapitiLastYuleHost")&&r.getPersistentData().getUUID("WapitiLastYuleHost").equals(home.host().getUUID()))return 150;
        boolean common=home.guests().stream().anyMatch(a->!a.isBaby()&&a.profile().interest()==r.profile().interest());
        double distance=home.home().distSqr(guest.home());
        // An established invitation or a shared interest is preferred. Nearby
        // neighbours can also become friends, even in a brand-new village.
        return (common?55:0)+(distance<=36*36?40:0)-((int)Math.sqrt(distance))/4;
    }
    private static boolean spentMeal(Resident r,int season,long day,int slot){
        var tag=r.getPersistentData();
        if(slot>=0){var key="WapitiFamilyMeal"+slot;return tag.contains(key)&&tag.getLong(key)==day;}
        return tag.contains("WapitiYuleEveningSeason")
            &&tag.getInt("WapitiYuleEveningSeason")==season&&tag.getLong("WapitiYuleEveningDay")==day;
    }
    private Party home(ServerLevel l,int year,Group group,List<Resident> members,Map<UUID,UUID> escorts){
        var selected=new LinkedHashMap<UUID,Place>();
        var live=new ArrayList<BlockPos>(group.floor);
        Set<BlockPos> room=group.fridge==null?new HashSet<>(group.floor):ResidentHome.room(l,group.fridge.getBlockPos());
        var dining=new ArrayList<>(homeSeats(l,room,group.home));
        for(var r:members){
            var chair=dining.stream().limit(18).filter(c->reachable(l,r,c.approach())).findFirst().orElse(null);
            if(chair!=null){
                dining.remove(chair);live.remove(chair.approach());
                selected.put(r.getUUID(),new Place(chair.approach(),chair.seat()));continue;
            }
            var comfortable=live.stream().limit(22).filter(p->selected.values().stream()
                .allMatch(other->other.aim().distSqr(p)>=4)).filter(p->reachable(l,r,p)).findFirst();
            var chosen=comfortable.orElseGet(()->live.stream().limit(18).filter(p->reachable(l,r,p)).findFirst().orElse(null));
            if(chosen==null)continue;
            live.remove(chosen);selected.put(r.getUUID(),new Place(chosen,null));
        }
        for(var link:escorts.entrySet()) {
            if(!selected.containsKey(link.getKey())||!selected.containsKey(link.getValue())){
                // Do not send the caretaker away from a child who cannot get there.
                selected.remove(link.getKey());selected.remove(link.getValue());
            }
        }
        if(selected.size()<2||!selected.containsKey(group.host.getUUID()))return null;
        return new Party(year,group.host.getUUID(),group.home,null,group.fridge==null?null:group.fridge.getBlockPos(),
            selected,escorts,room,l.getGameTime());
    }
    private Party restaurant(ServerLevel l,int year,Group group,List<Resident> members,Map<UUID,UUID> escorts){
        var venues=VenueDirectory.get(l);long now=l.getGameTime();
        for(var shop:ShopDirectory.get(l).nearby(l,group.home,34).stream().filter(s->s.category()==ShopCategory.RESTAURANT).limit(4).toList()){
            if(active.stream().anyMatch(p->shop.getBlockPos().equals(p.venue))){trace("restaurant already booked "+shop.name());continue;}
            int portions=ShopDirectory.get(l).shelves(l,shop,shop.entry()).stream().limit(12).mapToInt(s->s.portions(i->ResidentMeals.edible(i))).sum();
            if(portions<members.size()){trace("not enough portions at "+shop.name());continue;}
            var space=venues.seats(l,shop,group.home,false).stream().filter(p->!venues.reserved(p,now)&&!SeatBlock.isSeatOccupied(l,p)).limit(24).toList();
            if(!members.stream().allMatch(r->shop.inside(r.blockPosition())||reachable(l,r,shop.entry()))){
                trace("unreachable entry "+shop.name()+" from "+group.home);continue;
            }
            var together=space.stream().map(candidate->space.stream().filter(other->other.getY()==candidate.getY()&&other.closerThan(candidate,5)).limit(members.size()).toList())
                .filter(found->found.size()==members.size()).findFirst().orElse(null);
            if(together==null){trace("not enough adjacent chairs at "+shop.name());continue;}
            var chosen=new LinkedHashMap<UUID,Place>();boolean okay=true;
            for(int i=0;i<members.size();i++){
                var r=members.get(i);var seat=together.get(i);
                var aim=VenueDirectory.approaches(l,shop,seat).stream().findFirst().orElse(null);
                if(aim==null){okay=false;break;}
                chosen.put(r.getUUID(),new Place(aim,seat));
            }
            if(!okay)continue;
            var p=new Party(year,group.host.getUUID(),shop.getBlockPos(),shop.getBlockPos(),null,chosen,escorts,Set.of(),now);
            if(!reserve(l,p)){chosen.forEach((who,position)->venues.release(position.seat,who));continue;}
            return p;
        }
        return null;
    }
    private static boolean inRoom(ServerLevel level,Party party,Resident guest){
        if(party.room.contains(guest.blockPosition()))return true;
        for(var floor:party.room){
            if(Math.abs(floor.getY()-guest.getY())>1.1||guest.distanceToSqr(floor.getX()+.5,floor.getY(),floor.getZ()+.5)>4.2)continue;
            // Eye-level confirmation tolerates the edge of a bed or a cradle, but not a wall or closed door.
            var to=net.minecraft.world.phys.Vec3.atBottomCenterOf(floor).add(0,1.3,0);
            if(level.clip(new net.minecraft.world.level.ClipContext(guest.getEyePosition(),to,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,guest))
                    .getType()==net.minecraft.world.phys.HitResult.Type.MISS)return true;
        }
        return false;
    }
    private static boolean reachable(ServerLevel l,Resident r,BlockPos at){
        return ResidentHome.close(r,at)&&ResidentHome.sameSideOfWall(l,r,at)||ResidentHome.exactPath(r,Set.of(at))!=null;
    }
    private void feed(ServerLevel l,Party p){
        for(var id:p.present)if(l.getEntity(id) instanceof Resident r&&(!p.festive||together(l,p,r))&&p.offered.add(id)){
            ItemStack meal=ItemStack.EMPTY;
            var shop=p.isDiningOut()?venue(l,p):null;
            if(!p.festive&&r.foodPoints()>=18)continue;
            if(p.roastServings>0){p.roastServings--;serve(l,p,r,shop,p.roast,6);continue;}
            if(shop!=null){
                var shelves=ShopDirectory.get(l).shelves(l,shop,shop.entry()).stream().limit(12).toList();
                if(p.festive)for(var shelf:shelves){meal=shelf.takeMatching(ResidentMeals::yulePoultry);if(!meal.isEmpty())break;}
                if(meal.isEmpty())for(var shelf:shelves){meal=shelf.takeMatching(ResidentMeals::edible);if(!meal.isEmpty())break;}
            }else if(p.fridge!=null&&l.hasChunkAt(p.fridge)&&l.getBlockEntity(p.fridge) instanceof HouseholdStock stock&&stock.fridge()
                &&stock.foodCount()>0&&l.getEntity(p.host) instanceof Resident host&&stock.accepts(l,host))
                meal=p.festive?stock.takeYuleFood():stock.takeFood();
            if(ResidentMeals.edible(meal)){
                if(ResidentMeals.roast(meal)){p.roastServings=3;p.roast=meal.copyWithCount(1);}
                serve(l,p,r,shop,meal,ResidentMeals.nutrition(meal));
            }
        }
    }
    private static void serve(ServerLevel l,Party p,Resident r,ShopMarker shop,ItemStack meal,int nutrition){
        var spot=p.guests.get(r.getUUID());
        if(spot!=null&&spot.seat()!=null&&r.isPassenger()&&r.getVehicle().blockPosition().distSqr(spot.seat())<=2){
            var surface=tabletop(l,spot.seat());
            if(surface!=null)surface.serve(front(l,spot.seat()).getOpposite(),meal);
        }
        p.fed.add(r.getUUID());
        r.hunger().eat(nutrition);r.shopLife().homeMeal(r,l.getGameTime());
        trace("served "+r.getName().getString()+" age="+(r.isBaby()?"child":"adult")+" nutrition="+nutrition+" at "+r.blockPosition());
        if(shop!=null){r.interest().restaurant(l,shop.name());FamilyTable.ateAtRestaurant(r,l,!p.festive);}
        r.playSound(net.minecraft.sounds.SoundEvents.GENERIC_EAT,.5F,1F);
    }
    private void gifts(ServerLevel l,Party p){
        for(var entry:p.escorts.entrySet()){
            if(p.childrenGifted.contains(entry.getKey())||!p.present.contains(entry.getKey())||!p.present.contains(entry.getValue())
                ||!(l.getEntity(entry.getKey()) instanceof Resident child)||!child.isBaby()
                ||!(l.getEntity(entry.getValue()) instanceof Resident adult)||!together(l,p,child)||!together(l,p,adult))continue;
            var wardrobe=adult.homeLife().wardrobe(l,adult);
            var gift=wardrobe!=null&&wardrobe.accepts(l,adult)
                ?wardrobe.yuleGiftRecord(adult.getUUID(),child.getUUID(),child.getName().getString()):ItemStack.EMPTY;
            boolean catalogued=!gift.isEmpty();
            if(!catalogued&&child.homeLife().hasYuleGift(p.season)){p.childrenGifted.add(child.getUUID());continue;}
            if(!catalogued)gift=switch(Math.floorMod(child.getUUID().getLeastSignificantBits()+p.season,3)){
                case 0->new ItemStack(Items.BOOK);
                case 1->new ItemStack(Items.COOKIE);
                default->new ItemStack(Items.AMETHYST_SHARD);
            };
            if(!catalogued&&!child.homeLife().receiveYuleGift(p.season,gift,false))continue;
            p.childrenGifted.add(child.getUUID());
            adult.showYuleParcel(24);child.showYuleParcel(52);
            child.interest().yuleGift();
            trace("Yule child gift "+child.getName().getString());
            child.swing(InteractionHand.MAIN_HAND,true);
            l.sendParticles(ParticleTypes.HAPPY_VILLAGER,child.getX(),child.getY()+.8,child.getZ(),8,.25,.22,.25,.01);
            l.sendParticles(new ItemParticleOption(ParticleTypes.ITEM,gift),child.getX(),child.getEyeY(),child.getZ(),10,.13,.16,.13,.06);
            var thanks=adult.getName();
            if(adult.getUUID().equals(child.profile().parentA())||adult.getUUID().equals(child.profile().parentB())){
                thanks=switch(adult.profile().gender()){
                    case WOMAN->Component.translatable("settlers.yule.mom");
                    case MAN->Component.translatable("settlers.yule.dad");
                    default->thanks;
                };
            }
            var lore=gift.get(DataComponents.LORE);
            boolean wapiti=catalogued&&lore!=null&&!lore.lines().isEmpty()&&lore.lines().getFirst().getString()
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z]","").equals("wapitiwoop");
            var message=Component.translatable(wapiti?"settlers.yule.gift_wapiti":"settlers.yule.gift_chat",child.getName(),gift.getHoverName(),thanks);
            for(var watcher:l.players())if(watcher.distanceToSqr(child)<24*24)watcher.sendSystemMessage(message);
        }
    }
    private static boolean together(ServerLevel l,Party p,Resident r){
        return available(r)&&(p.isDiningOut()?venue(l,p)!=null&&venue(l,p).inside(r.blockPosition()):inRoom(l,p,r));
    }
    private void adultGifts(ServerLevel l,Party p){
        var guests=p.present.stream().map(l::getEntity).filter(e->e instanceof Resident r&&!r.isBaby()&&together(l,p,r))
            .map(e->(Resident)e).sorted(Comparator.comparing(Resident::getUUID)).toList();
        if(guests.size()<2)return;
        var gifts=new HashMap<UUID,List<ItemStack>>();
        for(var guest:guests)gifts.put(guest.getUUID(),YuleExchanges.stock(l,guest));
        for(int i=0;i<guests.size();i++){
            var giver=guests.get(i);if(!p.adultsGifted.add(giver.getUUID()))continue;
            if(YuleExchanges.transfer(l,giver,guests.get((i+1)%guests.size()),gifts.get(giver.getUUID())))trace("Yule adult gift from "+giver.getName().getString());
        }
    }
    private void startRecord(ServerLevel l,Party p){
        if(p.isDiningOut()||!(l.getEntity(p.host) instanceof Resident host))return;
        var stock=host.homeLife().wardrobe(l,host);
        if(stock==null||!stock.accepts(l,host))return;
        var room=ResidentHome.room(l,stock.getBlockPos());
        // Search near the wardrobe, not within seven blocks of the bed. In larger
        // homes the jukebox can be near the entry, still in the same walkable room.
        var cupboard=stock.getBlockPos();
        for(var at:BlockPos.betweenClosed(cupboard.offset(-11,-1,-11),cupboard.offset(11,2,11))){
            if(!l.hasChunkAt(at)||!(l.getBlockEntity(at) instanceof JukeboxBlockEntity box)
                ||!box.getTheItem().isEmpty()||ResidentHome.approaches(l,at,false).stream().noneMatch(room::contains))continue;
            UUID owner=p.host;
            ItemStack candidate=stock.yuleRecord(owner);
            if(candidate.isEmpty())for(var guest:p.present){
                candidate=stock.yuleRecord(guest);if(!candidate.isEmpty()){owner=guest;break;}
            }
            if(candidate.isEmpty()||!box.canPlaceItem(0,candidate))return;
            ItemStack disc=stock.takeYuleRecord(owner,candidate);
            if(disc.isEmpty())return;
            p.recordsAt=stock.getBlockPos();p.jukeboxAt=at.immutable();p.recordOwner=owner;p.loan=disc.copy();
            box.setTheItem(disc);
            trace("record playing at "+at+" : "+disc.getHoverName().getString());
            return;
        }
    }
    static boolean playing(ServerLevel l,Party p){
        return p.jukeboxAt!=null&&l.hasChunkAt(p.jukeboxAt)&&l.getBlockEntity(p.jukeboxAt) instanceof JukeboxBlockEntity j&&j.getSongPlayer().isPlaying();
    }
    static void greet(ServerLevel l,Party party,Resident r){
        if(!party.festive||party.dinner>=0||party.isDiningOut()||r.isPassenger()||r.yuleGreeting()!=0)return;
        for(var id:party.present){
            if(id.equals(r.getUUID())||!(l.getEntity(id) instanceof Resident other)||other.yuleGreeting()!=0
                ||other.isPassenger()||!available(other)||r.distanceToSqr(other)>2.65||!r.hasLineOfSight(other))continue;
            var pair=id.compareTo(r.getUUID())<0?new HelloPair(id,r.getUUID()):new HelloPair(r.getUUID(),id);
            if(!party.greeted.add(pair))continue;
            boolean close=Objects.equals(SettlerCouples.get(l).partner(r.getUUID()),id)
                ||related(r,other)||related(other,r);
            int warmth=r.profile().personality().sociability()+other.profile().personality().sociability();
            int gesture=close?3:!r.isBaby()&&!other.isBaby()&&warmth>=115?2:1;
            r.beginYuleGreeting(other,gesture);other.beginYuleGreeting(r,gesture);
            l.playSound(null,r.blockPosition(),net.minecraft.sounds.SoundEvents.VILLAGER_AMBIENT,
                net.minecraft.sounds.SoundSource.NEUTRAL,.4f,1.12f);
            trace("greeting "+gesture+" "+r.getName().getString()+" / "+other.getName().getString());
            return;
        }
    }
    private static boolean related(Resident parent,Resident child){
        return parent.getUUID().equals(child.profile().parentA())||parent.getUUID().equals(child.profile().parentB());
    }
    void arrive(Party p,Resident r){
        if(!(r.level() instanceof ServerLevel level)||!p.alive(level)||!p.present.add(r.getUUID()))return;
        if(p.festive&&!p.isDiningOut()&&!r.isBaby()&&!r.getUUID().equals(p.host)
                &&SettlerCouples.get(level).partner(r.getUUID())==null&&!SettlerFamilies.get(level).hasDependent(level,r.getUUID()))
            r.getPersistentData().putUUID("WapitiLastYuleHost",p.host);
        trace("arrived "+r.getName().getString()+" at "+r.blockPosition());
    }
    void interrupted(ServerLevel l,Party p,Resident r){
        if(p!=null&&p.alive(l)&&p.dinner>=0&&!YuleVisitors.awayWithChoir(l,r)&&!childRest(l,r))drop(l,p,r.getUUID());
    }
    private void drop(ServerLevel l,Party p,UUID who){
        var spot=p.guests.remove(who);
        p.present.remove(who);p.fed.remove(who);byGuest.remove(who,p);
        if(spot!=null&&spot.seat!=null) VenueDirectory.get(l).release(spot.seat,who);
        if(spot!=null&&l.getEntity(who) instanceof Resident r){
            if(spot.seat!=null&&r.isPassenger()&&r.getVehicle().blockPosition().distSqr(spot.seat)<=2)r.stopRiding();
            if(r.isBaby()&&r.childhood()!=null)r.beginCradleArrival();
        }
    }
    private void finish(ServerLevel l,Party p){
        if(!active.remove(p))return;
        trace("end "+p.anchor+" guests="+p.present.size()+" fed="+p.fed.size()+" dinner="+(p.dinner>=0));
        if(p.jukeboxAt!=null&&p.recordsAt!=null&&l.hasChunkAt(p.jukeboxAt)&&l.hasChunkAt(p.recordsAt)
            &&l.getBlockEntity(p.jukeboxAt) instanceof JukeboxBlockEntity box
            &&ItemStack.isSameItemSameComponents(box.getTheItem(),p.loan)
            &&l.getBlockEntity(p.recordsAt) instanceof HouseholdStock stock&&!stock.fridge()){
            var name=CivicBook.get(l).name(p.recordOwner);
            if(stock.catalogue(p.recordOwner,name,box.getTheItem(),false))box.setTheItem(ItemStack.EMPTY);
        }
        var shop=p.isDiningOut()?venue(l,p):null;
        p.guests.forEach((who,spot)->{
            byGuest.remove(who,p);
            if(spot.seat!=null)VenueDirectory.get(l).release(spot.seat,who);
            if(l.getEntity(who) instanceof Resident r){
                if(spot.seat!=null&&r.isPassenger()&&r.getVehicle().blockPosition().distSqr(spot.seat)<=2)r.stopRiding();
                if(r.isBaby()&&r.childhood()!=null)r.beginCradleArrival();
                else if(shop!=null)r.interest().returnFrom(shop);
            }
        });
    }
}
