package fr.wapiticraft.settlers;

import java.util.*;
import fr.wapiticraft.settlers.domain.YuleFootprint;
import java.util.function.Predicate;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;

final class TownCenters extends SavedData {
    private static final Factory<TownCenters> FACTORY=new Factory<>(TownCenters::new,TownCenters::load);
    private static final int MAX_SITES=128;
    private static final double WATCH_SQ=32*32;
    record Piece(int x,int y,int z,int style){
        BlockPos at(BlockPos root){return root.offset(x,y,z);}
    }
    /** A seasonal builder supplies a calendar and a stable, ordered blueprint. */
    interface SeasonalConstruction {
        String id();
        OptionalInt season(net.minecraft.server.MinecraftServer server);
        List<Piece> design(int width);
        net.minecraft.world.level.block.state.BlockState block(int style);
    }
    private static final SeasonalConstruction YULE=new YuleTreeConstruction();
    private static final List<SeasonalConstruction> CONSTRUCTIONS=List.of(YULE,new GardenConstruction());
    private static SeasonalConstruction active(ServerLevel level){
        return CONSTRUCTIONS.stream().filter(c->c.season(level.getServer()).isPresent()).findFirst().orElse(null);
    }
    record Center(BlockPos base,YuleFootprint footprint){}
    private static final class Site {
        final BlockPos base;
        final YuleFootprint area;
        SeasonalConstruction construction;
        List<Piece> design;
        long outlineUntil, clearingSince=-1;
        int season=-1, cursor;
        boolean clearing, quiet;
        final BitSet placed = new BitSet();
        UUID worker;
        long lease;
        Site(BlockPos base,YuleFootprint area){this.base=base.immutable();this.area=area;use(YULE);}
        void use(SeasonalConstruction driver){construction=driver;design=driver.design(area.width());}
    }
    record Job(BlockPos base,BlockPos cell,BlockPos approach,int index,boolean remove,int style){}
    private final Map<BlockPos,Site> sites=new LinkedHashMap<>();
    private final Map<BlockPos,CompoundTag> unknownSites=new LinkedHashMap<>();
    // Retain the old SavedData key so installed worlds migrate automatically, including partial trees.
    static TownCenters get(ServerLevel l){return l.getDataStorage().computeIfAbsent(FACTORY,"wapiticraft_yule_trees");}
    List<Center> centers(){return sites.values().stream().map(t->new Center(t.base,t.area)).toList();}
    boolean hasSite(){return !sites.isEmpty()||!unknownSites.isEmpty();}
    List<YuleExchanges.Place> meeting(ServerLevel l,BlockPos from,int year){
        var tree=sites.values().stream().filter(t->t.construction==YULE&&t.season==year&&!t.clearing&&t.placed.cardinality()>=t.design.size()/2
            &&t.base.closerThan(from,SettlerTravel.RADIUS)&&l.hasChunkAt(t.base))
            .min(Comparator.comparingDouble(t->t.base.distSqr(from))).orElse(null);
        if(tree==null)return List.of();
        var out=new ArrayList<YuleExchanges.Place>();
        int radius=(tree.area.width()+1)/2+1;
        for(int ring=radius;ring<radius+5;ring+=2)for(int x=-ring;x<=ring;x+=2)for(int z=-ring;z<=ring;z+=2){
            if(Math.max(Math.abs(x),Math.abs(z))!=ring)continue;
            var at=tree.base.offset(x,0,z);
            if(SettlerFamilies.walkable(l,at)&&l.getBlockState(at).getCollisionShape(l,at).isEmpty())
                out.add(new YuleExchanges.Place(tree.base,at));
        }
        out.sort(Comparator.comparingDouble(p->p.aim().distSqr(from)));
        return out;
    }
    String designate(ServerLevel l,int y,YuleFootprint area,Predicate<BlockPos> canEdit){
        if(area.width()<YuleFootprint.MIN)return "site_size";
        BlockPos base=new BlockPos(area.centerX(),y,area.centerZ());
        Site existing=sites.get(base);
        if(existing!=null&&existing.area.equals(area)){
            existing.outlineUntil=l.getGameTime()+180;outline(l,existing);return "site_saved";
        }
        if(sites.size()+unknownSites.size()>=MAX_SITES||unknownSites.containsKey(base)||sites.values().stream().anyMatch(t->t.base.distSqr(base)<
            Math.pow((t.area.width()+area.width())/2.0+6,2)))return "site_spacing";
        for(int x=0;x<area.width();x++)for(int z=0;z<area.width();z++){
            var p=new BlockPos(area.minX()+x,y,area.minZ()+z);
            if(!valid(l,p)||!canEdit.test(p)||!canEdit.test(p.below())||!l.getBlockState(p).isAir()
                ||!l.getBlockState(p.below()).isFaceSturdy(l,p.below(),Direction.UP))return "site_blocked";
        }
        var seasonal=active(l);
        if(seasonal!=null)for(var piece:seasonal.design(area.width())){
            var p=piece.at(base); if(!valid(l,p)||!canEdit.test(p)||!l.getBlockState(p).isAir())return "site_blocked";
        }
        var tree=new Site(base,area);tree.outlineUntil=l.getGameTime()+240;
        sites.put(base.immutable(),tree);outline(l,tree);setDirty();return "site_saved";
    }
    private static void outline(ServerLevel l,Site t){
        var a=t.area;
        var color=new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.19f,1f,.56f),1.28f);
        double lowX=a.minX()+.08,lowZ=a.minZ()+.08,side=a.width()-.16,y=t.base.getY()+.12;
        int cuts=2*a.width();
        for(int n=0;n<=cuts;n++){
            double tStep=side*n/cuts;
            l.sendParticles(color,lowX+tStep,y,lowZ,1,.025,.017,.025,0);
            l.sendParticles(color,lowX+tStep,y,lowZ+side,1,.025,.017,.025,0);
            if(n==0||n==cuts)continue;
            l.sendParticles(color,lowX,y,lowZ+tStep,1,.025,.017,.025,0);
            l.sendParticles(color,lowX+side,y,lowZ+tStep,1,.025,.017,.025,0);
        }
    }
    private static boolean valid(ServerLevel l,BlockPos p){
        return l.isInWorldBounds(p)&&l.getWorldBorder().isWithinBounds(p)&&l.hasChunkAt(p);
    }
    private static boolean watching(ServerLevel l,Site t){
        return l.players().stream().anyMatch(p->p.isAlive()&&p.distanceToSqr(t.base.getCenter())<=WATCH_SQ);
    }
    private int next(ServerLevel l,Site t,boolean removing){
        if(removing)return t.placed.length()-1;
        if(t.cursor>=t.design.size())return -1;
        // Wait instead of constructing around a block added after designating the area.
        var p=t.design.get(t.cursor).at(t.base);
        return valid(l,p)&&l.getBlockState(p).isAir()?t.cursor:-1;
    }
    Job find(ServerLevel l,Resident r){
        var seasonal=active(l);
        var candidates=sites.values().stream().filter(t->t.base.distSqr(r.blockPosition())<=24*24)
            .sorted(Comparator.comparingDouble(t->t.base.distSqr(r.blockPosition()))).toList();
        for(var t:candidates){
            if(t.quiet||!watching(l,t)||t.worker!=null&&!t.worker.equals(r.getUUID())&&t.lease>l.getGameTime())continue;
            int oldSeason=t.construction.season(l.getServer()).orElse(-1);
            boolean removing=!t.placed.isEmpty()&&(t.clearing||t.season!=oldSeason||seasonal!=t.construction);
            if(!removing&&seasonal==null)continue;
            if(!removing){
                int season=seasonal.season(l.getServer()).orElseThrow();
                if(t.season!=season||t.construction!=seasonal){t.use(seasonal);t.season=season;t.cursor=0;setDirty();}
            }
            int i=next(l,t,removing);if(i<0)continue;
            var piece=t.design.get(i);var cell=piece.at(t.base);if(!valid(l,cell))continue;
            BlockPos best=null;double dist=Double.MAX_VALUE;
            int ring=(t.area.width()+1)/2;
            for(int x=-ring;x<=ring;x++)for(int z=-ring;z<=ring;z++){
                if(Math.max(Math.abs(x),Math.abs(z))!=ring)continue;
                var approach=t.base.offset(x,0,z);
                if(!valid(l,approach)||!SettlerFamilies.walkable(l,approach))continue;
                double dd=r.distanceToSqr(approach.getCenter());
                if(dd<dist){dist=dd;best=approach;}
            }
            if(best!=null)return new Job(t.base,cell,best,i,removing,piece.style());
        }
        return null;
    }
    boolean claim(ServerLevel l,Resident r,Job j){
        var t=sites.get(j.base);
        if(t==null||t.quiet||!watching(l,t)||t.worker!=null&&!t.worker.equals(r.getUUID())&&t.lease>l.getGameTime())return false;
        t.worker=r.getUUID();t.lease=l.getGameTime()+300;return true;
    }
    void release(Resident r,Job j){
        var t=sites.get(j.base);if(t!=null&&r.getUUID().equals(t.worker))t.worker=null;
    }
    void step(ServerLevel l,Resident r,Job j){
        var t=sites.get(j.base);if(t==null||!r.getUUID().equals(t.worker)||!watching(l,t)||!valid(l,j.cell))return;
        int season=t.construction.season(l.getServer()).orElse(-1);
        boolean removing=!t.placed.isEmpty()&&(t.clearing||t.season!=season||active(l)!=t.construction);
        if(removing!=j.remove||next(l,t,removing)!=j.index||!removing&&season!=t.season)return;
        int batch=Math.clamp(t.area.width()/2+1,2,8);
        for(int count=0;count<batch;count++){
            int i=next(l,t,removing);if(i<0)break;
            var piece=t.design.get(i);var at=piece.at(t.base);
            if(!valid(l,at))break;
            if(removing){t.clearing=true;remove(l,t,i);}
            else if(l.getBlockState(at).isAir()&&t.construction.block(piece.style).canSurvive(l,at)
                &&l.setBlock(at,t.construction.block(piece.style),Block.UPDATE_ALL)){
                t.placed.set(i);t.cursor++;
            } else break;
        }
        if(!removing&&t.construction==YULE&&r.getPersistentData().getLong("WapitiYuleTreeCheer")!=Math.floorDiv(l.getDayTime(),24000L)+1L){
            r.getPersistentData().putLong("WapitiYuleTreeCheer",Math.floorDiv(l.getDayTime(),24000L)+1L);
            r.interest().yuleCheer(12);
        }
        r.swing(net.minecraft.world.InteractionHand.MAIN_HAND,true);
        l.sendParticles(ParticleTypes.HAPPY_VILLAGER,j.cell.getX()+.5,j.cell.getY()+.5,j.cell.getZ()+.5,3,.22,.22,.22,.01);
        finish(t);setDirty();
    }
    private void remove(ServerLevel l,Site t,int i){
        var p=t.design.get(i);var at=p.at(t.base);
        if(l.getBlockState(at).equals(t.construction.block(p.style)))l.removeBlock(at,false);
        t.placed.clear(i);
    }
    private void finish(Site t){if(t.clearing&&t.placed.isEmpty()){t.clearing=false;t.quiet=false;t.season=-1;t.cursor=0;t.clearingSince=-1;}}
    static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event){
        var server=event.getServer();
        if(server.getTickCount()%6==0)for(var level:server.getAllLevels()){
            var trees=get(level);
            for(var t:trees.sites.values())if(t.outlineUntil>level.getGameTime()&&watching(level,t))outline(level,t);
        }
        if(server.getTickCount()%20==0)for(var level:server.getAllLevels())get(level).reconcileSeason(level);
    }
    void reconcileSeason(ServerLevel l){
        for(var t:sites.values()){
            // Mark old constructions for cleanup even if the town was unwatched at the season boundary.
            if(!t.placed.isEmpty()&&(t.season!=t.construction.season(l.getServer()).orElse(-1)||active(l)!=t.construction)){
                if(!t.clearing){t.clearing=true;t.clearingSince=l.getGameTime();setDirty();}
                if(t.clearingSince<0)t.clearingSince=l.getGameTime();
            }
            if(!t.clearing)continue;
            // Let visible settlers dismantle it first; with no worker, do bounded quiet cleanup.
            boolean waitingForVisibleWorker=!t.quiet&&watching(l,t)&&(t.worker!=null&&t.lease>l.getGameTime()
                ||t.clearingSince<0||l.getGameTime()-t.clearingSince<1200);
            if(waitingForVisibleWorker)continue;
            boolean changed=!t.quiet; t.quiet=true;
            for(int i=t.placed.length()-1;i>=0;i=t.placed.previousSetBit(i-1)){
                if(valid(l,t.design.get(i).at(t.base))){remove(l,t,i);changed=true;}
            }
            finish(t);if(changed)setDirty();
        }
    }
    static TownCenters load(CompoundTag tag,HolderLookup.Provider provider){
        var out=new TownCenters();
        for(var raw:tag.getList("Sites",Tag.TAG_COMPOUND)){
            if(out.sites.size()+out.unknownSites.size()>=MAX_SITES)break;
            var data=(CompoundTag)raw;var base=BlockPos.of(data.getLong("Base"));
            if(!data.contains("Width"))continue; // pre-release test snapshots are deliberately not migrated.
            var area=new YuleFootprint(data.getInt("MinX"),data.getInt("MinZ"),Math.clamp(data.getInt("Width"),3,15));
            var t=new Site(base,area);
            // Missing event kind is the legacy Yule tree format. Never recalculate the old footprint.
            var event=data.getString("EventKind");
            // Persist the migration even if the center is not built or visited this season.
            if(event.isEmpty())out.setDirty();
            if(!event.isEmpty()){
                var driver=CONSTRUCTIONS.stream().filter(c->c.id().equals(event)).findFirst().orElse(null);
                if(driver==null){out.unknownSites.put(base,data.copy());continue;}
                t.use(driver);
            }
            t.season=data.getInt("Season");t.cursor=Math.clamp(data.getInt("Cursor"),0,t.design.size());
            t.clearing=data.getBoolean("Clearing");t.quiet=data.getBoolean("Quiet");
            var bits=BitSet.valueOf(data.getLongArray("Placed"));t.placed.or(bits.get(0,t.design.size()));
            out.sites.put(t.base,t);
        }
        return out;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider provider){
        var list=new ListTag();
        for(var t:sites.values()){
            var d=new CompoundTag();d.putLong("Base",t.base.asLong());d.putInt("Season",t.season);d.putString("EventKind",t.construction.id());
            d.putInt("Cursor",t.cursor);d.putInt("MinX",t.area.minX());d.putInt("MinZ",t.area.minZ());d.putInt("Width",t.area.width());d.putBoolean("Clearing",t.clearing);d.putBoolean("Quiet",t.quiet);d.putLongArray("Placed",t.placed.toLongArray());list.add(d);
        }
        for(var unknown:unknownSites.values())list.add(unknown.copy());
        tag.put("Sites",list);return tag;
    }
}
