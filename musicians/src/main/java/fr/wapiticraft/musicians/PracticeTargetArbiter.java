package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.DrumMatBlock;
import fr.wapiticraft.tools.GuitarStandBlock;
import fr.wapiticraft.tools.InstrumentSeatRegistry;
import fr.wapiticraft.tools.InstrumentStorageBlockEntity;
import fr.wapiticraft.tools.ModRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

/**
 * Selects available targets by descending matching skill, then target distance and stable type/position
 * tie-breaks. Missing, occupied or reserved candidates naturally fall through to the next skill.
 * A lease keeps the chosen activity fixed while its goal navigates or performs.
 */
final class PracticeTargetArbiter {
    enum Activity { GUITAR, PIANO, DRUMS, SINGING }
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long LEASE_TTL_TICKS = 100L;
    private static final Map<ServerLevel, Map<UUID, Lease>> LEASES = new java.util.WeakHashMap<>();

    private PracticeTargetArbiter() {}

    static boolean isBestTarget(MusicianEntity musician, ServerLevel level, Activity activity, BlockPos target) {
        synchronized (LEASES) {
            Map<UUID, Lease> leases = LEASES.get(level);
            long now = level.getGameTime();
            if (leases != null) {
                prune(level, leases, now);
                Lease active = leases.get(musician.getUUID());
                if (active != null) return active.activity() == activity && active.target().equals(target);
            }
        }
        Candidate best = candidates(musician, level).stream().min(Comparator
                .comparingInt(Candidate::skill).reversed()
                .thenComparingDouble(Candidate::distanceSquared)
                .thenComparingInt(candidate -> candidate.activity().ordinal())
                .thenComparing(candidate -> candidate.target().asLong())).orElse(null);
        return best != null && best.activity() == activity && best.target().equals(target);
    }

    static String describeWinner(MusicianEntity musician, ServerLevel level) {
        Candidate best = candidates(musician, level).stream().min(Comparator
                .comparingInt(Candidate::skill).reversed()
                .thenComparingDouble(Candidate::distanceSquared)
                .thenComparingInt(candidate -> candidate.activity().ordinal())
                .thenComparing(candidate -> candidate.target().asLong())).orElse(null);
        return best == null ? "none" : best.activity() + "@" + best.target() + "/distanceSq="
                + best.distanceSquared() + "/skill=" + best.skill();
    }

    /** Read-only state for bounded GameTest diagnostics; does not renew or prune a lease. */
    static String describeLease(MusicianEntity musician, ServerLevel level) {
        synchronized (LEASES) {
            Map<UUID, Lease> leases = LEASES.get(level);
            Lease lease = leases == null ? null : leases.get(musician.getUUID());
            return lease == null ? "none" : lease.activity() + "@" + lease.target()
                    + "/expiresTick=" + lease.expiresAt();
        }
    }

    static boolean isLockedToAnotherActivity(MusicianEntity musician, ServerLevel level, Activity activity) {
        synchronized (LEASES) {
            Map<UUID, Lease> leases = LEASES.get(level);
            if (leases == null) return false;
            prune(level, leases, level.getGameTime());
            Lease active = leases.get(musician.getUUID());
            return active != null && active.activity() != activity;
        }
    }

    static boolean isReachableGuitarTarget(MusicianEntity musician, ServerLevel level, BlockPos stand) {
        if (StageInstruments.isStageInstrument(level, stand)) return false;
        return hasReachableStandApproach(musician, level, stand);
    }

    static boolean isReachableSeatTarget(MusicianEntity musician, ServerLevel level, BlockPos seat,
            PracticeInstrument instrument, BlockPos station) {
        return hasReachableSeatApproach(musician, level, seat, station);
    }

    static boolean acquire(MusicianEntity musician, ServerLevel level, Activity activity, BlockPos target) {
        Candidate best = candidates(musician, level).stream().min(Comparator
                .comparingInt(Candidate::skill).reversed()
                .thenComparingDouble(Candidate::distanceSquared)
                .thenComparingInt(candidate -> candidate.activity().ordinal())
                .thenComparing(candidate -> candidate.target().asLong())).orElse(null);
        if (best == null || best.activity() != activity || !best.target().equals(target)) return false;
        synchronized (LEASES) {
            Map<UUID, Lease> leases = LEASES.computeIfAbsent(level, ignored -> new HashMap<>());
            long now = level.getGameTime();
            prune(level, leases, now);
            Lease previous = leases.get(musician.getUUID());
            if (previous != null && (previous.activity() != activity || !previous.target().equals(target))) return false;
            if (isReservedByAnother(leases, target, musician.getUUID())) return false;
            leases.put(musician.getUUID(), new Lease(activity, target.immutable(), now + LEASE_TTL_TICKS));
            LOGGER.info("Practice target leased musician={} activity={} target={} distanceSq={} skill={} untilTick={}",
                    musician.getUUID(), activity, target, musician.distanceToSqr(
                            target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D), best.skill(),
                    now + LEASE_TTL_TICKS);
            return true;
        }
    }

