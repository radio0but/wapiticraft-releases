package fr.wapiticraft.settlers;

import java.util.EnumMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** Real purchased equipment: stored away from actual combat slots when not vigilant. */
final class CombatEquipment {
    static final EquipmentSlot[] ARMOR_SLOTS={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
    static boolean weapon(ItemStack s){return s.is(ItemTags.SWORDS)||s.is(ItemTags.AXES)||s.is(Items.MACE)||s.is(Items.BOW)||s.is(Items.TRIDENT);}
    static boolean arrow(ItemStack s){return s.is(Items.ARROW);}
    static boolean accepts(ItemStack s){return weapon(s)||s.getItem() instanceof ArmorItem||arrow(s);}
    static int weaponType(ItemStack s){return s.is(Items.BOW)?1:s.is(Items.MACE)||s.is(ItemTags.AXES)?2:0;}
    static int score(ItemStack s,EquipmentSlot slot){
        if(s.isEmpty())return -100;
        double[] value={0};
        s.forEachModifier(slot,(attribute,modifier)->{
            if(attribute.equals(Attributes.ATTACK_DAMAGE)||attribute.equals(Attributes.ARMOR)||attribute.equals(Attributes.ARMOR_TOUGHNESS))value[0]+=modifier.amount();
        });
        if(s.is(Items.BOW))value[0]=5;
        return (int)(value[0]*10)+Math.min(10,s.getMaxDamage()>0?10*(s.getMaxDamage()-s.getDamageValue())/s.getMaxDamage():0);
    }
    private final EnumMap<EquipmentSlot,ItemStack> armor=new EnumMap<>(EquipmentSlot.class);
    private int arrows;
    boolean ownsArmor(Resident r){for(var slot:ARMOR_SLOTS)if(!ownedArmor(r,slot).isEmpty())return true;return false;}
    ItemStack ownedArmor(Resident r,EquipmentSlot slot){var equipped=r.getItemBySlot(slot);return equipped.isEmpty()?armor.getOrDefault(slot,ItemStack.EMPTY):equipped;}
    boolean wantsArmor(Resident r,ItemStack item){
        if(!(item.getItem() instanceof ArmorItem a))return false;
        var slot=a.getEquipmentSlot();return score(item,slot)>score(ownedArmor(r,slot),slot);
    }
    boolean needsArmor(Resident r){for(var slot:ARMOR_SLOTS)if(ownedArmor(r,slot).isEmpty())return true;return false;}
    ItemStack storeArmor(Resident r,ItemStack bought){
        if(!wantsArmor(r,bought))return ItemStack.EMPTY;
        var slot=((ArmorItem)bought.getItem()).getEquipmentSlot();
        var prior=ownedArmor(r,slot);
        r.setItemSlot(slot,ItemStack.EMPTY);armor.put(slot,bought.copyWithCount(1));
        return prior;
    }
    void drawArmor(Resident r){for(var slot:ARMOR_SLOTS){var item=armor.get(slot);if(item!=null&&!item.isEmpty()&&r.getItemBySlot(slot).isEmpty()){armor.remove(slot);r.setItemSlot(slot,item);r.setDropChance(slot,0);}}}
    void stowArmor(Resident r){for(var slot:ARMOR_SLOTS){var item=r.getItemBySlot(slot);if(item.getItem() instanceof ArmorItem&&!armor.containsKey(slot)){armor.put(slot,item);r.setItemSlot(slot,ItemStack.EMPTY);}}}
    int arrows(){return arrows;}
    boolean addArrows(int count){if(count<=0||arrows>=32)return false;arrows=Math.min(32,arrows+count);return true;}
    boolean consumeArrow(){if(arrows<=0)return false;arrows--;return true;}
    CompoundTag save(Resident r){var tag=new CompoundTag();for(var slot:ARMOR_SLOTS){var item=armor.get(slot);if(item!=null&&!item.isEmpty())tag.put(slot.getName(),item.save(r.registryAccess()));}tag.putInt("Arrows",arrows);return tag;}
    void load(Resident r,CompoundTag tag){armor.clear();for(var slot:ARMOR_SLOTS){var item=ItemStack.parseOptional(r.registryAccess(),tag.getCompound(slot.getName()));if(item.getItem() instanceof ArmorItem a&&a.getEquipmentSlot()==slot)armor.put(slot,item);}arrows=Math.clamp(tag.getInt("Arrows"),0,32);}
}
