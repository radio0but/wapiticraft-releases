package fr.wapiticraft.tools;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Client requests to edit and control the drum pattern stored on one rug tile. */
public record DrumMatControlPayload(StudioTarget target, Action action, boolean loop, int tempo, int bars,
                                    List<DrumRollDocument.Hit> hits) implements CustomPacketPayload {
    public static final int MAX_HITS = DrumRollDocument.MAX_BARS * DrumRollDocument.STEPS_PER_BAR
        * DrumRollDocument.DRUMS.size();
    public static final Type<DrumMatControlPayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "drum_mat_control"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DrumMatControlPayload> STREAM_CODEC = StreamCodec.of(
        (buffer, payload) -> {
            StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
            buffer.writeByte(payload.action().ordinal());
            buffer.writeBoolean(payload.loop());
            buffer.writeVarInt(payload.tempo());
            buffer.writeVarInt(payload.bars());
            buffer.writeVarInt(payload.hits().size());
            for (DrumRollDocument.Hit hit : payload.hits()) {
                buffer.writeVarInt(hit.bar());
                buffer.writeByte(hit.step());
                buffer.writeByte(hit.drumIndex());
                buffer.writeByte(hit.velocity());
            }
        },
        buffer -> {
            StudioTarget target = StudioTarget.STREAM_CODEC.decode(buffer);
            int actionId = buffer.readUnsignedByte();
            if (actionId >= Action.values().length) throw new IllegalArgumentException("Unknown drum control action");
            boolean loop = buffer.readBoolean();
            int tempo = buffer.readVarInt();
            int bars = buffer.readVarInt();
            int count = buffer.readVarInt();
            if (count < 0 || count > MAX_HITS) throw new IllegalArgumentException("Too many drum hits");
            List<DrumRollDocument.Hit> hits = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                hits.add(new DrumRollDocument.Hit(buffer.readVarInt(), buffer.readUnsignedByte(),
                    buffer.readUnsignedByte(), buffer.readUnsignedByte()));
            }
            return new DrumMatControlPayload(target, Action.values()[actionId], loop, tempo, bars, hits);
        });

    public DrumMatControlPayload {
        if (target == null || action == null) throw new IllegalArgumentException("Drum tile and action are required");
        hits = List.copyOf(hits == null ? List.of() : hits);
        if (hits.size() > MAX_HITS) throw new IllegalArgumentException("Too many drum hits");
        // Validate even controls with no hits so malformed values never reach server handlers.
        DrumRollDocument validated = new DrumRollDocument(tempo, bars, hits);
        if (action != Action.SET_PATTERN && action != Action.PLAY && action != Action.UPDATE_PLAYBACK
            && !hits.isEmpty()) throw new IllegalArgumentException("Control action cannot include pattern data");
    }

    public DrumMatControlPayload(net.minecraft.core.BlockPos mat, Action action, boolean loop, int tempo, int bars,
                                 List<DrumRollDocument.Hit> hits) {
        this(StudioTarget.world(mat), action, loop, tempo, bars, hits);
    }

    public static DrumMatControlPayload forPattern(StudioTarget target, Action action, boolean loop,
                                                   DrumRollDocument pattern) {
        return new DrumMatControlPayload(target, action, loop, pattern.tempoBpm(), pattern.bars(), pattern.hits());
    }

    public static DrumMatControlPayload forPattern(net.minecraft.core.BlockPos mat, Action action, boolean loop,
                                                   DrumRollDocument pattern) {
        return forPattern(StudioTarget.world(mat), action, loop, pattern);
    }

    /** Compatibility accessor for stationary integrations. */
    public net.minecraft.core.BlockPos mat() {
        return target.position();
    }

    public DrumRollDocument pattern() {
        return new DrumRollDocument(tempo, bars, hits);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public enum Action {
        SET_PATTERN,
        PLAY,
        UPDATE_PLAYBACK,
        STOP
    }
}
