package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/** Persistent sequencer state stored by each drum mat tile. */
public final class DrumMatBlockEntity extends BlockEntity {
    private DrumRollDocument pattern = DrumRollDocument.empty();

    public DrumMatBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.DRUM_MAT_ENTITY.get(), pos, state);
    }

    /** Returns the saved drum-roll pattern for this tile. */
    public DrumRollDocument getPattern() {
        return pattern;
    }

    /** Replaces and persists the drum-roll pattern for this tile. */
    public void setPattern(DrumRollDocument pattern) {
        this.pattern = pattern == null ? DrumRollDocument.empty() : pattern;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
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
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        try {
            int tempo = tag.contains("Tempo", Tag.TAG_INT) ? tag.getInt("Tempo") : 120;
            int bars = tag.contains("Bars", Tag.TAG_INT) ? tag.getInt("Bars") : 4;
            List<DrumRollDocument.Hit> hits = new ArrayList<>();
            ListTag encodedHits = tag.getList("Hits", Tag.TAG_COMPOUND);
            for (int i = 0; i < encodedHits.size(); i++) {
                CompoundTag encoded = encodedHits.getCompound(i);
                hits.add(new DrumRollDocument.Hit(encoded.getInt("Bar"), encoded.getInt("Step"),
                    encoded.getInt("Drum"), encoded.contains("Velocity", Tag.TAG_INT)
                    ? encoded.getInt("Velocity") : 100));
            }
            pattern = new DrumRollDocument(tempo, bars, hits);
        } catch (IllegalArgumentException ignored) {
            // Ignore corrupt or outdated pattern data and retain a usable empty pattern.
            pattern = DrumRollDocument.empty();
        }
    }
}
