package fr.wapiticraft.musicians;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;

/** Persistent XP/fatigue progression and transient seat claims for piano/drum practice. */
final class MusicianInstrumentPractice {
    static final int XP_INTERVAL_TICKS = 200;
    static final int XP_PER_SKILL_POINT = 20;
    private static final int SEAT_CLAIM_TTL_TICKS = 40;
    private static final String DATA_KEY = "WapiticraftInstrumentPractice";
    private static final Map<ServerLevel, Map<BlockPos, SeatClaim>> SEAT_CLAIMS = new WeakHashMap<>();

    private MusicianInstrumentPractice() {}

    private static CompoundTag data(MusicianEntity musician) {
        CompoundTag root = musician.getPersistentData();
        if (!root.contains(DATA_KEY, Tag.TAG_COMPOUND)) root.put(DATA_KEY, new CompoundTag());
        return root.getCompound(DATA_KEY);
    }

    static long xp(MusicianEntity musician, PracticeInstrument instrument) {
        return Math.max(0L, Math.min(MusicianPractice.MAX_GUITAR_XP,
                data(musician).getLong(instrument.xpKey())));
    }

    static long practiceTicks(MusicianEntity musician, PracticeInstrument instrument) {
        return Math.max(0L, Math.min(XP_INTERVAL_TICKS,
                data(musician).getLong(instrument.practiceTicksKey())));
    }

    static boolean canStart(MusicianEntity musician, PracticeInstrument instrument) {
        if (!(musician.level() instanceof ServerLevel level) || !MusicianPractice.hasDailyPracticeBudget(musician, level)) return false;
        if (!musician.isRecruited() || musician.isSleeping() || musician.isPassenger()
                || musician.isGuitarPracticing() || musician.isPerforming()
                || MusicianNeeds.sleepReturnRequested(musician)
                || MusicianPractice.fatigue(musician) > MusicianPractice.PRACTICE_RESUME_FATIGUE
                || MusicianProfiles.skill(musician, instrument.skill()) >= 100) return false;
        CompoundTag needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
        int food = needs.contains("Food") ? needs.getInt("Food") : 20;
        int rest = needs.contains("Rest") ? needs.getInt("Rest") : 20;
        return food >= MusicianPractice.MIN_START_FOOD && rest >= MusicianPractice.MIN_START_REST;
    }

    static boolean canContinue(MusicianEntity musician, PracticeInstrument instrument) {
        if (!(musician.level() instanceof ServerLevel level) || !MusicianPractice.hasDailyPracticeBudget(musician, level)) return false;
        if (!musician.isRecruited() || musician.isSleeping() || !musician.isPerforming()
                || MusicianNeeds.sleepReturnRequested(musician)
                || !instrument.renderId().equals(musician.performanceInstrument())
                || MusicianPractice.fatigue(musician) >= MusicianPractice.PRACTICE_STOP_FATIGUE
                || MusicianProfiles.skill(musician, instrument.skill()) >= 100) return false;
        CompoundTag needs = musician.getPersistentData().getCompound("WapiticraftNeeds");
        int food = needs.contains("Food") ? needs.getInt("Food") : 20;
        int rest = needs.contains("Rest") ? needs.getInt("Rest") : 20;
        return food > MusicianPractice.MIN_CONTINUE_FOOD && rest > MusicianPractice.MIN_CONTINUE_REST;
    }

    /** Advances progression by loaded session ticks; note count never grants XP directly. */
    static boolean recordPracticeTick(MusicianEntity musician, PracticeInstrument instrument) {
        if (!canContinue(musician, instrument)) return false;
        return recordPracticeProgressTick(musician, instrument);
    }

    private static boolean recordPracticeProgressTick(MusicianEntity musician, PracticeInstrument instrument) {
        CompoundTag practice = data(musician);
        long ticks = practiceTicks(musician, instrument) + 1L;
        if (ticks < XP_INTERVAL_TICKS) {
            practice.putLong(instrument.practiceTicksKey(), ticks);
            return false;
        }
        practice.putLong(instrument.practiceTicksKey(), 0L);
        long previousXp = xp(musician, instrument);
        if (previousXp >= MusicianPractice.MAX_GUITAR_XP) return false;
        long nextXp = Math.min(MusicianPractice.MAX_GUITAR_XP, previousXp + 1L);
        practice.putLong(instrument.xpKey(), nextXp);
        MusicianPractice.addFatigue(musician, MusicianPractice.FATIGUE_PER_XP);
        if (previousXp / XP_PER_SKILL_POINT < nextXp / XP_PER_SKILL_POINT) {
            int current = MusicianProfiles.skill(musician, instrument.skill());
            MusicianProfiles.setSkill(musician, instrument.skill(), current + 1);
        }
        return true;
    }

