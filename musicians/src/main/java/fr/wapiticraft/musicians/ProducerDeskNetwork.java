package fr.wapiticraft.musicians;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import fr.wapiticraft.musicians.production.MusicPreview;
import fr.wapiticraft.musicians.production.TrackStore;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class ProducerDeskNetwork {
    public static final String KEY = "screen.wapiticraft_musicians.producer.";
    private ProducerDeskNetwork() {}
    public record Row(String id, String name, String detail) {}
    public record View(BlockPos desk, int page, List<Row> rows, Component notice, boolean operator) implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID,"producer_desk_view"));
        static final StreamCodec<RegistryFriendlyByteBuf,View> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.desk);b.writeVarInt(p.page);b.writeVarInt(p.rows.size());
            for(Row row:p.rows){b.writeUtf(row.id,64);b.writeUtf(row.name,96);b.writeUtf(row.detail,96);}
            net.minecraft.network.chat.ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b,p.notice);
            b.writeBoolean(p.operator);
        },b->{
            var pos=b.readBlockPos();int page=b.readVarInt(),size=b.readVarInt();
            if(size<0||size>64)throw new io.netty.handler.codec.DecoderException("Invalid producer list size");
            var rows=new java.util.ArrayList<Row>(size);
            for(int i=0;i<size;i++)rows.add(new Row(b.readUtf(64),b.readUtf(96),b.readUtf(96)));
            return new View(pos,page,List.copyOf(rows),net.minecraft.network.chat.ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b),b.readBoolean());
        });
        @Override public Type<View> type(){return TYPE;}
    }
    public record Action(BlockPos desk,int page,int verb,String selection,String title,String genre) implements CustomPacketPayload {
        static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID,"producer_desk_action"));
        static final StreamCodec<RegistryFriendlyByteBuf,Action> CODEC=StreamCodec.of((b,p)->{
            b.writeBlockPos(p.desk);b.writeVarInt(p.page);b.writeVarInt(p.verb);b.writeUtf(p.selection,64);
            b.writeUtf(p.title,80);b.writeUtf(p.genre,32);
        },b->new Action(b.readBlockPos(),b.readVarInt(),b.readVarInt(),b.readUtf(64),b.readUtf(80),b.readUtf(32)));
        @Override public Type<Action> type(){return TYPE;}
    }
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Action.TYPE,Action.CODEC,(p,c)->c.enqueueWork(()->{
            if(c.player() instanceof ServerPlayer player) handle(player,p);
        })).playToClient(View.TYPE,View.CODEC,(p,c)->c.enqueueWork(()->{
            if(FMLEnvironment.dist==Dist.CLIENT) fr.wapiticraft.musicians.client.ProducerDeskScreen.receive(p);
        }));
    }
    static void open(ServerPlayer player,BlockPos desk,int page) {
        if(!valid(player,desk))return;
        PacketDistributor.sendToPlayer(player,new View(desk,0,bands(player),Component.empty(),player.hasPermissions(2)));
    }
    private static boolean valid(ServerPlayer player,BlockPos desk){
        return player.distanceToSqr(desk.getCenter())<=64 && player.serverLevel().hasChunkAt(desk)
            && player.serverLevel().getBlockState(desk).is(MusicianRegistry.PRODUCER_DESK.get());
    }
    private static List<Row> bands(ServerPlayer player){
        return BandRegistry.get(player.serverLevel()).owned(player.getUUID()).stream().filter(b->!b.archived())
            .map(b->new Row(b.id().toString(),b.name(),b.genre()+" • "+b.members().size())).toList();
    }
    private static void sync(ServerPlayer player,Action p,Component notice){
        if(!valid(player,p.desk()))return;
        if(p.page()==0) PacketDistributor.sendToPlayer(player,new View(p.desk(),0,bands(player),notice,player.hasPermissions(2)));
        else if(p.page()==2){
            var albums=AlbumCatalog.get(player.serverLevel());
            var rows=albums.ownedDrafts(player.getUUID()).stream().map(d->new Row(d.id().toString(),d.title(),
                d.format().name()+" • "+d.tracks().size()+" ♪"+albums.editionLabel(d.id()))).toList();
            PacketDistributor.sendToPlayer(player,new View(p.desk(),2,rows,notice,player.hasPermissions(2)));
        }
    }
    private static MusicianEntity musician(ServerPlayer player, UUID id) {
        for(var level:player.server.getAllLevels())if(level.getEntity(id) instanceof MusicianEntity entity)return entity;
        return null;
    }
    private static void roster(ServerPlayer player,BlockPos desk,BandRegistry.Band band,Component notice){
        var assigned=new java.util.LinkedHashMap<UUID,BandRegistry.Member>();
        for(var member:band.members())assigned.put(member.id(),member);
        var ids=new java.util.LinkedHashSet<>(assigned.keySet());
        ids.addAll(GroupRegistry.membersForOwner(player.serverLevel(),player.getUUID()).stream().sorted().toList());
        var active = new java.util.ArrayList<Row>();
        var unavailable = new java.util.ArrayList<Row>();
        for(var id:ids.stream().limit(64).toList()){
            var member=assigned.get(id);
            var entity=musician(player,id);
            if(entity!=null&&entity.isAlive()){
                String scores=MusicianProfiles.skill(entity,MusicalSkill.GUITAR)+"/"+MusicianProfiles.skill(entity,MusicalSkill.SINGING)
                    +"/"+MusicianProfiles.skill(entity,MusicalSkill.PIANO)+"/"+MusicianProfiles.skill(entity,MusicalSkill.DRUMS);
                active.add(new Row(id.toString(),entity.getName().getString(),(member==null?"":member.role().name()+" • ")+scores));
            }else unavailable.add(new Row(id.toString(),member==null?id.toString().substring(0,8):member.name(),
                member==null?"#unloaded":member.role().name()+" • #unloaded"));
        }
        active.sort(java.util.Comparator.comparing(Row::name,String.CASE_INSENSITIVE_ORDER));
        active.addAll(unavailable);
        PacketDistributor.sendToPlayer(player,new View(desk,4,List.copyOf(active),notice,player.hasPermissions(2)));
    }
    private static void showDraft(ServerPlayer player,BlockPos pos,AlbumCatalog.Draft draft,Component notice){
        var rows=draft.tracks().stream().map(t->new Row(t.hash(),t.title(),
            String.format(java.util.Locale.ROOT,"%d:%02d",t.duration()/60000,t.duration()/1000%60))).toList();
        PacketDistributor.sendToPlayer(player,new View(pos,3,rows,notice,player.hasPermissions(2)));
    }
    private static void showSetlists(ServerPlayer player,BlockPos pos,UUID band,Component notice){
        var rows=BandSetlists.get(player.serverLevel()).forBand(player.getUUID(),band).stream()
            .map(l->new Row(l.id().toString(),l.title(),l.main().size()+" ♪ + "+l.encore().size())).toList();
        PacketDistributor.sendToPlayer(player,new View(pos,5,rows,notice,player.hasPermissions(2)));
    }
    private static void showSetlist(ServerPlayer player,BlockPos pos,BandSetlists.Setlist list,Component notice){
        var rows=new java.util.ArrayList<Row>();
        int i=0;
        for(var t:list.main())rows.add(new Row("M"+i++,t.title(),duration(t.duration())));
        i=0;
        for(var t:list.encore())rows.add(new Row("E"+i++,t.title(),"↳ "+duration(t.duration())));
        PacketDistributor.sendToPlayer(player,new View(pos,6,List.copyOf(rows),notice,player.hasPermissions(2)));
    }
    private static String duration(long ms){
        return String.format(java.util.Locale.ROOT,"%d:%02d",ms/60_000,ms/1_000%60);
    }
    private static BandSetlists.Setlist editSetlist(ServerPlayer player,Action action,TrackStore.Track added){
        var book=BandSetlists.get(player.serverLevel());
        var list=book.owned(player.getUUID(),UUID.fromString(action.title())).orElseThrow();
        var band=BandRegistry.get(player.serverLevel()).find(player.getUUID(),list.band()).orElseThrow();
        var main=new java.util.ArrayList<>(list.main());
        var encore=new java.util.ArrayList<>(list.encore());
        if(added!=null){
            var section=action.verb()==9?encore:main;
            section.add(new BandSetlists.ListEntry(added.id(),added.milliseconds(),added.title()));
        }else{
            if(!action.selection().matches("[ME][0-9]{1,2}"))throw new IllegalArgumentException("track");
            var section=action.selection().startsWith("E")?encore:main;
            int pos=Integer.parseInt(action.selection().substring(1));
            if(pos>=section.size())throw new IllegalArgumentException("track");
            switch(action.verb()){
                case 4 -> section.remove(pos);
                case 5 -> {if(pos>0)java.util.Collections.swap(section,pos,pos-1);}
                case 6 -> {if(pos+1<section.size())java.util.Collections.swap(section,pos,pos+1);}
                default -> throw new IllegalArgumentException("verb");
            }
        }
        return book.saveList(player.getUUID(),band,list.id(),list.title(),main,encore);
    }
    private static final java.util.Set<UUID> IO = new java.util.HashSet<>();
    private static TrackStore store(ServerPlayer player) {
        Path root=player.server.getWorldPath(LevelResource.ROOT).resolve("wapiticraft-music");
        return new TrackStore(root);
    }
    private static void handle(ServerPlayer player,Action p) {
        if(!valid(player,p.desk())||p.page()<0||p.page()>6||p.verb()<0||p.verb()>9)return;
        try {
            var bandRegistry=BandRegistry.get(player.serverLevel());
            if(p.page()==5){
                UUID band=UUID.fromString(p.selection());
                var group=bandRegistry.find(player.getUUID(),band).filter(b->!b.archived()).orElseThrow();
                if(p.verb()==1)BandSetlists.get(player.serverLevel()).saveList(player.getUUID(),group,null,p.title(),List.of(),List.of());
                else if(p.verb()!=0)return;
                showSetlists(player,p.desk(),band,Component.empty());return;
            }
            if(p.page()==6){
                var list=BandSetlists.get(player.serverLevel()).owned(player.getUUID(),UUID.fromString(p.title())).orElseThrow();
                if(p.verb()>=4&&p.verb()<=6)list=editSetlist(player,p,null);
                else if(p.verb()!=0)return;
                showSetlist(player,p.desk(),list,Component.empty());return;
            }
            if(p.page()==4){
                UUID id=UUID.fromString(p.title());
                var band=bandRegistry.find(player.getUUID(),id).filter(b->!b.archived()).orElseThrow();
                if(p.verb()>0&&p.verb()<6){
                    UUID musician=UUID.fromString(p.selection());
                    if(p.verb()==5) band=bandRegistry.remove(player.getUUID(),id,musician,player.server.overworld().getGameTime());
                    else{
                        var members=GroupRegistry.membersForOwner(player.serverLevel(),player.getUUID());
                        MusicianEntity entity=musician(player,musician);
                        MusicalSkill role=MusicalSkill.values()[p.verb()-1];
                        if(!members.contains(musician)||entity==null||!entity.isRecruited()||!entity.isAlive()||
                           MusicianProfiles.skill(entity,role)<=0){
                            roster(player,p.desk(),band,Component.translatable(KEY+"role_unavailable"));return;
                        }
                        band=bandRegistry.assign(player.getUUID(),id,musician,entity.getName().getString(),role,
                            player.server.overworld().getGameTime());
                    }
                }
                roster(player,p.desk(),band,Component.empty());return;
            }
            if(p.verb()==1&&p.page()==0) {
                bandRegistry.create(player.getUUID(),p.title(),p.genre(),player.server.overworld().getGameTime());
                sync(player,p,Component.translatable(KEY+"saved"));return;
            }
            if(p.verb()==1&&p.page()==2) {
                var band=bandRegistry.find(player.getUUID(),UUID.fromString(p.selection())).orElseThrow();
                AlbumCatalog.get(player.serverLevel()).create(player.getUUID(),band,p.title(),AlbumCatalog.Format.ALBUM);
                sync(player,p,Component.translatable(KEY+"saved"));return;
            }
            if(p.page()==3 && (p.verb()==0||p.verb()==4||p.verb()==5||p.verb()==6)){
                var albums=AlbumCatalog.get(player.serverLevel());
                UUID id=UUID.fromString(p.title());
                var draft=albums.draft(player.getUUID(),id).orElseThrow();
                if(p.verb()!=0){
                    var tracks = new java.util.ArrayList<>(draft.tracks());
                    int idx=-1;
                    for(int i=0;i<tracks.size();i++)if(tracks.get(i).hash().equals(p.selection())){idx=i;break;}
                    if(idx<0)return;
                    if(p.verb()==4)tracks.remove(idx);
                    else if(p.verb()==5&&idx>0)java.util.Collections.swap(tracks,idx,idx-1);
                    else if(p.verb()==6&&idx+1<tracks.size())java.util.Collections.swap(tracks,idx,idx+1);
                    draft=albums.update(player.getUUID(),id,draft.title(),draft.format(),tracks);
                }
                showDraft(player,p.desk(),draft,Component.empty());return;
            }
            if(p.page()!=1 && p.page()!=3 && p.verb()==0){sync(player,p,Component.empty());return;}
            if(p.page()==3 && (p.verb()!=7 || !player.hasPermissions(2)))return;
            if(p.page()==1 && p.verb()!=0 && p.verb()!=2 && p.verb()!=3 && p.verb()!=8 && p.verb()!=9)return;
            if(p.page()==1 && p.verb()==2 && !player.hasPermissions(2))return;
            if(IO.size()>=8||!IO.add(player.getUUID()))return;
            var store=store(player);
            CompletableFuture.supplyAsync(()->{
                try{return store.snapshot();}catch(java.io.IOException ex){return null;}
            },Util.ioPool()).thenAccept(snapshot->player.server.execute(()->{
                IO.remove(player.getUUID());
                if(player.hasDisconnected()||!valid(player,p.desk()))return;
                if(snapshot==null){
                    PacketDistributor.sendToPlayer(player,new View(p.desk(),1,List.of(),Component.translatable(KEY+"error"),player.hasPermissions(2)));
                    return;
                }
                if(p.verb()==2) {
                    var selected=snapshot.tracks().stream().filter(t->t.id().equals(p.selection())).findFirst();
                    if(selected.isPresent()) {
                        try{MusicPreview.start(player,selected.get(),store.audio(selected.get()));}
                        catch(java.io.IOException ignored){}
                    }
                    return;
                }
                if(p.page()==1&&(p.verb()==8||p.verb()==9)){
                    try{
                        var track=snapshot.tracks().stream().filter(t->t.id().equals(p.selection())).findFirst().orElseThrow();
                        showSetlist(player,p.desk(),editSetlist(player,p,track),Component.translatable(KEY+"saved"));
                    }catch(IllegalArgumentException|java.util.NoSuchElementException ignored){
                        player.displayClientMessage(Component.translatable(KEY+"error_tracks"),true);
                    }
                    return;
                }
                if((p.page()==1&&p.verb()==3)||(p.page()==3&&p.verb()==7)){
                    var albums=AlbumCatalog.get(player.serverLevel());
                    try{
                        var id=UUID.fromString(p.title());
                        var draft=albums.draft(player.getUUID(),id).orElseThrow();
                        if(p.verb()==3){
                            var track=snapshot.tracks().stream().filter(t->t.id().equals(p.selection())).findFirst().orElseThrow();
                            var updated=new java.util.ArrayList<>(draft.tracks());
                            updated.add(AlbumCatalog.Track.of(track));
                            draft=albums.update(player.getUUID(),id,draft.title(),draft.format(),updated);
                            showDraft(player,p.desk(),draft,Component.translatable(KEY+"saved"));
                        }else if(player.hasPermissions(2)){
                            var band=BandRegistry.get(player.serverLevel()).find(player.getUUID(),draft.band()).orElseThrow();
                            var hashes=snapshot.tracks().stream().map(TrackStore.Track::id).collect(java.util.stream.Collectors.toSet());
                            var edition=albums.publish(player.getUUID(),id,band,hashes,player.server.overworld().getGameTime());
                            showDraft(player,p.desk(),draft,Component.translatable(KEY+"published",edition.version()));
                        }
                    }catch(IllegalArgumentException|java.util.NoSuchElementException ignored){
                        var draft=albums.ownedDrafts(player.getUUID()).stream().filter(d->d.id().toString().equals(p.title())).findFirst();
                        draft.ifPresent(d->showDraft(player,p.desk(),d,Component.translatable(KEY+"error_tracks")));
                    }
                    return;
                }
                var rows=snapshot.tracks().stream().limit(64).map(t->{
                    long sec=t.milliseconds()/1000;
                    return new Row(t.id(),t.title(),String.format(java.util.Locale.ROOT,"%d:%02d",sec/60,sec%60));
                }).toList();
                PacketDistributor.sendToPlayer(player,new View(p.desk(),1,rows,Component.empty(),player.hasPermissions(2)));
            }));
        }catch(IllegalArgumentException|java.util.NoSuchElementException e){
            if(p.page()==4){
                try{
                    BandRegistry.get(player.serverLevel()).find(player.getUUID(),UUID.fromString(p.title()))
                        .ifPresent(b->roster(player,p.desk(),b,Component.translatable(KEY+"role_unavailable")));
                }catch(IllegalArgumentException ignored){}
            }else sync(player,p,Component.translatable(KEY+"error"));
        }
    }
}
