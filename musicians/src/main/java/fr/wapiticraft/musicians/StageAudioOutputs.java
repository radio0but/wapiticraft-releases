package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.ModRegistry;
import fr.wapiticraft.tools.MusicSpeakerBlockEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Amplifiers on the stage are the public output. Old configured speaker-only stages still work. */
final class StageAudioOutputs {
    private static final Map<MinecraftServer,Map<UUID,List<BlockPos>>> CLAIMS=new WeakHashMap<>();
    private StageAudioOutputs(){}

    static List<BlockPos> find(ServerLevel level,BlockPos stage){
        if(stage==null)return List.of();
        var amps=new ArrayList<BlockPos>();
        var legacy=new ArrayList<BlockPos>();
        for(var tile:StageInstruments.tiles(level,stage)){
            var first=tile.above();
            if(!level.hasChunkAt(first))continue;
            if(level.getBlockEntity(first) instanceof MusicSpeakerBlockEntity)legacy.add(first);
            for(int height=1;height<=4;height++){
                var p=tile.above(height);
                if(!level.hasChunkAt(p)||!level.getBlockState(p).is(ModRegistry.GUITAR_AMPLIFIER.get()))break;
                amps.add(p);
            }
        }
        var selected=amps.isEmpty()?legacy:amps;
        selected.sort(BlockPos::compareTo);
        return List.copyOf(selected);
    }

    static List<BlockPos> loaded(ServerLevel level,List<BlockPos> endpoints){
        return endpoints.stream().filter(level::hasChunkAt).filter(p->
            level.getBlockState(p).is(ModRegistry.GUITAR_AMPLIFIER.get())||
            level.getBlockEntity(p) instanceof MusicSpeakerBlockEntity).toList();
    }

    static BlockPos nearest(List<BlockPos> endpoints,Vec3 listener,double range){
        BlockPos chosen=null;double best=range*range;
        for(var p:endpoints){
            double distance=p.distToCenterSqr(listener);
            if(distance<best){best=distance;chosen=p;}
        }
        return chosen;
    }

    static boolean claim(MinecraftServer server,UUID contract,List<BlockPos> endpoints){
        if(endpoints.isEmpty())return false;
        var claims=CLAIMS.computeIfAbsent(server,s->new HashMap<>());
        if(claims.containsKey(contract)||claims.values().stream().anyMatch(a->a.stream().anyMatch(endpoints::contains)))return false;
        claims.put(contract,List.copyOf(endpoints));return true;
    }

    static void release(MinecraftServer server,UUID contract){
        var claims=CLAIMS.get(server);
        if(claims==null)return;
        claims.remove(contract);
        if(claims.isEmpty())CLAIMS.remove(server);
    }
}
