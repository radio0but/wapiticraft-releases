package fr.wapiticraft.settlers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

final class HouseholdStock extends BlockEntity {
    static final int CAPACITY=12, LOW=3, PORTABLE=8, PERSONAL_MAX=4;
    private static final Map<ServerLevel, Set<BlockPos>> LOADED=new WeakHashMap<>();
    private final List<ItemStack> inventory=new ArrayList<>();
    private final java.util.LinkedHashSet<UUID> contributed=new java.util.LinkedHashSet<>();
    private final Map<UUID,List<ItemStack>> personal=new java.util.LinkedHashMap<>();
    private final Map<UUID,String> names=new java.util.LinkedHashMap<>();
    private long civicStockEpoch;
    private void synchronizeCivicEpoch(ServerLevel l){
        long all=CivicBook.get(l).epoch();
        if(civicStockEpoch!=all){
            inventory.clear();contributed.clear();personal.clear();names.clear();equipped.clear();civicStockEpoch=all;setChanged();
        }
    }
    static void clearLoadedForEpoch(ServerLevel world){
        for(var p:java.util.List.copyOf(LOADED.getOrDefault(world,Collections.emptySet())))
            if(world.hasChunkAt(p)&&world.getBlockEntity(p) instanceof HouseholdStock stock)stock.synchronizeCivicEpoch(world);
    }
    private final Map<UUID,Map<String,ItemStack>> equipped=new java.util.LinkedHashMap<>();
    HouseholdStock(BlockPos p, BlockState s) { super(Settlers.HOUSE_STORAGE.get(),p,s); }
    boolean fridge(){ return getBlockState().getBlock() instanceof HomeFurniture furniture&&furniture.fridge(); }

    @Override public void onLoad(){
        super.onLoad();
        if(level instanceof ServerLevel s){LOADED.computeIfAbsent(s,k->new HashSet<>()).add(worldPosition);synchronizeCivicEpoch(s);}
    }
    @Override public void setRemoved(){
        if(level instanceof ServerLevel s&&LOADED.get(s)!=null)LOADED.get(s).remove(worldPosition);
        super.setRemoved();
    }

    static HouseholdStock forResident(ServerLevel level,Resident r,boolean food){
        var beds=SettlerBeds.get(level);
        var bed=beds.claimOf(r.getUUID());
        if(bed==null||!bed.dimension().equals(level.dimension())) return null;
        var partner=SettlerCouples.get(level).partner(r.getUUID());
        var other=partner==null?null:beds.claimOf(partner);
        var bond=SettlerCouples.get(level).bond(r.getUUID());
        boolean keepsDouble=bond!=null&&bond.bereaved();
        return forBeds(level,bed.pos(),other!=null&&other.dimension().equals(level.dimension())?other.pos():null,food,keepsDouble);
    }

    private static HouseholdStock forBeds(ServerLevel level,BlockPos a,BlockPos b,boolean food,boolean keepsDouble){
        var beds=SettlerBeds.get(level);
        return LOADED.getOrDefault(level,Collections.emptySet()).stream()
            .filter(p->((p.getY()==a.getY()&&p.distSqr(a)<=64)
                ||b!=null&&p.getY()==b.getY()&&p.distSqr(b)<=64)&&level.hasChunkAt(p))
            .sorted(java.util.Comparator.comparingDouble((BlockPos p)->b==null?p.distSqr(a):Math.min(p.distSqr(a),p.distSqr(b)))
                .thenComparingLong(BlockPos::asLong))
            .map(level::getBlockEntity).filter(HouseholdStock.class::isInstance).map(HouseholdStock.class::cast)
            .filter(s->s.fridge()==food).filter(s->{
                var near=beds.householdHead(level,s.worldPosition,ResidentHome.room(level,s.worldPosition));
                return a.equals(near)||b!=null&&b.equals(near)||keepsDouble&&near!=null&&beds.sameDouble(level,a,near);
            }).findFirst().orElse(null);
    }

    static int services(ServerLevel level,BlockPos a,BlockPos b){
        return (forBeds(level,a,b,true,false)!=null?2:0)+(forBeds(level,a,b,false,false)!=null?1:0);
    }

    boolean accepts(ServerLevel level,Resident resident){
        var owner=resident.getUUID();
        return belongs(level,SettlerBeds.get(level),owner,SettlerCouples.get(level).partner(owner));
    }
    private boolean belongs(ServerLevel level,SettlerBeds beds,UUID id,UUID partner){
        // Beds in separate hotel rooms must never share stores merely because a wall is thin.
        var access=ResidentHome.room(level, worldPosition);
        var nearest=beds.householdHead(level,worldPosition,access);
        if(nearest==null)return false;
        UUID owner=beds.ownerAt(level,nearest);
        if(id.equals(owner)||partner!=null&&partner.equals(owner))return true;
        var own=beds.claimOf(id);
        var bond=SettlerCouples.get(level).bond(id);
        return own!=null&&own.dimension().equals(level.dimension())&&bond!=null&&bond.bereaved()
            &&beds.sameDouble(level,own.pos(),nearest);
    }

