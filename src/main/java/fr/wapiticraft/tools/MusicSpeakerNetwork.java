package fr.wapiticraft.tools;

import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import fr.wapiticraft.tools.api.GuitarInstruments;

import javax.sound.midi.MidiSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Validates client uploads and keeps playback authoritative on the server. */
public final class MusicSpeakerNetwork {
    private static final Set<UUID> GUITAR_AUDIO_STATUS_SENT = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> GUITAR_AUDIO_ACCEPTED = ConcurrentHashMap.newKeySet();
    private static final java.util.Map<UUID, StudioTarget> MICROPHONE_STREAMS = new ConcurrentHashMap<>();

    private MusicSpeakerNetwork() {}

    public static void register(IEventBus modBus) {
        modBus.addListener(MusicSpeakerNetwork::registerPayloads);
        GuitaristAnimation.register(modBus);
        DrumPlayerAnimation.register();
        PianoPlayerAnimation.register();
        NeoForge.EVENT_BUS.addListener(MasterSequencerAudioUploadService::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(MasterSequencerAudioUploadService::onServerTick);
        NeoForge.EVENT_BUS.addListener(MasterSequencerAudioUploadService::onServerStopped);
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
            .playToServer(MusicSpeakerPayload.TYPE, MusicSpeakerPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> handle(context.player(), payload)))
            .playToServer(DrumMatControlPayload.TYPE, DrumMatControlPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> handleDrumMat(context.player(), payload)))
            .playToServer(DrumMatOpenRequestPayload.TYPE, DrumMatOpenRequestPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> handleDrumMatOpen(context.player(), payload)))
            .playToServer(MasterSequencerSavePayload.TYPE, MasterSequencerSavePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> handleMasterSequencerSave(context.player(), payload)))
            .playToServer(MasterSequencerTransportPayload.TYPE, MasterSequencerTransportPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> handleMasterSequencerTransport(context.player(), payload)))
            .playToServer(MasterSequencerLoadPayload.TYPE, MasterSequencerLoadPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> handleMasterSequencerLoad(context.player(), payload)))
            .playToServer(MasterSequencerMidiAssetPayload.TYPE, MasterSequencerMidiAssetPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> handleMasterMidiAsset(context.player(), payload)))
            .playToServer(MasterSequencerAudioChunkPayload.TYPE, MasterSequencerAudioChunkPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        MasterSequencerAudioUploadService.handle(player, payload);
                    }
                }))
            .playToServer(MasterSequencerAudioAbortPayload.TYPE, MasterSequencerAudioAbortPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        MasterSequencerAudioUploadService.abort(player, payload);
                    }
                }))
            .playToServer(GuitarAudioPayload.TYPE, GuitarAudioPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> handleGuitarAudio(context.player(), payload)))
            .playToServer(MicrophoneStreamControlPayload.TYPE, MicrophoneStreamControlPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> handleMicrophoneStream(context.player(), payload)))
            .playToServer(MicrophoneAccessRequestPayload.TYPE, MicrophoneAccessRequestPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> handleMicrophoneAccess(context.player(), payload)))
            .playToClient(MicrophoneAccessResultPayload.TYPE, MicrophoneAccessResultPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (net.neoforged.fml.loading.FMLEnvironment.dist
                        == net.neoforged.api.distmarker.Dist.CLIENT) ClientSoundKit.receiveMicrophoneAccess(payload);
                }))
            .playToClient(MusicSpeakerStatusPayload.TYPE, MusicSpeakerStatusPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> context.player()
                    .displayClientMessage(Component.literal(payload.message()), true)))
            .playToClient(DrumMatStatePayload.TYPE, DrumMatStatePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (net.neoforged.fml.loading.FMLEnvironment.dist
                        == net.neoforged.api.distmarker.Dist.CLIENT) {
                        DrumMatClientBridge.open(payload);
                    }
                }))
            .playToClient(DrumHitAnimationPayload.TYPE, DrumHitAnimationPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (net.neoforged.fml.loading.FMLEnvironment.dist
                        == net.neoforged.api.distmarker.Dist.CLIENT) {
                        fr.wapiticraft.tools.client.DrumPlayerAnimationClient.receive(payload);
                    }
                }))
            .playToClient(PianoNoteAnimationPayload.TYPE, PianoNoteAnimationPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (net.neoforged.fml.loading.FMLEnvironment.dist
                        == net.neoforged.api.distmarker.Dist.CLIENT) {
                        fr.wapiticraft.tools.client.DrumPlayerAnimationClient.receivePiano(payload);
                    }
                }))
            .playToClient(GuitarAudioBroadcastPayload.TYPE, GuitarAudioBroadcastPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (net.neoforged.fml.loading.FMLEnvironment.dist
                        == net.neoforged.api.distmarker.Dist.CLIENT) {
                        GuitarAudioClient.receive(new GuitarAudioPayload(payload.target(), payload.pcm()));
                    }
                }))
            .playToClient(PianoKeysAnimationPayload.TYPE, PianoKeysAnimationPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (net.neoforged.fml.loading.FMLEnvironment.dist
                        == net.neoforged.api.distmarker.Dist.CLIENT) {
                        ClientSoundKit.applyPianoKeys(payload.piano(), payload.activeMask());
                    }
                }))
            .playToClient(MasterSequencerAudioFramePayload.TYPE, MasterSequencerAudioFramePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (net.neoforged.fml.loading.FMLEnvironment.dist
                        == net.neoforged.api.distmarker.Dist.CLIENT) {
                        GuitarAudioClient.receiveMasterAudio(payload);
                    }
                }))
            .playToClient(MasterSequencerAudioStopPayload.TYPE, MasterSequencerAudioStopPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (net.neoforged.fml.loading.FMLEnvironment.dist
                        == net.neoforged.api.distmarker.Dist.CLIENT) {
                        GuitarAudioClient.stopStream(payload.target());
                    }
                }))
            .playToClient(MasterSequencerNotePayload.TYPE, MasterSequencerNotePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (net.neoforged.fml.loading.FMLEnvironment.dist
                        == net.neoforged.api.distmarker.Dist.CLIENT) {
                        MasterSequencerNotesClient.receive(payload);
                    }
                }))
            .playToClient(MasterSequencerPlayheadPayload.TYPE, MasterSequencerPlayheadPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (net.neoforged.fml.loading.FMLEnvironment.dist
                        == net.neoforged.api.distmarker.Dist.CLIENT) {
                        ClientSoundKit.updateMasterPlayhead(payload.target(), payload.tick(), payload.playing());
                    }
                }))
            .playToClient(MasterSequencerProjectSyncPayload.TYPE, MasterSequencerProjectSyncPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (net.neoforged.fml.loading.FMLEnvironment.dist
                        == net.neoforged.api.distmarker.Dist.CLIENT) {
                        ClientSoundKit.receiveMasterProject(payload);
                    }
                }));
    }

    private static void handle(net.minecraft.world.entity.player.Player sender, MusicSpeakerPayload payload) {
        if (!(sender instanceof ServerPlayer player)) return;
        StudioTargetAccess.Resolved resolved = StudioTargetAccess.resolve(player, payload.target(),
            state -> state.is(ModRegistry.MIDI_SPEAKER.get()), 8.0).orElse(null);
        if (resolved == null) {
            reply(player, "message.wapiticraft_tools.speaker.missing");
            return;
        }
        MusicSpeakerBlockEntity speaker = !resolved.isContraption()
            && player.serverLevel().getBlockEntity(resolved.position()) instanceof MusicSpeakerBlockEntity found
            ? found : null;
        if (payload.stop()) {
            if (speaker != null) speaker.stop();
            else MobileMidiSpeakerPlayback.stop(player.serverLevel(), payload.target());
            reply(player, "message.wapiticraft_tools.speaker.stopped");
            return;
        }
        if (payload.setVolume()) {
            if (speaker != null) speaker.setVolume(payload.volume());
            else resolved.updateBlockEntityTag(tag -> { tag.putFloat("Volume", payload.volume()); return tag; });
            MobileMidiSpeakerPlayback.setVolume(payload.target(), payload.volume());
            reply(player, "message.wapiticraft_tools.speaker.volume", Math.round(payload.volume() * 100));
            return;
        }
        byte[] midiData = payload.midiData();
        if (midiData.length == 0 || midiData.length > MusicSpeakerPayload.MAX_MIDI_BYTES) {
            reply(player, "message.wapiticraft_tools.midi.invalid_size");
            return;
        }
        try {
            PianoRollMidi.ImportResult imported = PianoRollMidi.fromSequence(
                MidiSystem.getSequence(new ByteArrayInputStream(midiData)));
            if (speaker != null) {
                speaker.setVolume(payload.volume());
                if (!speaker.start(imported.document())) {
                    reply(player, "message.wapiticraft_tools.midi.no_notes_or_too_long");
                    return;
                }
            } else if (!MobileMidiSpeakerPlayback.start(player.serverLevel(), payload.target(), imported.document(),
                payload.volume())) {
                reply(player, "message.wapiticraft_tools.midi.no_notes_or_too_long");
                return;
            }
            if (payload.volume() > 0) NativeProgress.award(player, "first_play");
            reply(player, "message.wapiticraft_tools.midi.world_playing");
        } catch (Exception exception) {
            WapiticraftTools.LOGGER.warn("MIDI speaker upload rejected for {}: {}", player.getGameProfile().getName(), exception.getMessage());
            reply(player, "message.wapiticraft_tools.midi.read_failed", exception.getMessage());
        }
    }

    private static void reply(ServerPlayer player, String key, Object... arguments) {
        player.displayClientMessage(Component.translatable(key, arguments), true);
    }

    private static void replyOperation(ServerPlayer player, MasterSequencerPlayback.OperationResult result) {
        String key = switch (result.status()) {
            case STARTED -> "message.wapiticraft_tools.sequencer.started";
            case STOPPED -> "message.wapiticraft_tools.sequencer.stopped";
            case UPDATED -> "message.wapiticraft_tools.sequencer.updated";
            case ALREADY_PLAYING -> "message.wapiticraft_tools.sequencer.already_playing";
            case NO_CONTENT -> "message.wapiticraft_tools.sequencer.no_content";
            case MIDI_ASSET_MISSING -> "message.wapiticraft_tools.sequencer.midi_missing";
            case INVALID_MIDI -> "message.wapiticraft_tools.sequencer.midi_invalid";
            case AUDIO_ASSET_MISSING -> "message.wapiticraft_tools.sequencer.audio_missing";
            case INVALID_AUDIO -> "message.wapiticraft_tools.sequencer.audio_invalid";
            case EVENT_LIMIT -> "message.wapiticraft_tools.sequencer.event_limit";
        };
        reply(player, key);
    }

    private static void handleMasterSequencerSave(net.minecraft.world.entity.player.Player sender,
                                                   MasterSequencerSavePayload payload) {
        if (!(sender instanceof ServerPlayer player)) return;
        StudioTarget target = payload.target();
        var resolved = StudioTargetAccess.resolve(player, target,
            state -> state.is(ModRegistry.WAPITI_COMPUTER.get()), 8.0).orElse(null);
        if (resolved == null) { reply(player, "message.wapiticraft_tools.sequencer.missing_or_unloaded"); return; }
        try {
            MasterSequencerProject project = payload.decodeProject();
            if (!target.isContraption()) {
                BlockEntity be = player.serverLevel().getBlockEntity(target.position());
                if (!(be instanceof WapitiComputerBlockEntity terminal)) {
                    reply(player, "message.wapiticraft_tools.sequencer.not_ready"); return;
                }
                replyOperation(player, terminal.applyProject(project));
            } else {
                boolean persisted = resolved.updateBlockEntityTag(tag -> {
                    tag.put("MasterProject", MasterSequencerProjectNbtCodec.encode(project));
                    pruneMobileMidiAssets(tag, project);
                    return tag;
                });
                if (!persisted) { reply(player, "message.wapiticraft_tools.sequencer.project_invalid"); return; }
                MobileMasterSequencerPlayback.updateProject(player.serverLevel(), target, project);
                reply(player, "message.wapiticraft_tools.sequencer.updated");
            }
        } catch (IOException | RuntimeException exception) {
            WapiticraftTools.LOGGER.warn("Master project upload rejected for {} at {}: {}",
                player.getGameProfile().getName(), target.position(), exception.getMessage());
            reply(player, "message.wapiticraft_tools.sequencer.project_invalid");
        }
    }

    private static void handleMasterSequencerTransport(net.minecraft.world.entity.player.Player sender,
                                                        MasterSequencerTransportPayload payload) {
        if (!(sender instanceof ServerPlayer player)) return;
        StudioTarget target = payload.target();
        if (StudioTargetAccess.resolve(player, target, state -> state.is(ModRegistry.WAPITI_COMPUTER.get()), 8.0).isEmpty()) {
            reply(player, "message.wapiticraft_tools.sequencer.missing"); return;
        }
        if (target.isContraption()) {
            MasterSequencerPlayback.OperationResult result = payload.start()
                ? MobileMasterSequencerPlayback.start(player.serverLevel(), target)
                : MobileMasterSequencerPlayback.stop(player.serverLevel(), target);
            replyOperation(player, result);
            if (payload.start()) MobileMasterSequencerPlayback.persist(player.serverLevel(), target);
            return;
        }
        if (!(player.serverLevel().getBlockEntity(target.position()) instanceof WapitiComputerBlockEntity terminal)) {
            reply(player, "message.wapiticraft_tools.sequencer.not_ready"); return;
        }
        MasterSequencerPlayback.OperationResult result = payload.start() ? terminal.startPlayback() : terminal.stopPlayback();
        replyOperation(player, result);
    }

    private static void handleMasterSequencerLoad(net.minecraft.world.entity.player.Player sender,
                                                   MasterSequencerLoadPayload payload) {
        if (!(sender instanceof ServerPlayer player)) return;
        StudioTarget target = payload.target();
        var resolved = StudioTargetAccess.resolve(player, target,
            state -> state.is(ModRegistry.WAPITI_COMPUTER.get()), 8.0).orElse(null);
        if (resolved == null) { reply(player, "message.wapiticraft_tools.sequencer.missing"); return; }
        try {
            MasterSequencerProject project;
            if (target.isContraption()) {
                CompoundTag tag = resolved.readBlockEntityTag().orElseThrow();
                project = tag.contains("MasterProject", 10)
                    ? MasterSequencerProjectNbtCodec.decode(tag.getCompound("MasterProject"))
                    : MasterSequencerProject.empty();
            } else if (player.serverLevel().getBlockEntity(target.position()) instanceof WapitiComputerBlockEntity terminal) {
                project = terminal.getProject();
            } else { reply(player, "message.wapiticraft_tools.sequencer.not_ready"); return; }
            PacketDistributor.sendToPlayer(player, MasterSequencerProjectSyncPayload.of(target, project,
                linkedCount(player, target, FrequencyNetwork.Capability.PIANO),
                linkedCount(player, target, FrequencyNetwork.Capability.MICROPHONE),
                linkedCount(player, target, FrequencyNetwork.Capability.AMPLIFIER),
                linkedCount(player, target, FrequencyNetwork.Capability.DRUM)));
        } catch (IllegalArgumentException | IllegalStateException exception) {
            reply(player, "message.wapiticraft_tools.sequencer.project_send_failed");
        }
    }

    private static int linkedCount(ServerPlayer player, BlockPos terminal, FrequencyNetwork.Capability capability) {
        return Math.min(128, FrequencyNetwork.findConnected(player.serverLevel(), terminal, capability).size());
    }

    private static int linkedCount(ServerPlayer player, StudioTarget terminal, FrequencyNetwork.Capability capability) {
        return Math.min(128, FrequencyNetwork.findConnected(player.serverLevel(), terminal, capability).size());
    }

    private static void pruneMobileMidiAssets(CompoundTag tag, MasterSequencerProject project) {
        if (!tag.contains("MasterMidiAssets", Tag.TAG_LIST)) return;
        Set<String> referenced = new java.util.HashSet<>();
        project.tracks().forEach(track -> track.clips().stream()
            .filter(clip -> clip.type() == MasterSequencerProject.ClipType.MIDI)
            .forEach(clip -> referenced.add(clip.sourceId())));
        ListTag oldAssets = tag.getList("MasterMidiAssets", Tag.TAG_COMPOUND);
        ListTag kept = new ListTag();
        for (int i = 0; i < oldAssets.size(); i++) {
            CompoundTag asset = oldAssets.getCompound(i);
            if (referenced.contains(asset.getString("Id"))) kept.add(asset.copy());
        }
        tag.put("MasterMidiAssets", kept);
    }

    private static void handleMasterMidiAsset(net.minecraft.world.entity.player.Player sender,
                                               MasterSequencerMidiAssetPayload payload) {
        if (!(sender instanceof ServerPlayer player)) return;
        StudioTarget target = payload.target();
        if (StudioTargetAccess.resolve(player, target, state -> state.is(ModRegistry.WAPITI_COMPUTER.get()), 8.0).isEmpty()) {
            reply(player, "message.wapiticraft_tools.sequencer.missing_or_unloaded");
            return;
        }
        WapitiComputerBlockEntity terminal = target.isContraption()
            ? MobileMasterSequencerPlayback.loadComputer(player.serverLevel(), target)
            : player.serverLevel().getBlockEntity(target.position()) instanceof WapitiComputerBlockEntity found ? found : null;
        if (terminal == null) {
            reply(player, "message.wapiticraft_tools.sequencer.not_ready");
            return;
        }
        byte[] midiData = payload.midiData();
        if (!MasterSequencerMidiAssetPayload.isSafeAssetId(payload.assetId())
            || midiData.length == 0 || midiData.length > WapitiComputerBlockEntity.MAX_MIDI_ASSET_BYTES) {
            reply(player, "message.wapiticraft_tools.midi.rejected");
            return;
        }
        try {
            MidiSystem.getSequence(new ByteArrayInputStream(midiData));
        } catch (Exception exception) {
            reply(player, "message.wapiticraft_tools.midi.not_valid");
            return;
        }
        WapitiComputerBlockEntity.MidiAssetStoreResult result = terminal.storeMidiAsset(payload.assetId(), midiData);
        if (target.isContraption() && (result == WapitiComputerBlockEntity.MidiAssetStoreResult.STORED
            || result == WapitiComputerBlockEntity.MidiAssetStoreResult.UPDATED)) {
            MobileMasterSequencerPlayback.persist(player.serverLevel(), target);
        }
        switch (result) {
            case STORED -> reply(player, "message.wapiticraft_tools.midi.stored", payload.assetId());
            case UPDATED -> reply(player, "message.wapiticraft_tools.midi.updated", payload.assetId());
            case ALREADY_STORED -> reply(player, "message.wapiticraft_tools.midi.already_stored");
            case TOTAL_SIZE_LIMIT -> reply(player, "message.wapiticraft_tools.midi.storage_full");
            case ASSET_LIMIT -> reply(player, "message.wapiticraft_tools.midi.asset_limit");
            case INVALID_ID, INVALID_SIZE -> reply(player, "message.wapiticraft_tools.midi.rejected");
        }
    }

    private static void handleDrumMat(net.minecraft.world.entity.player.Player sender,
                                      DrumMatControlPayload payload) {
        if (!(sender instanceof ServerPlayer player)) return;
        StudioTarget target = payload.target();
        if (target.isContraption()) {
            handleMobileDrumMat(player, payload);
            return;
        }
        BlockPos matPos = target.position();
        BlockPos ampPos = matPos.above();
        if (player.distanceToSqr(ampPos.getX() + 0.5, ampPos.getY() + 0.5, ampPos.getZ() + 0.5) > 64.0) {
            reply(player, "message.wapiticraft_tools.drum_amp.too_far");
            return;
        }
        if (!player.serverLevel().hasChunkAt(matPos)
            || !player.serverLevel().getBlockState(matPos).is(ModRegistry.DRUM_MAT.get())
            || !player.serverLevel().getBlockState(ampPos).is(ModRegistry.GUITAR_AMPLIFIER.get())) {
            reply(player, "message.wapiticraft_tools.drum_amp.not_on_mat");
            return;
        }
        BlockEntity blockEntity = player.serverLevel().getBlockEntity(matPos);
        if (!(blockEntity instanceof DrumMatBlockEntity mat)) {
            reply(player, "message.wapiticraft_tools.drum_mat.not_ready");
            return;
        }

        switch (payload.action()) {
            case SET_PATTERN -> {
                mat.setPattern(payload.pattern());
                DrumMatPlayback.updatePattern(player.serverLevel(), matPos, mat);
            }
            case PLAY -> {
                mat.setPattern(payload.pattern());
                if (!DrumMatPlayback.start(player.serverLevel(), matPos, mat, payload.loop())) {
                    reply(player, "message.wapiticraft_tools.drum_mat.no_hits");
                    return;
                }
                reply(player, "message.wapiticraft_tools.drum_mat.playing");
            }
            case UPDATE_PLAYBACK -> {
                mat.setPattern(payload.pattern());
                if (DrumMatPlayback.isPlaying(player.serverLevel(), matPos)) {
                    DrumMatPlayback.updatePattern(player.serverLevel(), matPos, mat, payload.loop());
                } else if (!DrumMatPlayback.start(player.serverLevel(), matPos, mat, payload.loop())) {
                    reply(player, "message.wapiticraft_tools.drum_mat.no_hits");
                }
            }
            case STOP -> {
                if (DrumMatPlayback.stop(player.serverLevel(), matPos)) reply(player, "message.wapiticraft_tools.drum_mat.stopped");
            }
        }
    }

    private static void handleMobileDrumMat(ServerPlayer player, DrumMatControlPayload payload) {
        StudioTarget target = payload.target();
        var resolved = StudioTargetAccess.resolve(player, target,
            state -> state.is(ModRegistry.DRUM_MAT.get()), 8.0);
        if (resolved.isEmpty() || resolved.get().contraptionEntity() == null) {
            reply(player, "message.wapiticraft_tools.drum_amp.not_on_mat");
            return;
        }
        var entity = resolved.get().contraptionEntity();
        var amplifierInfo = entity.getContraption().getBlocks().get(target.position().above());
        if (amplifierInfo == null || !amplifierInfo.state().is(ModRegistry.GUITAR_AMPLIFIER.get())) {
            reply(player, "message.wapiticraft_tools.drum_amp.not_on_mat");
            return;
        }
        DrumRollDocument pattern = payload.pattern();
        switch (payload.action()) {
            case SET_PATTERN -> MobileDrumPlayback.updatePattern(player.serverLevel(), target, pattern,
                MobileDrumPlayback.isLooping(player.serverLevel(), target));
            case PLAY -> {
                if (!MobileDrumPlayback.start(player.serverLevel(), target, pattern, payload.loop())) {
                    reply(player, "message.wapiticraft_tools.drum_mat.no_hits");
                    return;
                }
                reply(player, "message.wapiticraft_tools.drum_mat.playing");
            }
            case UPDATE_PLAYBACK -> {
                if (MobileDrumPlayback.isPlaying(player.serverLevel(), target)) {
                    MobileDrumPlayback.updatePattern(player.serverLevel(), target, pattern, payload.loop());
                } else if (!MobileDrumPlayback.start(player.serverLevel(), target, pattern, payload.loop())) {
                    reply(player, "message.wapiticraft_tools.drum_mat.no_hits");
                }
            }
            case STOP -> {
                if (MobileDrumPlayback.stop(player.serverLevel(), target)) {
                    reply(player, "message.wapiticraft_tools.drum_mat.stopped");
                }
            }
        }
    }

    private static void handleDrumMatOpen(net.minecraft.world.entity.player.Player sender,
                                          DrumMatOpenRequestPayload payload) {
        if (!(sender instanceof ServerPlayer player)) return;
        StudioTarget target = payload.target();
        if (target.isContraption()) {
            var resolved = StudioTargetAccess.resolve(player, target,
                state -> state.is(ModRegistry.DRUM_MAT.get()), 8.0);
            if (resolved.isEmpty() || resolved.get().contraptionEntity() == null) {
                reply(player, "message.wapiticraft_tools.drum_amp.not_on_mat");
                return;
            }
            var contraption = resolved.get().contraptionEntity().getContraption();
            var amp = contraption.getBlocks().get(target.position().above());
            if (amp == null || !amp.state().is(ModRegistry.GUITAR_AMPLIFIER.get())) {
                reply(player, "message.wapiticraft_tools.drum_amp.not_on_mat");
                return;
            }
            DrumRollDocument pattern = MobileDrumPlayback.readPattern(player.serverLevel(), target);
            if (pattern == null) pattern = DrumRollDocument.empty();
            PacketDistributor.sendToPlayer(player, new DrumMatStatePayload(target, pattern,
                MobileDrumPlayback.isPlaying(player.serverLevel(), target),
                MobileDrumPlayback.isLooping(player.serverLevel(), target),
                MobileDrumPlayback.tickPosition(player.serverLevel(), target),
                MobileDrumPlayback.availableDrums(player.serverLevel(), target)));
            return;
        }

        BlockPos matPos = target.position();
        BlockPos ampPos = matPos.above();
        var resolved = StudioTargetAccess.resolve(player, target,
            state -> state.is(ModRegistry.DRUM_MAT.get()), 8.0);
        if (resolved.isEmpty() || !player.serverLevel().getBlockState(ampPos).is(ModRegistry.GUITAR_AMPLIFIER.get())
            || !(player.serverLevel().getBlockEntity(matPos) instanceof DrumMatBlockEntity mat)) {
            reply(player, "message.wapiticraft_tools.drum_amp.not_on_mat");
            return;
        }
        PacketDistributor.sendToPlayer(player, new DrumMatStatePayload(target, mat.getPattern(),
            DrumMatPlayback.isPlaying(player.serverLevel(), matPos), DrumMatPlayback.isLooping(player.serverLevel(), matPos),
            DrumMatPlayback.tickPosition(player.serverLevel(), matPos),
            DrumMatBlock.getNearbyDrumIndices(player.serverLevel(), matPos)));
    }

    private static java.util.function.BiPredicate<ServerPlayer, GuitarAudioPayload> showInput = (player, frame) -> false;

    public static void registerShowInput(java.util.function.BiPredicate<ServerPlayer, GuitarAudioPayload> route) {
        showInput = route;
    }

    private static void handleGuitarAudio(net.minecraft.world.entity.player.Player sender,
                                          GuitarAudioPayload payload) {
        if (!(sender instanceof ServerPlayer player)) return;
        if (showInput.test(player, payload)) return;
        StudioTarget input = payload.target();
        if (input.equals(MICROPHONE_STREAMS.get(player.getUUID()))) {
            var resolvedMic = StudioTargetAccess.resolve(player, input,
                state -> state.is(ModRegistry.MICROPHONE.get()), 8.0).orElse(null);
            if (resolvedMic == null) {
                MICROPHONE_STREAMS.remove(player.getUUID(), input);
                return;
            }
            var level = player.serverLevel();
            if (!FrequencyNetwork.connectedComputers(level, input).isEmpty()) {
                MICROPHONE_STREAMS.remove(player.getUUID(), input);
                return;
            }
            var amplifiers = FrequencyNetwork.findConnected(level, input, FrequencyNetwork.Capability.AMPLIFIER)
                .stream().filter(target -> FrequencyNetwork.amplifierMode(level, target) == GuitarAmplifierBlock.Mode.MICROPHONE)
                .toList();
            for (StudioTarget amplifier : amplifiers) {
                var center = worldCenter(level, amplifier);
                if (center == null) continue;
                double x = center.x, y = center.y + 0.2, z = center.z;
                if (player.distanceToSqr(x, y, z) > 64.0) continue;
                for (ServerPlayer listener : level.players()) {
                    if (listener.distanceToSqr(x, y, z) <= 1_024.0) {
                        PacketDistributor.sendToPlayer(listener, new GuitarAudioBroadcastPayload(amplifier, payload.pcm()));
                    }
                }
            }
            return;
        }
        if (StudioTargetAccess.resolve(player, input, state -> state.is(ModRegistry.MICROPHONE.get()), 8.0).isPresent()) return;
        if (!GuitarInstruments.isGuitar(player.getMainHandItem())
            && !GuitarInstruments.isGuitar(player.getOffhandItem())) {
            guitarAudioStatus(player, "message.wapiticraft_tools.guitar.hold_guitar");
            return;
        }

        GuitarAmpRouting.AmpLink link = GuitarAmpRouting.linkFor(player.getUUID());
        if (link == null || !link.dimension().equals(player.serverLevel().dimension())
            || !link.target().equals(input)) {
            guitarAudioStatus(player, "message.wapiticraft_tools.guitar.no_amp");
            return;
        }
        var resolvedAmp = StudioTargetAccess.resolve(player, input,
            state -> state.is(ModRegistry.GUITAR_AMPLIFIER.get()), 8.0).orElse(null);
        if (resolvedAmp == null) {
            guitarAudioStatus(player, "message.wapiticraft_tools.guitar.amp_missing");
            return;
        }
        GuitaristAnimation.onAudioFrame(player, payload.pcm());
        var center = resolvedAmp.worldCenter();
        double x = center.x, y = center.y + 0.2, z = center.z;
        if (GUITAR_AUDIO_ACCEPTED.add(player.getUUID())) {
            WapiticraftTools.LOGGER.info("Premier paquet guitare accepté de {} à {}",
                player.getGameProfile().getName(), input.position());
            reply(player, "message.wapiticraft_tools.guitar.signal_received");
        }
        for (ServerPlayer listener : player.serverLevel().players()) {
            if (listener.distanceToSqr(x, y, z) <= 1_024.0) {
                PacketDistributor.sendToPlayer(listener,
                    new GuitarAudioBroadcastPayload(input, payload.pcm()));
            }
        }
    }

    private static void handleMicrophoneStream(net.minecraft.world.entity.player.Player sender,
                                                MicrophoneStreamControlPayload payload) {
        if (!(sender instanceof ServerPlayer player)) return;
        StudioTarget target = payload.target();
        if (!payload.active()) {
            MICROPHONE_STREAMS.remove(player.getUUID(), target);
            reply(player, "message.wapiticraft_tools.microphone.disconnected");
            return;
        }
        if (StudioTargetAccess.resolve(player, target,
            state -> state.is(ModRegistry.MICROPHONE.get()), 8.0).isEmpty()) {
            return;
        }
        if (!microphoneHasDirectSpeaker(player.serverLevel(), target)) {
            reply(player, "message.wapiticraft_tools.microphone.no_amp");
            return;
        }
        MICROPHONE_STREAMS.put(player.getUUID(), target);
        reply(player, "message.wapiticraft_tools.microphone.transmitted");
    }

    private static void handleMicrophoneAccess(net.minecraft.world.entity.player.Player sender,
                                               MicrophoneAccessRequestPayload payload) {
        if (!(sender instanceof ServerPlayer player)) return;
        var level = player.serverLevel();
        StudioTarget target = payload.target();
        if (StudioTargetAccess.resolve(player, target,
            state -> state.is(ModRegistry.MICROPHONE.get()), 8.0).isEmpty()) return;
        boolean computer = !FrequencyNetwork.connectedComputers(level, target).isEmpty();
        PacketDistributor.sendToPlayer(player, new MicrophoneAccessResultPayload(target, computer,
            !computer && microphoneHasDirectSpeaker(level, target)));
    }

    private static boolean microphoneHasDirectSpeaker(net.minecraft.server.level.ServerLevel level, StudioTarget microphone) {
        if (!FrequencyNetwork.connectedComputers(level, microphone).isEmpty()) return false;
        return FrequencyNetwork.findConnected(level, microphone, FrequencyNetwork.Capability.AMPLIFIER).stream()
            .anyMatch(target -> FrequencyNetwork.amplifierMode(level, target) == GuitarAmplifierBlock.Mode.MICROPHONE);
    }

    private static net.minecraft.world.phys.Vec3 worldCenter(net.minecraft.server.level.ServerLevel level,
                                                              StudioTarget target) {
        if (!target.isContraption()) {
            if (!level.hasChunkAt(target.position())) return null;
            return net.minecraft.world.phys.Vec3.atCenterOf(target.position());
        }
        return StudioTargetAccess.resolveTargetEntity(level, target).map(StudioTargetAccess.Resolved::worldCenter).orElse(null);
    }

    public static void onPlayerLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        MICROPHONE_STREAMS.remove(event.getEntity().getUUID());
    }

    private static void guitarAudioStatus(ServerPlayer player, String messageKey) {
        if (GUITAR_AUDIO_STATUS_SENT.add(player.getUUID())) {
            WapiticraftTools.LOGGER.warn("Flux guitare refusé pour {} : {}",
                player.getGameProfile().getName(), messageKey);
            reply(player, messageKey);
        }
    }
}
