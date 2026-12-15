package fr.wapiticraft.musicians;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Shared by dimensions, without loading chunks merely to count visitors. */
public final class VisitorRegistry extends SavedData {
    private static final Factory<VisitorRegistry> FACTORY = new Factory<>(VisitorRegistry::new, VisitorRegistry::load, null);
    private final Map<String, UUID> visitors = new HashMap<>();
    private final Map<String, Long> spawnDays = new HashMap<>();
    private String principalDimension = "";
    private long principalPos;

    public static VisitorRegistry get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "wapiticraft_musicians_visitor");
    }
    private static String dimension(ServerLevel level) { return level.dimension().location().toString(); }
    private static String chunkKey(ServerLevel level, BlockPos pos) {
        return dimension(level) + ":" + (pos.getX() >> 4) + ":" + (pos.getZ() >> 4);
    }
    private static VisitorRegistry load(CompoundTag tag, HolderLookup.Provider registries) {
        VisitorRegistry data = new VisitorRegistry();
        data.principalDimension = tag.getString("PrincipalDimension");
        data.principalPos = tag.getLong("PrincipalPos");
        ListTag list = tag.getList("Visitors", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            if (entry.hasUUID("UUID")) data.visitors.put(entry.getString("Chunk"), entry.getUUID("UUID"));
            if (entry.contains("SpawnDay")) data.spawnDays.put(entry.getString("Chunk"), entry.getLong("SpawnDay"));
        }
        ListTag days = tag.getList("SpawnDays", Tag.TAG_COMPOUND);
        for (int i = 0; i < days.size(); i++) { CompoundTag entry = days.getCompound(i); data.spawnDays.put(entry.getString("Chunk"), entry.getLong("Day")); }
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("PrincipalDimension", principalDimension);
        tag.putLong("PrincipalPos", principalPos);
        ListTag list = new ListTag();
        visitors.forEach((chunk, id) -> { CompoundTag entry = new CompoundTag(); entry.putString("Chunk", chunk); entry.putUUID("UUID", id); list.add(entry); });
        tag.put("Visitors", list);
        ListTag days = new ListTag();
        spawnDays.forEach((chunk, day) -> { CompoundTag entry = new CompoundTag(); entry.putString("Chunk", chunk); entry.putLong("Day", day); days.add(entry); });
        tag.put("SpawnDays", days);
        return tag;
    }
    public boolean hasPrincipal() { return !principalDimension.isEmpty(); }
    public boolean isPrincipal(ServerLevel level, BlockPos pos) { return principalDimension.equals(dimension(level)) && principalPos == pos.asLong(); }
    public void choosePrincipal(ServerLevel level, BlockPos pos) { principalDimension = dimension(level); principalPos = pos.asLong(); setDirty(); }
    public void clearPrincipal(ServerLevel level, BlockPos pos) { if (isPrincipal(level, pos)) { principalDimension = ""; setDirty(); } }
    public boolean occupied(ServerLevel level, BlockPos pos) { return visitors.containsKey(chunkKey(level, pos)); }
    public void reserve(ServerLevel level, BlockPos pos, UUID id) { String key = chunkKey(level, pos); visitors.put(key, id); spawnDays.put(key, Math.floorDiv(level.getDayTime(), 24000L)); setDirty(); }
    /** Day changes expire unloaded visitors' reservations without force-loading chunks. */
    public boolean canSpawnToday(ServerLevel level, BlockPos pos) {
        String key = chunkKey(level, pos);
        long day = Math.floorDiv(level.getDayTime(), 24000L);
        Long previous = spawnDays.get(key);
        if (previous != null && previous != day) { if (visitors.remove(key) != null) setDirty(); }
        return !visitors.containsKey(key) && (previous == null || previous != day);
    }
    /** Reconcile a loaded entity with saved data, without probing unloaded chunks. */
    public boolean reconcile(ServerLevel level, BlockPos pos, UUID id) {
        String key = chunkKey(level, pos);
        UUID existing = visitors.get(key);
        long day = Math.floorDiv(level.getDayTime(), 24000L);
        Long previous = spawnDays.get(key);
        if (id.equals(existing)) {
            if (previous == null) { spawnDays.put(key, day); setDirty(); }
            return true;
        }
        if (existing != null && previous != null && previous == day) return false;
        // A released reservation from today may already have been recruited or removed.
        if (existing == null && previous != null && previous == day) return false;
        visitors.put(key, id);
        spawnDays.put(key, day);
        setDirty();
        return true;
    }
    public void release(UUID id) { if (visitors.values().removeIf(id::equals)) setDirty(); }
}