    int foodCount(){return fridge()?inventory.stream().mapToInt(ItemStack::getCount).sum():0;}
    boolean low(){return foodCount()<LOW;}
    boolean contributed(UUID resident){return contributed.contains(resident);}
    void resetContributions(){if(!contributed.isEmpty()){contributed.clear();setChanged();}}
    boolean deposit(Resident r,ItemStack one){
        if(!addFood(one))return false;
        if(contributed.add(r.getUUID())){if(contributed.size()>24)contributed.removeFirst();setChanged();}
        return true;
    }
    boolean addFood(ItemStack one){
        if(!fridge()||!ResidentMeals.edible(one)||foodCount()>=CAPACITY) return false;
        for(var stack:inventory)if(ItemStack.isSameItemSameComponents(stack,one)&&stack.getCount()<stack.getMaxStackSize()){
            stack.grow(1);setChanged();return true;
        }
        inventory.add(one.copyWithCount(1));setChanged();return true;
    }
    ItemStack takeYuleFood(){
        if(!fridge())return ItemStack.EMPTY;
        for(var it=inventory.iterator();it.hasNext();){
            var pile=it.next();if(!ResidentMeals.yulePoultry(pile))continue;
            var meal=pile.split(1);if(pile.isEmpty())it.remove();setChanged();return meal;
        }
        return takeFood();
    }
    ItemStack takeFood(){
        if(!fridge()||inventory.isEmpty())return ItemStack.EMPTY;
        var first=inventory.getFirst();
        var one=first.split(1);
        if(first.isEmpty())inventory.removeFirst();
        setChanged();return one;
    }

