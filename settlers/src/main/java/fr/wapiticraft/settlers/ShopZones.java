package fr.wapiticraft.settlers;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Committed zones stay reserved even when the sign's chunk is unloaded. */
final class ShopZones extends SavedData {
    private static final Factory<ShopZones> FACTORY = new Factory<>(ShopZones::new, ShopZones::load);
    private final Map<BlockPos, ShopMarker.Area> zones = new HashMap<>();

    static ShopZones get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "wapiticraft_settlers_shops");
    }

    void put(BlockPos sign, ShopMarker.Area area) {
        var old = area == null ? zones.remove(sign) : zones.put(sign.immutable(), area);
        if (!Objects.equals(old, area)) setDirty();
    }

    boolean overlaps(BlockPos sign, ShopMarker.Area candidate) {
        for (var zone : zones.entrySet())
            if (!sign.equals(zone.getKey()) && candidate.overlaps(zone.getValue())) return true;
        return false;
    }

    private static ShopZones load(CompoundTag tag, HolderLookup.Provider registries) {
        var result = new ShopZones();
        var rows = tag.getList("Zones", Tag.TAG_COMPOUND);
        for (int i=0;i<rows.size();i++) {
            var row = rows.getCompound(i);
            int[] a = row.getIntArray("Area");
            if (row.contains("Sign",Tag.TAG_LONG) && a.length==6 && a[0]<=a[3] && a[1]<=a[4] && a[2]<=a[5])
                result.zones.put(BlockPos.of(row.getLong("Sign")), new ShopMarker.Area(a[0],a[1],a[2],a[3],a[4],a[5]));
        }
        return result;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var rows = new ListTag();
        zones.forEach((sign, area) -> {
            var row = new CompoundTag();
            row.putLong("Sign",sign.asLong());
            row.putIntArray("Area",area.coordinates());
            rows.add(row);
        });
        tag.put("Zones",rows);
        return tag;
    }
}