    static void refresh(MusicianEntity musician, ServerLevel level) {
        synchronized (LEASES) {
            Map<UUID, Lease> leases = LEASES.get(level);
            if (leases == null) return;
            prune(level, leases, level.getGameTime());
            Lease previous = leases.get(musician.getUUID());
            if (previous != null) leases.put(musician.getUUID(),
                    new Lease(previous.activity(), previous.target(), level.getGameTime() + LEASE_TTL_TICKS));
        }
    }

    static void release(MusicianEntity musician, ServerLevel level) {
        if (level == null) return;
        Lease released;
        synchronized (LEASES) {
            Map<UUID, Lease> leases = LEASES.get(level);
            if (leases == null) return;
            released = leases.remove(musician.getUUID());
            if (leases.isEmpty()) LEASES.remove(level);
        }
        if (released == null) return;
        if (released.activity() != Activity.GUITAR)
            MusicianInstrumentPractice.releaseClaim(level, released.target(), musician.getUUID());
        else GuitarStandBlock.releaseReservation(level, released.target(), musician.getUUID());
    }

    private static java.util.List<Candidate> candidates(MusicianEntity musician, ServerLevel level) {
        java.util.ArrayList<Candidate> result = new java.util.ArrayList<>(4);
        if (musician.isPassenger() || musician.isPerforming() || MusicianNeeds.sleepReturnRequested(musician))
            return result;
        if (MusicianPractice.canStart(musician)
                && !GuitarPracticeGoal.isSupportedGuitar(musician.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND))) {
            BlockPos stand = nearestStratStand(musician, level);
            if (stand != null) result.add(candidate(musician, Activity.GUITAR, stand, MusicalSkill.GUITAR));
        }
        if (MusicianInstrumentPractice.canStart(musician, PracticeInstrument.PIANO)) {
            BlockPos seat = nearestSeat(musician, level, PracticeInstrument.PIANO);
            if (seat != null) result.add(candidate(musician, Activity.PIANO, seat, MusicalSkill.PIANO));
        }
        if (MusicianInstrumentPractice.canStart(musician, PracticeInstrument.DRUMS)) {
            BlockPos seat = nearestSeat(musician, level, PracticeInstrument.DRUMS);
            if (seat != null) result.add(candidate(musician, Activity.DRUMS, seat, MusicalSkill.DRUMS));
        }
        if (MusicianInstrumentPractice.canStart(musician, PracticeInstrument.SINGING)) {
            var target = SingingPracticeGoal.nearestTarget(musician, level);
            if (target != null) result.add(candidate(musician, Activity.SINGING, target.position(), MusicalSkill.SINGING));
        }
        return result;
    }

    private static Candidate candidate(MusicianEntity musician, Activity activity, BlockPos target, MusicalSkill skillType) {
        double distance = musician.distanceToSqr(target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D);
        int skill = MusicianProfiles.skill(musician, skillType);
        return new Candidate(activity, target.immutable(), distance, skill);
    }

    private static BlockPos nearestStratStand(MusicianEntity musician, ServerLevel level) {
        BlockPos center = musician.blockPosition();
        int radius = MusicianPractice.STAND_SEARCH_RADIUS;
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int y = -4; y <= 4; y++) for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
            BlockPos pos = center.offset(x, y, z);
            if (!level.hasChunkAt(pos) || !musician.isWithinRestriction(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (!state.is(ModRegistry.GUITAR_STAND.get())
                    || state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.LOWER) continue;
            BlockPos lower = GuitarStandBlock.getCompleteStandBase(level, pos);
            if (lower == null || !(level.getBlockEntity(lower) instanceof InstrumentStorageBlockEntity storage)
                    || storage.hasInstrumentReservation() || isReserved(level, lower, musician.getUUID())
                    || !GuitarPracticeGoal.isSupportedGuitar(storage.instrument())) continue;
            if (!hasReachableStandApproach(musician, level, lower)) continue;
            double distance = musician.distanceToSqr(lower.getX() + 0.5D, lower.getY(), lower.getZ() + 0.5D);
            if (distance < bestDistance || (distance == bestDistance
                    && (best == null || lower.asLong() < best.asLong()))) {
                best = lower.immutable();
                bestDistance = distance;
            }
        }
        return best;
    }

    private static BlockPos nearestSeat(MusicianEntity musician, ServerLevel level, PracticeInstrument instrument) {
        ResourceLocation seatId = ResourceLocation.fromNamespaceAndPath("wapiticraft_tools",
                instrument == PracticeInstrument.PIANO ? "piano_seat" : "drum_seat");
        BlockPos center = musician.blockPosition();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-8, -3, -8), center.offset(8, 3, 8))) {
            if (!level.hasChunkAt(pos) || !seatId.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()))
                    || !musician.isWithinRestriction(pos) || InstrumentSeatRegistry.isOccupied(level, pos)
                    || !MusicianInstrumentPractice.isClaimAvailable(level, pos, musician.getUUID())
                    || isReserved(level, pos, musician.getUUID())) continue;
            BlockState state = level.getBlockState(pos);
            BlockPos station = pos.relative(state.getValue(BlockStateProperties.HORIZONTAL_FACING));
            if (instrument == PracticeInstrument.PIANO) {
                if (!level.hasChunkAt(station)) continue;
                BlockState piano = level.getBlockState(station);
                if (!piano.is(ModRegistry.PIANO.get())
                        || piano.getValue(fr.wapiticraft.tools.PianoBlock.HALF) != DoubleBlockHalf.LOWER
                        || piano.getValue(fr.wapiticraft.tools.PianoBlock.FACING)
                                != state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite()) continue;
            } else {
                station = findDrumStation(level, pos);
                if (station == null) continue;
            }
            if (!hasReachableSeatApproach(musician, level, pos, station)) continue;
            double distance = musician.distanceToSqr(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
            if (distance < bestDistance || (distance == bestDistance && (best == null || pos.asLong() < best.asLong()))) {
                best = pos.immutable();
                bestDistance = distance;
            }
        }
        return best;
    }

    private static boolean isReserved(ServerLevel level, BlockPos target, UUID owner) {
        synchronized (LEASES) {
            Map<UUID, Lease> leases = LEASES.get(level);
            if (leases == null) return false;
            prune(level, leases, level.getGameTime());
            return isReservedByAnother(leases, target, owner);
        }
    }

    private static boolean isReservedByAnother(Map<UUID, Lease> leases, BlockPos target, UUID owner) {
        return leases.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(owner)
                && entry.getValue().target().equals(target));
    }

    private static void prune(ServerLevel level, Map<UUID, Lease> leases, long now) {
        var iterator = leases.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Lease> entry = iterator.next();
            Lease expired = entry.getValue();
            if (expired.expiresAt() >= now) continue;
            iterator.remove();
            if (expired.activity() == Activity.PIANO || expired.activity() == Activity.DRUMS)
                MusicianInstrumentPractice.releaseClaim(level, expired.target(), entry.getKey());
            else GuitarStandBlock.releaseReservation(level, expired.target(), entry.getKey());
        }
    }

    private static BlockPos findDrumStation(ServerLevel level, BlockPos seat) {
        for (BlockPos pos : BlockPos.betweenClosed(seat.offset(-3, -2, -3), seat.offset(3, 1, 3))) {
            if (level.hasChunkAt(pos) && level.getBlockState(pos).is(ModRegistry.DRUM_MAT.get())
                    && !DrumMatBlock.getNearbyDrumIndices(level, pos).isEmpty()) return pos.immutable();
        }
        return null;
    }

    private static boolean hasReachableSeatApproach(MusicianEntity musician, ServerLevel level,
            BlockPos seat, BlockPos station) {
        return SeatedInstrumentPracticeGoal.findReachableSeatApproach(musician, level, seat, station) != null;
    }

    private static boolean hasReachableStandApproach(MusicianEntity musician, ServerLevel level, BlockPos stand) {
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (dx == 0 && dz == 0) continue;
            BlockPos approach = stand.offset(dx, 0, dz);
            if (!safeWalkingCell(musician, level, approach)) continue;
            // Freshly spawned NPCs are often still falling; defer pathability until grounded.
            if (!musician.onGround()) return true;
            Path path = musician.getNavigation().createPath(approach, 0);
            if (path == null || !path.canReach()) path = musician.getNavigation().createPath(approach, 1);
            if (path == null || !path.canReach() || path.getNodeCount() == 0) continue;
            BlockPos end = path.getNodePos(path.getNodeCount() - 1);
            if (safeWalkingCell(musician, level, end)
                    && end.distToCenterSqr(stand.getX() + 0.5D, stand.getY(), stand.getZ() + 0.5D) <= 9.0D)
                return true;
        }
        return false;
    }

    private static boolean safeWalkingCell(MusicianEntity musician, ServerLevel level, BlockPos feet) {
        return musician.isWithinRestriction(feet) && level.hasChunkAt(feet) && level.hasChunkAt(feet.above())
                && level.hasChunkAt(feet.below())
                && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
                && level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP);
    }

    private record Candidate(Activity activity, BlockPos target, double distanceSquared, int skill) {}
    private record Lease(Activity activity, BlockPos target, long expiresAt) {}
}
