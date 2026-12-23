package fr.wapiticraft.musicians;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Reusable setlists hold audio IDs, not tied to a published release. Contract snapshots are separate. */
final class BandSetlists extends SavedData {
    private static final Factory<BandSetlists> FACTORY = new Factory<>(BandSetlists::new,BandSetlists::load,null);
    private static final int MAX_LISTS=32, MAX_TRACKS=48;
    record ListEntry(String hash,long duration,String title) {
        ListEntry(String hash,long duration){this(hash,duration,"");}
        ListEntry {
            if(hash==null||!hash.matches("[0-9a-f]{64}")||duration<=0||duration>1_800_000||title==null||title.length()>96||title.codePoints().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("invalid_track");
        }
    }
    record Setlist(UUID id,UUID owner,UUID band,String title,List<ListEntry> main,List<ListEntry> encore) {
        Setlist {
            Objects.requireNonNull(id); Objects.requireNonNull(owner); Objects.requireNonNull(band);
            if(title==null||title.isBlank()||title.length()>64||title.codePoints().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("invalid_title");
            main=List.copyOf(main);encore=List.copyOf(encore);
            if(main.size()+encore.size()>MAX_TRACKS)throw new IllegalArgumentException("too_many_tracks");
        }
        long duration(){return java.util.stream.Stream.concat(main.stream(),encore.stream()).mapToLong(ListEntry::duration).sum();}
        List<ListEntry> runningOrder(){return java.util.stream.Stream.concat(main.stream(),encore.stream()).toList();}
    }
    private final Map<UUID,Setlist> lists=new LinkedHashMap<>();
    static BandSetlists get(ServerLevel level){
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,"wapiticraft_musicians_setlists");
    }
    void claimDemoOwner(UUID owner){
        boolean[] changed={false};
        lists.replaceAll((id,l)->{
            if(!l.owner().equals(DemoWorldOwnership.UNCLAIMED))return l;
            changed[0]=true;return new Setlist(l.id(),owner,l.band(),l.title(),l.main(),l.encore());
        });
        if(changed[0])setDirty();
    }
    List<Setlist> forBand(UUID owner,UUID band){
        return lists.values().stream().filter(l->l.owner().equals(owner)&&l.band().equals(band)).toList();
    }
    Optional<Setlist> owned(UUID owner,UUID id){
        return Optional.ofNullable(lists.get(id)).filter(l->l.owner().equals(owner));
    }
    Optional<Setlist> find(UUID owner,UUID band,UUID id){
        return Optional.ofNullable(lists.get(id)).filter(l->l.owner().equals(owner)&&l.band().equals(band));
    }
    Setlist saveList(UUID owner,BandRegistry.Band band,UUID existing,String title,List<ListEntry> main,List<ListEntry> encore){
        if(!band.owner().equals(owner)||band.archived())throw new IllegalArgumentException("band");
        var before=existing==null?null:lists.get(existing);
        if(existing!=null&&(before==null||!before.owner().equals(owner)||!before.band().equals(band.id())))
            throw new IllegalArgumentException("list");
        if(existing==null&&forBand(owner,band.id()).size()>=MAX_LISTS)throw new IllegalArgumentException("list_limit");
        var updated=new Setlist(existing==null?UUID.randomUUID():existing,owner,band.id(),title.strip(),main,encore);
        lists.put(updated.id(),updated);setDirty();return updated;
    }
    private static ListTag rows(List<ListEntry> tracks){
        var rows=new ListTag();
        for(var t:tracks){var row=new CompoundTag();row.putString("Hash",t.hash());row.putLong("Duration",t.duration());row.putString("Title",t.title());rows.add(row);}
        return rows;
    }
    private static List<ListEntry> parse(ListTag rows){
        if(rows.size()>MAX_TRACKS)throw new IllegalArgumentException("too_many_tracks");
        List<ListEntry> tracks=new ArrayList<>();
        for(Tag item:rows){var row=(CompoundTag)item;tracks.add(new ListEntry(row.getString("Hash"),row.getLong("Duration"),row.getString("Title")));}
        return tracks;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider provider){
        tag.putInt("Schema",1);var entries=new ListTag();
        for(var list:lists.values()){
            var row=new CompoundTag();row.putUUID("Id",list.id());row.putUUID("Owner",list.owner());
            row.putUUID("Band",list.band());row.putString("Title",list.title());row.put("Main",rows(list.main()));
            row.put("Encore",rows(list.encore()));entries.add(row);
        }
        tag.put("Setlists",entries);return tag;
    }
    static BandSetlists load(CompoundTag tag,HolderLookup.Provider provider){
        if(tag.getInt("Schema")!=1)throw new IllegalArgumentException("invalid_setlists");
        var result=new BandSetlists();
        for(Tag item:tag.getList("Setlists",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)item;
            var l=new Setlist(row.getUUID("Id"),row.getUUID("Owner"),row.getUUID("Band"),row.getString("Title"),
                parse(row.getList("Main",Tag.TAG_COMPOUND)),parse(row.getList("Encore",Tag.TAG_COMPOUND)));
            if(result.lists.putIfAbsent(l.id(),l)!=null)throw new IllegalArgumentException("duplicate_setlist");
        }
        return result;
    }
}