    ItemStack yuleRecord(UUID owner){
        return personal.getOrDefault(owner, List.of()).stream().filter(i->i.has(DataComponents.JUKEBOX_PLAYABLE))
            .findFirst().map(ItemStack::copy).orElse(ItemStack.EMPTY);
    }
    List<ItemStack> yuleGiftStock(UUID owner){
        return personal.getOrDefault(owner,List.of()).stream().filter(i->!i.is(Settlers.EMPTY_FRAME.get())).map(ItemStack::copy).toList();
    }
    ItemStack transferYuleGift(UUID donor,HouseholdStock receiving,UUID recipient,String name,List<ItemStack> eligible){
        if(fridge()||receiving.fridge()||donor.equals(recipient))return ItemStack.EMPTY;
        var candidate=personal.getOrDefault(donor,List.of()).stream()
            .filter(i->eligible.stream().anyMatch(j->ItemStack.isSameItemSameComponents(i,j)))
            .filter(i->!receiving.collected(recipient,i)).findFirst().map(ItemStack::copy).orElse(ItemStack.EMPTY);
        if(candidate.isEmpty()||!receiving.catalogue(recipient,name,candidate,false))return ItemStack.EMPTY;
        return takeYuleRecord(donor,candidate);
    }
    ItemStack yuleGiftRecord(UUID owner,UUID child,String childName){
        if(fridge()||child.equals(owner))return ItemStack.EMPTY;
        var candidate=personal.getOrDefault(owner,List.of()).stream().filter(i->i.has(DataComponents.JUKEBOX_PLAYABLE))
            .filter(i->!collected(child,i)).findFirst().map(ItemStack::copy).orElse(ItemStack.EMPTY);
        if(candidate.isEmpty()||personal.values().stream().mapToInt(List::size).sum()>=4096)return ItemStack.EMPTY;
        var transferred=takeYuleRecord(owner,candidate);
        if(transferred.isEmpty())return ItemStack.EMPTY;
        names.put(child,childName);
        personal.computeIfAbsent(child,key->new ArrayList<>()).add(transferred);
        setChanged();
        return transferred.copy();
    }
    ItemStack takeYuleRecord(UUID owner,ItemStack wanted){
        var items=personal.get(owner);if(items==null)return ItemStack.EMPTY;
        for(var it=items.iterator();it.hasNext();){
            var item=it.next();if(!ItemStack.isSameItemSameComponents(item,wanted))continue;
            var record=item.split(1);if(item.isEmpty())it.remove();setChanged();return record;
        }
        return ItemStack.EMPTY;
    }
    boolean collected(UUID owner,ItemStack item){
        var shelf=personal.get(owner);
        return shelf!=null&&shelf.stream().anyMatch(stack->ItemStack.isSameItemSameComponents(stack,item));
    }
    boolean catalogue(UUID owner,String name,ItemStack goods,boolean consumable){
        if(fridge()||goods.isEmpty())return false;
        names.put(owner,name);
        var shelf=personal.computeIfAbsent(owner,k->new ArrayList<>());
        for(var stack:shelf)if(ItemStack.isSameItemSameComponents(stack,goods)){
            if(consumable&&stack.getCount()<Math.min(PERSONAL_MAX,stack.getMaxStackSize())) {
                stack.grow(1);setChanged();return true;
            }
            // An existing record is already unlocked; a second copy is deliberately spent.
            return false;
        }
        if(personal.values().stream().mapToInt(List::size).sum()<4096){shelf.add(goods.copyWithCount(1));setChanged();return true;}
        return false;
    }
    void markEquipped(UUID resident,String name,ItemStack sword){
        if(fridge())return;
        names.put(resident,name);String slot=sword.getItem() instanceof net.minecraft.world.item.ArmorItem a?a.getEquipmentSlot().getName():"mainhand";equipped.computeIfAbsent(resident,k->new java.util.LinkedHashMap<>()).put(slot,sword.copyWithCount(1));setChanged();
    }
    List<ItemStack> visible(){
        var result=new ArrayList<ItemStack>();
        for(var e:equipped.entrySet()){
            for(var sword:e.getValue().values()){
            var copy=sword.copy();
            copy.set(DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.translatable(
                "settlers.home.equipped_owner",names.getOrDefault(e.getKey(),"Settler"),sword.getHoverName()));
            result.add(copy);
            }
        }
        for(var item:inventory)result.add(item.copy());
        personal.forEach((owner,articles)->{
            for(var item:articles) {
                var copy=item.copy();
                copy.set(DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.translatable(
                    "settlers.home.collected",names.getOrDefault(owner,"Settler"),item.getHoverName()));
                result.add(copy);
            }
        });
        return result;
    }

    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider provider){
        super.saveAdditional(tag,provider);
        tag.putLong("CivicStockEpoch",civicStockEpoch);
        var results=new ListTag();
        for(var item:inventory)results.add(item.save(provider));
        tag.put("Contents",results);
        var deposits=new ListTag();
        contributed.forEach(id->{var row=new CompoundTag();row.putUUID("Resident",id);deposits.add(row);});
        tag.put("Deposits",deposits);
        var collected=new ListTag();
        personal.forEach((uuid,articles)->{
            for(var item:articles){
                var row=new CompoundTag();
                row.putUUID("Owner",uuid);row.putString("Name",names.getOrDefault(uuid,""));
                row.put("Item",item.save(provider));collected.add(row);
            }
        });
        tag.put("Catalogue",collected);
        var weapons=new ListTag();
        equipped.forEach((uuid,slots)->slots.forEach((slot,item)->{
            var row=new CompoundTag();row.putUUID("Owner",uuid);row.putString("Name",names.getOrDefault(uuid,""));
            row.putString("Slot",slot);row.put("Sword",item.save(provider));weapons.add(row);
        }));
        tag.put("Equipped",weapons);
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider provider){
        super.loadAdditional(tag,provider);
        civicStockEpoch=tag.getLong("CivicStockEpoch");
        inventory.clear();personal.clear();names.clear();contributed.clear();
        for(Tag raw:tag.getList("Deposits",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;
            if(row.hasUUID("Resident")&&contributed.size()<24)contributed.add(row.getUUID("Resident"));
        }
        int foodCount=0;int catalogueCount=0;
        for(Tag raw:tag.getList("Contents",Tag.TAG_COMPOUND)){
            if(inventory.size()>=4096)break;
            var item=ItemStack.parseOptional(provider,(CompoundTag)raw);
            if(item.isEmpty())continue;
            if(fridge()){
                if(!ResidentMeals.edible(item)||foodCount>=CAPACITY)continue;
                item=item.copyWithCount(Math.min(item.getCount(),CAPACITY-foodCount));foodCount+=item.getCount();
            }
            inventory.add(item);
        }
        for(Tag raw:tag.getList("Catalogue",Tag.TAG_COMPOUND)){
            if(catalogueCount>=4096)break;
            var row=(CompoundTag)raw;
            var item=ItemStack.parseOptional(provider,row.getCompound("Item"));
            if(!row.hasUUID("Owner")||item.isEmpty())continue;
            var id=row.getUUID("Owner");
            if(!row.getString("Name").isBlank())names.put(id,row.getString("Name"));
            personal.computeIfAbsent(id,k->new ArrayList<>()).add(item);catalogueCount++;
        }
        equipped.clear();
        for(Tag raw:tag.getList("Equipped",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;
            var sword=ItemStack.parseOptional(provider,row.getCompound("Sword"));
            if(row.hasUUID("Owner")&&CombatEquipment.accepts(sword)&&!CombatEquipment.arrow(sword)){
                var id=row.getUUID("Owner");
                var slot=sword.getItem() instanceof net.minecraft.world.item.ArmorItem a?a.getEquipmentSlot().getName():"mainhand";equipped.computeIfAbsent(id,k->new java.util.LinkedHashMap<>()).put(slot,sword);
                if(!row.getString("Name").isBlank())names.put(id,row.getString("Name"));
            }
        }
    }
}
