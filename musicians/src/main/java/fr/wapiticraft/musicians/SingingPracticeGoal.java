package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.ModRegistry;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

final class SingingPracticeGoal extends Goal {
    private final MusicianEntity musician;
    private BlockPos microphone;
    private BlockPos position;
    private long nextScan;
    private long nextPath;
    private boolean singing;

    SingingPracticeGoal(MusicianEntity musician) {
        this.musician = musician;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    @Override
    public boolean canUse() {
        if (!(musician.level() instanceof ServerLevel level) || level.getGameTime() < nextScan
                || !MusicianInstrumentPractice.canStart(musician, PracticeInstrument.SINGING)) return false;
        nextScan = level.getGameTime() + 60;
        Target target = nearestTarget(musician, level);
        if (target == null || !PracticeTargetArbiter.acquire(musician, level,
                PracticeTargetArbiter.Activity.SINGING, target.position())) return false;
        if (!MusicianInstrumentPractice.tryClaim(level, target.position(), musician.getUUID())) {
            PracticeTargetArbiter.release(musician, level);
            return false;
        }
        position = target.position();
        microphone = target.microphone();
        return true;
    }

    record Target(BlockPos position, BlockPos microphone) {}

    static Target nearestTarget(MusicianEntity musician, ServerLevel level) {
        Target target = null;
        double best = Double.POSITIVE_INFINITY;
        BlockPos origin = musician.blockPosition();
        for (BlockPos candidate : BlockPos.betweenClosed(origin.offset(-7, -2, -7), origin.offset(7, 2, 7))) {
            if (!level.hasChunkAt(candidate) || !level.getBlockState(candidate).is(ModRegistry.MICROPHONE.get())
                    || StageInstruments.isStageInstrument(level, candidate)) continue;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos stand = candidate.relative(direction);
                double distance = musician.distanceToSqr(Vec3.atBottomCenterOf(stand));
                if (distance >= best || !level.hasChunkAt(stand) || !musician.isWithinRestriction(stand)
                        || !level.getBlockState(stand).getCollisionShape(level, stand).isEmpty()
                        || !level.getBlockState(stand.above()).getCollisionShape(level, stand.above()).isEmpty()
                        || !MusicianInstrumentPractice.isClaimAvailable(level, stand, musician.getUUID())
                        || !level.getBlockState(stand.below()).isFaceSturdy(level, stand.below(), Direction.UP)) continue;
                var path = musician.getNavigation().createPath(stand, 0);
                if (path == null || !path.canReach()) continue;
                best = distance;
                target = new Target(stand.immutable(), candidate.immutable());
            }
        }
        return target;
    }

    @Override public boolean canContinueToUse() {
        return musician.level() instanceof ServerLevel level && level.hasChunkAt(microphone)
                && level.getBlockState(microphone).is(ModRegistry.MICROPHONE.get())
                && !StageInstruments.isStageInstrument(level, microphone)
                && (singing ? MusicianInstrumentPractice.canContinue(musician, PracticeInstrument.SINGING)
                        : MusicianInstrumentPractice.canStart(musician, PracticeInstrument.SINGING))
                && MusicianInstrumentPractice.tryClaim(level, position, musician.getUUID());
    }

    @Override public void start() { if(position!=null&&musician.level() instanceof ServerLevel level)ShowTravelGoal.leaveOrdinarySeat(musician,level,position); nextPath = 0; }

    @Override public void tick() {
        if (!(musician.level() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        PracticeTargetArbiter.refresh(musician, level);
        if (musician.distanceToSqr(Vec3.atBottomCenterOf(position)) > 0.55 && !singing) {
            if (now >= nextPath) {
                nextPath = now + 20;
                musician.getNavigation().moveTo(position.getX() + .5, position.getY(), position.getZ() + .5, 1.0);
            }
            return;
        }
        musician.getNavigation().stop();
        musician.setSingingPerformance(true);
        singing = true;
        animate(musician, microphone, now);
        MusicianInstrumentPractice.recordActivePracticeTick(musician, PracticeInstrument.SINGING, level);
    }

    static void animate(MusicianEntity musician, BlockPos microphone, long tick) {
        Vec3 center = Vec3.atCenterOf(microphone);
        double dx = center.x - musician.getX();
        double dz = center.z - musician.getZ();
        if (dx * dx + dz * dz > 0.001) {
            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
            musician.setYRot(yaw);
            musician.setYBodyRot(yaw);
        }
        musician.getLookControl().setLookAt(center);
        if (musician.onGround() && tick % 24 == 0) musician.getJumpControl().jump();
    }

    /** A stage microphone is fixed. Close the gap within the assigned mat instead of hopping. */
    static void animateOnStage(MusicianEntity musician, BlockPos mat, BlockPos microphone) {
        Vec3 voice = Vec3.atLowerCornerWithOffset(microphone, 0.5, 1.53, 0.5);
        if (mat.getY() == microphone.getY() && mat.distManhattan(microphone) == 1 && musician.onGround()) {
            Vec3 mark = Vec3.atBottomCenterOf(mat);
            double ax = mark.x + (voice.x - mark.x) * 0.34 - musician.getX();
            double az = mark.z + (voice.z - mark.z) * 0.34 - musician.getZ();
            double length = Math.sqrt(ax * ax + az * az);
            if (length > 0.01) {
                double step = Math.min(0.08, length) / length;
                musician.move(MoverType.SELF, new Vec3(ax * step, 0.0, az * step));
            }
        }
        double dx = voice.x - musician.getX();
        double dz = voice.z - musician.getZ();
        if (dx * dx + dz * dz > 0.001) {
            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
            musician.setYRot(yaw);
            musician.setYBodyRot(yaw);
            musician.setYHeadRot(yaw);
        }
        musician.getLookControl().setLookAt(voice);
    }

    @Override public void stop() {
        if (musician.level() instanceof ServerLevel level && position != null) {
            PracticeTargetArbiter.release(musician, level);
        }
        musician.getNavigation().stop();
        if (singing) musician.setSingingPerformance(false);
        singing = false;
        position = null;
        microphone = null;
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }
}
