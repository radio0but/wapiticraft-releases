package fr.wapiticraft.musicians;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Only facts about the Overworld's eligible venues are durable; live actors never are. */
final class EncoreHistory extends SavedData {
    private static final Factory<EncoreHistory> FACTORY = new Factory<>(EncoreHistory::new, EncoreHistory::load, null);
    private static final int MAX_VENUES = 256;
    private boolean pressed;
    private final java.util.Set<java.util.UUID> sponsors=new java.util.HashSet<>();
    private final Map<BlockPos,Venue> venues = new LinkedHashMap<>();
    record Venue(long rolled, long lastShow) {}
    static EncoreHistory get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,"wapiticraft_encore_history");
    }

    static EncoreHistory load(CompoundTag tag, HolderLookup.Provider registry) {
        var data = new EncoreHistory();
        data.pressed=tag.getBoolean("Pressed");
        for(var raw:tag.getList("Sponsors",Tag.TAG_INT_ARRAY))
            if(raw instanceof net.minecraft.nbt.IntArrayTag uuid && uuid.size()==4)
                data.sponsors.add(net.minecraft.nbt.NbtUtils.loadUUID(uuid));
        for (var value : tag.getList("Venues",Tag.TAG_COMPOUND)) {
            if (data.venues.size()>=MAX_VENUES) break;
            var v=(CompoundTag)value;
            if (!v.contains("Stage",Tag.TAG_LONG)) continue;
            data.venues.put(BlockPos.of(v.getLong("Stage")),new Venue(v.getLong("Rolled"),v.getLong("LastShow")));
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registry) {
        tag.putBoolean("Pressed",pressed);
        var sponsorsTag=new ListTag();
        sponsors.stream().sorted().forEach(id->sponsorsTag.add(net.minecraft.nbt.NbtUtils.createUUID(id)));
        tag.put("Sponsors",sponsorsTag);
        var list=new ListTag();
        venues.forEach((pos,row)->{
            var v=new CompoundTag(); v.putLong("Stage",pos.asLong()); v.putLong("Rolled",row.rolled);
            v.putLong("LastShow",row.lastShow); list.add(v);
        });
        tag.put("Venues",list);
        return tag;
    }

    boolean alreadySponsored(java.util.UUID player){return sponsors.contains(player);}
    void useSponsor(java.util.UUID player){if(player!=null && sponsors.add(player))setDirty();}
    boolean hasVinyl() { return pressed; }
    void pressed() { if (!pressed) { pressed=true;setDirty(); } }
    Map<BlockPos,Venue> venues() { return Map.copyOf(venues); }
    void normalShow(BlockPos pos) {
        if (venues.containsKey(pos) || venues.size()>=MAX_VENUES) return;
        venues.put(pos.immutable(),new Venue(-1,-1));setDirty();
    }
    void rolled(BlockPos pos,long day) {
        venues.computeIfPresent(pos,(key,v)->new Venue(day,v.lastShow));setDirty();
    }
    void performed(BlockPos pos,long day) {
        venues.computeIfPresent(pos,(key,v)->new Venue(v.rolled,day));setDirty();
    }
}
