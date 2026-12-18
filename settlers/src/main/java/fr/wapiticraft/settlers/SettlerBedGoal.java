package fr.wapiticraft.settlers;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Claims only reachable beds. Ordinary navigation does the entire approach; no wall shortcuts. */
final class SettlerBedGoal extends Goal {
    private final Resident resident;
    private long nextAttempt;
    private long deadline,nextUpgrade;
    private int searchOffset;
    private BlockPos targetBed;
    private Path path;

    SettlerBedGoal(Resident resident) {
        this.resident = resident;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    static boolean bedtime(ServerLevel level) {
        long time = Math.floorMod(level.getDayTime(), 24000L);
        return level.dimensionType().natural() && time >= 12542L && time < (YuleSeason.current(level.getServer()).isPresent()?fr.wapiticraft.settlers.domain.YuleHours.WAKE:23460L);
    }

    @Override public boolean canUse() {
        if (!(resident.level() instanceof ServerLevel level) || resident.isBaby() || resident.interest().migrant() || resident.isSleeping() || resident.isInWater()
                || level.getGameTime() < nextAttempt) return false;
        nextAttempt = level.getGameTime() + 50 + Math.floorMod(resident.getId(), 13);
        SettlerBeds beds = SettlerBeds.get(level);
        var id=resident.getUUID();
        GlobalPos raw=beds.claimOf(id);
        if(raw!=null&&raw.dimension().equals(level.dimension())&&pairLoaded(level,raw.pos())
                &&!SettlerBed.hasLoadedPair(level,raw.pos())) beds.forget(level,raw.pos());
        GlobalPos assigned=beds.validClaim(level,id);
        path=null; targetBed=null;
        var couples=SettlerCouples.get(level);
        var other=couples.nearbyPartner(resident,level);
        if(assigned!=null) {
            if(!bedtime(level)&&!resident.movingOut()&&level.getGameTime()>=nextUpgrade){
                nextUpgrade=level.getGameTime()+200+Math.floorMod(resident.getId(),37);
                if(other==null&&couples.bond(id)==null) findSingle(level,beds,assigned.pos());
                else if(other!=null&&!other.isSleeping()&&!other.movingOut()&&id.compareTo(other.getUUID())<0)
                    findDouble(level,beds,other,assigned.pos());
            }
            if(path==null&&shouldGoHome(level)) { targetBed=assigned.pos();path=route(level,resident,targetBed); }
        } else if(beds.claimOf(id)==null) {
            if(couples.partner(id)!=null) {
                if(other!=null && !other.isSleeping()) findDouble(level,beds,other,null);
            } else findSingle(level,beds,null);
        }
        return path != null && shouldGoHome(level);
    }

    private boolean shouldGoHome(ServerLevel level) {
        return !resident.isBaby()&&!resident.isPassenger()&&!resident.interest().migrant()&&!resident.interest().returningHome()&&!resident.interest().showSoon(level)&&!resident.hunger().urgent()&&!SettlerFamilies.get(level).soloChildUrgent(level,resident)
            && (bedtime(level) || resident.movingOut())&&!YuleParties.holdsBed(level,resident);
    }

    private void findSingle(ServerLevel level,SettlerBeds beds,BlockPos current) {
        boolean moving=current!=null;
        if(moving&&SettlerFamilies.get(level).hasDependent(level,resident.getUUID()))return;
        int quality=moving?beds.services(level,current,null):-1;
        if(quality==3)return;
        var free=beds.nearestFree(level,resident.blockPosition());
        if(moving)free.removeIf(p->beds.services(level,p,null)<=quality);
        int tries=Math.min(5,free.size());
        for(int i=0;i<tries;i++) {
            var candidate=free.get(Math.floorMod(searchOffset+i,free.size()));
            var route=route(level,resident,candidate);
            if(route!=null&&(moving?beds.moveSingle(level,candidate,resident.getUUID()):beds.claim(level,candidate,resident.getUUID()))) {
                if(moving)resident.homeChanged();
                targetBed=candidate;path=route;break;
            }
        }
        advanceSearch(free.size(),tries);
    }

    private void findDouble(ServerLevel level,SettlerBeds beds,Resident other,BlockPos current) {
        var otherHome=beds.validClaim(level,other.getUUID());
        boolean moving=current!=null;
        if(moving&&otherHome==null||!moving&&beds.claimOf(other.getUUID())!=null)return;
        int quality=moving?beds.services(level,current,otherHome.pos()):-1;
        if(quality==3)return;
        var free=beds.nearestDoubles(level,resident.blockPosition(),other.blockPosition());
        if(moving)free.removeIf(pair->beds.services(level,pair.first(),pair.second())<=quality);
        var families=SettlerFamilies.get(level);
        int tries=Math.min(6,free.size());
        for(int i=0;i<tries;i++) {
            var pair=free.get(Math.floorMod(searchOffset+i,free.size()));
            var route=route(level,resident,pair.first());
            if(route==null||route(level,other,pair.second())==null)continue;
            var move=moving?families.prepareMove(level,resident,pair):null;
            if(moving&&move==null&&families.hasDependent(level,resident.getUUID()))continue;
            if(!beds.claimPair(level,pair,resident.getUUID(),other.getUUID(),moving)){
                if(move!=null)families.cancelMove(level,move);
                continue;
            }
            if(move!=null)families.completeMove(level,move);
            if(moving){resident.homeChanged();other.homeChanged();}
            targetBed=pair.first();path=route;break;
        }
        advanceSearch(free.size(),tries);
    }

    private void advanceSearch(int size,int tries) {
        searchOffset=path==null&&size>0 ? Math.floorMod(searchOffset+tries,size) : 0;
    }

    private static boolean pairLoaded(ServerLevel level, BlockPos head) {
        if (!level.hasChunkAt(head)) return false;
        BlockState state = level.getBlockState(head);
        return !state.is(Settlers.BED.get()) || level.hasChunkAt(SettlerBed.foot(head, state));
    }

    static Path route(ServerLevel level, Resident resident, BlockPos head) {
        if (!SettlerBed.hasLoadedPair(level, head) || !level.getWorldBorder().isWithinBounds(head)) return null;
        BlockState state = level.getBlockState(head);
        if (state.getValue(SettlerBed.OCCUPIED) || !level.getBlockState(head.above()).getCollisionShape(level, head.above()).isEmpty()) return null;
        Set<BlockPos> candidates = new HashSet<>();
        for (BlockPos end : List.of(head,SettlerBed.foot(head,state))) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos approach=end.relative(side);
                if(openApproach(level,resident,approach)) candidates.add(approach);
            }
        }
        if (candidates.isEmpty()) return null;
        if (!head.closerThan(resident.blockPosition(), 33)) return SettlerTravel.route(resident, candidates);
        var nav = resident.getNavigation();
        nav.setMaxVisitedNodesMultiplier(2.0F);
        try {
            Path result = nav.createPath(candidates, 0);
            return result != null && result.canReach() && candidates.contains(result.getTarget()) ? result : null;
        } finally {
            nav.resetMaxVisitedNodesMultiplier();
        }
    }

    private static boolean openApproach(ServerLevel level, Resident resident, BlockPos p) {
        if (!level.hasChunkAt(p) || !level.getWorldBorder().isWithinBounds(p)
                || !level.getFluidState(p).isEmpty() || !level.getFluidState(p.above()).isEmpty()) return false;
        BlockPos below = p.below();
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
        Vec3 feet = Vec3.atBottomCenterOf(p);
        return level.noCollision(resident, resident.getBoundingBox().move(feet.subtract(resident.position())));
    }

    @Override public void start() {
        deadline = resident.level().getGameTime() + SettlerTravel.timeBudget(path, 220, .90D);
        resident.getNavigation().moveTo(path, 0.90D);
        tick();
    }

    @Override public boolean canContinueToUse() {
        return resident.level() instanceof ServerLevel level && !resident.isSleeping() && shouldGoHome(level)
                && level.getGameTime() < deadline && !resident.getNavigation().isDone() && ownsUsableBed(level);
    }

    private boolean ownsUsableBed(ServerLevel level) {
        GlobalPos claim = SettlerBeds.get(level).claimOf(resident.getUUID());
        return targetBed != null && claim != null && targetBed.equals(claim.pos()) && claim.dimension().equals(level.dimension())
                && SettlerBed.hasLoadedPair(level, targetBed) && !level.getBlockState(targetBed).getValue(SettlerBed.OCCUPIED)
                && level.getBlockState(targetBed.above()).getCollisionShape(level, targetBed.above()).isEmpty();
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public void tick() {
        if (!(resident.level() instanceof ServerLevel level) || !shouldGoHome(level) || !ownsUsableBed(level) || path == null) return;
        BlockPos approach = path.getTarget();
        Vec3 point = Vec3.atBottomCenterOf(approach);
        if (resident.position().distanceToSqr(point) < .60D && openApproach(level,resident,approach)
                && resident.position().distanceToSqr(Vec3.atBottomCenterOf(targetBed)) < 5.65D) {
            resident.getNavigation().stop();
            if(resident.movingOut()) resident.arrivedAtNewHome(targetBed);
            if(bedtime(level)) resident.startSleeping(targetBed);
        }
    }

    @Override public void stop() {
        resident.getNavigation().stop();
        if (!resident.isSleeping()) nextAttempt = Math.max(nextAttempt, resident.level().getGameTime() + 40);
        targetBed = null;
        path = null;
    }
}
