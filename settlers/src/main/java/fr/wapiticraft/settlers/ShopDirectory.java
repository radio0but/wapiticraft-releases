package fr.wapiticraft.settlers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** A loaded-world index only. The marker and display block entities own the saved records. */
final class ShopDirectory {
    private final Set<BlockPos> markers = new HashSet<>();
    private final Set<BlockPos> displays = new HashSet<>();
    private final Set<BlockPos> printers = new HashSet<>();
    private static final WeakHashMap<ServerLevel, ShopDirectory> INDEX = new WeakHashMap<>();

    static ShopDirectory get(ServerLevel level) {
        return INDEX.computeIfAbsent(level, ignored -> new ShopDirectory());
    }

    void register(BlockPos pos, boolean shelf) { (shelf ? displays : markers).add(pos.immutable()); }
    void forget(BlockPos pos, boolean shelf) { (shelf ? displays : markers).remove(pos); }

    List<ShopMarker> nearby(ServerLevel level, BlockPos pos, int radius) {
        List<ShopMarker> result = new ArrayList<>();
        for (BlockPos marker : markers) {
            if (!marker.closerThan(pos, radius + 1) || !level.hasChunkAt(marker)) continue;
            if (level.getBlockEntity(marker) instanceof ShopMarker shop && shop.enabled()) result.add(shop);
        }
        result.sort(Comparator.comparingDouble((ShopMarker shop) -> shop.entry().distSqr(pos))
            .thenComparing(ShopMarker::getBlockPos));
        return result;
    }

    ShopMarker at(ServerLevel level, BlockPos pos) {
        for (var shop : nearby(level, pos, 34)) if (shop.inside(pos)) return shop;
        return null;
    }

    boolean overlaps(ServerLevel level, ShopMarker origin, ShopMarker.Area target) {
        for (var shop : nearby(level, origin.getBlockPos(), 68)) {
            if (shop != origin && target.overlaps(shop.area())) return true;
        }
        return false;
    }

    void addPrinter(BlockPos pos) { printers.add(pos.immutable()); }
    void removePrinter(BlockPos pos) { printers.remove(pos); }

    List<TicketPrinter.Stock> printers(ServerLevel level, ShopMarker shop, BlockPos from) {
        return printers.stream().filter(shop::inside).filter(level::hasChunkAt)
            .map(level::getBlockEntity).filter(TicketPrinter.Stock.class::isInstance)
            .map(TicketPrinter.Stock.class::cast)
            .sorted(Comparator.comparingDouble((TicketPrinter.Stock printer) -> printer.getBlockPos().distSqr(from))
                .thenComparing(TicketPrinter.Stock::getBlockPos)).toList();
    }

    List<ShopDisplay> shelves(ServerLevel level, ShopMarker shop, BlockPos from) {
        List<ShopDisplay> result = new ArrayList<>();
        for (BlockPos pos : displays) {
            if (shop.inside(pos) && level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof ShopDisplay display) {
                result.add(display);
            }
        }
        result.sort(Comparator.comparingDouble((ShopDisplay display) -> display.getBlockPos().distSqr(from))
            .thenComparing(ShopDisplay::getBlockPos));
        return result;
    }
}
