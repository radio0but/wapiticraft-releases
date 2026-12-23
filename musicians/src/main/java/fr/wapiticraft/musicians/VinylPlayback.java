package fr.wapiticraft.musicians;

import fr.wapiticraft.musicians.production.MusicPreview;
import fr.wapiticraft.musicians.production.TrackStore;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.item.EitherHolder;
import net.minecraft.world.item.JukeboxPlayable;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.storage.LevelResource;

/** Vanilla controls the physical disc. The music library supplies the immutable edition. */
public final class VinylPlayback {
    private static final Map<MinecraftServer,State> STATES=new WeakHashMap<>();
    private static final int MAX_JUKEBOXES=32, RANGE=24;
    private record Address(ResourceKey<net.minecraft.world.level.Level> dimension,BlockPos pos){}
    private record Track(TrackStore.Track meta,Path file){}
    record Cue(int index,long elapsed){}
    private record Listener(UUID source,int index,UUID ticket){}
    private static final class State {
        final Map<Address,Disc> boxes=new LinkedHashMap<>();
        final Map<UUID,Listener> listeners=new HashMap<>();
    }
    private static final class Disc {
        final UUID id=UUID.randomUUID();
        final VinylDisc.Release ref;
        final CompletableFuture<List<Track>> tracks;
        final List<Long> durations;
        long updated, milliseconds;
        Disc(VinylDisc.Release ref,CompletableFuture<List<Track>> tracks,List<Long> durations){
            this.ref=ref;this.tracks=tracks;this.durations=durations;
        }
    }
    private VinylPlayback(){}
    static JukeboxPlayable playable(){
        return new JukeboxPlayable(new EitherHolder<>(ResourceKey.create(Registries.JUKEBOX_SONG,
            ResourceLocation.fromNamespaceAndPath(Musicians.ID,"pressed_vinyl"))),false);
    }
    static Cue cue(List<Long> durations,long elapsed){
        for(int i=0;i<durations.size();i++){
            long duration=durations.get(i);
            if(elapsed<duration)return new Cue(i,elapsed);
            elapsed-=duration;
        }
        return null;
    }
    static boolean hasPreparedDisc(ServerLevel world, BlockPos pos){
        var state=STATES.get(world.getServer());
        var disc=state==null?null:state.boxes.get(new Address(world.dimension(),pos));
        return disc!=null&&disc.tracks.isDone()&&!disc.tracks.isCompletedExceptionally()&&disc.tracks.getNow(null)!=null;
    }
    public static void changed(ServerLevel world, JukeboxBlockEntity box){
        var state=STATES.get(world.getServer());
        if(state!=null)state.boxes.remove(new Address(world.dimension(),box.getBlockPos()));
    }
    public static void observe(ServerLevel world,JukeboxBlockEntity box){
        if(!box.getTheItem().is(MusicianRegistry.VINYL_DISC.get())||!box.getSongPlayer().isPlaying())return;
        var ref=VinylDisc.read(box.getTheItem()).orElse(null);
        var edition=ref==null?null:AlbumCatalog.get(world).edition(ref.id(),ref.edition()).orElse(null);
        var elapsed=box.getSongPlayer().getTicksSinceSongStarted()*50;
        if(edition==null||elapsed>=edition.duration()){
            box.getSongPlayer().stop(world,box.getBlockState());
            return;
        }
        var server=world.getServer();
        var state=STATES.computeIfAbsent(server,s->new State());
        var address=new Address(world.dimension(),box.getBlockPos());
        var disc=state.boxes.get(address);
        if(disc==null||!disc.ref.equals(ref)){
            if(disc==null&&state.boxes.size()>=MAX_JUKEBOXES){
                box.getSongPlayer().stop(world,box.getBlockState());
                return;
            }
            disc=new Disc(ref,prepare(server,edition),edition.tracks().stream().map(AlbumCatalog.Track::duration).toList());
            state.boxes.put(address,disc);
        }
        if(disc.tracks.isDone()&&(disc.tracks.isCompletedExceptionally()||disc.tracks.getNow(null)==null)){
            box.getSongPlayer().stop(world,box.getBlockState());state.boxes.remove(address);return;
        }
        disc.updated=server.getTickCount();
        disc.milliseconds=Math.max(0,elapsed-50);
    }
    static void tick(MinecraftServer server){
        var state=STATES.get(server);
        if(state==null)return;
        state.boxes.values().removeIf(d->d.updated!=server.getTickCount());
        for(var player:server.getPlayerList().getPlayers()){
            var key=player.getUUID();
            var last=state.listeners.get(key);
            Disc found=null;BlockPos source=null;double best=RANGE*RANGE;
            if(!OggStagePlayback.hasListener(server,key)){
                for(var entry:state.boxes.entrySet()){
                    var address=entry.getKey();
                    if(!address.dimension().equals(player.serverLevel().dimension()))continue;
                    double distance=address.pos().distToCenterSqr(player.position());
                    var disc=entry.getValue();
                    if(distance>=best||!disc.tracks.isDone()||disc.tracks.isCompletedExceptionally()||disc.tracks.getNow(null)==null)continue;
                    best=distance;source=address.pos();found=disc;
                }
            }
            if(found==null){
                if(last!=null){MusicPreview.stopProgram(player,last.ticket());state.listeners.remove(key);}
                continue;
            }
            var tracks=found.tracks.getNow(List.of());
            var cue=cue(found.durations,found.milliseconds);
            if(cue==null)continue;
            int index=cue.index();long elapsed=cue.elapsed();
            if(last!=null&&last.source().equals(found.id)&&last.index()==index)continue;
            if(last!=null){MusicPreview.stopProgram(player,last.ticket());state.listeners.remove(key);}
            var track=tracks.get(index);
            UUID ticket=MusicPreview.program(player,track.meta(),track.file(),new MusicPreview.Program(found.id,source,
                    elapsed+Math.min(250,player.connection.latency()/2),track.meta().milliseconds()));
            if(ticket!=null){
                state.listeners.put(key,new Listener(found.id,index,ticket));
                if(NativeProgress.done(player,"first_press")) NativeProgress.award(player,"first_vinyl");
            }
        }
        state.listeners.keySet().removeIf(id->server.getPlayerList().getPlayer(id)==null);
    }
    private static CompletableFuture<List<Track>> prepare(MinecraftServer server,AlbumCatalog.Edition edition){
        var root=server.getWorldPath(LevelResource.ROOT).resolve("wapiticraft-music");
        return CompletableFuture.supplyAsync(()->{
            try{
                var store=new TrackStore(root);var index=new HashMap<String,TrackStore.Track>();
                for(var meta:store.snapshot().tracks())index.put(meta.id(),meta);
                var result=new ArrayList<Track>();
                for(var title:edition.tracks()){
                    var meta=index.get(title.hash());
                    if(meta==null||meta.milliseconds()!=title.duration())return null;
                    var file=store.audio(meta);
                    if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)!=meta.bytes())return null;
                    result.add(new Track(meta,file));
                }
                return List.copyOf(result);
            }catch(IOException ex){return null;}
        },Util.ioPool());
    }
}
