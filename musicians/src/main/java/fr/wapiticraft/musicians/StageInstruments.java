package fr.wapiticraft.musicians;

import fr.wapiticraft.tools.DrumMatBlock;
import fr.wapiticraft.tools.GuitarStandBlock;
import fr.wapiticraft.tools.InstrumentSeatRegistry;
import fr.wapiticraft.tools.ModRegistry;
import fr.wapiticraft.tools.PianoBlock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

final class StageInstruments {
    enum Role { PIANO, DRUMS, GUITAR, SINGING }

    record StandingStation(Role role, BlockPos instrument) {}

    record Layout(Map<BlockPos, Role> instruments, Map<BlockPos, Role> seats,
                  Map<BlockPos, StandingStation> standing) {}

    private StageInstruments() {}

    static Map<BlockPos, Role> find(ServerLevel level, BlockPos start) {
        return scan(level, tiles(level, start)).instruments();
    }

    static Layout scan(ServerLevel level, List<BlockPos> stageTiles) {
        var instruments = new LinkedHashMap<BlockPos, Role>();
        var seats = new LinkedHashMap<BlockPos, Role>();
        var pianoSections = new HashSet<BlockPos>();
        var drumTiles = new HashSet<BlockPos>();
        var markers = new LinkedHashMap<BlockPos, Role>();
        for (BlockPos tile : stageTiles) {
            BlockPos above = tile.above();
            var state = level.getBlockState(above);
            if (state.is(ModRegistry.PIANO.get()) && !pianoSections.contains(above)) {
                var sections = PianoBlock.assemblySections(level, above);
                if (!sections.isEmpty()) {
                    instruments.put(sections.getFirst(), Role.PIANO);
                    for (BlockPos section : sections) {
                        pianoSections.add(section);
                        pianoSections.add(section.above());
                        BlockPos seat = section.relative(level.getBlockState(section).getValue(PianoBlock.FACING));
                        if (SeatedInstrumentPracticeGoal.pianoMatchesSeat(level, seat, section)) {
                            seats.put(seat, Role.PIANO);
                        }
                    }
                }
            }
            if (state.is(MusicianRegistry.STAGE_POSITION_MAT.get())) {
                markers.put(above, state.getValue(StagePositionMat.SINGER) ? Role.SINGING : Role.GUITAR);
            }
            if (state.is(ModRegistry.MICROPHONE.get())) instruments.put(above, Role.SINGING);
            if (state.is(ModRegistry.GUITAR_STAND.get())) {
                BlockPos base = GuitarStandBlock.getCompleteStandBase(level, above);
                if (base != null && level.getBlockState(base).getValue(GuitarStandBlock.HAS_GUITAR)) {
                    instruments.put(base, Role.GUITAR);
                }
            }
            for (Direction direction : Direction.values()) {
                BlockPos neighbor = tile.relative(direction);
                if (!level.hasChunkAt(neighbor) || !level.getBlockState(neighbor).is(ModRegistry.DRUM_MAT.get())
                        || drumTiles.contains(neighbor)) continue;
                var kit = drumKit(level, neighbor, drumTiles);
                instruments.put(kit.stream().min(BlockPos::compareTo).orElseThrow(), Role.DRUMS);
                var kitSeats = new LinkedHashMap<BlockPos, BlockPos>();
                for (BlockPos mat : kit) {
                    for (BlockPos seat : BlockPos.betweenClosed(mat.offset(-1, 1, -1), mat.offset(1, 1, 1))) {
                        if (level.hasChunkAt(seat) && InstrumentSeatRegistry.isDrumSeat(level, seat)) {
                            kitSeats.putIfAbsent(seat.immutable(), mat);
                        }
                    }
                }
                kitSeats.forEach((seat, mat) -> {
                    if (!DrumMatBlock.getNearbyDrumIndices(level, mat).isEmpty()) seats.put(seat, Role.DRUMS);
                });
            }
        }
        var standing = new LinkedHashMap<BlockPos, StandingStation>();
        markers.forEach((marker, role) -> instruments.entrySet().stream()
                .filter(entry -> entry.getValue() == role)
                .map(Map.Entry::getKey)
                .min(java.util.Comparator.<BlockPos>comparingDouble(marker::distSqr)
                        .thenComparing(java.util.Comparator.naturalOrder()))
                .ifPresent(instrument -> standing.put(marker, new StandingStation(role, instrument))));
        return new Layout(Map.copyOf(instruments), Map.copyOf(seats), Map.copyOf(standing));
    }

    static boolean isStageInstrument(ServerLevel level, BlockPos position) {
        var state = level.getBlockState(position);
        if (state.is(ModRegistry.PIANO.get())) {
            return PianoBlock.assemblySections(level, position).stream()
                    .anyMatch(section -> isStageTile(level, section.below()));
        }
        if (state.is(ModRegistry.DRUM_MAT.get())) {
            return drumKit(level, position, new HashSet<>()).stream()
                    .anyMatch(mat -> java.util.Arrays.stream(Direction.values())
                            .anyMatch(direction -> isStageTile(level, mat.relative(direction))));
        }
        if (state.is(ModRegistry.GUITAR_STAND.get())) {
            var base = GuitarStandBlock.getCompleteStandBase(level, position);
            return base != null && isStageTile(level, base.below());
        }
        return state.is(ModRegistry.MICROPHONE.get()) && isStageTile(level, position.below());
    }

    private static boolean isStageTile(ServerLevel level, BlockPos position) {
        return level.hasChunkAt(position) && level.getBlockState(position).is(MusicianRegistry.STAGE_TILE.get());
    }

    private static List<BlockPos> drumKit(ServerLevel level, BlockPos start, Set<BlockPos> visited) {
        var kit = new ArrayList<BlockPos>();
        var pending = new ArrayDeque<BlockPos>();
        visited.add(start);
        pending.add(start);
        while (!pending.isEmpty()) {
            BlockPos tile = pending.removeFirst();
            kit.add(tile);
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos next = tile.relative(direction);
                if (level.hasChunkAt(next) && level.getBlockState(next).is(ModRegistry.DRUM_MAT.get())
                        && visited.add(next)) pending.addLast(next);
            }
        }
        return kit;
    }

    static List<BlockPos> tiles(ServerLevel level, BlockPos start) {
        var tiles = new ArrayList<BlockPos>();
        var visited = new HashSet<BlockPos>();
        var pending = new ArrayDeque<BlockPos>();
        pending.add(start.immutable());
        while (!pending.isEmpty() && tiles.size() < 256) {
            BlockPos tile = pending.removeFirst();
            if (!visited.add(tile) || !level.hasChunkAt(tile)
                    || !level.getBlockState(tile).is(MusicianRegistry.STAGE_TILE.get())) continue;
            tiles.add(tile);
            for (Direction direction : Direction.Plane.HORIZONTAL) pending.addLast(tile.relative(direction));
        }
        return List.copyOf(tiles);
    }
}
