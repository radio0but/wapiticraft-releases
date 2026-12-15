package fr.wapiticraft.tools;

import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import fr.wapiticraft.tools.api.PianoNoteEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Emits short client pose pulses for players seated at a piano receiving linked sequencer notes. */
public final class PianoPlayerAnimation {
    private static final ResourceLocation PIANO_SEAT_ID = ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "piano_seat");
    private static final double TRACKING_RANGE = 64.0;
    private static final Map<UUID, AtomicLong> SEQUENCES = new ConcurrentHashMap<>();
    private static final Map<UUID, Set<String>> ACTIVE_VOICES = new ConcurrentHashMap<>();

    private PianoPlayerAnimation() {}

    public static void register() {
        NeoForge.EVENT_BUS.addListener(PianoPlayerAnimation::onPianoNote);
        NeoForge.EVENT_BUS.addListener(PianoPlayerAnimation::onPlayerLogout);
    }

    private static void onPianoNote(PianoNoteEvent event) {
        for (ServerPlayer player : event.level().players()) {
            Set<String> voices = ACTIVE_VOICES.computeIfAbsent(player.getUUID(), ignored -> new HashSet<>());
            if (!event.noteOn()) {
                voices.remove(event.voiceId());
                continue;
            }
            if (!isPianistAtPiano(player, event.pianoPos())) continue;
            if (!voices.add(event.voiceId())) continue;

            long sequence = SEQUENCES.computeIfAbsent(player.getUUID(), ignored -> new AtomicLong()).incrementAndGet();
            PianoNoteAnimationPayload payload = new PianoNoteAnimationPayload(player.getUUID(), sequence,
                event.pitchClass(), event.velocity());
            for (ServerPlayer observer : event.level().players()) {
                if (observer.distanceToSqr(player) <= TRACKING_RANGE * TRACKING_RANGE)
                    PacketDistributor.sendToPlayer(observer, payload);
            }
        }
    }

    public static boolean isPianist(Player player) {
        if (!player.isPassenger() || !(player.getVehicle() instanceof SeatEntity seat)) return false;
        BlockPos pos = BlockPos.containing(seat.getX(), seat.getY(), seat.getZ());
        return PIANO_SEAT_ID.equals(BuiltInRegistries.BLOCK.getKey(player.level().getBlockState(pos).getBlock()));
    }

    private static boolean isPianistAtPiano(Player player, BlockPos pianoPos) {
        if (!isPianist(player)) return false;
        SeatEntity seat = (SeatEntity) player.getVehicle();
        BlockPos seatPos = BlockPos.containing(seat.getX(), seat.getY(), seat.getZ());
        BlockState seatState = player.level().getBlockState(seatPos);
        Direction towardPiano = seatState.getValue(PianoSeatBlock.FACING);
        BlockPos adjacentPiano = seatPos.relative(towardPiano);
        if (!player.level().hasChunkAt(adjacentPiano)) return false;
        BlockState pianoState = player.level().getBlockState(adjacentPiano);
        return adjacentPiano.equals(pianoPos) && pianoState.is(ModRegistry.PIANO.get())
            && pianoState.getValue(PianoBlock.HALF) == DoubleBlockHalf.LOWER;
    }

    private static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        SEQUENCES.remove(id);
        ACTIVE_VOICES.remove(id);
    }
}
