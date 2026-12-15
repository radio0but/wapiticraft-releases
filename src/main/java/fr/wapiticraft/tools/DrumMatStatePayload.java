package fr.wapiticraft.tools;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.LinkedHashSet;

/** Initial server-owned drum pattern sent to a player opening an amp on a drum mat. */
public record DrumMatStatePayload(StudioTarget target, int tempo, int bars,
                                 List<DrumRollDocument.Hit> hits, boolean playing, boolean loop,
                                 long tickPosition, List<Integer> drumIndices)
    implements CustomPacketPayload {
    public static final Type<DrumMatStatePayload> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, "drum_mat_state"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DrumMatStatePayload> STREAM_CODEC = StreamCodec.of(
        (buffer, payload) -> {
            StudioTarget.STREAM_CODEC.encode(buffer, payload.target());
            buffer.writeVarInt(payload.tempo());
            buffer.writeVarInt(payload.bars());
            buffer.writeVarInt(payload.hits().size());
            for (DrumRollDocument.Hit hit : payload.hits()) {
                buffer.writeVarInt(hit.bar());
                buffer.writeByte(hit.step());
                buffer.writeByte(hit.drumIndex());
                buffer.writeByte(hit.velocity());
            }
            buffer.writeBoolean(payload.playing());
            buffer.writeBoolean(payload.loop());
            buffer.writeVarLong(payload.tickPosition());
            buffer.writeByte(payload.drumIndices().size());
            for (int drumIndex : payload.drumIndices()) buffer.writeByte(drumIndex);
        },
        buffer -> {
            StudioTarget target = StudioTarget.STREAM_CODEC.decode(buffer);
            int tempo = buffer.readVarInt();
            int bars = buffer.readVarInt();
            int count = buffer.readVarInt();
            if (count < 0 || count > DrumMatControlPayload.MAX_HITS) {
                throw new IllegalArgumentException("Too many drum hits");
            }
            List<DrumRollDocument.Hit> hits = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                hits.add(new DrumRollDocument.Hit(buffer.readVarInt(), buffer.readUnsignedByte(),
                    buffer.readUnsignedByte(), buffer.readUnsignedByte()));
            }
            boolean playing = buffer.readBoolean();
            boolean loop = buffer.readBoolean();
            long tickPosition = buffer.readVarLong();
            int laneCount = buffer.readUnsignedByte();
            if (laneCount > DrumRollDocument.DRUMS.size()) throw new IllegalArgumentException("Too many drum lanes");
            List<Integer> drumIndices = new ArrayList<>(laneCount);
            for (int i = 0; i < laneCount; i++) drumIndices.add((int) buffer.readUnsignedByte());
            return new DrumMatStatePayload(target, tempo, bars, hits, playing, loop, tickPosition, drumIndices);
        });

    public DrumMatStatePayload {
        if (target == null) throw new IllegalArgumentException("Drum tile is required");
        hits = List.copyOf(hits == null ? List.of() : hits);
        if (hits.size() > DrumMatControlPayload.MAX_HITS) throw new IllegalArgumentException("Too many drum hits");
        new DrumRollDocument(tempo, bars, hits);
        long maxTicks = (long) bars * PianoRollDocument.TICKS_PER_BAR;
        if (tickPosition < 0 || tickPosition > maxTicks) {
            throw new IllegalArgumentException("Invalid drum playhead position");
        }
        Collection<Integer> uniqueLanes = new LinkedHashSet<>(drumIndices == null ? List.of() : drumIndices);
        if (uniqueLanes.size() > DrumRollDocument.DRUMS.size()
            || uniqueLanes.stream().anyMatch(index -> index == null || index < 0 || index >= DrumRollDocument.DRUMS.size())) {
            throw new IllegalArgumentException("Invalid available drum lane");
        }
        drumIndices = List.copyOf(uniqueLanes);
    }

    public DrumMatStatePayload(net.minecraft.core.BlockPos mat, int tempo, int bars,
                               List<DrumRollDocument.Hit> hits, boolean playing, boolean loop,
                               long tickPosition, List<Integer> drumIndices) {
        this(StudioTarget.world(mat), tempo, bars, hits, playing, loop, tickPosition, drumIndices);
    }

    public DrumMatStatePayload(StudioTarget target, DrumRollDocument pattern, boolean playing, boolean loop,
                               long tickPosition, Collection<Integer> drumIndices) {
        this(target, pattern.tempoBpm(), pattern.bars(), pattern.hits(), playing, loop, tickPosition,
            List.copyOf(drumIndices));
    }

    public DrumMatStatePayload(net.minecraft.core.BlockPos mat, DrumRollDocument pattern, boolean playing, boolean loop,
                               long tickPosition, Collection<Integer> drumIndices) {
        this(StudioTarget.world(mat), pattern, playing, loop, tickPosition, drumIndices);
    }

    /** Compatibility accessor for stationary integrations. */
    public net.minecraft.core.BlockPos mat() { return target.position(); }

    public DrumRollDocument pattern() {
        return new DrumRollDocument(tempo, bars, hits);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
