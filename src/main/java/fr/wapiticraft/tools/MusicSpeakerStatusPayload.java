package fr.wapiticraft.tools;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record MusicSpeakerStatusPayload(String message) implements CustomPacketPayload {
    public static final Type<MusicSpeakerStatusPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "music_speaker_status"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MusicSpeakerStatusPayload> STREAM_CODEC =
        StreamCodec.of((buffer, payload) -> buffer.writeUtf(payload.message(), 256),
            buffer -> new MusicSpeakerStatusPayload(buffer.readUtf(256)));

    public MusicSpeakerStatusPayload {
        if (message == null) message = "";
        if (message.length() > 256) message = message.substring(0, 256);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
