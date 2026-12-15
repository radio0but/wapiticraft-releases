package fr.wapiticraft.tools;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.Map;

/** Keeps master sequencer engines alive for computer blocks captured by moving Create contraptions. */
@EventBusSubscriber(modid = WapiticraftTools.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class MobileMasterSequencerPlayback {
    private static final Map<StudioTarget, Session> ACTIVE = new HashMap<>();

    private MobileMasterSequencerPlayback() {}

    public static MasterSequencerPlayback.OperationResult start(ServerLevel level, StudioTarget target) {
        Session session = getOrLoad(level, target);
        if (session == null) return missing();
        return session.playback.start();
    }

    public static MasterSequencerPlayback.OperationResult stop(ServerLevel level, StudioTarget target) {
        Session session = ACTIVE.get(target);
        if (session == null) return new MasterSequencerPlayback.OperationResult(
            MasterSequencerPlayback.Status.STOPPED, "Le séquenceur était déjà arrêté.");
        if (session.level != level) return missing();
        return session.playback.stop();
    }

    public static MasterSequencerPlayback.OperationResult updateProject(ServerLevel level, StudioTarget target,
                                                                        MasterSequencerProject project) {
        Session session = getOrLoad(level, target);
        if (session == null) return missing();
        return session.playback.updateProject(project);
    }

    public static WapitiComputerBlockEntity computer(ServerLevel level, StudioTarget target) {
        Session session = ACTIVE.get(target);
        return session != null && session.level == level ? session.computer : null;
    }

    public static WapitiComputerBlockEntity loadComputer(ServerLevel level, StudioTarget target) {
        Session session = getOrLoad(level, target);
        return session == null ? null : session.computer;
    }

    /** Serializes the current, detached computer state back into the contraption block map. */
    public static boolean persist(ServerLevel level, StudioTarget target) {
        Session session = ACTIVE.get(target);
        if (session == null || session.level != level) return false;
        return StudioTargetAccess.resolveTargetEntity(level, target)
            .map(resolved -> resolved.updateBlockEntityTag(tag -> {
                CompoundTag saved = session.computer.saveWithFullMetadata(level.registryAccess());
                saved.getAllKeys().forEach(key -> tag.put(key, saved.get(key).copy()));
                return tag;
            })).orElse(false);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        long now = System.nanoTime();
        ACTIVE.entrySet().removeIf(entry -> {
            Session session = entry.getValue();
            if (session.level.getEntity(entry.getKey().contraptionId()) == null) {
                session.playback.stop();
                return true;
            }
            long elapsed = Math.max(0L, now - session.lastNanos);
            session.lastNanos = now;
            session.playback.tick(elapsed);
            return false;
        });
    }

    private static Session getOrLoad(ServerLevel level, StudioTarget target) {
        if (!target.isContraption()) return null;
        Session current = ACTIVE.get(target);
        if (current != null && current.level == level) return current;
        if (!(level.getEntity(target.contraptionId()) instanceof AbstractContraptionEntity entity)) return null;
        Contraption contraption = entity.getContraption();
        if (contraption == null) return null;
        StructureBlockInfo info = contraption.getBlocks().get(target.position());
        if (info == null || !info.state().is(ModRegistry.WAPITI_COMPUTER.get()) || info.nbt() == null) return null;
        BlockEntity loaded;
        try {
            loaded = BlockEntity.loadStatic(target.position(), info.state(), info.nbt().copy(), level.registryAccess());
        } catch (RuntimeException exception) {
            WapiticraftTools.LOGGER.warn("Could not load Wapiti Computer from moving contraption {} at {}: {}",
                target.contraptionId(), target.position(), exception.getMessage());
            return null;
        }
        if (!(loaded instanceof WapitiComputerBlockEntity computer)) return null;
        Session session = new Session(level, computer, new MasterSequencerPlayback(level, target, computer));
        ACTIVE.put(target, session);
        return session;
    }

    private static MasterSequencerPlayback.OperationResult missing() {
        return new MasterSequencerPlayback.OperationResult(MasterSequencerPlayback.Status.NO_CONTENT,
            "Ordinateur mobile introuvable ou non chargé.");
    }

    private static final class Session {
        private final ServerLevel level;
        private final WapitiComputerBlockEntity computer;
        private final MasterSequencerPlayback playback;
        private long lastNanos = System.nanoTime();
        private Session(ServerLevel level, WapitiComputerBlockEntity computer, MasterSequencerPlayback playback) {
            this.level = level;
            this.computer = computer;
            this.playback = playback;
        }
    }
}
