package fr.wapiticraft.tools;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Transient pressed-key mask for a piano carried by a moving Create contraption. */
public record PianoKeysAnimationPayload(StudioTarget piano, int activeMask) implements CustomPacketPayload {
    public static final Type<PianoKeysAnimationPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "piano_keys_animation"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PianoKeysAnimationPayload> STREAM_CODEC =
        StreamCodec.composite(StudioTarget.STREAM_CODEC, PianoKeysAnimationPayload::piano,
            net.minecraft.network.codec.ByteBufCodecs.VAR_INT, PianoKeysAnimationPayload::activeMask,
            PianoKeysAnimationPayload::new);

    public PianoKeysAnimationPayload {
        if (piano == null || !piano.isContraption() || activeMask < 0 || activeMask > 0xFFF)
            throw new IllegalArgumentException("Invalid mobile piano key mask");
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
