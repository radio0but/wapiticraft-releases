package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;

/** Shared placement constraints for pieces that belong to a drum-rug setup. */
public final class DrumPlacement {
    private DrumPlacement() {}

    /** A piece may stand on the rug or on a solid floor square at most one tile away. */
    public static boolean hasNearbyMat(LevelReader level, BlockPos piecePos) {
        BlockPos floor = piecePos.below();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                BlockPos candidate = floor.offset(x, 0, z);
                if (level.hasChunkAt(candidate)
                        && level.getBlockState(candidate).is(ModRegistry.DRUM_MAT.get())) return true;
            }
        }
        return false;
    }
}
