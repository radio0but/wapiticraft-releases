package fr.wapiticraft.settlers;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.*;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import java.nio.charset.StandardCharsets;

final class SettlementFlag extends Block {
    SettlementFlag() {
        super(Properties.of().strength(1).sound(SoundType.WOOD).noOcclusion().pushReaction(PushReaction.BLOCK));
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.or(box(2,0,7,4,16,9), box(4,8,7,15,15,9));
    }

    private static long day(ServerLevel level) {
        return Math.max(0, level.getServer().overworld().getDayTime() / 24000L);
    }

    @Override protected void onPlace(BlockState state, Level world, BlockPos pos, BlockState previous, boolean moving) {
        if (world instanceof ServerLevel level && !previous.is(this)) {
            var colony = Colony.get(level);
            // A new placement here must not inherit a former block's calendar.
            colony.remove(level,pos);
            colony.clearRetired(level,pos);
            colony.register(level, pos, day(level));
            level.scheduleTick(pos, this, 1);
        }
    }

    @Override protected void onRemove(BlockState state, Level world, BlockPos pos, BlockState next, boolean moving) {
        if(world instanceof ServerLevel level&&!next.is(this)){
            Colony.get(level).remove(level,pos);
            Colony.get(level).clearRetired(level,pos);
        }
        super.onRemove(state, world, pos, next, moving);
    }

    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        long today = day(level);
        var colony = Colony.get(level);
        if(colony.isRetired(level,pos)){level.removeBlock(pos,false);return;}
        var campaign = colony.register(level, pos, today);
        if (campaign.expired(pos.asLong(), today)) {
            level.removeBlock(pos, false);
            return;
        }
        // The former world-wide registry did not forget manually broken flags.
        // Every candidate is in this already-loaded chunk, so do not keep a ghost as leader.
        var active = campaign.active(today);
        while (active.isPresent() && !level.getBlockState(BlockPos.of(active.getAsLong())).is(this)) {
            colony.remove(level, BlockPos.of(active.getAsLong()));
            active = campaign.active(today);
        }
        if (campaign.canArrive(pos.asLong(), today) && arrive(level, pos, today, random)) {
            campaign.recordArrival(today);
            colony.setDirty();
        }
        level.scheduleTick(pos, this, 20);
    }

    private boolean arrive(ServerLevel level, BlockPos pos, long day, RandomSource random) {
        long chunk = new ChunkPos(pos).toLong();
        UUID id = UUID.nameUUIDFromBytes(("wapiticraft_settlers:" + level.getSeed() + ":"
            + level.dimension().location() + ":" + chunk + ":" + day + ":" + CivicBook.get(level).epoch()).getBytes(StandardCharsets.UTF_8));
        if (level.getEntity(id) != null) return true;
        Resident resident = Settlers.RESIDENT.get().create(level);
        if (resident == null) return false;
        List<BlockPos> spots = new ArrayList<>();
        BlockPos.betweenClosed(pos.offset(-3,-1,-3), pos.offset(3,1,3)).forEach(p -> spots.add(p.immutable()));
        // Try unoccupied ground in a different order each visit; never load a remote chunk.
        while (!spots.isEmpty()) {
            int i = random.nextInt(spots.size());
            BlockPos feet = spots.get(i);
            spots.set(i, spots.getLast());
            spots.removeLast();
            if (feet.equals(pos) || !level.hasChunkAt(feet) || !level.getWorldBorder().isWithinBounds(feet)
                    || !level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP)
                    || !level.getFluidState(feet).isEmpty() || !level.getFluidState(feet.above()).isEmpty()) continue;
            resident.moveTo(feet.getX()+0.5, feet.getY(), feet.getZ()+0.5, 0, 0);
            AABB bounds = resident.getBoundingBox();
            if (level.noCollision(resident, bounds) && level.getEntities(resident, bounds).isEmpty()
                    && level.getEntitiesOfClass(Resident.class, bounds.inflate(.60D, 0, .60D)).isEmpty()) {
                resident.setUUID(id);
                return level.addFreshEntity(resident);
            }
        }
        return false;
    }
}
