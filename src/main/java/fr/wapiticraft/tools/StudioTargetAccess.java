package fr.wapiticraft.tools;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** Resolves and validates static-world or Create-contraption studio targets on the server. */
public final class StudioTargetAccess {
    // The computer stores up to 8 MiB of MIDI assets plus its project and block-entity metadata.
    private static final int MAX_TARGET_TAG_BYTES = 9 * 1024 * 1024;

    private StudioTargetAccess() {}

    /**
     * Resolve a target only in the player's current dimension, require the requested block state,
     * and enforce distance from the block's current (moving) world position.
     */
    public static Optional<Resolved> resolve(ServerPlayer player, StudioTarget target,
                                             Predicate<BlockState> expectedState, double maxDistance) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(expectedState, "expectedState");
        if (!Double.isFinite(maxDistance) || maxDistance < 0) return Optional.empty();

        ServerLevel level = player.serverLevel();
        if (!target.isContraption()) {
            BlockPos pos = target.position();
            if (!level.hasChunkAt(pos)) return Optional.empty();
            BlockState state = level.getBlockState(pos);
            if (!expectedState.test(state) || player.distanceToSqr(pos.getX() + .5, pos.getY() + .5,
                pos.getZ() + .5) > maxDistance * maxDistance) return Optional.empty();
            return Optional.of(new Resolved(level, pos, Vec3.atCenterOf(pos), state, null, null));
        }

        Entity found = level.getEntity(target.contraptionId());
        if (!(found instanceof AbstractContraptionEntity moving) || moving.isRemoved()) return Optional.empty();
        Contraption contraption = moving.getContraption();
        if (contraption == null) return Optional.empty();
        BlockPos localPos = target.position();
        Map<BlockPos, StructureBlockInfo> blocks = contraption.getBlocks();
        StructureBlockInfo blockInfo = blocks.get(localPos);
        if (blockInfo == null || !expectedState.test(blockInfo.state())) return Optional.empty();

        Vec3 worldCenter = moving.toGlobalVector(new Vec3(localPos.getX() + .5, localPos.getY() + .5,
            localPos.getZ() + .5), 1.0F);
        if (player.distanceToSqr(worldCenter) > maxDistance * maxDistance) return Optional.empty();
        return Optional.of(new Resolved(level, localPos, worldCenter, blockInfo.state(), moving, blockInfo));
    }

    /** Resolves a target inside a specific server level without player-distance validation. */
    public static Optional<Resolved> resolveTargetEntity(ServerLevel level, StudioTarget target) {
        if (level == null || target == null || !target.isContraption()) return Optional.empty();
        Entity found = level.getEntity(target.contraptionId());
        if (!(found instanceof AbstractContraptionEntity moving) || moving.isRemoved()
            || moving.getContraption() == null) return Optional.empty();
        StructureBlockInfo info = moving.getContraption().getBlocks().get(target.position());
        if (info == null) return Optional.empty();
        Vec3 center = moving.toGlobalVector(Vec3.atCenterOf(target.position()), 1.0F);
        return Optional.of(new Resolved(level, target.position(), center, info.state(), moving, info));
    }

    /** Resolved server-side target. Mobile block entity data is the contraption's captured NBT. */
    public static final class Resolved {
        private final ServerLevel level;
        private final BlockPos position;
        private final Vec3 worldCenter;
        private final BlockState state;
        private final AbstractContraptionEntity movingEntity;
        private final StructureBlockInfo blockInfo;

        private Resolved(ServerLevel level, BlockPos position, Vec3 worldCenter, BlockState state,
                         AbstractContraptionEntity movingEntity, StructureBlockInfo blockInfo) {
            this.level = level;
            this.position = position.immutable();
            this.worldCenter = worldCenter;
            this.state = state;
            this.movingEntity = movingEntity;
            this.blockInfo = blockInfo;
        }

        public ServerLevel level() { return level; }
        /** World position for stationary targets; local position for contraption targets. */
        public BlockPos position() { return position; }
        public Vec3 worldCenter() { return worldCenter; }
        public BlockState blockState() { return state; }
        public boolean isContraption() { return movingEntity != null; }
        public AbstractContraptionEntity contraptionEntity() { return movingEntity; }

        /** Returns a defensive copy of a mobile block's captured block-entity NBT, if present. */
        public Optional<CompoundTag> readBlockEntityTag() {
            if (blockInfo != null) {
                StructureBlockInfo latest = movingEntity.getContraption() == null ? null
                    : movingEntity.getContraption().getBlocks().get(position);
                CompoundTag tag = latest == null ? null : latest.nbt();
                return tag == null ? Optional.empty() : Optional.of(tag.copy());
            }
            BlockEntity blockEntity = level.getBlockEntity(position);
            return blockEntity == null ? Optional.empty()
                : Optional.of(blockEntity.saveWithFullMetadata(level.registryAccess()));
        }

        /**
         * Safely updates captured mobile block-entity NBT. Create's public setBlock API stores the
         * replacement StructureBlockInfo in the contraption and broadcasts its state; it does not
         * broadcast NBT. A custom Wapiticraft sync payload is still required for live client UI updates.
         * Stationary block entities should be updated through their typed setters instead.
         */
        public boolean updateBlockEntityTag(UnaryOperator<CompoundTag> update) {
            Objects.requireNonNull(update, "update");
            if (movingEntity == null || movingEntity.getContraption() == null || blockInfo == null) return false;
            StructureBlockInfo latest = movingEntity.getContraption().getBlocks().get(position);
            if (latest == null || latest.nbt() == null || latest.state().getBlock() != state.getBlock()) return false;
            CompoundTag previous = latest.nbt().copy();
            CompoundTag replacement = update.apply(previous.copy());
            if (replacement == null) return false;
            replacement = replacement.copy();
            if (replacement.sizeInBytes() > MAX_TARGET_TAG_BYTES) return false;

            // NBT identity and local coordinates are owned by Create; a caller may only change data fields.
            preserveReserved(previous, replacement, "id");
            preserveReserved(previous, replacement, "x");
            preserveReserved(previous, replacement, "y");
            preserveReserved(previous, replacement, "z");
            StructureBlockInfo changed = new StructureBlockInfo(latest.pos(), latest.state(), replacement);
            movingEntity.setBlock(position, changed);
            return true;
        }

        private static void preserveReserved(CompoundTag before, CompoundTag after, String key) {
            if (before.contains(key)) after.put(key, before.get(key).copy());
            else after.remove(key);
        }
    }
}
