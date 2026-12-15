package fr.wapiticraft.tools;

import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import fr.wapiticraft.tools.api.DrumRollHitEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Sends hit pulses only to players actively seated at the drum kit with Toolkit drumsticks. */
public final class DrumPlayerAnimation {
    private static final ResourceLocation DRUM_SEAT_ID = ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drum_seat");
    private static final ResourceLocation DRUMSTICKS_ID = ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "drumsticks");
    private static final double TRACKING_RANGE = 64.0;
    private static final Map<UUID, AtomicLong> SEQUENCES = new ConcurrentHashMap<>();

    private DrumPlayerAnimation() {}

    public static void register() {
        NeoForge.EVENT_BUS.addListener(DrumPlayerAnimation::onDrumHit);
        NeoForge.EVENT_BUS.addListener(DrumPlayerAnimation::onPlayerLogout);
    }

    private static void onDrumHit(DrumRollHitEvent event) {
        for (ServerPlayer player : event.level().players()) {
            if (event.target().isContraption() || !isDrumming(player)
                    || !DrumMatBlock.isSeatForMat(event.level(), seatPosition(player), event.drumMatPos())) continue;

            long sequence = SEQUENCES.computeIfAbsent(player.getUUID(), ignored -> new AtomicLong()).incrementAndGet();
            DrumHitAnimationPayload payload = new DrumHitAnimationPayload(player.getUUID(), sequence,
                event.drumIndex(), event.velocity());
            for (ServerPlayer observer : event.level().players()) {
                if (observer.distanceToSqr(player) <= TRACKING_RANGE * TRACKING_RANGE)
                    PacketDistributor.sendToPlayer(observer, payload);
            }
        }
    }

    public static boolean isDrumming(Player player) {
        if (!player.isPassenger() || !(player.getVehicle() instanceof SeatEntity seat)) return false;
        BlockPos pos = BlockPos.containing(seat.getX(), seat.getY(), seat.getZ());
        if (!DRUM_SEAT_ID.equals(BuiltInRegistries.BLOCK.getKey(player.level().getBlockState(pos).getBlock()))) return false;
        return isDrumsticks(player.getMainHandItem());
    }

    private static BlockPos seatPosition(Player player) {
        SeatEntity seat = (SeatEntity) player.getVehicle();
        return BlockPos.containing(seat.getX(), seat.getY(), seat.getZ());
    }

    static boolean isDrumsticks(ItemStack stack) {
        return stack != null && !stack.isEmpty() && DRUMSTICKS_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SEQUENCES.remove(event.getEntity().getUUID());
    }
}
