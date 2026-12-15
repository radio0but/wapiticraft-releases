package fr.wapiticraft.settlers;

import net.minecraft.util.StringRepresentable;

/** Appearance only. All variants share the same inventory, facing and automation ports. */
enum ShopShelfStyle implements StringRepresentable {
    RUSTIC("rustic"), LIGHT_OAK("light_oak"), STONE("stone"), COPPER("copper");

    private final String id;
    ShopShelfStyle(String id) { this.id = id; }
    @Override public String getSerializedName() { return id; }
}
