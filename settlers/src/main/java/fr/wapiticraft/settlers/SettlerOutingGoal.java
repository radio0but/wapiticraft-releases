package fr.wapiticraft.settlers;

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.pathfinder.Path;

final class SettlerOutingGoal extends Goal {
    private enum Job { EAT,BUY,WATCH }
    private final Resident r;
    private final boolean familyOnly;
    private FamilyTable family;
    private Job job;
    private ShopMarker place;
    private net.minecraft.world.level.block.entity.BlockEntity counter;
    private int buyerTier;
    private BlockPos chair, target;
    private Path path;
    private ShowTickets.Ticket ticket;
    private boolean entry,seated,done,served;
    private long retry,deadline,sat,ovationEnd;
    private int watched;
    private net.minecraft.world.entity.Entity mount;
    SettlerOutingGoal(Resident r,boolean familyOnly){this.r=r;this.familyOnly=familyOnly;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}

    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel level)||(!familyOnly&&r.isBaby())||r.isSleeping()
            ||r.isInWaterOrBubble()||r.isPassenger()||r.isTalking()||level.getGameTime()<retry||r.homeCareActive(level))return false;
        family=null;
        if(familyOnly){
            retry=level.getGameTime()+16+Math.floorMod(r.getId(),11);
            family=FamilyTable.find(level,r);
            if(family==null)return false;
            place=null;job=null;counter=null;chair=null;ticket=null;path=null;
            if(family.venue()!=null&&planChair(level,family.venue(),family.seats.get(r.getUUID()),false,Job.EAT))return true;
            // A partner may already be seated. Keep trying while the group is still on its way.
            family=null;
            return false;
        }
        retry=level.getGameTime()+45+Math.floorMod(r.getId(),19);
        if(SettlerFamilies.get(level).isGuardian(level,r))return false;
        place=null;job=null;counter=null;chair=null;ticket=null;path=null;
        var interest=r.interest();
        var nearby=ShopDirectory.get(level).nearby(level,r.blockPosition(),SettlerTravel.RADIUS);
        if(!interest.returningHome()&&!r.hunger().urgent()&&ShowBridge.available()){
            var own=interest.ticket();
            if(own!=null&&ShowTickets.get(level).valid(own)){
                var show=own.show(level);
                if(show!=null&&show.admission(level)){
                    var hall=ShowBridge.venue(level,show);
                    if(hall!=null&&hall.inside(own.pos())&&planChair(level,hall,own.pos(),true,Job.WATCH)){
                        ticket=own;return true;
                    }
                }
            }else if(own==null){
                buyerTier=r.musicMemory().fan(r)?TicketRush.FAN:
                    r.shopLife().secondary(r)==ShopCategory.MUSIC?TicketRush.INTERESTED:TicketRush.CASUAL;
                var shops=ShopDirectory.get(level);
                for(var market:nearby.stream().filter(s->s.category()==ShopCategory.BOX_OFFICE).limit(5).toList()){
                    for(var printer:shops.printers(level,market,r.blockPosition()).stream().limit(9).toList()){
                        if(!printer.peekMatching(stack->goodTicket(level,stack)).isEmpty()
                            &&planCounter(level,market,printer))return true;
                    }
                    for(var shelf:shops.shelves(level,market,r.blockPosition()).stream().limit(9).toList()){
                        if(!shelf.peekMatching(stack->goodTicket(level,stack)).isEmpty()
                            &&planCounter(level,market,shelf))return true;
                    }
                }
            }
        }
        int appetite=r.profile().personality().sociability()>=72?11:9;
        if(r.hunger().points()>appetite||!r.hunger().urgent()&&level.getGameTime()<interest.nextMeal())return false;
        if(SettlerBedGoal.bedtime(level)&&!r.hunger().urgent())return false;
        var buddy=SettlerCouples.get(level).nearbyPartner(r,level);
        var group=buddy==null?null:ShopDirectory.get(level).at(level,buddy.blockPosition());
        nearby.sort(Comparator.comparingInt(s->s==group?0:1));
        for(var restaurant:nearby.stream().filter(s->s.category()==ShopCategory.RESTAURANT).limit(5).toList()){
            var shelves=ShopDirectory.get(level).shelves(level,restaurant,r.blockPosition());
            if(shelves.stream().noneMatch(s->s.stocks(SettlerOutingGoal::food)))continue;
            for(var seat:VenueDirectory.get(level).seats(level,restaurant,r.blockPosition(),false).stream().limit(12).toList()){
                if(planChair(level,restaurant,seat,false,Job.EAT))return true;
            }
        }
        return false;
    }

    private boolean goodTicket(ServerLevel level,ItemStack stack){
        var data=ShowTickets.Ticket.read(stack);
        var book=ShowTickets.get(level);
        if(!book.valid(data)||!book.mayJoinSale(level,data,r.getUUID(),buyerTier))return false;
        var show=data.show(level);
        if(show==null||!data.pos().closerThan(r.blockPosition(),SettlerTravel.RADIUS))return false;
        // Buy from opening day; actually board only within the admission window.
        if(!show.started()&&(!show.scheduled()||show.remaining(level)<=0))return false;
        var hall=ShowBridge.venue(level,show);
        return hall!=null&&hall.inside(data.pos())&&VenueDirectory.exists(level,data.pos(),true);
    }
    private boolean planCounter(ServerLevel level,ShopMarker market,net.minecraft.world.level.block.entity.BlockEntity stock){
        if(!approach(level,market,stock.getBlockPos(),false))return false;
        place=market;counter=stock;job=Job.BUY;return true;
    }
    private double pace(double normal){return job==Job.BUY?TicketRush.speed(buyerTier):normal;}
    private boolean planChair(ServerLevel level,ShopMarker venue,BlockPos seat,boolean concert,Job reason){
        if(!VenueDirectory.exists(level,seat,concert)||SeatBlock.isSeatOccupied(level,seat)
            ||VenueDirectory.get(level).reservedByOther(seat,r.getUUID(),level.getGameTime())||!approach(level,venue,seat,true))return false;
        place=venue;chair=seat;job=reason;return true;
    }
    private boolean approach(ServerLevel level,ShopMarker venue,BlockPos destination,boolean seat){
        entry=!venue.inside(r.blockPosition());
        if(entry){
            target=venue.entry();
            path=SettlerTravel.route(r,target);
            return path!=null&&path.canReach()&&target.equals(path.getTarget());
        }
        return insidePath(level,venue,destination,seat);
    }
    private boolean insidePath(ServerLevel level,ShopMarker venue,BlockPos destination,boolean seat){
        Set<BlockPos> options=seat?VenueDirectory.approaches(level,venue,destination):new HashSet<>();
        if(!seat)for(var d:Direction.Plane.HORIZONTAL){
            // Most counters are at floor level. Printers can sit one block up on a counter or hopper.
            var side=destination.relative(d);
            for(int step=0;step<=1;step++){
                var p=side.below(step);
                if(venue.inside(p)&&level.hasChunkAt(p)&&level.getFluidState(p).isEmpty()
                    &&level.getBlockState(p.below()).isFaceSturdy(level,p.below(),Direction.UP)
                    &&level.getBlockState(p).getCollisionShape(level,p).isEmpty()&&level.getBlockState(p.above()).getCollisionShape(level,p.above()).isEmpty())
                    options.add(p);
            }
        }
        if(options.isEmpty())return false;
        for(var p:options)if(VenueDirectory.close(r,p)){target=p;path=null;return true;}
        path=r.getNavigation().createPath(options,0);
        if(path==null||!path.canReach()||!options.contains(path.getTarget()))return false;
        target=path.getTarget();return true;
    }
    @Override public void start(){
        var level=(ServerLevel)r.level();
        seated=false;served=false;done=false;mount=null;watched=0;ovationEnd=0;
        deadline=level.getGameTime()+SettlerTravel.timeBudget(r,path,500,pace(.91));
        if(chair!=null&&!VenueDirectory.get(level).reserve(chair,r.getUUID(),level.getGameTime())){done=true;return;}
        if(path!=null)r.getNavigation().moveTo(path,pace(.91));
        tick();
    }
    @Override public boolean canContinueToUse(){
        if(done||!(r.level() instanceof ServerLevel s)||!r.isAlive()||r.isSleeping()||r.isInWaterOrBubble()||r.isTalking()
            ||!place.enabled()||!s.hasChunkAt(place.getBlockPos())||s.getBlockEntity(place.getBlockPos())!=place
            ||(chair!=null&&!VenueDirectory.exists(s,chair,job==Job.WATCH))
            ||(job!=Job.EAT&&r.hunger().urgent()&&!seated)
            ||(!familyOnly&&SettlerFamilies.get(s).isGuardian(s,r)))return false;
        if(familyOnly&&(family==null||!family.active(s)||(!seated&&s.getGameTime()>=deadline)))return false;
        return familyOnly||ovationEnd!=0||(seated&&job==Job.WATCH)||s.getGameTime()<deadline;
    }
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){
        if(done)return;
        var level=(ServerLevel)r.level();
        var now=level.getGameTime();
        if(chair!=null&&!VenueDirectory.get(level).reserve(chair,r.getUUID(),now)){done=true;return;}
        if(ovationEnd!=0){
            if(now>=ovationEnd){done=true;return;}
            VenueSeat.faceOccupant(level.getBlockState(chair),r);
            if(ovationEnd-now>6&&Math.floorMod(now+r.getId()*3L,9)==0
                &&VenueDirectory.get(level).allowClap(place.getBlockPos(),now)){
                level.playSound(null,r.getX(),r.getY()+1,r.getZ(),Settlers.AUDIENCE_CLAP.get(),
                    net.minecraft.sounds.SoundSource.NEUTRAL,.50F,.90F+r.getRandom().nextFloat()*.21F);
            }
            return;
        }
        if(seated){
            if(r.getVehicle()!=mount){done=true;return;}
            VenueSeat.faceOccupant(level.getBlockState(chair),r);
            if(job==Job.EAT){
                if(familyOnly){
                    family.arrive(r,now);
                    if(family.ready!=0&&now-family.ready>=35&&!served)serve(level);
                    if(family.ready!=0&&now-family.ready>=145)done=true;
                }else{
                    if(!served&&now-sat>=35)serve(level);
                    if(now-sat>=145)done=true;
                }
            }else watch(level);
            return;
        }
        if(!VenueDirectory.close(r,target)){
            if(r.getNavigation().isDone())done=true;
            return;
        }
        if(entry){
            entry=false;
            if(!insidePath(level,place,chair!=null?chair:counter.getBlockPos(),chair!=null)){done=true;return;}
            deadline=Math.max(deadline,now+SettlerTravel.timeBudget(r,path,220,pace(.85)));
            if(path!=null)r.getNavigation().moveTo(path,pace(.85));
            return;
        }
        if(!place.inside(r.blockPosition())){done=true;return;}
        if(job==Job.BUY){
            if(level.getBlockEntity(counter.getBlockPos())==counter){
                var taken=counter instanceof TicketPrinter.Stock printer?printer.takeMatching(stack->goodTicket(level,stack)):
                    ((ShopDisplay)counter).takeMatching(stack->goodTicket(level,stack));
                var copy=ShowTickets.Ticket.read(taken);
                if(copy!=null){
                    r.interest().ticket(copy);r.shopLife().remember(place,ResidentShopLife.Outcome.TOOK,taken,now);
                }
            }
            done=true;return;
        }
        var show=ticket==null?null:ticket.show(level);
        if(job==Job.WATCH&&(show==null||!show.admission(level)||!ShowTickets.get(level).valid(ticket))){done=true;return;}
        if(SeatBlock.isSeatOccupied(level,chair)){done=true;return;}
        r.getNavigation().stop();SeatBlock.sitDown(level,chair,r);
        mount=r.getVehicle();
        if(mount==null){done=true;return;}
        seated=true;sat=now;
        if(job==Job.EAT)deadline=Math.max(deadline,now+150);
        if(job==Job.WATCH){
            ShowTickets.get(level).redeem(ticket);r.interest().ticket(null);
        }
    }
    private static boolean food(ItemStack stack){
        return ResidentMeals.edible(stack);
    }
    private void serve(ServerLevel level){
        served=true;
        var shelves=ShopDirectory.get(level).shelves(level,place,chair).stream().limit(12)
            .map(s->java.util.Map.entry(s,s.preferred(SettlerOutingGoal::food,this::foodRank,false)))
            .filter(e->!e.getValue().isEmpty())
            .sorted(Comparator.<java.util.Map.Entry<ShopDisplay,ItemStack>>comparingInt(e->foodRank(e.getValue())).reversed()).toList();
        for(var choice:shelves){
            var meal=choice.getKey().preferred(SettlerOutingGoal::food,this::foodRank,true);
            if(meal.isEmpty())continue;
            // Each seated family member gets their own item, not a second share of a parent's meal.
            if(familyOnly){
                r.hunger().eat(ResidentMeals.nutrition(meal));
                r.shopLife().homeMeal(r,level.getGameTime());
                r.shopLife().remember(place,ResidentShopLife.Outcome.TOOK,meal,level.getGameTime());
            }else r.shopLife().took(r,level,place,ShopCategory.GROCER,meal,level.getGameTime());
            r.interest().restaurant(level,place.name());
            FamilyTable.ateAtRestaurant(r,level,true);
            r.playSound(SoundEvents.GENERIC_EAT,.55F,1.0F);
            return;
        }
        done=true;
    }
    private int foodRank(ItemStack stack){
        return r.shopLife().articleScore(r,place,stack,ItemStack.EMPTY,true);
    }
    private void watch(ServerLevel level){
        var show=ticket.show(level);
        if(show==null||r.hunger().urgent()){done=true;return;}
        if(show.started()){
            if(watched==0&&show.encore()&&r.musicMemory().superFan(r))r.wearingEncoreBeanie(true);
            if(++watched==20)r.lifeStory().performance(show,place.name(),CivicBook.day(level));
            return;
        }
        if(show.scheduled()&&show.admission(level))return;
        if(watched>0&&show.status().equals("FINISHED")){
            r.lifeStory().performance(show,place.name(),CivicBook.day(level));
            r.interest().outing("show",place.name(),100);
            if(show.encore())r.lifeStory().witnessedEncore(CivicBook.day(level));
            ShowBridge.completed(level,show,false);
            if (!show.encore()) for (var player : level.players()) {
                if (place.inside(player.blockPosition())) NativeProgress.award(player,"a_real_show");
            }
            var facing=level.getBlockState(chair).getValue(BlockStateProperties.HORIZONTAL_FACING);
            var spot=VenueDirectory.approaches(level,place,chair).stream()
                .sorted(Comparator.<BlockPos>comparingInt(p->p.equals(chair.relative(facing))?0:1)
                    .thenComparing(BlockPos::compareTo))
                .filter(p->level.noCollision(r,r.getBoundingBox().move(
                    p.getX()+.5-r.getX(),p.getY()-r.getY(),p.getZ()+.5-r.getZ())))
                .filter(p->level.getEntitiesOfClass(Resident.class,new net.minecraft.world.phys.AABB(p),
                    other->other!=r&&!other.isPassenger()).isEmpty()).findFirst().orElse(null);
            if(spot!=null){
                r.stopRiding();mount=null;
                r.moveTo(spot.getX()+.5,spot.getY(),spot.getZ()+.5,facing.toYRot(),0);
                r.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                r.applauding(true);
                ShowBridge.completed(level,show,true);
                if (!show.encore()) for (var player : level.players()) {
                    if (place.inside(player.blockPosition())) NativeProgress.award(player,"standing_ovation");
                }
                ovationEnd=level.getGameTime()+64+Math.floorMod(r.getId(),13);
                return;
            }
        }
        if(watched>0&&show.status().equals("SHORTENED"))r.interest().outing("short_show",place.name(),30);
        done=true;
    }
    @Override public void stop(){
        if(job==Job.WATCH)r.wearingEncoreBeanie(false);
        r.applauding(false);ovationEnd=0;
        r.getNavigation().stop();
        if(job==Job.WATCH&&seated&&place!=null&&r.isAlive())r.interest().returnFrom(place);
        if(r.getVehicle()==mount&&mount!=null)r.stopRiding();
        if(familyOnly&&family!=null&&r.level() instanceof ServerLevel s){
            family.finish(s);
            family=null;
        }
        if(chair!=null&&r.level() instanceof ServerLevel s)VenueDirectory.get(s).release(chair,r.getUUID());
        retry=Math.max(retry,r.level().getGameTime()+35);mount=null;chair=null;
    }
}
