package fr.wapiticraft.tools;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Legacy wire payload retained so a new client can join a server running an older Toolkit JAR. */
public record GuitaristAnimationPayload(UUID player, boolean connected, float activity)
    implements CustomPacketPayload {
    public static final Type<GuitaristAnimationPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "guitarist_animation"));
    public static final StreamCodec<RegistryFriendlyByteBuf, GuitaristAnimationPayload> STREAM_CODEC = StreamCodec.of(
        (buffer, payload) -> {
            buffer.writeUUID(payload.player());
            buffer.writeBoolean(payload.connected());
            buffer.writeFloat(payload.activity());
        },
        buffer -> new GuitaristAnimationPayload(buffer.readUUID(), buffer.readBoolean(), buffer.readFloat()));

    public GuitaristAnimationPayload {
        if (player == null || !Float.isFinite(activity)) throw new IllegalArgumentException("Invalid guitarist animation state");
        activity = Math.max(0.0F, Math.min(1.0F, activity));
        if (!connected) activity = 0.0F;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
