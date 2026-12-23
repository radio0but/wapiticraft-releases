package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.MusicianEntity;
import com.mojang.logging.LogUtils;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import net.minecraft.resources.ResourceLocation;

/** Player-skin model that guarantees the vanilla seated leg pose for active instrument practice. */
final class MusicianSeatedModel extends PlayerModel<MusicianEntity> {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long SAMPLE_WINDOW_NANOS = 2_000_000_000L;
    private static final long SAMPLE_INTERVAL_NANOS = 250_000_000L;
    private static final Map<UUID, RenderTrace> RENDER_TRACES = new ConcurrentHashMap<>();
    private static final ResourceLocation DRUMS = ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drum_mat");
    private static final ResourceLocation PIANO = ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "piano");
    private static final ResourceLocation VOCALS = ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "microphone");
    private final boolean slimModel;

    MusicianSeatedModel(ModelPart root, boolean slim) {
        super(root, slim);
        slimModel = slim;
    }

    @Override
    public void setupAnim(MusicianEntity musician, float limbSwing, float limbSwingAmount,
                          float ageInTicks, float netHeadYaw, float headPitch) {
        var mountedInstrument = SeatPoseCalibration.mountedInstrument(musician);
        boolean practiceSeat = SeatPoseCalibration.mountedCreateSeat(musician);
        boolean wasRiding = riding;
        if (practiceSeat) riding = true;
        try {
            super.setupAnim(musician, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
        } finally {
            riding = wasRiding;
        }
        ResourceLocation instrument = mountedInstrument != null ? mountedInstrument.id() : musician.performanceInstrument();
        boolean supportedInstrument = DRUMS.equals(instrument) || PIANO.equals(instrument);
        if (practiceSeat) {
            // Ignore the standing look controller while our body is aligned with the instrument.
            head.yRot = 0.0F;
            head.xRot = PIANO.equals(instrument) ? 0.22F : 0.14F;
            hat.copyFrom(head);
            // The vanilla riding pose is near-horizontal, like a passenger with dangling feet.
            // Bring the musician's feet down toward the floor without changing the real seat.
            rightLeg.xRot = leftLeg.xRot = PIANO.equals(instrument) ? -1.30F : -1.36F;
            rightLeg.yRot = 0.15F;
            leftLeg.yRot = -0.15F;
            rightLeg.zRot = leftLeg.zRot = 0.0F;
            rightPants.copyFrom(rightLeg);
            leftPants.copyFrom(leftLeg);
        }
        if (!practiceSeat && ToolkitGuitarHoldingLayer.hasToolkitPerformance(musician)) {
            // Standalone animation for the Toolkit guitar. Addon guitars keep their own calibrated rigs.
            boolean mirrored=musician.getMainArm()==net.minecraft.world.entity.HumanoidArm.LEFT;
            ModelPart strum=mirrored?leftArm:rightArm;
            ModelPart fret=mirrored?rightArm:leftArm;
            float hand=mirrored?-1.0F:1.0F;
            float activity=net.minecraft.util.Mth.clamp(musician.guitarPracticeActivity(),0.0F,1.0F);
            float phase=ageInTicks*(0.55F+0.29F*activity);
            strum.xRot=-.68F+net.minecraft.util.Mth.sin(phase)*(.09F+.13F*activity);
            strum.yRot=-.16F*hand;
            strum.zRot=-.14F*hand;
            fret.xRot=-1.02F;
            fret.yRot=(-.09F+.12F*net.minecraft.util.Mth.sin(phase*.25F))*hand;
            fret.zRot=.04F*hand;
            head.xRot=.16F;
            leftSleeve.copyFrom(leftArm);rightSleeve.copyFrom(rightArm);hat.copyFrom(head);
        }
        if (VOCALS.equals(instrument) && musician.isPerforming() && hasAdjacentStageMicrophone(musician)) {
            // The shoulders stay square and cover the left/right sides of the fixed mic capsule.
            // A slight breath, not a jump, keeps the silhouette alive without losing the grip.
            float breath = net.minecraft.util.Mth.sin(ageInTicks * 0.22F) * 0.024F;
            leftArm.xRot = -1.60F + breath;
            rightArm.xRot = -1.47F - breath;
            leftArm.yRot = 0.33F;
            rightArm.yRot = -0.33F;
            leftArm.zRot = rightArm.zRot = 0.0F;
            head.yRot = 0.0F;
            head.xRot = 0.07F + breath;
            leftSleeve.copyFrom(leftArm);
            rightSleeve.copyFrom(rightArm);
            hat.copyFrom(head);
        }
        if (supportedInstrument) traceRenderState(musician, practiceSeat, wasRiding, instrument, ageInTicks);
    }

    private static boolean hasAdjacentStageMicrophone(MusicianEntity musician) {
        var pos = musician.blockPosition();
        var level = musician.level();
        if (!level.getBlockState(pos).is(fr.wapiticraft.musicians.MusicianRegistry.STAGE_POSITION_MAT.get())) return false;
        for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            if (level.getBlockState(pos.relative(side)).is(fr.wapiticraft.tools.ModRegistry.MICROPHONE.get())) return true;
        }
        return false;
    }

    /** Logs only state changes and four bounded samples after each change; no per-frame spam. */
    private void traceRenderState(MusicianEntity musician, boolean practiceSeat, boolean ridingBefore,
                                  ResourceLocation instrument, float ageInTicks) {
        long now = System.nanoTime();
        UUID id = musician.getUUID();
        var vehicle = musician.getVehicle();
        String vehicleId = vehicle == null ? "none" : vehicle.getUUID().toString();
        String vehicleClass = vehicle == null ? "none" : vehicle.getClass().getName();
        var vehiclePos = vehicle == null ? null : vehicle.blockPosition();
        boolean confirmed = musician.isPracticeSeatConfirmedForRender();
        boolean performing = musician.isPerforming();
        boolean passenger = musician.isPassenger();
        RenderTrace next = new RenderTrace(confirmed, performing, passenger, vehicleId, vehicleClass,
                String.valueOf(vehiclePos), practiceSeat, musician.getY(), now, now + SAMPLE_WINDOW_NANOS, 0L);
        RenderTrace previous = RENDER_TRACES.get(id);
        boolean changed = previous == null || !previous.sameState(next);
        if (changed) {
            RENDER_TRACES.put(id, next);
            LOGGER.info("Musician seated-render transition: uuid={}, instrument={}, confirmed={}, performing={}, passenger={}, vehicle={}, vehicleClass={}, vehiclePos={}, practiceSeat={}, y={}, renderModel={}, ridingBefore={}, ridingApplied={}",
                    id, instrument, confirmed, performing, passenger, vehicleId, vehicleClass, vehiclePos,
                    practiceSeat, musician.getY(), slimModel ? "slim" : "classic", ridingBefore,
                    ridingBefore || practiceSeat);
        } else {
            if (now >= previous.sampleUntilNanos()
                    || now - previous.lastSampleNanos() < SAMPLE_INTERVAL_NANOS) return;
            next = new RenderTrace(confirmed, performing, passenger, vehicleId, vehicleClass,
                    String.valueOf(vehiclePos), practiceSeat, musician.getY(), previous.changedAtNanos(),
                    previous.sampleUntilNanos(), now);
            RENDER_TRACES.put(id, next);
            LOGGER.info("Musician seated-render sample: uuid={}, instrument={}, confirmed={}, performing={}, passenger={}, vehicle={}, vehicleClass={}, vehiclePos={}, practiceSeat={}, y={}, deltaY={}, velocityY={}, modelRidingBefore={}, ridingApplied={}, ageInTicks={}, legsRight=({},{},{}), legsLeft=({},{},{})",
                    id, instrument, confirmed, performing, passenger, vehicleId, vehicleClass, vehiclePos,
                    practiceSeat, musician.getY(), musician.getY() - previous.y(),
                    musician.getDeltaMovement().y, ridingBefore, ridingBefore || practiceSeat, ageInTicks,
                    rightLeg.xRot, rightLeg.yRot, rightLeg.zRot,
                    leftLeg.xRot, leftLeg.yRot, leftLeg.zRot);
        }
        if ((id.hashCode() & 63) == 0 || RENDER_TRACES.size() > 256) {
            RENDER_TRACES.entrySet().removeIf(entry -> now - entry.getValue().changedAtNanos() > 60_000_000_000L);
        }
    }

    private record RenderTrace(boolean confirmed, boolean performing, boolean passenger,
                               String vehicleId, String vehicleClass, String vehiclePos,
                               boolean practiceSeat, double y, long changedAtNanos,
                               long sampleUntilNanos, long lastSampleNanos) {
        boolean sameState(RenderTrace other) {
            return confirmed == other.confirmed && performing == other.performing
                    && passenger == other.passenger && vehicleId.equals(other.vehicleId)
                    && vehicleClass.equals(other.vehicleClass) && vehiclePos.equals(other.vehiclePos)
                    && practiceSeat == other.practiceSeat;
        }
    }
}
