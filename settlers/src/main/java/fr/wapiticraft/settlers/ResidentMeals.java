package fr.wapiticraft.settlers;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

final class ResidentMeals {
    private static final ResourceLocation WHOLE_TURKEY=ResourceLocation.fromNamespaceAndPath("cnc","cooked_turkey");
    private static final TagKey<Item> YULE_POULTRY=TagKey.create(Registries.ITEM,ResourceLocation.fromNamespaceAndPath(Settlers.ID,"yule_poultry"));
    private ResidentMeals(){}
    static boolean roast(ItemStack item){return !item.isEmpty()&&BuiltInRegistries.ITEM.getKey(item.getItem()).equals(WHOLE_TURKEY);}
    static int nutrition(ItemStack item){
        var food=item.get(DataComponents.FOOD);
        return food!=null?Math.max(1,food.nutrition()):roast(item)?6:0;
    }
    static boolean edible(ItemStack item){return nutrition(item)>0;}
    static boolean yulePoultry(ItemStack item){return item.is(YULE_POULTRY)&&edible(item);}
}
