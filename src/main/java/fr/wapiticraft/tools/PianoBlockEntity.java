package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Carries transient, octave-independent key presses for one piano section. */
public final class PianoBlockEntity extends BlockEntity {
    private final int[] activeCounts = new int[12];
    private final float[] keyProgress = new float[12];
    private final float[] previousProgress = new float[12];
    private int activeMask;

    public PianoBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.PIANO_ENTITY.get(), pos, state);
    }

    public static PianoBlockEntity getOrCreate(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof PianoBlockEntity piano) return piano;
        if (!level.getBlockState(pos).is(ModRegistry.PIANO.get())) return null;
        PianoBlockEntity piano = new PianoBlockEntity(pos, level.getBlockState(pos));
        level.setBlockEntity(piano);
        return piano;
    }

    public void setPitchActive(int midiPitch, boolean active) {
        if (level == null || level.isClientSide) return;
        int pitchClass = Math.floorMod(midiPitch, 12);
        int before = activeCounts[pitchClass];
        activeCounts[pitchClass] = active ? before + 1 : Math.max(0, before - 1);
        int nextMask = activeMask;
        if (activeCounts[pitchClass] > 0) nextMask |= 1 << pitchClass;
        else nextMask &= ~(1 << pitchClass);
        if (nextMask == activeMask) return;
        activeMask = nextMask;
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    public int activeMask() { return activeMask; }

    /** Applies the sequencer's visual key state to a client-side moving piano section. */
    public void setClientActiveMask(int mask) {
        if (level != null && !level.isClientSide) return;
        activeMask = mask & 0x0fff;
    }

    public float keyProgress(int pitchClass, float partialTick) {
        return previousProgress[pitchClass] + (keyProgress[pitchClass] - previousProgress[pitchClass]) * partialTick;
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, PianoBlockEntity piano) {
        for (int key = 0; key < 12; key++) {
            piano.previousProgress[key] = piano.keyProgress[key];
            float target = (piano.activeMask & (1 << key)) == 0 ? 0.0F : 1.0F;
            float delta = target - piano.keyProgress[key];
            piano.keyProgress[key] += Math.max(-0.34F, Math.min(0.34F, delta));
        }
    }

    private CompoundTag syncTag() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("ActivePianoKeys", activeMask);
        return tag;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return syncTag(); }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this, (ignored, registries) -> syncTag());
    }

    @Override
    public void onDataPacket(Connection connection, ClientboundBlockEntityDataPacket packet,
                             HolderLookup.Provider registries) {
        activeMask = packet.getTag() == null ? 0 : packet.getTag().getInt("ActivePianoKeys");
    }
}
