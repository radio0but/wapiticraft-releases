package fr.wapiticraft.settlers;

import fr.wapiticraft.settlers.domain.FoundingCampaign;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;

/** Saved per dimension and chunk; the last successful day survives removing every flag. */
final class Colony extends SavedData {
    private record Key(String dimension, long chunk) {}
    private final Map<Key, FoundingCampaign> chunks = new HashMap<>();
    private record Flag(String dimension,long pos){}
    private final java.util.Set<Flag> retired=new java.util.HashSet<>();
    boolean isRetired(ServerLevel l,BlockPos p){return retired.contains(new Flag(l.dimension().location().toString(),p.asLong()));}
    void clearRetired(ServerLevel l,BlockPos p){if(retired.remove(new Flag(l.dimension().location().toString(),p.asLong())))setDirty();}
    void retireFlags(){
        chunks.forEach((key,campaign)->campaign.flags().keySet().forEach(pos->retired.add(new Flag(key.dimension,pos))));
        chunks.clear();setDirty();
    }

    static Colony get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
            new Factory<>(Colony::new, Colony::load), "wapiticraft_settlers_colony");
    }

    private static Key key(ServerLevel level, BlockPos pos) {
        return new Key(level.dimension().location().toString(), new ChunkPos(pos).toLong());
    }

    FoundingCampaign register(ServerLevel level, BlockPos pos, long day) {
        var campaign = chunks.computeIfAbsent(key(level, pos), ignored -> new FoundingCampaign());
        if (campaign.place(pos.asLong(),day,CivicBook.get(level).flagDays())) setDirty();
        return campaign;
    }

    void remove(ServerLevel level, BlockPos pos) {
        var key = key(level, pos);
        var campaign = chunks.get(key);
        if (campaign == null || !campaign.remove(pos.asLong())) return;
        if (campaign.flags().isEmpty() && campaign.lastArrivalDay() == Long.MIN_VALUE) chunks.remove(key);
        setDirty();
    }

    private static Colony load(CompoundTag tag, HolderLookup.Provider registries) {
        Colony colony = new Colony();
        for (Tag entry : tag.getList("Chunks", Tag.TAG_COMPOUND)) {
            CompoundTag saved = (CompoundTag) entry;
            var campaign = new FoundingCampaign();
            if (saved.contains("LastArrival", Tag.TAG_LONG)) campaign.recordArrival(saved.getLong("LastArrival"));
            for (Tag flag : saved.getList("Flags", Tag.TAG_COMPOUND)) {
                CompoundTag placed = (CompoundTag) flag;
                campaign.place(placed.getLong("Pos"),placed.getLong("Day"),
                    placed.getInt("Days")>0?placed.getInt("Days"):FoundingCampaign.DURATION_DAYS);
            }
            colony.chunks.put(new Key(saved.getString("Dimension"), saved.getLong("Chunk")), campaign);
        }
        if (!tag.contains("Chunks", Tag.TAG_LIST) && tag.contains("Anchor", Tag.TAG_LONG)) {
            // Old saves had a single world-wide campaign. A finished one is not a placement ban.
            long anchor = tag.getLong("Anchor");
            var campaign = new FoundingCampaign();
            if (tag.getLong("Last") >= tag.getLong("First")) campaign.recordArrival(tag.getLong("Last"));
            if (!tag.getBoolean("Finished")) campaign.place(anchor, tag.getLong("First"));
            colony.chunks.put(new Key(tag.getString("Dimension"), new ChunkPos(BlockPos.of(anchor)).toLong()), campaign);
            colony.setDirty();
        }
        for(Tag t:tag.getList("Retired",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)t;colony.retired.add(new Flag(row.getString("Dimension"),row.getLong("Pos")));
        }
        return colony;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag entries = new ListTag();
        chunks.forEach((key, campaign) -> {
            CompoundTag saved = new CompoundTag();
            saved.putString("Dimension", key.dimension());
            saved.putLong("Chunk", key.chunk());
            if (campaign.lastArrivalDay() != Long.MIN_VALUE) saved.putLong("LastArrival", campaign.lastArrivalDay());
            ListTag flags = new ListTag();
            campaign.flags().forEach((pos, day) -> {
                CompoundTag placed = new CompoundTag();
                placed.putLong("Pos", pos);
                placed.putLong("Day",day);placed.putInt("Days",campaign.days(pos));
                flags.add(placed);
            });
            saved.put("Flags", flags);
            entries.add(saved);
        });
        tag.put("Chunks", entries);
        var old=new ListTag();
        for(var f:retired){
            var t=new CompoundTag();t.putString("Dimension",f.dimension);t.putLong("Pos",f.pos);old.add(t);
        }
        tag.put("Retired",old);
        return tag;
    }
}
