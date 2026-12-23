package fr.wapiticraft.settlers;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class ShopMarker extends BlockEntity {
    public static final int MIN_HEIGHT = 2, DEFAULT_HEIGHT = 3, MAX_HEIGHT = 8, MAX_SIDE = 21, MAX_DISTANCE = 25;
    public static final int HALL_MAX_SIDE = 48, HALL_MAX_DISTANCE = 72;
    public static int maxSide(ShopCategory group) { return group == ShopCategory.CONCERT_HALL ? HALL_MAX_SIDE : MAX_SIDE; }
    public static int maxDistance(ShopCategory group) { return group == ShopCategory.CONCERT_HALL ? HALL_MAX_DISTANCE : MAX_DISTANCE; }

    record Area(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        static Area from(BlockPos a, BlockPos b, int height) {
            return new Area(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()) + height - 1, Math.max(a.getZ(), b.getZ()));
        }
        boolean contains(BlockPos p) {
            return p.getX() >= minX && p.getX() <= maxX && p.getY() >= minY && p.getY() <= maxY
                && p.getZ() >= minZ && p.getZ() <= maxZ;
        }
        boolean overlaps(Area b) {
            return minX <= b.maxX && maxX >= b.minX && minY <= b.maxY && maxY >= b.minY && minZ <= b.maxZ && maxZ >= b.minZ;
        }
        int[] coordinates() { return new int[]{minX,minY,minZ,maxX,maxY,maxZ}; }
    }

    private UUID shopId = UUID.randomUUID();
    private UUID owner;
    private String name = "";
    private ShopCategory category = ShopCategory.GENERAL;
    // Positions are the accessible cells above the chosen floor.
    private BlockPos first, second, entry;
    private int height = DEFAULT_HEIGHT;
    private Area region;

    ShopMarker(BlockPos pos, BlockState state) { super(Settlers.SHOP_MARKER_ENTITY.get(), pos, state); }

    @Override public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server) {
            ShopDirectory.get(server).register(worldPosition, false);
            remember(server);
        }
    }

    @Override public void setRemoved() {
        if (level instanceof ServerLevel server) ShopDirectory.get(server).forget(worldPosition, false);
        super.setRemoved();
    }

    void placeBy(ServerPlayer player) { owner = player.getUUID(); setChanged(); }
    UUID shopId() { return shopId; }
    public String name() { return name; }
    public ShopCategory category() { return category; }
    BlockPos entry() { return entry; }
    int height() { return height; }
    Area area() { return region; }
    boolean enabled() { return category.enabled() && !name.isBlank() && region != null && entry != null && region.contains(entry); }
    boolean inside(BlockPos pos) { return enabled() && region.contains(pos); }
    boolean canEdit(ServerPlayer player) {
        return !player.isSpectator() && (owner == null || owner.equals(player.getUUID()) || player.hasPermissions(2));
    }

    void remember(ServerLevel server) {
        ShopZones.get(server).put(worldPosition, !name.isBlank() && region != null && entry != null && region.contains(entry) ? region : null);
    }

    String saveDetails(String value, ShopCategory group) {
        var trimmed = trimName(value);
        if (trimmed.isBlank()) return "empty_name";
        name = trimmed; category = group;
        updateSign();
        return "";
    }

    boolean usableFloor(BlockPos p) { return usableFloor(p,category); }
    boolean usableFloor(BlockPos p,ShopCategory group) {
        if (!validPoint(p,group) || !level.hasChunkAt(p)) return false;
        var floor = p.below();
        return level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
            && level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    String checkCorners(BlockPos a, BlockPos b) { return checkCorners(a,b,category); }
    String checkCorners(BlockPos a, BlockPos b,ShopCategory group) {
        if (!validPoint(a,group) || !validPoint(b,group)) return "too_far";
        if (a.getY() != b.getY()) return "same_floor";
        if (Math.abs(a.getX()-b.getX()) >= maxSide(group) || Math.abs(a.getZ()-b.getZ()) >= maxSide(group)) return "too_large";
        return "";
    }

    String checkZone(BlockPos a, BlockPos b, BlockPos e, int requestedHeight) { return checkZone(a,b,e,requestedHeight,category); }
    String checkZone(BlockPos a, BlockPos b, BlockPos e, int requestedHeight,ShopCategory group) {
        String error = checkCorners(a,b,group);
        if (!error.isEmpty()) return error;
        if (requestedHeight < MIN_HEIGHT || requestedHeight > MAX_HEIGHT) return "bad_height";
        if (!validPoint(e,group)) return "too_far";
        var area = Area.from(a, b, requestedHeight);
        if (e.getY() != a.getY() || !area.contains(e)) return "entrance_outside";
        if (level.isOutsideBuildHeight(area.maxY())) return "bad_height";
        if (!usableFloor(a,group) || !usableFloor(b,group) || !usableFloor(e,group)) return "floor_required";
        if (!level.getBlockState(e.above()).getCollisionShape(level,e.above()).isEmpty()) return "entrance_blocked";
        if (level instanceof ServerLevel server &&
                (ShopZones.get(server).overlaps(worldPosition, area) || ShopDirectory.get(server).overlaps(server, this, area))) return "overlap";
        return "";
    }

    String commit(String value, ShopCategory group, BlockPos a, BlockPos b, BlockPos e, int requestedHeight) {
        var trimmed = trimName(value);
        if (trimmed.isBlank()) return "empty_name";
        String error = checkZone(a,b,e,requestedHeight,group);
        if (!error.isEmpty()) return error;
        name = trimmed; category = group;
        first = a.immutable(); second = b.immutable(); entry = e.immutable(); height = requestedHeight;
        region = Area.from(a,b,height);
        updateSign();
        return "";
    }

    private boolean validPoint(BlockPos p,ShopCategory group) {
        return p != null && p.closerThan(worldPosition, maxDistance(group) + 0.01) && level != null
            && !level.isOutsideBuildHeight(p) && level.getWorldBorder().isWithinBounds(p);
    }

    private void updateSign() {
        setChanged();
        if (level instanceof ServerLevel server) {
            remember(server);
            server.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),Block.UPDATE_CLIENTS);
        }
    }

    static String trimName(String value) {
        String text = value.replaceAll("[\\p{Cntrl}§]", "").strip();
        return text.substring(0, text.offsetByCodePoints(0, Math.min(36, text.codePointCount(0, text.length()))));
    }

    private static BlockPos getPosition(CompoundTag tag, String key) {
        return tag.contains(key, Tag.TAG_LONG) ? BlockPos.of(tag.getLong(key)) : null;
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider provider) {
        super.loadAdditional(tag, provider);
        if (tag.hasUUID("ShopId")) shopId = tag.getUUID("ShopId");
        owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
        name = trimName(tag.getString("ShopName"));
        category = ShopCategory.parse(tag.getString("ShopCategory"));
        first = getPosition(tag, "First");
        second = getPosition(tag, "Second");
        entry = getPosition(tag, "Entry");
        height = tag.contains("Height", Tag.TAG_INT) ? Math.clamp(tag.getInt("Height"),MIN_HEIGHT,MAX_HEIGHT)
            : first != null && second != null ? 4 : DEFAULT_HEIGHT; // legacy regions included four levels
        region = first != null && second != null ? Area.from(first, second, height) : null;
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider provider) {
        super.saveAdditional(tag, provider);
        tag.putUUID("ShopId", shopId);
        if (owner != null) tag.putUUID("Owner", owner);
        tag.putString("ShopName", name);
        tag.putString("ShopCategory", category.key());
        tag.putInt("Height",height);
        if (first != null) tag.putLong("First", first.asLong());
        if (second != null) tag.putLong("Second", second.asLong());
        if (entry != null) tag.putLong("Entry", entry.asLong());
    }

    // World signage needs only these two fields, not owner or region data.
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider provider) {
        var tag = new CompoundTag();
        tag.putString("ShopName",name);
        tag.putString("ShopCategory",category.key());
        return tag;
    }

    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this, (entity, provider) -> getUpdateTag(provider));
    }
}
