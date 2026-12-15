package fr.wapiticraft.tools;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Server-owned persistent master project attached to the piano-roll terminal. */
public final class WapitiComputerBlockEntity extends BlockEntity {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String PROJECT_TAG = "MasterProject";
    private static final String MIDI_ASSETS_TAG = "MasterMidiAssets";
    public static final int MAX_MIDI_ASSET_BYTES = 512 * 1024;
    public static final int MAX_TOTAL_MIDI_BYTES = 8 * 1024 * 1024;
    public static final int MAX_MIDI_ASSETS = MasterSequencerProject.MAX_CLIPS;

    private MasterSequencerProject project = MasterSequencerProject.empty();
    private final Map<String, byte[]> midiAssets = new LinkedHashMap<>();
    private MasterSequencerPlayback playback;
    private long lastPlaybackTickNanos;

    public WapitiComputerBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.WAPITI_COMPUTER_ENTITY.get(), pos, state);
    }

    public MasterSequencerProject getProject() {
        return project;
    }

    public MasterSequencerPlayback.OperationResult startPlayback() {
        if (!(level instanceof ServerLevel serverLevel)) {
            return new MasterSequencerPlayback.OperationResult(MasterSequencerPlayback.Status.NO_CONTENT,
                "Le séquenceur doit être chargé côté serveur.");
        }
        if (playback == null) playback = new MasterSequencerPlayback(serverLevel, worldPosition, this);
        lastPlaybackTickNanos = System.nanoTime();
        return playback.start();
    }

    public MasterSequencerPlayback.OperationResult stopPlayback() {
        return stopPlayback(true);
    }

    private MasterSequencerPlayback.OperationResult stopPlayback(boolean updateBlockState) {
        if (playback == null) {
            // Chunk unload invokes this while ServerLevel is already unloading
            // this position. Reading its BlockState here can re-enter chunk
            // loading from the server thread and deadlock shutdown.
            if (updateBlockState && level != null) {
                WapitiComputerBlock.setPowered(level, worldPosition, false);
            }
            return new MasterSequencerPlayback.OperationResult(MasterSequencerPlayback.Status.STOPPED,
                "Le séquenceur était déjà arrêté.");
        }
        lastPlaybackTickNanos = 0L;
        return playback.stop();
    }

    public MasterSequencerPlayback.OperationResult applyProject(MasterSequencerProject replacement) {
        if (playback != null && playback.isPlaying()) return playback.updateProject(replacement);
        setProject(replacement);
        return new MasterSequencerPlayback.OperationResult(MasterSequencerPlayback.Status.UPDATED,
            "Projet mis à jour.");
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  WapitiComputerBlockEntity terminal) {
        if (!(level instanceof ServerLevel)) return;
        long now = System.nanoTime();
        MasterSequencerPlayback engine = terminal.playback;
        if (engine == null || !engine.isPlaying()) {
            terminal.lastPlaybackTickNanos = now;
            return;
        }
        long elapsed = terminal.lastPlaybackTickNanos == 0L
            ? MasterSequencerTransport.SERVER_TICK_NANOS : Math.max(0L, now - terminal.lastPlaybackTickNanos);
        terminal.lastPlaybackTickNanos = now;
        engine.tick(elapsed);
    }

    /** Replaces the complete immutable project and marks the containing chunk dirty. */
    public void setProject(MasterSequencerProject project) {
        this.project = project == null ? MasterSequencerProject.empty() : project;
        Set<String> referencedMidi = new HashSet<>();
        this.project.tracks().forEach(track -> track.clips().stream()
            .filter(clip -> clip.type() == MasterSequencerProject.ClipType.MIDI)
            .forEach(clip -> referencedMidi.add(clip.sourceId())));
        midiAssets.keySet().removeIf(assetId -> !referencedMidi.contains(assetId));
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    /** Adds a bounded MIDI source once. Repeated identical uploads are idempotent. */
    public MidiAssetStoreResult storeMidiAsset(String assetId, byte[] midiData) {
        if (!MasterSequencerMidiAssetPayload.isSafeAssetId(assetId)) return MidiAssetStoreResult.INVALID_ID;
        if (midiData == null || midiData.length == 0 || midiData.length > MAX_MIDI_ASSET_BYTES)
            return MidiAssetStoreResult.INVALID_SIZE;
        byte[] current = midiAssets.get(assetId);
        if (current != null && Arrays.equals(current, midiData)) return MidiAssetStoreResult.ALREADY_STORED;
        if (current == null && midiAssets.size() >= MAX_MIDI_ASSETS) return MidiAssetStoreResult.ASSET_LIMIT;
        long totalBytes = midiAssets.values().stream().mapToLong(bytes -> bytes.length).sum();
        if (totalBytes - (current == null ? 0 : current.length) + midiData.length > MAX_TOTAL_MIDI_BYTES)
            return MidiAssetStoreResult.TOTAL_SIZE_LIMIT;
        midiAssets.put(assetId, midiData.clone());
        setChanged();
        return current == null ? MidiAssetStoreResult.STORED : MidiAssetStoreResult.UPDATED;
    }

    public byte[] getMidiAsset(String assetId) {
        byte[] data = midiAssets.get(assetId);
        return data == null ? null : data.clone();
    }

    public int midiAssetCount() { return midiAssets.size(); }

    public long midiAssetBytes() {
        return midiAssets.values().stream().mapToLong(bytes -> bytes.length).sum();
    }

    public enum MidiAssetStoreResult {
        STORED, UPDATED, ALREADY_STORED, INVALID_ID, INVALID_SIZE, ASSET_LIMIT, TOTAL_SIZE_LIMIT
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put(PROJECT_TAG, MasterSequencerProjectNbtCodec.encode(project));
        tag.put(MIDI_ASSETS_TAG, encodeMidiAssets());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        project = decodeProject(tag, true);
        decodeMidiAssets(tag);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.put(PROJECT_TAG, MasterSequencerProjectNbtCodec.encode(project));
        return tag;
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        project = decodeProject(tag, false);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        lastPlaybackTickNanos = 0L;
        if (level != null && !level.isClientSide) {
            WapitiComputerBlock.setPowered(level, worldPosition, false);
        }
    }

    @Override
    public void onChunkUnloaded() {
        stopPlayback(false);
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        // Removal can be part of chunk unload; do not query/update the block
        // state while that same chunk is being unloaded.
        stopPlayback(false);
        super.setRemoved();
    }

    private MasterSequencerProject decodeProject(CompoundTag tag, boolean logInvalid) {
        if (!tag.contains(PROJECT_TAG, Tag.TAG_COMPOUND)) return MasterSequencerProject.empty();
        try {
            return MasterSequencerProjectNbtCodec.decode(tag.getCompound(PROJECT_TAG));
        } catch (RuntimeException exception) {
            if (logInvalid) {
                LOGGER.warn("Invalid saved Wapiticraft master project at {}; loading an empty project", worldPosition, exception);
            }
            return MasterSequencerProject.empty();
        }
    }

    private ListTag encodeMidiAssets() {
        ListTag assets = new ListTag();
        midiAssets.forEach((id, bytes) -> {
            CompoundTag asset = new CompoundTag();
            asset.putString("Id", id);
            asset.putByteArray("Data", bytes);
            assets.add(asset);
        });
        return assets;
    }

    private void decodeMidiAssets(CompoundTag tag) {
        midiAssets.clear();
        if (!tag.contains(MIDI_ASSETS_TAG, Tag.TAG_LIST)) return;
        ListTag assets = tag.getList(MIDI_ASSETS_TAG, Tag.TAG_COMPOUND);
        long storedBytes = 0;
        int accepted = 0;
        for (int index = 0; index < assets.size() && accepted < MAX_MIDI_ASSETS; index++) {
            CompoundTag asset = assets.getCompound(index);
            String id = asset.getString("Id");
            if (!MasterSequencerMidiAssetPayload.isSafeAssetId(id)
                || !asset.contains("Data", Tag.TAG_BYTE_ARRAY) || midiAssets.containsKey(id)) continue;
            byte[] bytes = asset.getByteArray("Data");
            if (bytes.length == 0 || bytes.length > MAX_MIDI_ASSET_BYTES
                || storedBytes + bytes.length > MAX_TOTAL_MIDI_BYTES) continue;
            midiAssets.put(id, bytes);
            storedBytes += bytes.length;
            accepted++;
        }
        if (assets.size() > accepted) {
            LOGGER.warn("Ignored invalid or over-limit MIDI assets while loading terminal at {}", worldPosition);
        }
    }
}
