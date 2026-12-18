package fr.wapiticraft.settlers;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Only decorations placed through the seasonal block item are tracked here. */
final class YuleLooseDecor extends SavedData {
    private static final int MAX=2048;
    private record Decor(int year,int style){}
    private final Map<BlockPos,Decor> places=new LinkedHashMap<>();
    private static final Factory<YuleLooseDecor> FACTORY=new Factory<>(YuleLooseDecor::new,YuleLooseDecor::load);
    static YuleLooseDecor get(ServerLevel level){
        return level.getDataStorage().computeIfAbsent(FACTORY,"wapiticraft_yule_loose_decor");
    }
    boolean canTrack(BlockPos pos){return places.size()<MAX||places.containsKey(pos);}
    void placed(BlockPos pos,int year,int style){if(canTrack(pos)){places.put(pos.immutable(),new Decor(year,style));setDirty();}}
    void removed(BlockPos pos){if(places.remove(pos)!=null)setDirty();}
    static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event){
        var server=event.getServer();
        if(server.getTickCount()%80!=0)return;
        int year=YuleSeason.current(server).orElse(-1);
        for(var level:server.getAllLevels())get(level).expire(level,year);
    }
    private void expire(ServerLevel l,int current){
        var iter=places.entrySet().iterator();int changed=0;
        while(iter.hasNext()&&changed<64){
            var row=iter.next();var at=row.getKey();var decor=row.getValue();
            if(current==decor.year||!l.hasChunkAt(at))continue;
            // Untrack before invoking neighbor updates, then remove only that exact seasonal item.
            iter.remove();changed++;setDirty();
            var expected=Settlers.YULE_PIECE.get().defaultBlockState().setValue(YulePiece.STYLE,decor.style);
            if(l.getBlockState(at).equals(expected))l.removeBlock(at,false);
            // A neighbor removal may have updated this registry. Start from its new iterator.
            iter=places.entrySet().iterator();
        }
    }
    private static YuleLooseDecor load(CompoundTag tag,HolderLookup.Provider provider){
        var state=new YuleLooseDecor();
        for(var raw:tag.getList("Decorations",Tag.TAG_COMPOUND)){
            if(state.places.size()>=MAX)break;
            var row=(CompoundTag)raw;
            if(row.contains("Position"))state.places.put(BlockPos.of(row.getLong("Position")),
                new Decor(row.getInt("Year"),Math.clamp(row.getInt("Style"),0,4)));
        }
        return state;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider provider){
        var rows=new ListTag();
        places.forEach((pos,decor)->{
            var row=new CompoundTag();row.putLong("Position",pos.asLong());row.putInt("Year",decor.year);row.putInt("Style",decor.style);rows.add(row);
        });
        tag.put("Decorations",rows);
        return tag;
    }
}
