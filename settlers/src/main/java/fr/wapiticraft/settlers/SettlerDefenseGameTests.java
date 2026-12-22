package fr.wapiticraft.settlers;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("wapiticraft_defense_qa")
@PrefixGameTestTemplate(false)
public final class SettlerDefenseGameTests {
    @GameTest(template="household",timeoutTicks=180)
    public static void armedResidentDistinguishesVigilanceFromCombat(GameTestHelper h){
        var level=h.getLevel();
        level.getServer().setDifficulty(Difficulty.EASY,true);
        var resident=Settlers.RESIDENT.get().create(level);
        h.assertTrue(resident!=null,"Resident fixture");
        var at=h.absolutePos(new BlockPos(2,1,3));
        resident.moveTo(at.getX()+.5,at.getY(),at.getZ()+.5,0,0);
        resident.setNoAi(true);
        level.addFreshEntity(resident);
        // Old saves have the sword in the real main hand; migrate without losing durability.
        var sword=new ItemStack(Items.IRON_SWORD);sword.setDamageValue(7);
        resident.setItemSlot(EquipmentSlot.MAINHAND,sword);
        resident.yuleDancing(true);
        var zombie=EntityType.ZOMBIE.create(level);
        h.assertTrue(zombie!=null,"Zombie fixture");
        zombie.setNoAi(true);zombie.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));
        zombie.moveTo(at.getX()+9.5,at.getY(),at.getZ()+.5,0,0);
        level.addFreshEntity(zombie);
        var health=zombie.getHealth();
        h.runAfterDelay(12,()->{
            h.assertTrue(resident.hasDefenseSword()&&resident.getMainHandItem().isEmpty(),"Old equipped sword migrated while dancing");
            h.assertTrue(resident.yuleDancing(),"No monster disrupts dance");
            var tag=new CompoundTag();resident.addAdditionalSaveData(tag);
            var restored=Settlers.RESIDENT.get().create(level);
            restored.readAdditionalSaveData(tag);
            h.assertTrue(restored.hasDefenseSword()&&restored.getMainHandItem().isEmpty(),"Sheathed sword survives save and load");
            h.assertTrue(!resident.stowPurchasedSword(new ItemStack(Items.DIAMOND_SWORD)),"No second sword purchase when sheathed");
            zombie.moveTo(at.getX()+5.0,at.getY(),at.getZ()+.5,0,0);
        });
        h.runAfterDelay(28,()->{
            h.assertTrue(resident.getMainHandItem().is(Items.IRON_SWORD)&&resident.getMainHandItem().getDamageValue()==7,"Draw same actual worn sword at outer radius");
            h.assertTrue(zombie.getHealth()==health,"No damage at the outer radius");
            zombie.moveTo(at.getX()+9.5,at.getY(),at.getZ()+.5,0,0);
        });
        h.runAfterDelay(45,()->{
            h.assertTrue(resident.getMainHandItem().isEmpty()&&resident.hasDefenseSword(),"Threat retreats: sword sheathed without combat");
            h.assertTrue(zombie.getHealth()==health,"No attack on retreat");
            resident.setNoAi(false);
            zombie.moveTo(resident.getX()+1.4,resident.getY(),resident.getZ(),0,0);
        });
        h.runAfterDelay(100,()->{
            h.assertTrue(zombie.getHealth()<health||!zombie.isAlive(),"Nearby monster was actually struck in Easy");
            zombie.discard();
        });
        h.runAfterDelay(120,()->{
            h.assertTrue(resident.getMainHandItem().isEmpty()&&resident.hasDefenseSword(),"No threat: sword stowed after combat");
            h.succeed();
        });
    }
    @GameTest(template="household",batch="equipment",timeoutTicks=700)
    public static void equipmentShopSellsArmorAndArmsSettlers(GameTestHelper h){equipmentShopPurchase(h,Items.DIAMOND_HELMET);}
    @GameTest(template="household",batch="equipment_chest",timeoutTicks=700)
    public static void equipmentShopSellsChestplate(GameTestHelper h){equipmentShopPurchase(h,Items.DIAMOND_CHESTPLATE);}
    @GameTest(template="household",batch="equipment_legs",timeoutTicks=700)
    public static void equipmentShopSellsLeggings(GameTestHelper h){equipmentShopPurchase(h,Items.DIAMOND_LEGGINGS);}
    @GameTest(template="household",batch="equipment_feet",timeoutTicks=700)
    public static void equipmentShopSellsBoots(GameTestHelper h){equipmentShopPurchase(h,Items.DIAMOND_BOOTS);}
    @GameTest(template="household",batch="equipment_bow",timeoutTicks=700)
    public static void equipmentShopSellsBow(GameTestHelper h){equipmentShopPurchase(h,Items.BOW);}
    @GameTest(template="household",batch="equipment_mace",timeoutTicks=700)
    public static void equipmentShopSellsMace(GameTestHelper h){equipmentShopPurchase(h,Items.MACE);}
    @GameTest(template="household",batch="equipment_sword",timeoutTicks=700)
    public static void equipmentShopSellsSword(GameTestHelper h){equipmentShopPurchase(h,Items.NETHERITE_SWORD);}
    @GameTest(template="household",batch="equipment_axe",timeoutTicks=700)
    public static void equipmentShopSellsAxe(GameTestHelper h){equipmentShopPurchase(h,Items.DIAMOND_AXE);}
    @GameTest(template="household",batch="equipment_trident",timeoutTicks=700)
    public static void equipmentShopSellsTrident(GameTestHelper h){equipmentShopPurchase(h,Items.TRIDENT);}
    @GameTest(template="household",batch="equipment_arrows",timeoutTicks=700)
    public static void equipmentShopSellsArrows(GameTestHelper h){equipmentShopPurchase(h,Items.ARROW);}
    private static void equipmentShopPurchase(GameTestHelper h,net.minecraft.world.item.Item item){
        var level=h.getLevel();level.getServer().setDifficulty(Difficulty.EASY,true);level.setDayTime(1000);
        for(int x=0;x<10;x++)for(int z=0;z<8;z++)h.setBlock(new BlockPos(x,0,z),net.minecraft.world.level.block.Blocks.STONE);
        var marker=new BlockPos(9,1,1);var shelfPos=new BlockPos(8,1,3);
        h.setBlock(marker,Settlers.SHOP_MARKER.get());h.setBlock(shelfPos,Settlers.SHOP_DISPLAY.get());
        var shop=(ShopMarker)level.getBlockEntity(h.absolutePos(marker));
        var shelf=(ShopDisplay)level.getBlockEntity(h.absolutePos(shelfPos));
        ShopDirectory.get(level).register(shop.getBlockPos(),false);ShopDirectory.get(level).register(shelf.getBlockPos(),true);
        var entry=h.absolutePos(new BlockPos(6,1,3));
        h.assertTrue(shop.commit("Armurerie",ShopCategory.EQUIPMENT,h.absolutePos(new BlockPos(6,1,1)),h.absolutePos(new BlockPos(9,1,5)),entry,2).isBlank(),"Actual equipment shop");
        var helmet=new ItemStack(item,item==Items.ARROW?8:1);
        h.assertTrue(shelf.inventory().insertItem(0,helmet,false).isEmpty(),"Equipment shelf accepts helmet");
        h.assertTrue(!shelf.inventory().insertItem(1,new ItemStack(Items.BREAD),false).isEmpty(),"Equipment shelf rejects food");
        var r=Settlers.RESIDENT.get().create(level);var p=h.absolutePos(new BlockPos(5,1,3));
        r.moveTo(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);r.setNoAi(true);level.addFreshEntity(r);
        if(item==Items.ARROW)r.purchaseGear(new ItemStack(Items.BOW));
        var wardrobePos=new BlockPos(4,1,0);var lower=Settlers.WARDROBE.get().defaultBlockState()
            .setValue(HomeFurniture.FACING,net.minecraft.core.Direction.SOUTH);
        h.setBlock(wardrobePos,lower);var at=h.absolutePos(wardrobePos);
        Settlers.WARDROBE.get().setPlacedBy(level,at,lower,null,ItemStack.EMPTY);
        var wardrobe=(HouseholdStock)level.getBlockEntity(at);
        var bed=new BlockPos(2,1,2);var state=Settlers.BED.get().defaultBlockState().setValue(SettlerBed.FACING,net.minecraft.core.Direction.NORTH);
        h.setBlock(bed.south(),state);h.setBlock(bed,state.setValue(SettlerBed.PART,net.minecraft.world.level.block.state.properties.BedPart.HEAD));
        h.assertTrue(SettlerBeds.get(level).claim(level,h.absolutePos(bed),r.getUUID()),"Buyer has a home");
        h.runAfterDelay(10,()->{
            r.homeLife().invalidate();h.assertTrue(r.homeLife().wardrobe(level,r)==wardrobe,"Wardrobe linked");
            r.setNoAi(false);
            h.startSequence()
                .thenWaitUntil(()->h.assertTrue(shelf.inventory().getStackInSlot(0).isEmpty(),"Actual armor withdrawal by Settler"))
                .thenWaitUntil(()->h.assertTrue(item==Items.ARROW?r.combatArrows()==8:r.hasCurrentGear(helmet),"Settler returned home and stored the purchased equipment"))
                .thenExecute(()->{
                    h.assertTrue(r.getArmorValue()==0&&r.getMainHandItem().isEmpty(),"Gear stored out of danger");
                    if(item==Items.DIAMOND_HELMET)h.assertTrue(!r.wantsGear(new ItemStack(Items.LEATHER_HELMET)),"No downgrade");
                    h.succeed();
                });
        });
    }
    @GameTest(template="household",batch="bow",timeoutTicks=180)
    public static void archerEquipsArmorAndConsumesArrows(GameTestHelper h){
        var level=h.getLevel();level.getServer().setDifficulty(Difficulty.EASY,true);
        var r=Settlers.RESIDENT.get().create(level);
        var at=h.absolutePos(new BlockPos(2,1,3));
        r.moveTo(at.getX()+.5,at.getY(),at.getZ()+.5,0,0);r.setNoAi(true);level.addFreshEntity(r);
        var equipment=new net.minecraft.world.item.Item[]{Items.DIAMOND_HELMET,Items.DIAMOND_CHESTPLATE,Items.DIAMOND_LEGGINGS,Items.DIAMOND_BOOTS,Items.BOW};
        for(var item:equipment){var stack=new ItemStack(item);h.assertTrue(ShopCategory.EQUIPMENT.accepts(stack)&&r.wantsGear(stack),"Item accepted and wanted");r.purchaseGear(stack);}
        h.assertTrue(r.wantsGear(new ItemStack(Items.ARROW,8)),"Bow owner can buy arrows");
        r.purchaseGear(new ItemStack(Items.ARROW,8));
        h.assertTrue(r.combatArrows()==8&&r.getArmorValue()==0,"Arrows stored and armor not currently worn");
        h.assertTrue(CombatEquipment.score(new ItemStack(Items.NETHERITE_SWORD),EquipmentSlot.MAINHAND)>CombatEquipment.score(new ItemStack(Items.WOODEN_SWORD),EquipmentSlot.MAINHAND),"Quality based on actual attack attributes");
        var zombie=EntityType.ZOMBIE.create(level);zombie.setNoAi(true);zombie.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));zombie.moveTo(at.getX()+5,at.getY(),at.getZ()+.5,0,0);level.addFreshEntity(zombie);
        h.runAfterDelay(16,()->{
            h.assertTrue(r.getMainHandItem().is(Items.BOW)&&r.getArmorValue()>=18,"Real four-piece armor and bow equipped when vigilant");
            h.assertTrue(r.combatArrows()==8,"No shots beyond combat radius");
            r.setNoAi(false);zombie.moveTo(r.getX()+2.3,r.getY(),r.getZ(),0,0);
        });
        h.runAfterDelay(85,()->{
            h.assertTrue(r.combatArrows()<8,"Bow shot consumes real arrows");
            zombie.discard();
        });
        h.runAfterDelay(105,()->{
            h.assertTrue(r.getArmorValue()==0&&r.getMainHandItem().isEmpty()&&r.hasDefenseSword()&&r.hasCombatArmor(),"All equipment stowed again");
            var tag=new CompoundTag();r.addAdditionalSaveData(tag);
            var restored=Settlers.RESIDENT.get().create(level);restored.readAdditionalSaveData(tag);
            h.assertTrue(restored.hasCombatArmor()&&restored.hasDefenseSword()&&restored.combatArrows()==r.combatArrows(),"Armor, weapon, and remaining arrows persisted");
            h.succeed();
        });
    }
    @GameTest(template="household",batch="difficulty",timeoutTicks=120)
    public static void monsterHostilityFollowsDifficulty(GameTestHelper h){
        var level=h.getLevel();var at=h.absolutePos(new BlockPos(2,1,3));
        var r=Settlers.RESIDENT.get().create(level);r.moveTo(at.getX()+.5,at.getY(),at.getZ()+.5,0,0);r.setNoAi(true);level.addFreshEntity(r);
        var z=EntityType.ZOMBIE.create(level);z.moveTo(at.getX()+3,at.getY(),at.getZ()+.5,0,0);z.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));level.addFreshEntity(z);
        level.getServer().setDifficulty(Difficulty.EASY,true);
        z.setTarget(r);h.assertTrue(z.getTarget()!=r,"Easy blocks targeting Settlers");
        int normal=0;
        for(int i=0;i<12;i++){var candidate=EntityType.ZOMBIE.create(level);candidate.setUUID(new java.util.UUID(0,i));if(SettlerMonsterTargeting.targetsSettlers(candidate,Difficulty.NORMAL))normal++;}
        h.assertTrue(normal>0&&normal<12,"A stable subset targets in Normal");
        level.getServer().setDifficulty(Difficulty.HARD,true);
        h.runAfterDelay(30,()->{
            h.assertTrue(z.getTarget()==r,"Hard actually targets nearby Settler");
            level.getServer().setDifficulty(Difficulty.EASY,true);
        });
        h.runAfterDelay(38,()->{
            h.assertTrue(z.getTarget()!=r,"Changing to Easy clears Settler target");
            z.discard();h.succeed();
        });
    }
}
