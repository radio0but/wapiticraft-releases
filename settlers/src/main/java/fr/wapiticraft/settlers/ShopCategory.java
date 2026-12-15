package fr.wapiticraft.settlers;

import java.util.Locale;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public enum ShopCategory {
    GROCER, BOOKS, GENERAL, DECOR, MUSIC, EQUIPMENT, RESTAURANT, BOX_OFFICE, CONCERT_HALL;

    public String key() { return name().toLowerCase(Locale.ROOT); }

    public static ShopCategory parse(String value) {
        for (var category : values()) if (category.key().equals(value)) return category;
        return GENERAL;
    }

    public boolean enabled(){return this!=BOX_OFFICE&&this!=CONCERT_HALL||ShowBridge.available();}
    private TagKey<Item> tag() {
        return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(Settlers.ID, "shop/" + key()));
    }

    /** General shelves accept anything, but a supplies shopper only seeks actual supplies. */
    public boolean desired(ItemStack stack) {
        return this==GENERAL ? !stack.isEmpty()&&!stack.has(DataComponents.FOOD)&&stack.is(tag()) : accepts(stack);
    }

    public boolean accepts(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return switch (this) {
            case GENERAL -> true;
            case GROCER, RESTAURANT -> stack.has(DataComponents.FOOD);
            case BOX_OFFICE -> stack.is(Settlers.SHOW_TICKET.get());
            case CONCERT_HALL -> false;
            case MUSIC -> stack.has(DataComponents.JUKEBOX_PLAYABLE) || stack.is(tag());
            case EQUIPMENT -> stack.is(net.minecraft.tags.ItemTags.SWORDS);
            case BOOKS, DECOR -> stack.is(tag());
        };
    }
}
