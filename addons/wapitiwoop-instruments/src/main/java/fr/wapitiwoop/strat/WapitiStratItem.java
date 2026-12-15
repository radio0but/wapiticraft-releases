package fr.wapitiwoop.strat;

import fr.wapiticraft.tools.api.GuitarInstrument;
import net.minecraft.world.item.Item;

/** Distinct addon instrument; Toolkit supplies the existing input, routing and amp protocol. */
public final class WapitiStratItem extends Item implements GuitarInstrument {
    public WapitiStratItem(Properties properties) { super(properties); }
}
