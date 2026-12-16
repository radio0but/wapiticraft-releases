package fr.wapiticraft.musicians;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;

/** Server-side contract binding. Call on the server thread after validating the Bureau menu. */
final class BandContractBooking {
    private BandContractBooking() {}
    static BandBookingPlan.Confirmed bind(ServerLevel level, UUID owner, UUID contract, UUID bandId,
                                          UUID setlistId, Predicate<BandSetlists.ListEntry> available) {
        if(level!=level.getServer().overworld())throw new IllegalArgumentException("stage_dimension");
        var shows=ScheduledShowData.get(level);
        var show=shows.findByContract(contract).orElseThrow(()->new IllegalArgumentException("schedule_first"));
        if(!show.ownerId().equals(owner)||show.status()!=ScheduledShowData.Status.SCHEDULED)
            throw new IllegalArgumentException("schedule_first");
        if(shows.bandPlan(contract).isPresent())throw new IllegalArgumentException("already_booked");
        if(shows.isLive(contract))throw new IllegalArgumentException("live_contract");
        var stage=shows.stage(contract);
        if(stage==null||!level.hasChunkAt(stage))throw new IllegalArgumentException("link_stage_first");
        var tiles=StageInstruments.tiles(level,stage);
        if(tiles.isEmpty())throw new IllegalArgumentException("link_stage_first");
        var band=BandRegistry.get(level).find(owner,bandId).orElseThrow(()->new IllegalArgumentException("band"));
        var setlist=BandSetlists.get(level).find(owner,bandId,setlistId)
            .orElseThrow(()->new IllegalArgumentException("setlist"));
        if(!setlist.runningOrder().stream().allMatch(available))throw new IllegalArgumentException("unavailable_track");
        var clock=shows.realTime(show)==null?BandBookingPlan.Clock.WORLD:BandBookingPlan.Clock.REAL;
        long start=show.scheduledOverworldTick();
        long now=clock==BandBookingPlan.Clock.REAL?System.currentTimeMillis():level.getDayTime();
        if(start<=now)throw new IllegalArgumentException("schedule_first");
        long duration=clock==BandBookingPlan.Clock.REAL?setlist.duration():(setlist.duration()+49)/50;
        var window=new BandBookingPlan.Window(clock,start,Math.addExact(start,Math.max(1,duration)));
        var layout=StageInstruments.scan(level,tiles);
        var slots=new ArrayList<BandBookingPlan.Slot>();
        layout.seats().forEach((pos,role)->slots.add(new BandBookingPlan.Slot(pos,MusicalSkill.valueOf(role.name()))));
        layout.standing().forEach((pos,station)->slots.add(new BandBookingPlan.Slot(pos,MusicalSkill.valueOf(station.role().name()))));
        var eligible=new HashSet<UUID>();
        var recruited=GroupRegistry.membersForOwnerReadOnly(level,owner);
        for(var member:band.members()){
            if(!recruited.contains(member.id())||!(level.getEntity(member.id()) instanceof MusicianEntity musician)
                ||!musician.isAlive()||!musician.isRecruited()||MusicianProfiles.skill(musician,member.role())<=0) continue;
            var priorId=ShowTravelGoal.individualAssignment(musician);
            var prior=priorId==null?null:shows.findByContract(priorId).orElse(null);
            // Old contracts don't have a reliable end time; don't silently replace an active assignment.
            if(prior!=null&&(prior.status()==ScheduledShowData.Status.SCHEDULED||prior.status()==ScheduledShowData.Status.STARTED))
                throw new IllegalArgumentException("individual_booking");
            eligible.add(member.id());
        }
        var plan=BandBookingPlan.plan(owner,contract,band,setlist,window,slots,List.of(),eligible);
        if(!shows.freezeBandPlan(owner,plan))throw new IllegalArgumentException("booking_conflict");
        return plan;
    }
}
