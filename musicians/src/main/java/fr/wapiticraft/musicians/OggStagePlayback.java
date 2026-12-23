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
    private static final org.slf4j.Logger LOG=com.mojang.logging.LogUtils.getLogger();
    private record Track(TrackStore.Track meta,Path file){}
    private record Cue(int index,Track track,long elapsed){}
    private record Listening(UUID concert,int index,BlockPos source,UUID ticket){}
    static final long REPLACEMENT_GRACE_TICKS=500; // 30 Minecraft minutes, even during Warp Time.
    static final long REPOSITION_GRACE_TICKS=100; // Five seconds at 20 TPS; permits multiple path retries.
    private record Session(BandBookingPlan.Confirmed plan,List<Track> tracks,List<BlockPos> outputs,long beganNs,long graceUntil) {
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
        final Map<UUID,Long> missingSince=new HashMap<>();
        final Set<UUID> fullyReady=new HashSet<>();
        List<ScheduledShowData.Show> candidates=List.of();
    }

    private OggStagePlayback() {}
    static boolean hasListener(MinecraftServer server, UUID player) {
        var state=STATES.get(server);
        return state!=null&&state.listening.containsKey(player);
    }

    static boolean listeningTo(MinecraftServer server,UUID player,UUID contract) {
        var state=STATES.get(server);
        var listening=state==null?null:state.listening.get(player);
        return listening!=null&&listening.concert().equals(contract);
    }
    static void tick(ServerLevel world,ConcertClock.Snapshot clock) {
        var server=world.getServer();var state=STATES.computeIfAbsent(server,ignored->new State());
        var data=ScheduledShowData.get(world);
        long ms=System.currentTimeMillis(), ns=System.nanoTime(), tick=world.getDayTime();
        if(server.getTickCount()%10==0)
            state.candidates=data.upcomingBandShows(tick,ms).stream()
                .sorted(Comparator.comparing(show->!SecretEncore.isEncore(world,show.contractId()))).toList();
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
            var missing=missing(world,plan.lineup(),id);
            boolean encore=SecretEncore.isEncore(world,id);
            // Only an ordinary band missing precisely one member can start incomplete.
            if(!missing.isEmpty()&&(encore||!canStartPartial(plan.lineup().size(),missing.size())))continue;
            if(SecretEncore.isEncore(world,id)&&(!SecretEncore.canTakeStage(world,id)||!SecretEncore.sponsorPresent(world,id)
                ||SettlersAudienceBridge.hall(world,stage,"seated",id)==0))continue;
            var outputs=StageAudioOutputs.find(world,stage);
            if(!StageAudioOutputs.claim(server,id,outputs))continue;
            if(!data.startBandAt(id,due)){
                StageAudioOutputs.release(server,id);
                continue;
            }
            if(SecretEncore.isEncore(world,id))SecretEncore.takeStage(world,id);
            long graceUntil=missing.isEmpty()?0:world.getGameTime()+REPLACEMENT_GRACE_TICKS;
            if(!missing.isEmpty()){
                LOG.info("Show {} starts with one absent role {} ({})",id,missing.getFirst().role(),missing.getFirst().name());
                callReplacement(world,data,event,plan,missing.getFirst());
            }
            state.active.put(id,new Session(plan,future.getNow(List.of()),outputs,ns,graceUntil));
            if(missing.isEmpty())state.fullyReady.add(id);else state.missingSince.put(id,world.getGameTime());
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
            var missingNow=started?missing(world,data.liveLineup(session.plan()),id):List.<BandBookingPlan.Assignment>of();
            int missingCount=missingNow.size();long nowTick=world.getGameTime();
            if(started&&missingCount==0){state.missingSince.remove(id);state.fullyReady.add(id);}
            long since=missingCount==0?nowTick:state.missingSince.computeIfAbsent(id,ignored->nowTick);
            boolean encore=SecretEncore.isEncore(world,id);
            long initialDeadline=state.fullyReady.contains(id)?0:session.graceUntil();
            boolean missingTooLong=missingCount>0&&(encore?nowTick-since>=5:
                readinessExpired(missingCount,nowTick,since,initialDeadline));
            boolean lost=started&&(outputs.isEmpty()||missingTooLong);
            if(started&&!lost&&cue!=null){live.put(id,outputs);continue;}
            if(lost){
                LOG.info("Show {} shortened: reason={} elapsedMs={} missing={} positions={} graceTicks={}",id,
                    outputs.isEmpty()?"stage_audio_output_unavailable":"performer_not_at_station",
                    (ns-session.beganNs())/1_000_000L,missingNow.stream().map(a->a.name()+"/"+a.role()).toList(),
                    missingNow.stream().map(a->String.valueOf(world.getEntity(a.musician()) instanceof MusicianEntity m?m.position():"unloaded")).toList(),nowTick-since);
                data.shortenPlayback(id);
            }
            else if(started){
                data.finishPlayback(id);
                SecretEncore.trackEnded(world,id);
            }
            state.missingSince.remove(id);state.fullyReady.remove(id);
            data.clearLiveLineup(id);StageAudioOutputs.release(server,id);it.remove();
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

    static boolean readinessExpired(int missing,long now,long since,long initialDeadline){
        if(missing==0)return false;
        if(missing>1)return now-since>=5;
        return initialDeadline>0?now>=initialDeadline:now-since>=REPOSITION_GRACE_TICKS;
    }
    static boolean canStartPartial(int total,int missing){return total>=2&&missing==1;}
    private static List<BandBookingPlan.Assignment> missing(ServerLevel level,List<BandBookingPlan.Assignment> lineup,UUID contract){
        return lineup.stream().filter(member->!(level.getEntity(member.musician()) instanceof MusicianEntity m)
            ||!m.isRecruited()||!m.waitingAtBandStation(contract)).toList();
    }
    private static void callReplacement(ServerLevel level,ScheduledShowData data,ScheduledShowData.Show show,
            BandBookingPlan.Confirmed plan,BandBookingPlan.Assignment missing){
        var candidate=GroupRegistry.membersForOwnerReadOnly(level,show.ownerId()).stream()
            .filter(id->!data.hasBandBooking(id))
            .map(level::getEntity).filter(MusicianEntity.class::isInstance).map(MusicianEntity.class::cast)
            .filter(m->m.isAlive()&&m.isRecruited()&&!m.isEncoreGuest()&&!m.isSleeping()&&(!m.isPassenger()||ShowTravelGoal.canLeaveSeat(m))
                &&ShowTravelGoal.individualAssignment(m)==null
                &&MusicianProfiles.skill(m,missing.role())>0)
            .min(Comparator.<MusicianEntity>comparingInt(m->-MusicianProfiles.skill(m,missing.role()))
                .thenComparingDouble(m->m.distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(missing.position()))))
            .orElse(null);
        if(candidate!=null&&data.replaceLiveMember(plan,missing,new BandBookingPlan.Assignment(candidate.getUUID(),
            candidate.getDisplayName().getString(),missing.role(),missing.position())))
            LOG.info("Show {} called reserve {} for {}",plan.contract(),candidate.getDisplayName().getString(),missing.role());
        else LOG.info("Show {} no available reserve; original retains call",plan.contract());
        // No suitable reserve: keep the original call active during the grace period.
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
