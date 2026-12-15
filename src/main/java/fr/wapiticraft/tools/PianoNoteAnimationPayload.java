package fr.wapiticraft.tools;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** A brief piano note pulse for a player seated at the corresponding piano. */
public record PianoNoteAnimationPayload(UUID performer, long sequence, int pitchClass, int velocity)
    implements CustomPacketPayload {
    public static final Type<PianoNoteAnimationPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "piano_note_animation"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PianoNoteAnimationPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> {
            buffer.writeUUID(payload.performer());
            buffer.writeVarLong(payload.sequence());
            buffer.writeByte(payload.pitchClass());
            buffer.writeByte(payload.velocity());
        }, buffer -> new PianoNoteAnimationPayload(buffer.readUUID(), buffer.readVarLong(),
            buffer.readUnsignedByte(), buffer.readUnsignedByte()));

    public PianoNoteAnimationPayload {
        if (performer == null || sequence < 0 || pitchClass < 0 || pitchClass > 11
                || velocity < 1 || velocity > 127) {
            throw new IllegalArgumentException("Invalid piano note animation payload");
        }
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
