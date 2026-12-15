package fr.wapiticraft.tools;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.common.NeoForge;
import fr.wapiticraft.tools.api.DrumRollHitEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Prototype server clock for drum patterns carried by a Create contraption.
 * The mat and instrument positions are contraption-local; sound positions are transformed every hit.
 */
@EventBusSubscriber(modid = WapiticraftTools.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class MobileDrumPlayback {
    private static final long SERVER_TICK_NANOS = 50_000_000L;
    private static final Map<Key, Playback> PLAYING = new HashMap<>();
    private static final Map<Key, Map<BlockPos, Integer>> RESET_FRAMES = new HashMap<>();

    private MobileDrumPlayback() {}

    /** Starts or replaces playback for a mat inside a moving contraption. */
    public static boolean start(ServerLevel level, StudioTarget target, DrumRollDocument pattern, boolean loop) {
        if (!isMobileMat(target, pattern)) return false;
        AbstractContraptionEntity entity = find(level, target.contraptionId());
        if (entity == null || !containsMat(entity.getContraption(), target.position())) return false;
        Set<Integer> lanes = availableLanes(entity.getContraption(), target.position());
        if (pattern.hits().stream().noneMatch(hit -> lanes.contains(hit.drumIndex()))) return false;
        if (!writePattern(entity, target.position(), pattern)) return false;

        Key key = new Key(level.dimension().location().toString(), target.contraptionId(), target.position());
        PLAYING.put(key, new Playback(pattern, loop));
        playStep(level, entity, key.mat(), pattern, 0, lanes, DrumRollHitEvent.Source.DRUM_ROLL);
        return true;
    }

    /** Replaces a live pattern without resetting the current loop position. */
    public static void updatePattern(ServerLevel level, StudioTarget target, DrumRollDocument pattern, boolean loop) {
        if (!target.isContraption()) return;
        AbstractContraptionEntity entity = find(level, target.contraptionId());
        if (entity == null || !writePattern(entity, target.position(), pattern)) return;
        Key key = key(level, target);
        Playback playback = PLAYING.get(key);
        if (playback == null) return;
        playback.loop = loop;
        playback.replace(pattern);
    }

    /** Reads the drum pattern persisted in the mat's captured contraption block-entity NBT. */
    public static DrumRollDocument readPattern(ServerLevel level, StudioTarget target) {
        if (target == null || !target.isContraption()) return null;
        AbstractContraptionEntity entity = find(level, target.contraptionId());
        if (entity == null) return null;
        StructureBlockInfo info = entity.getContraption().getBlocks().get(target.position());
        if (info == null || !info.state().is(ModRegistry.DRUM_MAT.get()) || info.nbt() == null) return null;
        CompoundTag tag = info.nbt();
        try {
            int tempo = tag.contains("Tempo", Tag.TAG_INT) ? tag.getInt("Tempo") : 120;
            int bars = tag.contains("Bars", Tag.TAG_INT) ? tag.getInt("Bars") : 4;
            ListTag encoded = tag.getList("Hits", Tag.TAG_COMPOUND);
            java.util.ArrayList<DrumRollDocument.Hit> hits = new java.util.ArrayList<>(encoded.size());
            for (int i = 0; i < encoded.size(); i++) {
                CompoundTag hit = encoded.getCompound(i);
                hits.add(new DrumRollDocument.Hit(hit.getInt("Bar"), hit.getInt("Step"),
                    hit.getInt("Drum"), hit.getInt("Velocity")));
            }
            return new DrumRollDocument(tempo, bars, hits);
        } catch (IllegalArgumentException exception) {
            return DrumRollDocument.empty();
        }
    }

    public static boolean stop(ServerLevel level, StudioTarget target) {
        if (!target.isContraption()) return false;
        Key key = key(level, target);
        // Leave pending hit frames queued; the server tick clears them even after transport stops.
        return PLAYING.remove(key) != null;
    }

    public static boolean isPlaying(ServerLevel level, StudioTarget target) {
        return target.isContraption() && PLAYING.containsKey(key(level, target));
    }

    public static boolean isLooping(ServerLevel level, StudioTarget target) {
        Playback playback = target.isContraption() ? PLAYING.get(key(level, target)) : null;
        return playback != null && playback.loop;
    }

    public static long tickPosition(ServerLevel level, StudioTarget target) {
        Playback playback = target.isContraption() ? PLAYING.get(key(level, target)) : null;
        if (playback == null) return 0L;
        long nanosPerStep = 60_000_000_000L / playback.pattern.tempoBpm() / 4L;
        long ticksPerStep = PianoRollDocument.TICKS_PER_QUARTER / 4L;
        return playback.step * ticksPerStep + playback.elapsedNanos * ticksPerStep / nanosPerStep;
    }

    public static Set<Integer> availableDrums(ServerLevel level, StudioTarget target) {
        if (target == null || !target.isContraption()) return Set.of();
        AbstractContraptionEntity entity = find(level, target.contraptionId());
        return entity == null ? Set.of() : availableLanes(entity.getContraption(), target.position());
    }

    /** Plays one physical drum lane through a moving mat, for DAW-triggered drum events. */
    public static boolean triggerLane(ServerLevel level, StudioTarget target, int lane) {
        return triggerLane(level, target, lane, 100);
    }

    /** Velocity-aware variant used when the caller has a MIDI velocity. */
    public static boolean triggerLane(ServerLevel level, StudioTarget target, int lane, int velocity) {
        if (target == null || !target.isContraption() || lane < 0 || lane >= DrumRollDocument.DRUMS.size()) {
            return false;
        }
        AbstractContraptionEntity entity = find(level, target.contraptionId());
        if (entity == null || !containsMat(entity.getContraption(), target.position())) return false;
        Set<Integer> lanes = availableLanes(entity.getContraption(), target.position());
        if (!lanes.contains(lane)) return false;
        playLane(level, entity, target.position(), lane, Math.max(1, Math.min(127, velocity)),
            DrumRollHitEvent.Source.MASTER_SEQUENCER, -1, -1);
        return true;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        tick(level);
    }

    @SubscribeEvent
    public static void onContraptionLeave(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof AbstractContraptionEntity entity)
            || !(event.getLevel() instanceof ServerLevel level)) return;
        String dimension = level.dimension().location().toString();
        UUID id = entity.getUUID();
        for (Key key : new HashSet<>(PLAYING.keySet())) {
            if (!key.dimension().equals(dimension) || !key.contraptionId().equals(id)) continue;
            resetAnimations(entity, key);
            PLAYING.remove(key);
        }
        // Also clear any transient animation left after a prior stop.
        for (Key key : new HashSet<>(RESET_FRAMES.keySet())) {
            if (key.dimension().equals(dimension) && key.contraptionId().equals(id)) {
                resetAnimations(entity, key);
            }
        }
    }

    /** Explicit tick entry point for integration/tests that already own a server tick hook. */
    public static void tick(ServerLevel level) {
        String dimension = level.dimension().location().toString();
        Iterator<Map.Entry<Key, Playback>> iterator = PLAYING.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Key, Playback> entry = iterator.next();
            Key key = entry.getKey();
            if (!key.dimension().equals(dimension)) continue;

            AbstractContraptionEntity entity = find(level, key.contraptionId());
            if (entity == null || !containsMat(entity.getContraption(), key.mat())) {
                RESET_FRAMES.remove(key);
                iterator.remove();
                continue;
            }

            tickAnimations(entity, key);
            Playback playback = entry.getValue();
            playback.elapsedNanos += SERVER_TICK_NANOS;
            long stepNanos = 60_000_000_000L / playback.pattern.tempoBpm() / 4L;
            long stepCount = (long) playback.pattern.bars() * DrumRollDocument.STEPS_PER_BAR;
            while (playback.elapsedNanos >= stepNanos) {
                playback.elapsedNanos -= stepNanos;
                if (playback.step + 1 >= stepCount) {
                    if (!playback.loop) {
                        // Keep frames produced by hits earlier in this same catch-up tick.
                        // resetStaleAnimations() clears them on the next tick.
                        iterator.remove();
                        break;
                    }
                    playback.step = 0;
                } else {
                    playback.step++;
                }
                Set<Integer> lanes = availableLanes(entity.getContraption(), key.mat());
                playStep(level, entity, key.mat(), playback.pattern, playback.step, lanes,
                    DrumRollHitEvent.Source.DRUM_ROLL);
            }
        }
        resetStaleAnimations(level, dimension);
    }

    private static void playStep(ServerLevel level, AbstractContraptionEntity entity, BlockPos mat,
                                 DrumRollDocument pattern, long absoluteStep, Set<Integer> lanes,
                                 DrumRollHitEvent.Source source) {
        int bar = (int) (absoluteStep / DrumRollDocument.STEPS_PER_BAR);
        int step = (int) (absoluteStep % DrumRollDocument.STEPS_PER_BAR);
        for (DrumRollDocument.Hit hit : pattern.hits()) {
            if (hit.bar() != bar || hit.step() != step || !lanes.contains(hit.drumIndex())) continue;
            playLane(level, entity, mat, hit.drumIndex(), hit.velocity(), source, bar, step);
        }
    }

    private static void playLane(ServerLevel level, AbstractContraptionEntity entity, BlockPos mat, int lane,
                                 int velocity, DrumRollHitEvent.Source source, int bar, int step) {
        Vec3 soundPos = entity.toGlobalVector(Vec3.atCenterOf(mat), 1.0F).add(0, 1, 0);
        var sound = DrumSoundRouting.forMidiPitch(DrumRollDocument.DRUMS.get(lane).midiPitch());
        level.playSound(null, soundPos.x, soundPos.y, soundPos.z, sound, SoundSource.RECORDS,
            0.9F * velocity / 127.0F, 1.0F);
        animate(entity, mat, lane);
        BlockPos worldMat = BlockPos.containing(entity.toGlobalVector(Vec3.atCenterOf(mat), 1.0F));
        NeoForge.EVENT_BUS.post(new DrumRollHitEvent(level,
            StudioTarget.contraption(entity.getUUID(), mat), worldMat, bar, step, lane,
            DrumRollDocument.DRUMS.get(lane).midiPitch(), velocity, source));
    }

    private static void animate(AbstractContraptionEntity entity, BlockPos mat, int lane) {
        Contraption contraption = entity.getContraption();
        if (contraption == null) return;
        for (BlockPos tile : connectedMats(contraption, mat)) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos pos = tile.offset(dx, 1, dz);
                    StructureBlockInfo info = contraption.getBlocks().get(pos);
                    if (info == null) continue;
                    var state = info.state();
                    int frame = -1;
                    if (state.getBlock() instanceof DrumPieceBlock piece
                        && (piece.drumIndex() == lane || (piece == ModRegistry.DRUM_CLOSED_HIHAT.get() && lane == 5))) {
                        frame = state.getValue(DrumPieceBlock.HIT_FRAME);
                        int first = lane == 5 && piece == ModRegistry.DRUM_CLOSED_HIHAT.get() ? 3 : 1;
                        frame = frame == first ? first + 1 : first;
                        state = state.setValue(DrumPieceBlock.HIT_FRAME, frame);
                    } else if (state.getBlock() instanceof DrumStandBlock stand
                        && standLane(state.getValue(DrumStandBlock.INSTRUMENT)) == lane) {
                        frame = state.getValue(DrumStandBlock.HIT_FRAME);
                        frame = frame == 1 ? 2 : 1;
                        state = state.setValue(DrumStandBlock.HIT_FRAME, frame);
                    }
                    if (frame < 0) continue;
                    entity.setBlock(pos, new StructureBlockInfo(pos, state, info.nbt()));
                    // All instruments hit by one lane share a reset deadline; the per-block frame is restored below.
                    UUID entityId = entity.getUUID();
                    Key animationKey = new Key(entity.level().dimension().location().toString(), entityId, mat);
                    RESET_FRAMES.computeIfAbsent(animationKey, ignored -> new HashMap<>()).put(pos, frame);
                }
            }
        }
    }

    private static void tickAnimations(AbstractContraptionEntity entity, Key key) {
        Map<BlockPos, Integer> frames = RESET_FRAMES.get(key);
        if (frames == null) return;
        Iterator<Map.Entry<BlockPos, Integer>> it = frames.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, Integer> entry = it.next();
            StructureBlockInfo info = entity.getContraption().getBlocks().get(entry.getKey());
            if (info == null) { it.remove(); continue; }
            var state = info.state();
            if (state.getBlock() instanceof DrumPieceBlock && state.hasProperty(DrumPieceBlock.HIT_FRAME)) {
                entity.setBlock(entry.getKey(), new StructureBlockInfo(entry.getKey(),
                    state.setValue(DrumPieceBlock.HIT_FRAME, 0), info.nbt()));
            } else if (state.getBlock() instanceof DrumStandBlock && state.hasProperty(DrumStandBlock.HIT_FRAME)) {
                entity.setBlock(entry.getKey(), new StructureBlockInfo(entry.getKey(),
                    state.setValue(DrumStandBlock.HIT_FRAME, 0), info.nbt()));
            }
            it.remove();
        }
        if (frames.isEmpty()) RESET_FRAMES.remove(key);
    }

    private static void resetAnimations(AbstractContraptionEntity entity, Key key) {
        Map<BlockPos, Integer> frames = RESET_FRAMES.remove(key);
        if (frames == null || entity.getContraption() == null) return;
        for (BlockPos pos : frames.keySet()) {
            StructureBlockInfo info = entity.getContraption().getBlocks().get(pos);
            if (info == null) continue;
            var state = info.state();
            if (state.getBlock() instanceof DrumPieceBlock && state.hasProperty(DrumPieceBlock.HIT_FRAME)) {
                state = state.setValue(DrumPieceBlock.HIT_FRAME, 0);
            } else if (state.getBlock() instanceof DrumStandBlock && state.hasProperty(DrumStandBlock.HIT_FRAME)) {
                state = state.setValue(DrumStandBlock.HIT_FRAME, 0);
            } else continue;
            entity.setBlock(pos, new StructureBlockInfo(pos, state, info.nbt()));
        }
    }

    private static void resetStaleAnimations(ServerLevel level, String dimension) {
        // A playback may be stopped while a struck frame is still visible; reset it on the next server tick.
        Iterator<Map.Entry<Key, Map<BlockPos, Integer>>> iterator = RESET_FRAMES.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Key, Map<BlockPos, Integer>> entry = iterator.next();
            Key key = entry.getKey();
            if (!key.dimension().equals(dimension) || PLAYING.containsKey(key)) continue;
            AbstractContraptionEntity entity = find(level, key.contraptionId());
            if (entity != null) tickAnimations(entity, key);
            else iterator.remove();
        }
    }

    private static Set<Integer> availableLanes(Contraption contraption, BlockPos start) {
        Set<Integer> lanes = new HashSet<>();
        for (BlockPos tile : connectedMats(contraption, start)) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    StructureBlockInfo info = contraption.getBlocks().get(tile.offset(dx, 1, dz));
                    if (info == null) continue;
                    if (info.state().getBlock() instanceof DrumPieceBlock piece && piece.drumIndex() >= 0) {
                        lanes.add(piece.drumIndex());
                        // The physical hi-hat exposes one instrument with two sequencer lanes.
                        if (piece == ModRegistry.DRUM_CLOSED_HIHAT.get()) lanes.add(5);
                    } else if (info.state().getBlock() instanceof DrumStandBlock stand) {
                        int lane = standLane(info.state().getValue(DrumStandBlock.INSTRUMENT));
                        if (lane >= 0) lanes.add(lane);
                    }
                }
            }
        }
        return Set.copyOf(lanes);
    }

    private static Set<BlockPos> connectedMats(Contraption contraption, BlockPos start) {
        Set<BlockPos> visited = new HashSet<>();
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        queue.add(start);
        while (!queue.isEmpty() && visited.size() < 256) {
            BlockPos current = queue.removeFirst();
            if (!visited.add(current)) continue;
            StructureBlockInfo info = contraption.getBlocks().get(current);
            if (info == null || !info.state().is(ModRegistry.DRUM_MAT.get())) continue;
            for (net.minecraft.core.Direction direction : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                BlockPos neighbor = current.relative(direction);
                if (!visited.contains(neighbor)) queue.addLast(neighbor);
            }
        }
        return visited;
    }

    private static boolean containsMat(Contraption contraption, BlockPos pos) {
        if (contraption == null) return false;
        StructureBlockInfo info = contraption.getBlocks().get(pos);
        return info != null && info.state().is(ModRegistry.DRUM_MAT.get());
    }

    private static boolean writePattern(AbstractContraptionEntity entity, BlockPos matPos,
                                        DrumRollDocument pattern) {
        if (pattern == null || entity.getContraption() == null) return false;
        StructureBlockInfo info = entity.getContraption().getBlocks().get(matPos);
        if (info == null || !info.state().is(ModRegistry.DRUM_MAT.get()) || info.nbt() == null) return false;
        CompoundTag tag = info.nbt().copy();
        tag.putInt("Tempo", pattern.tempoBpm());
        tag.putInt("Bars", pattern.bars());
        ListTag hits = new ListTag();
        for (DrumRollDocument.Hit hit : pattern.hits()) {
            CompoundTag encoded = new CompoundTag();
            encoded.putInt("Bar", hit.bar());
            encoded.putInt("Step", hit.step());
            encoded.putInt("Drum", hit.drumIndex());
            encoded.putInt("Velocity", hit.velocity());
            hits.add(encoded);
        }
        tag.put("Hits", hits);
        entity.setBlock(matPos, new StructureBlockInfo(info.pos(), info.state(), tag));
        return true;
    }

    private static int standLane(DrumStandBlock.Instrument instrument) {
        return switch (instrument) {
            case SNARE -> 1;
            case LOW_TOM -> 4;
            case MID_TOM -> 6;
            case HIGH_TOM -> 8;
            case EMPTY -> -1;
        };
    }

    private static boolean isMobileMat(StudioTarget target, DrumRollDocument pattern) {
        return target != null && target.isContraption() && pattern != null;
    }

    private static Key key(ServerLevel level, StudioTarget target) {
        return new Key(level.dimension().location().toString(), target.contraptionId(), target.position());
    }

    private static AbstractContraptionEntity find(ServerLevel level, UUID id) {
        if (id == null) return null;
        var entity = level.getEntity(id);
        return entity instanceof AbstractContraptionEntity contraptionEntity ? contraptionEntity : null;
    }

    private record Key(String dimension, UUID contraptionId, BlockPos mat) {
        private Key {
            mat = mat.immutable();
        }
    }

    private static final class Playback {
        private DrumRollDocument pattern;
        private boolean loop;
        private long step;
        private long elapsedNanos;

        private Playback(DrumRollDocument pattern, boolean loop) {
            this.pattern = pattern;
            this.loop = loop;
        }

        private void replace(DrumRollDocument updated) {
            long oldLength = (long) pattern.bars() * DrumRollDocument.STEPS_PER_BAR;
            double progress = oldLength == 0 ? 0 : step / (double) oldLength;
            pattern = updated;
            long newLength = (long) updated.bars() * DrumRollDocument.STEPS_PER_BAR;
            step = Math.min(newLength - 1, (long) (progress * newLength));
            elapsedNanos = 0;
        }
    }
}
