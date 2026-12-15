package fr.wapiticraft.tools;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/** Registry for seat props and drumsticks, kept separate from instrument playback APIs. */
public final class InstrumentSeatRegistry {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(WapiticraftTools.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(WapiticraftTools.MOD_ID);

    public static final Supplier<DrumSeatBlock> DRUM_SEAT = BLOCKS.register("drum_seat",
        () -> new DrumSeatBlock(BlockBehaviour.Properties.of().strength(1.0F).sound(SoundType.WOOD).noOcclusion()));
    public static final Supplier<Item> DRUM_SEAT_ITEM = ITEMS.register("drum_seat",
        () -> new BlockItem(DRUM_SEAT.get(), new Item.Properties()));
    public static final Supplier<PianoSeatBlock> PIANO_SEAT = BLOCKS.register("piano_seat",
        () -> new PianoSeatBlock(BlockBehaviour.Properties.of().strength(1.0F).sound(SoundType.WOOD).noOcclusion()));
    public static final Supplier<Item> PIANO_SEAT_ITEM = ITEMS.register("piano_seat",
        () -> new BlockItem(PIANO_SEAT.get(), new Item.Properties()));
    public static final Supplier<DrumsticksItem> DRUMSTICKS = ITEMS.register("drumsticks",
        () -> new DrumsticksItem(new Item.Properties().stacksTo(16)));

    private InstrumentSeatRegistry() {}

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
    }

    /** True only for a Wapiticraft instrument seat, independent of Create internals. */
    public static boolean isInstrumentSeat(Level level, BlockPos pos) {
        if (level == null || pos == null) return false;
        Block block = level.getBlockState(pos).getBlock();
        return block == DRUM_SEAT.get() || block == PIANO_SEAT.get();
    }

    public static boolean isDrumSeat(Level level, BlockPos pos) {
        return level != null && pos != null && level.getBlockState(pos).is(DRUM_SEAT.get());
    }

    public static boolean isPianoSeat(Level level, BlockPos pos) {
        return level != null && pos != null && level.getBlockState(pos).is(PIANO_SEAT.get());
    }

    /** Returns whether Create currently has a seat anchor at this instrument seat. */
    public static boolean isOccupied(Level level, BlockPos pos) {
        return isInstrumentSeat(level, pos)
            && com.simibubi.create.content.contraptions.actors.seat.SeatBlock.isSeatOccupied(level, pos);
    }

    /** Mounts one entity at an empty instrument seat on the logical server. */
    public static boolean sitDown(Level level, BlockPos pos, Entity passenger) {
        if (level == null || level.isClientSide || passenger == null || passenger.level() != level
                || passenger.isPassenger() || !isInstrumentSeat(level, pos) || isOccupied(level, pos)) return false;
        com.simibubi.create.content.contraptions.actors.seat.SeatBlock.sitDown(level, pos, passenger);
        return passenger.getVehicle() instanceof com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
    }
}
