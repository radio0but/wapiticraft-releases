package fr.wapiticraft.musicians;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;

/** Freezes a band for one signed contract without rewriting a musician's existing booking. */
final class BandBookingPlan {
    private BandBookingPlan(){}
    enum Clock { WORLD, REAL }
    record Window(Clock clock,long start,long end){
        Window{
            Objects.requireNonNull(clock);
            if(start<0||end<=start)throw new IllegalArgumentException("time_window");
        }
        // Real and Minecraft clocks cannot be safely converted because sleep and Warp Time change the rate.
        boolean overlaps(Window other){return clock!=other.clock||(start<other.end&&other.start<end);}
    }
    record Slot(BlockPos position,MusicalSkill role) {
        Slot{ position=position.immutable();Objects.requireNonNull(role); }
    }
    record Assignment(UUID musician,String name,MusicalSkill role,BlockPos position){
        Assignment{
            Objects.requireNonNull(musician);Objects.requireNonNull(name);Objects.requireNonNull(role);
            position=position.immutable();
        }
    }
    record Confirmed(UUID contract,UUID band,String performer,Window window,List<Assignment> lineup,
                     String setlistTitle,List<BandSetlists.ListEntry> tracks) {
        Confirmed {
            Objects.requireNonNull(contract);Objects.requireNonNull(band);Objects.requireNonNull(window);
            Objects.requireNonNull(performer);Objects.requireNonNull(setlistTitle);
            lineup=List.copyOf(lineup);tracks=List.copyOf(tracks);
            if(lineup.isEmpty()||lineup.size()>12||tracks.isEmpty()||tracks.size()>48)
                throw new IllegalArgumentException("booking_size");
            if(lineup.stream().map(Assignment::musician).distinct().count()!=lineup.size()||
               lineup.stream().map(Assignment::position).distinct().count()!=lineup.size())
                throw new IllegalArgumentException("booking_duplicate");
        }
    }
    record Reserved(UUID contract,UUID musician,Window window,boolean currentlyPerforming) {}

    static CompoundTag write(Confirmed plan) {
        var tag=new CompoundTag();
        tag.putUUID("Band",plan.band());tag.putString("Performer",plan.performer());
        tag.putString("Clock",plan.window().clock().name());tag.putLong("Start",plan.window().start());
        tag.putLong("End",plan.window().end());tag.putString("Setlist",plan.setlistTitle());
        var lineup=new ListTag();
        for(var a:plan.lineup()){
            var row=new CompoundTag();row.putUUID("Musician",a.musician());row.putString("Name",a.name());
            row.putString("Role",a.role().name());row.putLong("Position",a.position().asLong());lineup.add(row);
        }
        tag.put("Lineup",lineup);
        var tracks=new ListTag();
        for(var t:plan.tracks()){
            var row=new CompoundTag();row.putString("Hash",t.hash());row.putLong("Duration",t.duration());row.putString("Title",t.title());tracks.add(row);
        }
        tag.put("Tracks",tracks);
        return tag;
    }

    static Confirmed read(UUID contract,CompoundTag tag) {
        var window=new Window(Clock.valueOf(tag.getString("Clock")),tag.getLong("Start"),tag.getLong("End"));
        var rows=tag.getList("Lineup",Tag.TAG_COMPOUND);
        var audio=tag.getList("Tracks",Tag.TAG_COMPOUND);
        if(rows.size()>12||audio.size()>48)throw new IllegalArgumentException("booking_size");
        List<Assignment> lineup=new ArrayList<>();
        List<BandSetlists.ListEntry> tracks=new ArrayList<>();
        for(Tag entry:rows){
            var row=(CompoundTag)entry;
            if(!row.hasUUID("Musician")||!row.contains("Position",Tag.TAG_LONG))throw new IllegalArgumentException("booking_member");
            lineup.add(new Assignment(row.getUUID("Musician"),row.getString("Name"),
                MusicalSkill.valueOf(row.getString("Role")),BlockPos.of(row.getLong("Position"))));
        }
        for(Tag entry:audio){
            var row=(CompoundTag)entry;
            tracks.add(new BandSetlists.ListEntry(row.getString("Hash"),row.getLong("Duration"),row.getString("Title")));
        }
        if(!tag.hasUUID("Band"))throw new IllegalArgumentException("booking_band");
        return new Confirmed(contract,tag.getUUID("Band"),tag.getString("Performer"),window,lineup,tag.getString("Setlist"),tracks);
    }

    static Confirmed plan(UUID organizer,UUID contract,BandRegistry.Band band,BandSetlists.Setlist setlist,
                          Window window,List<Slot> slots,List<Reserved> bookings,Set<UUID> eligible) {
        Objects.requireNonNull(contract);
        if(band.archived()||!band.owner().equals(organizer)||!band.id().equals(setlist.band())||
           !setlist.owner().equals(organizer)||band.members().isEmpty()||setlist.main().isEmpty())
            throw new IllegalArgumentException("invalid_band_or_setlist");
        var current=band.members().stream().map(BandRegistry.Member::id).collect(java.util.stream.Collectors.toSet());
        if(current.size()!=band.members().size()||!eligible.containsAll(current))throw new IllegalArgumentException("unavailable_member");
        for(var b:bookings)if(!contract.equals(b.contract())&&current.contains(b.musician())&&
            (b.currentlyPerforming()||window.overlaps(b.window())))throw new IllegalArgumentException("booking_conflict");
        var used=new HashSet<BlockPos>();
        var lineup=new ArrayList<Assignment>();
        for(var member:band.members()){
            Slot place=slots.stream().filter(p->p.role()==member.role()&&!used.contains(p.position()))
                .min(Comparator.comparing(Slot::position)).orElseThrow(()->new IllegalArgumentException("stage_capacity"));
            used.add(place.position());
            lineup.add(new Assignment(member.id(),member.name(),member.role(),place.position()));
        }
        long minimum=setlist.duration();
        // For WORLD windows time is in ticks (50 ms at 20 TPS). The start guard still checks actual availability.
        long required=window.clock()==Clock.REAL?minimum:(minimum+49)/50;
        if(window.end()-window.start()<required)throw new IllegalArgumentException("short_window");
        return new Confirmed(contract,band.id(),band.name(),window,lineup,setlist.title(),setlist.runningOrder());
    }
}
