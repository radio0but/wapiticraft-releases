package fr.wapiticraft.settlers;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/** Invisible building preference associated with a physical double bed, not its current occupants. */
final class CradleReservations extends SavedData {
    private static final Factory<CradleReservations> FACTORY=new Factory<>(CradleReservations::new,CradleReservations::load);
    private record Key(ResourceKey<Level> dimension,BlockPos first,BlockPos second){
        static Key of(ResourceKey<Level> dim,BlockPos a,BlockPos b){return a.compareTo(b)<0?new Key(dim,a.immutable(),b.immutable()):new Key(dim,b.immutable(),a.immutable());}
    }
    record Spot(BlockPos pos,Direction facing){
        Spot{pos=pos.immutable();if(!facing.getAxis().isHorizontal())throw new IllegalArgumentException("Horizontal cradle orientation required");}
        BlockPos foot(){return pos.relative(facing.getOpposite());}
        boolean contains(BlockPos p){return pos.equals(p)||foot().equals(p);}
    }
    private final Map<Key,Spot> claims=new HashMap<>();
    static CradleReservations get(ServerLevel level){return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,"wapiticraft_cradle_reservations");}
    Spot forPair(ServerLevel level,BlockPos a,BlockPos b){return claims.get(Key.of(level.dimension(),a,b));}
    boolean blockedByOther(ServerLevel level,BlockPos pos,BlockPos a,BlockPos b){
        Key own=Key.of(level.dimension(),a,b);
        return claims.entrySet().stream().anyMatch(e->e.getKey().dimension.equals(level.dimension())&&!e.getKey().equals(own)&&e.getValue().contains(pos));
    }
    boolean canExtend(ServerLevel level,BlockPos cradle,BlockPos foot){
        return claims.entrySet().stream().noneMatch(e->e.getKey().dimension.equals(level.dimension())&&!e.getValue().pos.equals(cradle)&&e.getValue().contains(foot));
    }
    Direction facingFor(ServerLevel level,BlockPos bed,BlockPos pos,Direction fallback){
        for(var e:claims.entrySet())if(e.getKey().dimension.equals(level.dimension())&&(e.getKey().first.equals(bed)||e.getKey().second.equals(bed))&&e.getValue().pos.equals(pos))return e.getValue().facing;
        return fallback;
    }
    boolean reserve(ServerLevel level,SettlerBeds.SlotPair pair,Spot spot){
        var actual=SettlerBeds.get(level).reservationPair(level,pair.first());
        if(actual==null||!Key.of(level.dimension(),actual.first(),actual.second()).equals(Key.of(level.dimension(),pair.first(),pair.second()))||!SettlerFamilies.validReservation(level,pair.first(),pair.second(),spot))return false;
        claims.put(Key.of(level.dimension(),pair.first(),pair.second()),spot);setDirty();return true;
    }
    void clear(ServerLevel level,SettlerBeds.SlotPair pair){if(claims.remove(Key.of(level.dimension(),pair.first(),pair.second()))!=null)setDirty();}
    void forget(ServerLevel level,BlockPos bed){if(claims.keySet().removeIf(k->k.dimension.equals(level.dimension())&&(k.first.equals(bed)||k.second.equals(bed))))setDirty();}
    static CradleReservations load(CompoundTag tag,HolderLookup.Provider registries){
        var data=new CradleReservations();
        for(Tag raw:tag.getList("Reservations",Tag.TAG_COMPOUND)){
            var v=(CompoundTag)raw;
            var dim=ResourceLocation.tryParse(v.getString("Dimension"));var facing=Direction.byName(v.getString("Facing"));
            if(dim==null||facing==null||!facing.getAxis().isHorizontal()||!v.contains("First",Tag.TAG_LONG)||!v.contains("Second",Tag.TAG_LONG)||!v.contains("Pos",Tag.TAG_LONG))continue;
            var a=BlockPos.of(v.getLong("First"));var b=BlockPos.of(v.getLong("Second"));
            if(a.equals(b)||a.distManhattan(b)!=1||a.getY()!=b.getY())continue;
            var key=Key.of(ResourceKey.create(Registries.DIMENSION,dim),a,b);var spot=new Spot(BlockPos.of(v.getLong("Pos")),facing);
            if(data.claims.entrySet().stream().noneMatch(e->e.getKey().dimension.equals(key.dimension)&&(e.getValue().contains(spot.pos)||e.getValue().contains(spot.foot()))))data.claims.putIfAbsent(key,spot);
        }
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){
        var rows=new ListTag();claims.forEach((k,s)->{var v=new CompoundTag();v.putString("Dimension",k.dimension.location().toString());v.putLong("First",k.first.asLong());v.putLong("Second",k.second.asLong());v.putLong("Pos",s.pos.asLong());v.putString("Facing",s.facing.getSerializedName());rows.add(v);});
        tag.put("Reservations",rows);return tag;
    }
}
