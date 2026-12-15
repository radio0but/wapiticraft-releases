package fr.wapiticraft.tools;

import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

/** Client-only tint handlers; colors live on the instrument stack. */
@EventBusSubscriber(modid = WapiticraftTools.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class InstrumentColors {
    private InstrumentColors() {}

    @SubscribeEvent
    public static void registerBlocks(RegisterColorHandlersEvent.Block event) {
        event.register((state, world, pos, tintIndex) -> {
            if (world == null || pos == null) return 0xffffffff;
            if (state.getBlock() instanceof GuitarStandBlock
                && state.getValue(GuitarStandBlock.HALF) == DoubleBlockHalf.UPPER) pos = pos.below();
            int fallback = state.getBlock() instanceof GuitarStandBlock ? 0xffa83232 : 0xffa36a3d;
            if (world.getBlockEntity(pos) instanceof InstrumentStorageBlockEntity storage)
                return DyedItemColor.getOrDefault(storage.instrument(), fallback);
            return fallback;
        }, ModRegistry.GUITAR_STAND.get(), ModRegistry.DRUM_STAND.get(), ModRegistry.DRUM_KICK.get(), ModRegistry.DRUM_FLOOR_TOM.get());
    }

    @SubscribeEvent
    public static void registerItems(RegisterColorHandlersEvent.Item event) {
        event.register((stack, tintIndex) -> tintIndex == 1 ? DyedItemColor.getOrDefault(stack, 0xffa83232) : 0xffffffff,
            ModRegistry.ELECTRIC_GUITAR.get());
        event.register((stack, tintIndex) -> tintIndex == 0 ? DyedItemColor.getOrDefault(stack, 0xffa36a3d) : 0xffffffff,
            ModRegistry.DRUM_SNARE_ITEM.get(), ModRegistry.DRUM_MID_TOM_ITEM.get(), ModRegistry.DRUM_HIGH_TOM_ITEM.get(),
            ModRegistry.DRUM_LOW_TOM_ITEM.get(), ModRegistry.DRUM_KICK.get());
    }
}
