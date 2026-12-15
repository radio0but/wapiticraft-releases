package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.Entity;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;

import java.util.Objects;
import java.util.UUID;

/**
 * Stable address for a studio block. Fixed-world targets use a dimension-local world position;
 * moving targets use the owning Create contraption UUID and a contraption-local position.
 */
public record StudioTarget(Kind kind, UUID contraptionId, BlockPos position) {
    public enum Kind { WORLD, CONTRAPTION }

    public static final StreamCodec<RegistryFriendlyByteBuf, StudioTarget> STREAM_CODEC = StreamCodec.of(
        (buffer, target) -> {
            buffer.writeByte(target.kind().ordinal());
            if (target.isContraption()) buffer.writeUUID(target.contraptionId());
            buffer.writeBlockPos(target.position());
        }, buffer -> {
            int kindId = buffer.readUnsignedByte();
            if (kindId >= Kind.values().length) throw new IllegalArgumentException("Invalid studio target kind");
            Kind kind = Kind.values()[kindId];
            UUID entityId = kind == Kind.CONTRAPTION ? buffer.readUUID() : null;
            return new StudioTarget(kind, entityId, buffer.readBlockPos());
        });

    public StudioTarget {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(position, "position");
        position = position.immutable();
        if ((kind == Kind.CONTRAPTION) != (contraptionId != null)) {
            throw new IllegalArgumentException("Contraption targets require exactly one contraption UUID");
        }
    }

    public static StudioTarget world(BlockPos worldPosition) {
        return new StudioTarget(Kind.WORLD, null, worldPosition);
    }

    public static StudioTarget contraption(UUID contraptionId, BlockPos localPosition) {
        return new StudioTarget(Kind.CONTRAPTION, Objects.requireNonNull(contraptionId), localPosition);
    }

    /** Builds a mobile target from a Create contraption entity hit by a client interaction. */
    public static StudioTarget fromClientEntity(Entity entity, BlockPos localPosition) {
        if (!(entity instanceof AbstractContraptionEntity)) {
            throw new IllegalArgumentException("Entity is not a Create contraption");
        }
        return contraption(entity.getUUID(), localPosition);
    }

    public boolean isContraption() {
        return kind == Kind.CONTRAPTION;
    }

}
