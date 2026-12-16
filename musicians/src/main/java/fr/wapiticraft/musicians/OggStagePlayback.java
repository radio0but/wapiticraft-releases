package fr.wapiticraft.musicians;

import fr.wapiticraft.musicians.production.MusicPreview;
import fr.wapiticraft.musicians.production.TrackStore;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.level.storage.LevelResource;

/** One server timeline per performance; listeners seek against elapsed time, not packet arrival. */
final class OggStagePlayback {
    private static final Map<MinecraftServer, State> STATES=new WeakHashMap<>();
    private record Track(TrackStore.Track meta,Path file){}
    private record Cue(int index,Track track,long elapsed){}
    private record Listening(UUID concert,int index,BlockPos source,UUID ticket){}
    private record Session(BandBookingPlan.Confirmed plan,List<Track> tracks,List<BlockPos> outputs,long beganNs) {
        Cue cue(long now){
            long age=Math.max(0,(now-beganNs)/1_000_000);
            for(int i=0;i<tracks.size();i++){
                var t=tracks.get(i);long length=t.meta().milliseconds();
                if(age<length)return new Cue(i,t,age);
                age-=length;
            }
            return null;
        }
    }
    private static final class State {
        final Map<UUID,CompletableFuture<List<Track>>> pending=new HashMap<>();
        final Map<UUID,Session> active=new LinkedHashMap<>();
        final Map<UUID,Listening> listening=new HashMap<>();
        List<ScheduledShowData.Show> candidates=List.of();
    }

    private OggStagePlayback() {}
    static boolean hasListener(MinecraftServer server, UUID player) {
        var state=STATES.get(server);
        return state!=null&&state.listening.containsKey(player);
    }

    static void tick(ServerLevel world,ConcertClock.Snapshot clock) {
        var server=world.getServer();var state=STATES.computeIfAbsent(server,ignored->new State());
        var data=ScheduledShowData.get(world);
        long ms=System.currentTimeMillis(), ns=System.nanoTime(), tick=world.getDayTime();
        if(server.getTickCount()%10==0)
            state.candidates=data.upcomingBandShows(tick,ms);
        var valid=new HashSet<UUID>();
        for(var event:state.candidates){
            UUID id=event.contractId();
            if(data.findByContract(id).filter(s->s.status()==ScheduledShowData.Status.SCHEDULED).isEmpty())continue;
            var plan=data.bandPlan(id).orElse(null);
            if(plan==null)continue;
            var stage=data.stage(id);
            if(stage==null||!world.hasChunkAt(stage))continue;
            boolean real=plan.window().clock()==BandBookingPlan.Clock.REAL;
            long due=real?ms:tick, late=due-plan.window().start();
            valid.add(id);
            if(late<0){
                if(!state.pending.containsKey(id)&&state.pending.size()<4)
                    state.pending.put(id,prepare(world,plan));
                continue;
            }
            if(!real&&(clock.health()==ConcertClock.ClockHealth.TIME_JUMPED||clock.lastTimeJumpGameTick()!=Long.MIN_VALUE))continue;
            if(late>(real?5000:2)){
                data.markNeedsReschedule(event.showId(),ScheduledShowData.RescheduleReason.PLAYBACK_UNAVAILABLE,tick);
                continue;
            }
            var future=state.pending.get(id);
            if(future==null||!future.isDone()||future.isCompletedExceptionally()||future.getNow(null)==null)continue;
            if(!ready(world,plan))continue;
            var outputs=StageAudioOutputs.find(world,stage);
            if(!StageAudioOutputs.claim(server,id,outputs))continue;
            if(!data.startBandAt(id,due)){
                StageAudioOutputs.release(server,id);
                continue;
            }
            state.active.put(id,new Session(plan,future.getNow(List.of()),outputs,ns));
            state.pending.remove(id);
            ShowWarpTime.begin(world,id);
        }
        state.pending.keySet().retainAll(valid);
        var live=new LinkedHashMap<UUID,List<BlockPos>>();
        var it=state.active.entrySet().iterator();
        while(it.hasNext()){
            var entry=it.next();var id=entry.getKey();var session=entry.getValue();
            var show=data.findByContract(id).orElse(null);
            boolean started=show!=null&&show.status()==ScheduledShowData.Status.STARTED;
            var outputs=started?StageAudioOutputs.loaded(world,session.outputs()):List.<BlockPos>of();
            Cue cue=session.cue(ns);
            boolean lost=started&&(outputs.isEmpty()||(!ready(world,session.plan())&&ns-session.beganNs()>250_000_000L));
            if(started&&!lost&&cue!=null){live.put(id,outputs);continue;}
            if(lost)data.shortenPlayback(id);
            else if(started)data.finishPlayback(id);
            StageAudioOutputs.release(server,id);it.remove();
        }
        if(live.isEmpty()&&state.listening.isEmpty())return;
        for(var player:server.getPlayerList().getPlayers()){
            UUID id=player.getUUID();
            var previous=state.listening.get(id);
            UUID pick=null;BlockPos near=null;double best=48*48;
            if(player.serverLevel()==world){
                for(var entry:live.entrySet()){
                    // Keep one output per listener; two synchronized amps should not double the sound.
                    var source=StageAudioOutputs.nearest(entry.getValue(),player.position(),48);
                    if(source==null)continue;
                    double distance=source.distToCenterSqr(player.position());
                    if(distance<best){pick=entry.getKey();near=source;best=distance;}
                }
            }
            if(pick==null){
                if(previous!=null){MusicPreview.stopProgram(player,previous.ticket());state.listening.remove(id);}
                continue;
            }
            var cue=state.active.get(pick).cue(ns);
            if(cue==null)continue;
            if(previous!=null&&pick.equals(previous.concert())&&cue.index()==previous.index()&&near.equals(previous.source()))continue;
            if(previous!=null){MusicPreview.stopProgram(player,previous.ticket());state.listening.remove(id);}
            var track=cue.track();
            var ticket=MusicPreview.program(player,track.meta(),track.file(),
                new MusicPreview.Program(pick,near,cue.elapsed()+Math.min(250,player.connection.latency()/2),track.meta().milliseconds()));
            if(ticket!=null)state.listening.put(id,new Listening(pick,cue.index(),near,ticket));
        }
        state.listening.keySet().removeIf(id->server.getPlayerList().getPlayer(id)==null);
    }

    private static boolean ready(ServerLevel level,BandBookingPlan.Confirmed plan){
        for(var member:plan.lineup()){
            if(!(level.getEntity(member.musician()) instanceof MusicianEntity m)||!m.isRecruited()
                    ||!m.waitingAtBandStation(plan.contract()))return false;
        }
        return true;
    }

    private static CompletableFuture<List<Track>> prepare(ServerLevel world,BandBookingPlan.Confirmed plan){
        var root=world.getServer().getWorldPath(LevelResource.ROOT).resolve("wapiticraft-music");
        return CompletableFuture.supplyAsync(()->{
            try{
                var store=new TrackStore(root);var index=new HashMap<String,TrackStore.Track>();
                for(var file:store.snapshot().tracks())index.put(file.id(),file);
                var tracks=new ArrayList<Track>();
                for(var t:plan.tracks()){
                    var found=index.get(t.hash());if(found==null||found.milliseconds()!=t.duration())return null;
                    var file=store.audio(found);
                    if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)!=found.bytes())return null;
                    tracks.add(new Track(found,file));
                }
                return List.copyOf(tracks);
            }catch(IOException e){return null;}
        },Util.ioPool());
    }
}
