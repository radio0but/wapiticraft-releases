package fr.wapiticraft.musicians;

import fr.wapiticraft.musicians.production.TrackStore;
import fr.wapiticraft.tools.api.GuitarInstruments;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

/** Starts a short-lived booking through the ordinary scheduler and Ogg player. Opt-in, world-local assets only. */
final class SecretEncore {
    private static final UUID HOST=UUID.fromString("bf2608cd-5468-4fa7-a2d2-b5b258d38e24");
    private static final Map<ServerLevel,Run> ACTIVE=new WeakHashMap<>();
    private static final Map<ServerLevel,Optional<Config>> CONFIG=new WeakHashMap<>();
    private record Member(String name, MusicalSkill skill, String skin, ItemStack prop){}
    private record Config(TrackStore.Track audio,List<Member> members){}
    private static final class Run {
        final UUID id; final BlockPos stage; final List<BlockPos> tiles; final Map<UUID,ItemStack> props;
        final List<MusicianEntity> band; final long due, duration;
        final UUID sponsor;
        final long worldDay;
        final SecretShowRules.Attendance attendance=new SecretShowRules.Attendance();
        final Set<UUID> endingPlayers=new HashSet<>();
        long startedNs=-1,endTick=-1;
        boolean applause,playedToEnd;
        Run(UUID id,BlockPos stage,List<BlockPos> tiles,Map<UUID,ItemStack> props,List<MusicianEntity> band,long due,long duration,UUID sponsor){
            this.id=id;this.stage=stage;this.tiles=tiles;this.props=props;this.band=band;this.due=due;this.duration=duration;
            this.worldDay=Math.floorDiv(due,24000);this.sponsor=sponsor;
        }
    }

    static boolean isEncore(ServerLevel level,UUID id) {
        var run=ACTIVE.get(level);return run!=null&&run.id.equals(id);
    }
    static ItemStack instrument(ServerLevel level,UUID actor) {
        var run=ACTIVE.get(level);
        return run==null?ItemStack.EMPTY:run.props.getOrDefault(actor,ItemStack.EMPTY).copy();
    }

    static void audienceFinished(ServerLevel level,UUID contract,boolean applause) {
        var run=ACTIVE.get(level);
        if (run!=null&&run.id.equals(contract)) { run.applause|=applause;return; }
        var data=ScheduledShowData.get(level);
        if (data.findByContract(contract).filter(s->s.status()==ScheduledShowData.Status.FINISHED).isEmpty()) return;
        var stage=data.stage(contract);
        if(stage==null)return;
        var tiles=StageInstruments.tiles(level,stage);
        if(!tiles.isEmpty()) EncoreHistory.get(level).normalShow(Collections.min(tiles));
    }

    static void trackEnded(ServerLevel level,UUID id) {
        var run=ACTIVE.get(level);
        if(run==null||!run.id.equals(id))return;
        run.playedToEnd=true;
        EncoreHistory.get(level).useSponsor(run.sponsor);
        SettlersAudienceBridge.hall(level,run.stage,"remember",id);
        for(var player:level.players())
            if(SettlersAudienceBridge.hall(level,run.stage,"present",player.getUUID())>0)run.endingPlayers.add(player.getUUID());
    }

    static void commands(net.neoforged.neoforge.event.RegisterCommandsEvent event) {
        if(!Boolean.getBoolean("wapiticraft.encore.test"))return;
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("wapitiencoretest")
            .requires(src->src.hasPermission(2))
            .then(net.minecraft.commands.Commands.argument("stage",net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                .executes(ctx->{
                    var src=ctx.getSource();var level=src.getLevel();
                    var stage=net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(ctx,"stage");
                    var config=load(level).orElse(null);
                    var tiles=StageInstruments.tiles(level,stage);
                    var stations=slots(level,tiles);
                    if(level!=level.getServer().overworld()||ACTIVE.containsKey(level)||config==null||stations.size()!=4
                        ||StageAudioOutputs.find(level,stage).isEmpty()
                        ||SettlersAudienceBridge.hall(level,stage,"ready",null)==0
                        ||!canTakeStage(ScheduledShowData.get(level),tiles)) {
                        src.sendFailure(net.minecraft.network.chat.Component.literal("Encore test: invalid local assets, stage, hall, or busy schedule."));
                        return 0;
                    }
                    if(!start(level,stage,tiles,stations,config,null)){
                        src.sendFailure(net.minecraft.network.chat.Component.literal("Encore test: no guests, or the lineup could not be placed."));
                        return 0;
                    }
                    src.sendSuccess(()->net.minecraft.network.chat.Component.literal("Encore test: invitation sent; performance in 20 seconds at normal TPS."),false);
                    return 1;
                })));
    }