    /** Production entry point shared by piano/drum goals; a duplicate same-tick call grants no time or XP. */
    static boolean recordActivePracticeTick(MusicianEntity musician, PracticeInstrument instrument, ServerLevel level) {
        if (!canContinue(musician, instrument)
                || !MusicianPractice.consumeDailyPracticeTick(musician, level)) return false;
        return recordPracticeProgressTick(musician, instrument);
    }

    static boolean tryClaim(ServerLevel level, BlockPos seat, UUID musician) {
        synchronized (SEAT_CLAIMS) {
            Map<BlockPos, SeatClaim> claims = SEAT_CLAIMS.computeIfAbsent(level, ignored -> new HashMap<>());
            long now = level.getGameTime();
            claims.entrySet().removeIf(entry -> entry.getValue().expiresAt() < now);
            BlockPos key = seat.immutable();
            SeatClaim previous = claims.get(key);
            if (previous != null && !previous.owner().equals(musician)) return false;
            claims.put(key, new SeatClaim(musician, now + SEAT_CLAIM_TTL_TICKS));
            return true;
        }
    }

    static boolean isClaimAvailable(ServerLevel level, BlockPos seat, UUID musician) {
        synchronized (SEAT_CLAIMS) {
            Map<BlockPos, SeatClaim> claims = SEAT_CLAIMS.computeIfAbsent(level, ignored -> new HashMap<>());
            long now = level.getGameTime();
            claims.entrySet().removeIf(entry -> entry.getValue().expiresAt() < now);
            SeatClaim existing = claims.get(seat);
            return existing == null || existing.owner().equals(musician);
        }
    }

    static void refreshClaim(ServerLevel level, BlockPos seat, UUID musician) {
        tryClaim(level, seat, musician);
    }

    static void releaseClaim(ServerLevel level, BlockPos seat, UUID musician) {
        synchronized (SEAT_CLAIMS) {
            Map<BlockPos, SeatClaim> claims = SEAT_CLAIMS.get(level);
            if (claims == null) return;
            SeatClaim claim = claims.get(seat);
            if (claim != null && claim.owner().equals(musician)) claims.remove(seat);
            if (claims.isEmpty()) SEAT_CLAIMS.remove(level);
        }
    }

    /** Ends a seated routine before the needs system starts the NPC's assigned bedtime. */
    static void releaseForSleep(ServerLevel level, MusicianEntity musician) {
        if (!musician.isInstrumentPracticePassenger() || musician.holdsShowSeat()) return;
        BlockPos seat = musician.activePracticeSeat();
        musician.endInstrumentPractice();
        if (musician.isPassenger()) musician.stopRiding();
        if (seat != null) releaseClaim(level, seat, musician.getUUID());
        if (seat == null) return;

        // Create's seat dismount point is centered on the seat block. Move the
        // musician to an adjacent standing cell so its body is not left inside
        // the seat collision and vanilla pathfinding can route it to bed.
        musician.getNavigation().stop();
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos exit = seat.relative(direction);
            if (!level.hasChunkAt(exit) || !level.hasChunkAt(exit.above()) || !level.hasChunkAt(exit.below())) continue;
            if (!level.getBlockState(exit).getCollisionShape(level, exit).isEmpty()
                    || !level.getBlockState(exit.above()).getCollisionShape(level, exit.above()).isEmpty()
                    || !level.getBlockState(exit.below()).isFaceSturdy(level, exit.below(), Direction.UP)) continue;
            // Create seat passengers are positioned at the seat's raised
            // riding height. Preserve X/Z selection but snap feet to the
            // walkable cell's floor level; carrying the passenger Y offset
            // leaves vanilla land navigation starting between path nodes.
            musician.moveTo(exit.getX() + 0.5D, exit.getY(), exit.getZ() + 0.5D,
                    musician.getYRot(), musician.getXRot());
            musician.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            break;
        }
    }

    private record SeatClaim(UUID owner, long expiresAt) {}
}
