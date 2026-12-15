package fr.wapiticraft.tools;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Transient server-authoritative drum hit for a seated, equipped player renderer. */
public record DrumHitAnimationPayload(UUID performer, long sequence, int drumIndex, int velocity)
    implements CustomPacketPayload {
    public static final Type<DrumHitAnimationPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "drum_hit_animation"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DrumHitAnimationPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
            buffer.writeUUID(payload.performer());
            buffer.writeVarLong(payload.sequence());
            buffer.writeVarInt(payload.drumIndex());
            buffer.writeByte(payload.velocity());
        }, buffer -> new DrumHitAnimationPayload(buffer.readUUID(), buffer.readVarLong(),
            buffer.readVarInt(), buffer.readUnsignedByte()));

    public DrumHitAnimationPayload {
        if (performer == null || sequence < 0 || drumIndex < 0 || drumIndex >= DrumRollDocument.DRUMS.size()
                || velocity < 1 || velocity > 127) {
            throw new IllegalArgumentException("Invalid drum hit animation payload");
        }
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