    static void tick(ServerLevel level,ConcertClock.Snapshot clock) {
        var run=ACTIVE.get(level);
        if(run!=null){advance(level,run);return;}
        if(!clock.reliable() || level.players().isEmpty() || level.getGameTime()%20!=0) return;
        int time=clock.tickOfDay();
        if(time<SecretShowRules.FIRST_EVENING_TICK||time>SecretShowRules.LAST_EVENING_TICK)return;
        var data=ScheduledShowData.get(level);
        var history=EncoreHistory.get(level);
        if(!history.hasVinyl()||history.venues().isEmpty())return;
        var config=CONFIG.computeIfAbsent(level,SecretEncore::load).orElse(null);
        if(config==null)return;
        var today=clock.currentDay();
        for(var entry:history.venues().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()){
            var stage=entry.getKey();
            var info=entry.getValue();
            if(info.rolled()>=today||!nearby(level,stage)||!level.hasChunkAt(stage))continue;
            var sponsor=eligibleGuest(level,stage,history);
            if(sponsor==null||SettlersAudienceBridge.hall(level,stage,"ready",null)==0)continue;
            var tiles=StageInstruments.tiles(level,stage);
            var stations=slots(level,tiles);
            if(stations.size()!=4||StageAudioOutputs.find(level,stage).isEmpty())continue;
            boolean free=canTakeStage(data,tiles);
            if(!SecretShowRules.canRoll(level.getDayTime(),info.rolled(),info.lastShow(),config.audio.milliseconds(),
                    true,true,true,true,true,free))continue;
            history.rolled(stage,today);
            if(SecretShowRules.wins(level.random.nextInt(SecretShowRules.ROLL_OUT_OF))
                    &&start(level,stage,tiles,stations,config,sponsor))return;
        }
    }

    private static UUID eligibleGuest(ServerLevel level,BlockPos stage,EncoreHistory history){
        return level.players().stream()
            .filter(player->!player.isSpectator()&&!history.alreadySponsored(player.getUUID()))
            .filter(player->stage.distToCenterSqr(player.position())<=64*64)
            .filter(player->NativeProgress.done(player,"first_vinyl")&&hasRealShow(player))
            .filter(player->SettlersAudienceBridge.hall(level,stage,"present",player.getUUID())>0)
            .map(player->player.getUUID()).min(UUID::compareTo).orElse(null);
    }

    private static boolean hasRealShow(net.minecraft.server.level.ServerPlayer player) {
        var progress=player.serverLevel().getServer().getAdvancements()
            .get(ResourceLocation.parse("wapiticraft_settlers:a_real_show"));
        return progress!=null&&player.getAdvancements().getOrStartProgress(progress).isDone();
    }

    static boolean sponsorPresent(ServerLevel level,UUID id) {
        var run=ACTIVE.get(level);
        return run!=null&&run.id.equals(id)
            &&(run.sponsor==null||SettlersAudienceBridge.hall(level,run.stage,"present",run.sponsor)>0);
    }

    private static boolean nearby(ServerLevel level,BlockPos stage){
        return level.players().stream().anyMatch(p->!p.isSpectator()&&stage.distToCenterSqr(p.position())<=64*64);
    }

    private static boolean canTakeStage(ScheduledShowData data,List<BlockPos> tiles) {
        return !tiles.isEmpty()&&data.stageBookings(tiles).stream()
            .noneMatch(s->s.status()==ScheduledShowData.Status.STARTED);
    }

    static boolean canTakeStage(ServerLevel level,UUID id) {
        var run=ACTIVE.get(level);
        return run!=null&&run.id.equals(id)&&canTakeStage(ScheduledShowData.get(level),run.tiles);
    }

