package fr.wapiticraft.settlers;

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import java.util.EnumSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

final class YulePartyGoal extends Goal {
    private final Resident r;
    private YuleParties.Party party;
    private YuleParties.Place place;
    private Path path;
    private BlockPos target;
    private boolean leavingNursery,entry,arrived,done,rose;
    private long retry;
    YulePartyGoal(Resident r){this.r=r;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}
    @Override public boolean canUse(){
        if(!(r.level() instanceof ServerLevel l)||!YuleParties.available(r)||YuleParties.childRest(l,r)||r.isPassenger()||l.getGameTime()<retry)return false;
        retry=l.getGameTime()+25;
        party=YuleParties.get(l).forGuest(r);
        if(party==null||(place=party.guests.get(r.getUUID()))==null)return false;
        // Remaining at home must not exclude elders from a gathering in their own household.
        if(r.homeCareActive(l)){
            var fridge=r.homeLife().fridge(l,r);
            if(party.isDiningOut()||fridge==null||!fridge.getBlockPos().equals(party.fridge))return false;
        }
        arrived=false;done=false;leavingNursery=false;entry=false;rose=false;
        if(party.isDiningOut()){
            if(!(l.getBlockEntity(party.venue) instanceof ShopMarker shop))return false;
            if(!shop.inside(r.blockPosition())){
                if(r.isBaby()&&r.childhood()!=null&&party.dinner>=0
                        &&r.blockPosition().closerThan(r.childhood().home().pos(),12)
                        &&plan(l,homeExits(l,r.childhood().home().pos()))){
                    leavingNursery=true;
                    return true;
                }
                return restaurantEntry(l,shop);
            }
            return plan(l,VenueDirectory.approaches(l,shop,place.seat()));
        }
        return plan(l,Set.of(place.aim()));
    }
    private Set<BlockPos> homeExits(ServerLevel l,BlockPos crib){
        var room=ResidentHome.roomFrom(l,r.blockPosition());
        var exits=new java.util.HashSet<BlockPos>();
        for(var inside:room)for(var d:net.minecraft.core.Direction.Plane.HORIZONTAL){
            var door=inside.relative(d);
            var state=l.getBlockState(door);
            if(!(state.getBlock() instanceof net.minecraft.world.level.block.DoorBlock)
                    ||!door.closerThan(crib,13))continue;
            var outside=door.relative(d);
            if(!room.contains(outside)&&SettlerFamilies.walkable(l,outside))exits.add(outside);
        }
        return exits;
    }
    private boolean restaurantEntry(ServerLevel l,ShopMarker shop){
        entry=true;
        if(ResidentHome.close(r,shop.entry())&&ResidentHome.sameSideOfWall(l,r,shop.entry())){
            target=shop.entry();path=null;return true;
        }
        // Through streets and doors rather than a short radius around the building.
        path=SettlerTravel.route(r,shop.entry());
        if(path==null)return false;
        target=path.getTarget();
        return true;
    }
    private boolean plan(ServerLevel l,Set<BlockPos> aims){
        for(var p:aims)if(ResidentHome.close(r,p)&&ResidentHome.sameSideOfWall(l,r,p)){target=p;path=null;return true;}
        path=ResidentHome.exactPath(r,aims);
        if(path==null)return false;
        target=path.getTarget();return true;
    }
    @Override public void start(){
        if(path!=null)r.getNavigation().moveTo(path,r.isBaby()&&party.isDiningOut()?1.0:.90);
    }
    @Override public boolean canContinueToUse(){
        return !done&&r.level() instanceof ServerLevel l&&party!=null&&party.alive(l)&&party.guests.containsKey(r.getUUID())&&YuleParties.available(r)&&!YuleParties.childRest(l,r);
    }
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){
        if(!(r.level() instanceof ServerLevel l)||party==null||target==null)return;
        if(!party.isDiningOut()){
            if(r.yuleGreeting()!=0){r.getNavigation().stop();return;}
            if(!r.isPassenger()&&(arrived||ResidentHome.close(r,target))){
                YuleParties.greet(l,party,r);
                if(r.yuleGreeting()!=0)return;
            }
        }
        if(arrived){
            if(party.isDiningOut()){
                if(!r.isPassenger()||!VenueDirectory.exists(l,place.seat(),false)){done=true;return;}
                VenueSeat.faceOccupant(l.getBlockState(place.seat()),r);
                return;
            }
            var now=l.getGameTime();
            if(!rose&&place.seat()!=null&&r.isPassenger()){
                if(party.dinner>=0&&now-party.dinner>=150||YuleParties.tabletop(l,place.seat())==null){
                    r.stopRiding();rose=true;
                    VenueDirectory.get(l).release(place.seat(),r.getUUID());
                    var path=ResidentHome.exactPath(r,Set.of(place.aim()));
                    if(path!=null)r.getNavigation().moveTo(path,.85);
                }else{
                    VenueSeat.faceOccupant(l.getBlockState(place.seat()),r);
                    return;
                }
            }
            if(Math.floorMod(now+r.getId(),12)==0){
                double dx=r.getX()-party.focusX,dz=r.getZ()-party.focusZ;
                if(dx*dx+dz*dz>.25)r.getLookControl().setLookAt(party.focusX,r.getEyeY()-.10,party.focusZ);
                else for(var guest:party.present)if(!guest.equals(r.getUUID())&&l.getEntity(guest) instanceof Resident other){
                    r.getLookControl().setLookAt(other,20,20);break;
                }
            }
            boolean dance=YuleParties.playing(l,party)&&!r.isPassenger()&&r.getNavigation().isDone()
                &&!l.getBlockState(r.blockPosition()).is(Settlers.DINING_TOP.get())
                &&!l.getBlockState(r.blockPosition().below()).is(Settlers.DINING_TOP.get());
            r.yuleDancing(dance);
            if(dance&&Math.floorMod(now+r.getId()*5L,18)==0)
                l.sendParticles(ParticleTypes.NOTE,r.getX(),r.getEyeY()+.45,r.getZ(),1,0,0,0,0);
            return;
        }
        if(!ResidentHome.close(r,target)){if(r.getNavigation().isDone())done=true;return;}
        if(leavingNursery){
            if(!ResidentHome.sameSideOfWall(l,r,target)){if(r.getNavigation().isDone())done=true;return;}
            leavingNursery=false;
            if(!(l.getBlockEntity(party.venue) instanceof ShopMarker shop)||!restaurantEntry(l,shop)){done=true;return;}
            if(path!=null)r.getNavigation().moveTo(path,1.0);
            return;
        }
        if(entry){
            entry=false;
            if(!(l.getBlockEntity(party.venue) instanceof ShopMarker shop)||!plan(l,VenueDirectory.approaches(l,shop,place.seat()))){done=true;return;}
            if(path!=null)r.getNavigation().moveTo(path,.85);
            return;
        }
        if(!ResidentHome.sameSideOfWall(l,r,target)){done=true;return;}
        r.getNavigation().stop();
        if(party.festive&&!party.isDiningOut()&&place.seat()!=null&&party.dinner<0){
            YuleParties.get(l).arrive(party,r);
            return;
        }
        if(place.seat()!=null){
            var venues=VenueDirectory.get(l);
            var now=l.getGameTime();
            if((party.isDiningOut()||YuleParties.tabletop(l,place.seat())!=null&&(party.dinner<0||now-party.dinner<150))
                &&!SeatBlock.isSeatOccupied(l,place.seat())&&venues.reserve(place.seat(),r.getUUID(),now)){
                SeatBlock.sitDown(l,place.seat(),r);
                if(r.isPassenger())VenueSeat.faceOccupant(l.getBlockState(place.seat()),r);
            }
            if(!r.isPassenger()&&party.isDiningOut()){done=true;return;}
        }
        arrived=true;YuleParties.get(l).arrive(party,r);
    }
    @Override public void stop(){
        r.yuleDancing(false);
        r.getNavigation().stop();
        if(party!=null&&arrived&&r.level() instanceof ServerLevel l)YuleParties.get(l).interrupted(l,party,r);
        party=null;place=null;target=null;path=null;arrived=false;
    }
}
