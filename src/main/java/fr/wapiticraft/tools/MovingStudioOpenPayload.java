package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Server-authoritative request to open an interface on an interactive Create contraption block. */
public record MovingStudioOpenPayload(InterfaceType interfaceType, int contraptionEntityId, BlockPos localPos)
    implements CustomPacketPayload {
    public static final Type<MovingStudioOpenPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "moving_studio_open"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MovingStudioOpenPayload> STREAM_CODEC = StreamCodec.of(
        (buffer, payload) -> {
            buffer.writeVarInt(payload.interfaceType().ordinal());
            buffer.writeVarInt(payload.contraptionEntityId());
            buffer.writeBlockPos(payload.localPos());
        }, buffer -> {
            int ordinal = buffer.readVarInt();
            if (ordinal < 0 || ordinal >= InterfaceType.values().length) {
                throw new IllegalArgumentException("Unknown moving studio interface");
            }
            return new MovingStudioOpenPayload(InterfaceType.values()[ordinal], buffer.readVarInt(),
                buffer.readBlockPos());
        });

    public MovingStudioOpenPayload {
        if (interfaceType == null || localPos == null || contraptionEntityId < 0) {
            throw new IllegalArgumentException("Invalid moving studio target");
        }
        localPos = localPos.immutable();
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> handleClient(payload, context)));
    }

    private static void handleClient(MovingStudioOpenPayload payload, IPayloadContext context) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist != net.neoforged.api.distmarker.Dist.CLIENT) return;
        ClientSoundKit.openMovingStudioInterface(payload.interfaceType(), payload.contraptionEntityId(), payload.localPos());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public enum InterfaceType {
        COMPUTER,
        PIANO,
        MICROPHONE,
        SOUNDKIT,
        MIDI_SPEAKER,
        DRUM_ROLL,
        GUITAR_LINK
    }
}
