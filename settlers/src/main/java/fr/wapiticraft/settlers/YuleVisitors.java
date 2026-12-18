package fr.wapiticraft.settlers;

import java.util.*;
import fr.wapiticraft.settlers.domain.YuleHours;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

final class YuleVisitors {
    private static final Map<ServerLevel,YuleVisitors> STATE=new WeakHashMap<>();
    private static final boolean QA=Boolean.getBoolean("wapiticraft.test.yule_visitors");
    private long checked=Long.MIN_VALUE;
    private int checkedSeason;
    private long retryHouses;
    private List<BlockPos> stops=List.of();
    private final List<UUID> singers=new ArrayList<>();
    private int stop;
    private long deadline,stopBy,verseEnd,invitedAt=-1,nextRoute;
    private static final int SONG_TICKS=665; // 32.58 seconds, including its decay
    record Watch(BlockPos aim,BlockPos stage,BlockPos origin){}
    private record Formation(BlockPos centre,List<BlockPos> line,List<BlockPos> seats){}
    private Formation formation;
    private static final double MIN_GAP=1.85;
    private final Map<UUID,Watch> watchers=new LinkedHashMap<>();
    private final Set<UUID> reached=new HashSet<>();
    private final Map<UUID,Long> returning=new HashMap<>();
    static Watch watch(ServerLevel l,Resident r){
        var manager=STATE.get(l);
        return manager==null?null:manager.watchers.get(r.getUUID());
    }
    static void arrived(ServerLevel l,Resident r){
        var manager=STATE.get(l);
        if(manager!=null&&manager.inAudience(r)&&manager.reached.add(r.getUUID())&&QA)
            com.mojang.logging.LogUtils.getLogger().info("[Yule visitors QA] Listening outdoors: {}",r.getName().getString());
    }
    private boolean inAudience(Resident r){
        var watch=watchers.get(r.getUUID());
        return watch!=null&&r.isAlive()&&r.position().distanceToSqr(Vec3.atBottomCenterOf(watch.aim()))<.81;
    }
    static boolean awayWithChoir(ServerLevel l,Resident r){
        var manager=STATE.get(l);
        return manager!=null&&(manager.watchers.containsKey(r.getUUID())||manager.returning.getOrDefault(r.getUUID(),0L)>l.getGameTime());
    }
    private void resetAudience(ServerLevel l){
        for(var who:watchers.keySet())returning.put(who,l.getGameTime()+155);
        returning.values().removeIf(t->t<=l.getGameTime());
        watchers.clear();reached.clear();invitedAt=-1;
    }
    static void tick(ServerTickEvent.Post event){
        if(event.getServer().getTickCount()%20!=0)return;
        var season=YuleSeason.current(event.getServer());
        for(var level:event.getServer().getAllLevels()){
            if(!level.dimensionType().hasSkyLight())continue;
            STATE.computeIfAbsent(level,l->new YuleVisitors()).update(level,season);
        }
    }
    private void update(ServerLevel level,OptionalInt season){
        if(season.isEmpty()||level.players().isEmpty()){clear(level);return;}
        var now=level.getGameTime();
        if(!singers.isEmpty()){
            if(stop>=stops.size()||now>=deadline){clear(level);return;}
            var group=singers.stream().map(level::getEntity).filter(e->e instanceof YuleSinger&&e.isAlive()).map(e->(YuleSinger)e).toList();
            if(group.size()<2){clear(level);return;}
            var door=stops.get(stop);
            if(now>=stopBy&&verseEnd==0){next(level,group);return;}
            if(!level.hasChunkAt(door)||!level.getBlockState(door).hasProperty(DoorBlock.HALF)){next(level,group);return;}
            if(verseEnd!=0){
                if(now>=verseEnd){next(level,group);return;}
                var lead=group.getFirst();
                level.sendParticles(ParticleTypes.NOTE,lead.getX(),lead.getEyeY()+.35,lead.getZ(),1,.22,.1,.22,0);
                return;
            }
            if(formation==null)formation=formation(level,door,group.size());
            if(formation==null){next(level,group);return;}
            boolean choirReady=true;
            boolean routeDue=now>=nextRoute;
            if(routeDue)nextRoute=now+30;
            for(int i=0;i<group.size();i++){
                var singer=group.get(i);
                var place=formation.line().get(i);
                if(singer.position().distanceToSqr(Vec3.atBottomCenterOf(place))>.65){
                    choirReady=false;
                    if(singer.getNavigation().isDone()&&routeDue){
                        var nav=singer.getNavigation();
                        var path=nav.createPath(place,0);
                        if(path!=null&&path.canReach())nav.moveTo(path,.92);
                    }
                }else singer.getNavigation().stop();
            }
            if(choirReady){
                if(invitedAt<0){
                    if(occupants(level,door).isEmpty()){
                        if(QA)com.mojang.logging.LogUtils.getLogger().info("[Yule visitors QA] Skipped empty home at {}",door);
                        next(level,group);return;
                    }
                    invitedAt=now;
                }
                if(watchers.isEmpty()&&now<invitedAt+230){
                    var audience=occupants(level,door);
                    if(audience.stream().anyMatch(guest->{
                        var party=YuleParties.get(level).forGuest(guest);
                        return party!=null&&party.festive&&party.dinner>=0&&now-party.dinner<65;
                    }))return;
                    invite(level,door,audience);
                }
                var listeners=watchers.keySet().stream().map(level::getEntity)
                    .filter(e->e instanceof Resident r&&inAudience(r)&&group.stream()
                        .allMatch(singer->singer.distanceToSqr(r)>=MIN_GAP*MIN_GAP)).toList();
                if(now<invitedAt+365&&listeners.size()<watchers.size())return;
                if(listeners.isEmpty()){next(level,group);return;}
                var audienceCentre=listeners.stream().map(e->e.position().add(0,e.getEyeHeight(),0))
                    .reduce(Vec3.ZERO,Vec3::add).scale(1.0/listeners.size());
                for(var singer:group){
                    singer.getNavigation().stop();singer.faceAudience(audienceCentre);singer.singing(true);
                }
                level.playSound(null,formation.centre(),Settlers.YULE_SONG.get(),SoundSource.NEUTRAL,1f,1);
                verseEnd=now+SONG_TICKS;
                for(var ear:listeners)if(ear instanceof Resident r)YuleParties.listenCheer(r,season.getAsInt());
                if(QA)com.mojang.logging.LogUtils.getLogger().info("[Yule visitors QA] Singing at {}; choir positions {}; audience positions {}",
                    door,group.stream().map(YuleSinger::position).toList(),listeners.stream().map(e->e.position()).toList());
            }
            return;
        }
        long sun=Math.floorMod(level.getDayTime(),24000), day=Math.floorDiv(level.getDayTime(),24000);
        if(!YuleHours.choir((int)sun)||checked==day&&checkedSeason==season.getAsInt()||now<retryHouses)return;
        retryHouses=now+100;

        var houses=new LinkedHashSet<BlockPos>();
        var eye=level.players().getFirst().position();
        var residents=new LinkedHashSet<Resident>();
        for(var observer:level.players())residents.addAll(level.getEntitiesOfClass(Resident.class,
            AABB.ofSize(observer.position(),188,32,188),r->r.isAlive()&&!r.isBaby()));
        for(var r:residents.stream().limit(144).toList()){
            var bed=SettlerBeds.get(level).validClaim(level,r.getUUID());
            if(bed==null||!bed.dimension().equals(level.dimension()))continue;
            var origin=bed.pos();
            BlockPos found=null;double best=169;
            for(var at:BlockPos.betweenClosed(origin.offset(-12,0,-12),origin.offset(12,0,12))){
                if(!level.hasChunkAt(at)||!(level.getBlockState(at).getBlock() instanceof DoorBlock)
                    ||level.getBlockState(at).getValue(DoorBlock.HALF)!=DoubleBlockHalf.LOWER||outside(level,at).isEmpty())continue;
                double d=at.distSqr(origin);
                if(d<best){found=at.immutable();best=d;}
            }
            if(found!=null)houses.add(found);
        }
        if(QA)for(var candidate:houses)com.mojang.logging.LogUtils.getLogger().info("[Yule visitors QA] Door {} has {} occupants",
            candidate,occupants(level,candidate).size());
        houses.removeIf(p->occupants(level,p).isEmpty());
        if(houses.isEmpty()){
            if(QA)com.mojang.logging.LogUtils.getLogger().info("[Yule visitors QA] No occupied homes");
            return;
        }
        var door=houses.stream().min(Comparator.comparingDouble(p->Vec3.atBottomCenterOf(p).distanceToSqr(eye))).orElseThrow();
        var front=outside(level,door).getFirst();
        var heading=Direction.fromDelta(front.getX()-door.getX(),0,front.getZ()-door.getZ());
        if(heading==null)return;
        var spawn=front.relative(heading,5);
        if(!clearFloor(level,spawn))return;
        var remaining=new LinkedHashSet<>(houses);
        var route=new ArrayList<BlockPos>();var previous=door;
        while(!remaining.isEmpty()){
            var here=previous;
            var next=remaining.stream().min(Comparator.comparingDouble(at->at.distSqr(here))).orElseThrow();
            route.add(next);remaining.remove(next);previous=next;
        }
        stops=List.copyOf(route);
        stop=0;deadline=now+stops.size()*(SONG_TICKS+730L);stopBy=now+620;verseEnd=0;resetAudience(level);
        for(int i=0;i<3;i++){
            var singer=Settlers.YULE_SINGER.get().create(level);
            if(singer==null)continue;
            var start=spawn.relative(heading,i);
            if(!clearFloor(level,start))continue;
            singer.setPos(start.getX()+.5,start.getY(),start.getZ()+.5);
            singer.clothes(i);
            if(level.addFreshEntity(singer))singers.add(singer.getUUID());
        }
        if(singers.size()<2)clear(level);
        else {checked=day;checkedSeason=season.getAsInt();}
    }
    private void next(ServerLevel l,List<YuleSinger> group){
        for(var singer:group){singer.singing(false);singer.getNavigation().stop();}
        stop++;nextRoute=0;stopBy=l.getGameTime()+620;verseEnd=0;formation=null;resetAudience(l);
        if(stop>=stops.size())clear(l);
    }
    private void clear(ServerLevel l){
        for(var id:singers)if(l.getEntity(id) instanceof YuleSinger singer)singer.discard();
        singers.clear();stops=List.of();verseEnd=0;formation=null;resetAudience(l);
    }
    private static List<Resident> occupants(ServerLevel l,BlockPos door){
        var front=outside(l,door);
        if(front.isEmpty())return List.of();
        var dir=Direction.fromDelta(front.getFirst().getX()-door.getX(),0,front.getFirst().getZ()-door.getZ());
        if(dir==null)return List.of();
        var inside=door.relative(dir.getOpposite());
        var rooms=ResidentHome.roomFrom(l,inside);
        return l.getEntitiesOfClass(Resident.class,AABB.ofSize(Vec3.atCenterOf(inside),24,4,24),r->{
            if(!r.isAlive())return false;
            var at=r.blockPosition();
            int side=(at.getX()-door.getX())*dir.getStepX()+(at.getZ()-door.getZ())*dir.getStepZ();
            if(side>=0||l.canSeeSky(at.above()))return false;
            if(rooms.contains(at)||rooms.contains(at.below())||r.venueChair()!=null
                &&Arrays.stream(Direction.values()).filter(d->d.getAxis().isHorizontal()).anyMatch(d->rooms.contains(at.relative(d))))return true;
            // A chair or a small step is not a walkable tile; an interior ray still
            // recognizes the occupant without counting people outside or behind a wall.
            var interior=Vec3.atBottomCenterOf(inside).add(0,1.4,0);
            return at.distSqr(inside)<=100&&l.clip(new net.minecraft.world.level.ClipContext(interior,
                r.getEyePosition(),net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE,r)).getType()==net.minecraft.world.phys.HitResult.Type.MISS;
        });
    }
    private void invite(ServerLevel l,BlockPos door,List<Resident> inside){
        var entry=outside(l,door).getFirst();
        var front=Direction.fromDelta(entry.getX()-door.getX(),0,entry.getZ()-door.getZ());
        if(front==null)return;
        var origin=door.relative(front.getOpposite());
        var spaces=new ArrayList<>(formation.seats());
        for(var listener:inside.stream().sorted(Comparator.comparing(Resident::isBaby).thenComparing(Resident::getUUID)).limit(10).toList()){
            if(!YuleParties.available(listener)||spaces.isEmpty())continue;
            var party=YuleParties.get(l).forGuest(listener);
            // Finish serving any ongoing dinner before letting the guests out.
            if(party!=null&&party.dinner>=0&&l.getGameTime()-party.dinner<65)continue;
            if(listener.isBaby()&&watchers.keySet().stream().noneMatch(id->
                l.getEntity(id) instanceof Resident adult&&!adult.isBaby()))continue;
            var target=spaces.removeFirst();
            watchers.put(listener.getUUID(),new Watch(target,formation.centre(),origin));
            if(listener.venueChair()!=null)listener.stopRiding();
        }
    }
    private static Formation formation(ServerLevel l,BlockPos door,int choirSize){
        var entries=outside(l,door);
        if(entries.isEmpty())return null;
        var entry=entries.getFirst();
        var face=Direction.fromDelta(entry.getX()-door.getX(),0,entry.getZ()-door.getZ());
        if(face==null)return null;
        var sideways=face.getClockWise();
        // House -> listeners -> open gap -> choir. Keep the doorway free.
        for(int depth:new int[]{5,4}){
            var centre=door.relative(face,depth);
            var line=List.of(centre,centre.relative(sideways),centre.relative(sideways.getOpposite())).subList(0,choirSize);
            if(!line.stream().allMatch(at->clearFloor(l,at)))continue;
            var seats=new ArrayList<BlockPos>();
            for(int row:new int[]{2,1})for(int offset:new int[]{-1,1,-2,2,-3,3}){
                var seat=door.relative(face,row).relative(sideways,offset);
                if(!clearFloor(l,seat))continue;
                var from=Vec3.atBottomCenterOf(seat).add(0,1.05,0);
                var to=Vec3.atBottomCenterOf(centre).add(0,1,0);
                if(l.clip(new net.minecraft.world.level.ClipContext(from,to,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,
                    net.minecraft.world.phys.shapes.CollisionContext.empty())).getType()
                    ==net.minecraft.world.phys.HitResult.Type.MISS)seats.add(seat);
            }
            if(!seats.isEmpty())return new Formation(centre,line,seats);
        }
        return null;
    }
    private static boolean clearFloor(ServerLevel l,BlockPos at){
        return l.hasChunkAt(at)&&l.getBlockState(at.below()).isFaceSturdy(l,at.below(),Direction.UP)
            &&l.getBlockState(at).getCollisionShape(l,at).isEmpty()&&l.getBlockState(at.above()).getCollisionShape(l,at.above()).isEmpty()
            &&l.getFluidState(at).isEmpty();
    }
    private static List<BlockPos> outside(ServerLevel l,BlockPos door){
        var face=l.getBlockState(door).getValue(DoorBlock.FACING);
        var at=door.relative(face);
        var back=door.relative(face.getOpposite());
        // Select the side with sky above it when available; otherwise honor the door facing.
        if(l.canSeeSky(back)&&!l.canSeeSky(at)){at=back;face=face.getOpposite();}
        var result=new ArrayList<BlockPos>();
        for(var p:List.of(at,at.relative(face.getClockWise()),at.relative(face.getCounterClockWise())))
            if(clearFloor(l,p))result.add(p);
        // The first position is the straight approach, used to derive the initial route.
        return result.isEmpty()||!result.getFirst().equals(at)?List.of():result;
    }
}
