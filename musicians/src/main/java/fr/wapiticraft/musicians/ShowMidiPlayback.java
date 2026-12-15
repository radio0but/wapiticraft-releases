package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.PianoRollDocument;
import fr.wapiticraft.tools.PianoRollMidi;
import fr.wapiticraft.tools.SoundOfSteamInstrument;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.sound.midi.MidiSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = Musicians.ID)
final class ShowMidiPlayback {
    private static final int MAX_BYTES=512*1024, MAX_NOTES=131_072;
    private static final Map<MinecraftServer,Map<UUID,Session>> ACTIVE=new WeakHashMap<>();

    static Path file(MinecraftServer server,String name){
        if(!ShowMediaName.valid(name))return null;
        var directory=server.getWorldPath(LevelResource.ROOT).resolve("show-midi");
        var path=directory.resolve(name);
        try{
            return Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)
                &&Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)
                &&Files.size(path)<=(wave(name)?128L*1024*1024:MAX_BYTES)?path:null;
        }catch(java.io.IOException ignored){return null;}
    }

    static boolean wave(String name){return name.toLowerCase(java.util.Locale.ROOT).endsWith(".wav");}

    static void start(ServerLevel world,UUID id){
        var data=ScheduledShowData.get(world);
        if(data.isLive(id)){ShowWarpTime.begin(world,id);return;}
        String name=data.midiFile(id);
        if(name.isEmpty())return;
        var file=file(world.getServer(),name);
        var outputs=StageAudioOutputs.find(world,data.stage(id));
        if(file!=null&&!outputs.isEmpty()&&wave(name)){
            if(ShowWavPlayback.start(world,id,file,outputs))ShowWarpTime.begin(world,id);
            else data.failPlayback(id);
            return;
        }
        if(file!=null&&!outputs.isEmpty()){
            try(var input=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
                var bytes=input.readNBytes(MAX_BYTES+1);
                if(bytes.length<=MAX_BYTES){
                    var sequence=MidiSystem.getSequence(new java.io.ByteArrayInputStream(bytes));
                    var document=PianoRollMidi.fromSequence(sequence).document();
                    var session=new Session(document,outputs,sequence.getMicrosecondLength());
                    if(StageAudioOutputs.claim(world.getServer(),id,outputs)){
                        ACTIVE.computeIfAbsent(world.getServer(),s->new HashMap<>()).put(id,session);
                        ShowWarpTime.begin(world,id);return;
                    }
                }
            }catch(java.io.IOException|javax.sound.midi.InvalidMidiDataException|IllegalArgumentException invalid){
                org.slf4j.LoggerFactory.getLogger(ShowMidiPlayback.class).warn("Invalid show MIDI: {}",name);
            }
        }
        data.failPlayback(id);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event){
        var server=event.getServer();
        var active=ACTIVE.get(server);
        if(active==null)return;
        var level=server.overworld();var data=ScheduledShowData.get(level);
        active.entrySet().removeIf(entry->{
            var id=entry.getKey();var show=data.findByContract(id).orElse(null);
            if(show!=null&&show.status()==ScheduledShowData.Status.STARTED){
                var session=entry.getValue();
                var loaded=StageAudioOutputs.loaded(level,session.outputs);
                if(loaded.isEmpty())data.failPlayback(id);
                else if(session.tick(level,loaded))data.finishPlayback(id);
                else return false;
            }
            StageAudioOutputs.release(server,id);return true;
        });
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event){
        var active=ACTIVE.remove(event.getServer());
        if(active!=null)active.keySet().forEach(id->StageAudioOutputs.release(event.getServer(),id));
    }

    private record Note(int tick,int midiPitch,int velocity,String register){}

    /** One timeline per contract; a listener hears each note from one nearest output, not from every cabinet. */
    private static final class Session {
        private final List<BlockPos> outputs;
        private final List<Note> notes;
        private final long lengthMicros;
        private final int tempo;
        private int next;
        private long elapsed;
        Session(PianoRollDocument doc,List<BlockPos> outputs,long length){
            this.outputs=List.copyOf(outputs);
            tempo=doc.tempoMicrosPerQuarter();
            var all=new ArrayList<Note>();
            long last=0;
            for(var track:doc.tracks()){
                String voice=register(track);
                for(var note:track.notes()){
                    if(all.size()>=MAX_NOTES)throw new IllegalArgumentException("Too many stage notes");
                    all.add(new Note(note.startTick(),note.pitch(),note.velocity(),voice));
                    last=Math.max(last,(long)(note.startTick()+note.durationTicks())*tempo/PianoRollDocument.TICKS_PER_QUARTER);
                }
            }
            if(all.isEmpty())throw new IllegalArgumentException("No stage notes");
            all.sort(Comparator.comparingInt(Note::tick));notes=List.copyOf(all);
            lengthMicros=Math.max(length,last);
        }
        boolean tick(ServerLevel level,List<BlockPos> endpoints){
            elapsed+=50_000L;
            long tick=elapsed*PianoRollDocument.TICKS_PER_QUARTER/tempo;
            while(next<notes.size()&&notes.get(next).tick()<=tick)emit(level,endpoints,notes.get(next++));
            return next==notes.size()&&elapsed>=lengthMicros;
        }
    }

    private static void emit(ServerLevel level,List<BlockPos> endpoints,Note note){
        int index=note.midiPitch()<36?0:note.midiPitch()<48?1:note.midiPitch()<60?2:note.midiPitch()<72?3:4;
        var id=ResourceLocation.fromNamespaceAndPath("pipeorgans",
            note.register().replace('-','_')+"_"+new String[]{"deep","low","medium","high","superhigh"}[index]);
        SoundEvent sound=BuiltInRegistries.SOUND_EVENT.getOptional(id).orElse(SoundEvents.NOTE_BLOCK_HARP.value());
        var registered=BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound);
        float pitch=(float)Math.pow(2.0,(note.midiPitch()-(30+12*index))/12.0);
        float volume=note.velocity()/127.0F;
        for(var player:level.players()){
            var source=StageAudioOutputs.nearest(endpoints,player.position(),sound.getRange(volume));
            if(source==null)continue;
            player.connection.send(new ClientboundSoundPacket(registered,SoundSource.RECORDS,
                source.getX()+.5,source.getY()+.5,source.getZ()+.5,volume,pitch,level.random.nextLong()));
        }
    }

    private static String register(PianoRollDocument.Track track){
        if(SoundOfSteamInstrument.findById(track.soundOfSteamInstrument()).isPresent())return track.soundOfSteamInstrument();
        return switch(track.program()){
            case 40 -> "gamba";case 41 -> "viola";case 69 -> "english-horn";case 70 -> "bassoon";case 72 -> "piccolo";
            default -> SoundOfSteamInstrument.DEFAULT_REGISTER_ID;
        };
    }
}