    /** Call only after Ogg playback has accepted the start: no cancellation on a failed surprise. */
    static void takeStage(ServerLevel level,UUID id) {
        var run=ACTIVE.get(level);
        if(run==null||!run.id.equals(id))return;
        var data=ScheduledShowData.get(level);
        long now=level.getDayTime(),ms=System.currentTimeMillis();
        long playing=run.duration+SecretShowRules.EXIT_TICKS*50L;
        for(var show:data.stageBookings(run.tiles)){
            if(show.status()!=ScheduledShowData.Status.SCHEDULED)continue;
            var band=data.bandPlan(show.contractId()).orElse(null);
            boolean overlaps;
            if(band!=null)overlaps=SecretShowRules.conflicts(band.window(),now,now+Math.ceilDiv(playing,50),ms,ms+playing);
            else {
                boolean real=data.realTime(show)!=null;
                long delta=show.scheduledOverworldTick()-(real?ms:now);
                overlaps=delta>=0 && (real?delta:delta*50)<playing;
            }
            if(!overlaps || !data.preemptForEncore(show.contractId(),now))continue;
            var owner=level.getServer().getPlayerList().getPlayer(show.ownerId());
            if(owner!=null)owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "screen.wapiticraft_musicians.contract_bureau.reason.slot_taken"));
        }
    }

    private static List<BlockPos> slots(ServerLevel level,List<BlockPos> tiles){
        var layout=StageInstruments.scan(level,tiles);
        var guitars=layout.standing().entrySet().stream()
            .filter(e->e.getValue().role()==StageInstruments.Role.GUITAR)
            .sorted(Map.Entry.comparingByKey()).toList();
        if(guitars.size()<2)return List.of();
        var chosen=new ArrayList<BlockPos>();
        chosen.add(guitars.getFirst().getKey());
        var mic=layout.standing().entrySet().stream().filter(x->x.getValue().role()==StageInstruments.Role.SINGING)
            .map(Map.Entry::getKey).min(BlockPos::compareTo).orElse(null);
        var drum=layout.seats().entrySet().stream().filter(x->x.getValue()==StageInstruments.Role.DRUMS)
            .map(Map.Entry::getKey).min(BlockPos::compareTo).orElse(null);
        if(mic==null||drum==null)return List.of();
        chosen.add(mic);chosen.add(drum);
        var bass=guitars.stream().filter(x->!x.getValue().instrument().equals(guitars.getFirst().getValue().instrument()))
            .map(Map.Entry::getKey).findFirst().orElse(null);
        if(bass==null)return List.of();
        chosen.add(bass);
        return List.copyOf(chosen);
    }

    private static boolean start(ServerLevel level,BlockPos stage,List<BlockPos> tiles,List<BlockPos> slots,Config config,UUID sponsor) {
        var band=new ArrayList<MusicianEntity>();
        var props=new HashMap<UUID,ItemStack>();
        var spawnUsed=new HashSet<BlockPos>();
        var lineup=new ArrayList<BandBookingPlan.Assignment>();
        long now=level.getDayTime(),due=now+SecretShowRules.PRE_SHOW_TICKS,duration=config.audio.milliseconds();
        UUID contract=UUID.randomUUID();
        for(int i=0;i<4;i++){
            var actor=MusicianRegistry.MUSICIAN.get().create(level);
            if(actor==null)return false;
            var at=slots.get(i);var performer=config.members.get(i);
            actor.prepareEncoreGuest(performer.name,performer.skin,performer.skill);
            var spawn=tiles.stream().map(BlockPos::above).filter(p->!spawnUsed.contains(p)&&p.distSqr(at)<=16)
                .sorted(Comparator.comparingDouble((BlockPos p)->p.distSqr(at)).thenComparing(BlockPos::compareTo))
                .filter(p->{
                    actor.moveTo(p.getX()+.5,p.getY()+.05,p.getZ()+.5,0,0);
                    return level.noCollision(actor,actor.getBoundingBox())
                        && level.getEntities(actor,actor.getBoundingBox()).isEmpty();
                }).findFirst().orElse(null);
            if(spawn==null)return false;
            spawnUsed.add(spawn);
            band.add(actor);props.put(actor.getUUID(),performer.prop);
            lineup.add(new BandBookingPlan.Assignment(actor.getUUID(),performer.name,performer.skill,at));
        }
        var data=ScheduledShowData.get(level);
        data.scheduleIfAbsent(contract,HOST,due,0,now);
        data.markEphemeral(contract);
        var track=new BandSetlists.ListEntry(config.audio.id(),duration,"Une Émeute dans la prison");
        var plan=new BandBookingPlan.Confirmed(contract,HOST,"WapitiWoop",
                new BandBookingPlan.Window(BandBookingPlan.Clock.WORLD,due,due+Math.ceilDiv(duration,50)),
                lineup,"WapitiWoop",List.of(track));
        if(!data.setStage(contract,HOST,stage)||!data.freezeBandPlan(HOST,plan)) {
            data.dropEphemeral(contract);return false;
        }
        var run=new Run(contract,stage,tiles,props,band,due,duration,sponsor);
        ACTIVE.put(level,run);
        for(var actor:band) if(!level.addFreshEntity(actor)){clear(level,run,false);return false;}
        if(SettlersAudienceBridge.hall(level,stage,"invite",contract)==0){clear(level,run,false);return false;}
        return true;
    }

    private static void advance(ServerLevel level,Run run) {
        var data=ScheduledShowData.get(level);
        var show=data.findByContract(run.id).orElse(null);
        if(show==null){clear(level,run,false);return;}
        switch(show.status()){
            case SCHEDULED -> {
                if(level.getDayTime()>run.due+10 || !nearby(level,run.stage)
                    ||(level.getDayTime()>=run.due&&!sponsorPresent(level,run.id))
                    || !canTakeStage(data,run.tiles))
                    clear(level,run,false);
            }
            case STARTED -> {
                if(run.startedNs<0){run.startedNs=System.nanoTime();EncoreHistory.get(level).performed(run.stage,run.worldDay);}
                if(!nearby(level,run.stage)){clear(level,run,false);return;}
                long elapsed=Math.min(run.duration,Math.max(0,(System.nanoTime()-run.startedNs)/1_000_000));
                for(var p:level.getServer().getPlayerList().getPlayers()) {
                    boolean hearing=OggStagePlayback.listeningTo(level.getServer(),p.getUUID(),run.id)
                        && SettlersAudienceBridge.hall(level,run.stage,"present",p.getUUID())>0;
                    run.attendance.sample(p.getUUID(),elapsed,hearing);
                }
            }
            case FINISHED -> {
                if(run.endTick<0)run.endTick=level.getGameTime();
                if(level.getGameTime()-run.endTick>=SecretShowRules.EXIT_TICKS) {
                    if(run.playedToEnd&&run.applause)for(var id:run.endingPlayers) {
                        var player=level.getServer().getPlayerList().getPlayer(id);
                        if(run.attendance.qualifies(id,run.duration,true))NativeProgress.award(player,"secret_encore");
                    }
                    clear(level,run,true);
                }
            }
            default -> clear(level,run,false);
        }
    }

    private static void clear(ServerLevel level,Run run,boolean stars) {
        SettlersAudienceBridge.hall(level,run.stage,"clear",run.id);
        ACTIVE.remove(level);
        for(var actor:run.band){
            if(stars&&!actor.isRemoved())level.sendParticles(ParticleTypes.END_ROD,actor.getX(),actor.getY()+1,actor.getZ(),22,.35,.55,.35,.05);
            actor.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);
            actor.stopRiding();
            actor.discard();
        }
        ScheduledShowData.get(level).dropEphemeral(run.id);
    }

    private static Optional<Config> load(ServerLevel level) {
        Path world=level.getServer().getWorldPath(LevelResource.ROOT);
        Path file=world.resolve("wapiticraft-encore.properties");
        try {
            if(!Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS)||Files.size(file)>4096)return Optional.empty();
            var values=new Properties();
            try(var reader=Files.newBufferedReader(file)){values.load(reader);}
            String id=values.getProperty("track","");
            if(!id.matches("[0-9a-f]{64}"))return Optional.empty();
            var store=new TrackStore(world.resolve("wapiticraft-music"));
            var track=store.snapshot().tracks().stream().filter(t->id.equals(t.id())).findFirst().orElse(null);
            if(track==null||!Files.isRegularFile(store.audio(track),java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    ||Files.size(store.audio(track))!=track.bytes())return Optional.empty();
            String[] key={"manu","marc","joe","vic"};
            String[] names={"Wapiti-Manu","Wapiti-Marc","Wapiti-Joe","Wapiti-Vic"};
            MusicalSkill[] roles={MusicalSkill.GUITAR,MusicalSkill.SINGING,MusicalSkill.DRUMS,MusicalSkill.GUITAR};
            var members=new ArrayList<Member>();
            for(int i=0;i<4;i++){
                String skin=values.getProperty(key[i]+".skin","");
                if(!skin.matches("[a-z0-9_]{1,48}"))return Optional.empty();
                var prop=ItemStack.EMPTY;
                if(roles[i]==MusicalSkill.GUITAR||i==1){
                    var model=ResourceLocation.tryParse(values.getProperty(key[i]+".instrument",i==1?"wapiti_strat:wapiti_strat":""));
                    if(model==null)return Optional.empty();
                    prop=BuiltInRegistries.ITEM.get(model).getDefaultInstance();
                    if(!GuitarInstruments.isGuitar(prop)){
                        if(i==1)prop=fr.wapiticraft.tools.ModRegistry.ELECTRIC_GUITAR.get().getDefaultInstance();
                        else return Optional.empty();
                    }
                }
                members.add(new Member(names[i],roles[i],skin,prop));
            }
            return Optional.of(new Config(track,List.copyOf(members)));
        }catch(IOException|IllegalArgumentException e){return Optional.empty();}
    }
}
