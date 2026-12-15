package fr.wapiticraft.tools;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashSet;
import java.util.ArrayDeque;
import java.util.Set;

/** A full-floor drum-rug tile that can be placed edge-to-edge with other tiles. */
public final class DrumMatBlock extends Block implements EntityBlock {
    public static final MapCodec<DrumMatBlock> CODEC = simpleCodec(DrumMatBlock::new);

    public DrumMatBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DrumMatBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                  BlockEntityType<T> type) {
        if (level.isClientSide || type != ModRegistry.DRUM_MAT_ENTITY.get()) return null;
        return (BlockEntityTicker<T>) (BlockEntityTicker<DrumMatBlockEntity>)
            (world, pos, blockState, entity) -> DrumMatPlayback.serverTick(world, pos, entity);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!level.isClientSide && state.getBlock() != newState.getBlock()) {
            DrumMatPlayback.stop(level, pos);
            // Defer cleanup by one tick. Create removes the source blocks one-by-one while
            // assembling a carriage; immediate neighbor updates here would make still-mounted
            // drum pieces think their rug was broken and drop before they are collected.
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos piecePos = pos.offset(dx, 1, dz);
                    if (!level.hasChunkAt(piecePos)) continue;
                    BlockState pieceState = level.getBlockState(piecePos);
                    if (pieceState.getBlock() instanceof DrumPieceBlock || pieceState.getBlock() instanceof DrumStandBlock) {
                        level.scheduleTick(piecePos, pieceState.getBlock(), 1);
                    }
                }
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    /** Finds the rug tile directly beneath an amplifier placed on it, or {@code null}. */
    public static BlockPos findMatForAmplifier(Level level, BlockPos amplifierPos) {
        BlockPos matPos = amplifierPos.below();
        return level.getBlockState(matPos).is(ModRegistry.DRUM_MAT.get()) ? matPos : null;
    }

    /** Finds distinct sequencer lanes represented by hardware on or beside the connected rug. */
    public static Set<Integer> getNearbyDrumIndices(LevelReader level, BlockPos matPos) {
        Set<Integer> indices = new LinkedHashSet<>();
        for (BlockPos connectedTile : getConnectedTiles(level, matPos)) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos piecePos = connectedTile.offset(dx, 1, dz);
                    if (!level.hasChunkAt(piecePos)) continue;
                    BlockState pieceState = level.getBlockState(piecePos);
                    if (pieceState.getBlock() instanceof DrumPieceBlock piece) {
                        addValidIndex(indices, piece.drumIndex());
                        if (piece == ModRegistry.DRUM_CLOSED_HIHAT.get()) addValidIndex(indices, 5);
                    } else if (pieceState.getBlock() instanceof DrumStandBlock) {
                        addValidIndex(indices, pieceState.getValue(DrumStandBlock.INSTRUMENT).drumIndex());
                    }
                }
            }
        }
        return Set.copyOf(indices);
    }

    /** Animates every physical instrument of the requested lane around a connected drum rug. */
    public static void animateNearbyDrum(ServerLevel level, BlockPos matPos, int drumIndex) {
        for (BlockPos connectedTile : getConnectedTiles(level, matPos)) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos piecePos = connectedTile.offset(dx, 1, dz);
                    if (!level.hasChunkAt(piecePos)) continue;
                    BlockState pieceState = level.getBlockState(piecePos);
                    if (pieceState.getBlock() instanceof DrumPieceBlock piece
                        && (piece.drumIndex() == drumIndex
                            || (piece == ModRegistry.DRUM_CLOSED_HIHAT.get() && drumIndex == 5))) {
                        piece.triggerHit(level, piecePos, drumIndex);
                    } else if (pieceState.getBlock() instanceof DrumStandBlock stand
                        && pieceState.getValue(DrumStandBlock.INSTRUMENT).drumIndex() == drumIndex) {
                        stand.triggerHit(level, piecePos);
                    }
                }
            }
        }
    }

    /** Limits connected-tile discovery so very large builds cannot cause an unbounded scan. */
    static Set<BlockPos> getConnectedTiles(LevelReader level, BlockPos start) {
        Set<BlockPos> visited = new LinkedHashSet<>();
        if (!level.hasChunkAt(start)) return Set.of();
        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        pending.add(start.immutable());
        while (!pending.isEmpty() && visited.size() < 256) {
            BlockPos current = pending.removeFirst();
            if (!level.hasChunkAt(current) || !visited.add(current)
                    || !level.getBlockState(current).is(ModRegistry.DRUM_MAT.get())) continue;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos next = current.relative(direction).immutable();
                if (!visited.contains(next) && level.hasChunkAt(next)
                        && level.getBlockState(next).is(ModRegistry.DRUM_MAT.get())) {
                    pending.addLast(next);
                }
            }
        }
        return visited;
    }

    /** Returns whether the stationary seat touches this real drum mat or its connected carpet kit. */
    public static boolean isSeatForMat(LevelReader level, BlockPos seatPos, BlockPos matPos) {
        if (!level.hasChunkAt(seatPos) || !level.hasChunkAt(matPos)) return false;
        BlockPos floor = seatPos.below();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            BlockPos adjacentMat = floor.offset(dx, 0, dz);
            if (level.hasChunkAt(adjacentMat) && level.getBlockState(adjacentMat).is(ModRegistry.DRUM_MAT.get())
                    && getConnectedTiles(level, adjacentMat).contains(matPos)) return true;
        }
        return false;
    }

    private static void addValidIndex(Set<Integer> indices, int index) {
        if (index >= 0 && index < DrumRollDocument.DRUMS.size()) indices.add(index);
    }
}
