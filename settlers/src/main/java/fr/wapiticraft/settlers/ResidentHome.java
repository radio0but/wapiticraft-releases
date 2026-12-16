package fr.wapiticraft.settlers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

final class ResidentHome {
    private final List<ItemStack> food=new ArrayList<>();
    private HouseholdStock fridge,wardrobe;
    private long nextFurnitureLookup;
    private ItemStack goods=ItemStack.EMPTY;
    private boolean consumable,portraitFrame;
    boolean hasPortraitFrame(){return portraitFrame;}
    void boughtPortraitFrame(){portraitFrame=true;}
    void usedPortraitFrame(){portraitFrame=false;}

    static Set<BlockPos> room(ServerLevel level,BlockPos furniture){
        var state=level.getBlockState(furniture);
        var first=furniture.relative(state.getValue(HomeFurniture.FACING));
        return walkRoom(level,first,furniture);
    }
    static Set<BlockPos> roomFrom(ServerLevel level,BlockPos first){return walkRoom(level,first,first);}
    private static Set<BlockPos> walkRoom(ServerLevel level,BlockPos first,BlockPos center){
        var found=new HashSet<BlockPos>();
        var pending=new ArrayDeque<BlockPos>();
        if(roomFloor(level,first)){found.add(first);pending.add(first);}
        while(!pending.isEmpty()){
            var p=pending.removeFirst();
            for(Direction d:Direction.Plane.HORIZONTAL){
                var n=p.relative(d);
                if(n.distManhattan(center)<=10&&!found.contains(n)&&roomFloor(level,n)){
                    found.add(n);pending.add(n);
                }
            }
        }
        return found;
    }
    private static boolean roomFloor(ServerLevel world,BlockPos p){
        if(!SettlerFamilies.walkable(world,p))return false;
        var state=world.getBlockState(p).getBlock();
        return !(state instanceof DoorBlock||state instanceof FenceGateBlock);
    }
    private void locate(ServerLevel level,Resident r){
        long now=level.getGameTime();
        if(now<nextFurnitureLookup&&now+120>=nextFurnitureLookup)return;
        nextFurnitureLookup=now+95+Math.floorMod(r.getId(),23);
        fridge=HouseholdStock.forResident(level,r,true);
        wardrobe=HouseholdStock.forResident(level,r,false);
    }
    HouseholdStock fridge(ServerLevel level,Resident r){locate(level,r);return valid(level,fridge)?fridge:null;}
    HouseholdStock wardrobe(ServerLevel level,Resident r){locate(level,r);return valid(level,wardrobe)?wardrobe:null;}
    private static boolean valid(ServerLevel level,HouseholdStock s){
        return s!=null&&s.getLevel()==level&&!s.isRemoved()&&level.hasChunkAt(s.getBlockPos());
    }
    void invalidate(){nextFurnitureLookup=0;fridge=null;wardrobe=null;}
    boolean reserveNeedsFood(ServerLevel level,Resident r){
        var f=fridge(level,r);
        if(!food.isEmpty())return false;
        if(f==null)return true;
        var family=SettlerFamilies.get(level);
        return family.stockingForChildren(level,r)?f.foodCount()<reserveTarget(level,r,f):f.low();
    }
    int reserveTarget(ServerLevel level,Resident r,HouseholdStock f){
        return SettlerFamilies.get(level).reserveTarget(level,r,f);
    }
    boolean addFood(ItemStack one){
        if(food.size()>=HouseholdStock.PORTABLE||!one.has(DataComponents.FOOD))return false;
        food.add(one.copyWithCount(1));return true;
    }
    int foodCarried(){return food.size();}
    void setGoods(ItemStack item,boolean consumable){goods=item.copyWithCount(1);this.consumable=consumable;}
    boolean hasGoods(){return !goods.isEmpty();}
    boolean canBuyGear(ServerLevel level,Resident r){
        return !r.getMainHandItem().is(ItemTags.SWORDS)&&!hasGoods()&&wardrobe(level,r)!=null;
    }
    boolean fridgeTask(ServerLevel level,Resident r,HouseholdStock f){
        if(!valid(level,f))return false;
        return !food.isEmpty()&&f.foodCount()<reserveTarget(level,r,f)||f.foodCount()>0&&wantsMeal(level,r);
    }
    boolean wantsMeal(ServerLevel level,Resident r){
        var child=SettlerFamilies.get(level).childOf(level,r);
        return r.hunger().hungry() || child!=null&&child.hunger().hungry();
    }
    void eat(ServerLevel level,Resident r,ItemStack item){
        var meal=item.get(DataComponents.FOOD);
        if(meal==null)return;
        int supply=Math.max(1,meal.nutrition());
        int shared=SettlerFamilies.get(level).shareMeal(level,r,supply,8);
        r.hunger().eat(supply-shared);
        r.shopLife().homeMeal(r,level.getGameTime());
        r.playSound(net.minecraft.sounds.SoundEvents.GENERIC_EAT,.4F,1.0F);
    }
    void emergencyFood(ServerLevel level,Resident r){
        if(r.hunger().urgent()&&!food.isEmpty())eat(level,r,food.removeFirst());
    }
    void feedAtCradle(ServerLevel level,Resident r){
        if(!food.isEmpty()&&fridge(level,r)==null&&wantsMeal(level,r))eat(level,r,food.removeFirst());
    }
    void useFridge(ServerLevel level,Resident r,HouseholdStock f){
        if(!valid(level,f)||!f.accepts(level,r)){invalidate();return;}
        for(int bites=0;bites<2&&wantsMeal(level,r);bites++){
            var meal=f.takeFood();
            if(meal.isEmpty()&&!food.isEmpty())meal=food.removeFirst();
            if(meal.isEmpty())break;
            eat(level,r,meal);
        }
        int target=reserveTarget(level,r,f);
        while(!food.isEmpty()&&f.foodCount()<target&&f.deposit(r,food.getFirst()))food.removeFirst();
    }
    void useWardrobe(ServerLevel level,Resident r,HouseholdStock w){
        if(!valid(level,w)||!hasGoods()||!w.accepts(level,r)){invalidate();return;}
        if(goods.is(ItemTags.SWORDS)&&!r.getMainHandItem().is(ItemTags.SWORDS)){
            r.setItemSlot(EquipmentSlot.MAINHAND,goods.copy());
            r.setDropChance(EquipmentSlot.MAINHAND,0);
            w.markEquipped(r.getUUID(),r.getName().getString(),goods);
            r.lifeStory().collected(goods,CivicBook.day(level));
        }else if(w.catalogue(r.getUUID(),r.getName().getString(),goods,consumable)){
            r.lifeStory().collected(goods,CivicBook.day(level));
        }
        goods=ItemStack.EMPTY;consumable=false;
    }

    static Set<BlockPos> approaches(ServerLevel level,BlockPos site,boolean furniture){
        var aims=new HashSet<BlockPos>();
        if(!level.hasChunkAt(site))return aims;
        var state=level.getBlockState(site);
        // Use other sides in the same household room, never the next room through its wall.
        var room=furniture&&state.getBlock() instanceof HomeFurniture?room(level,site):null;
        for(Direction d:Direction.Plane.HORIZONTAL){
            var p=site.relative(d);
            if(roomFloor(level,p)&&(room==null||room.contains(p)))aims.add(p);
        }
        return aims;
    }
    static Path exactPath(Resident r,Set<BlockPos> aims){
        if(aims.isEmpty())return null;
        if(aims.stream().noneMatch(p -> p.closerThan(r.blockPosition(), 33))) return SettlerTravel.route(r,aims);
        var nav=r.getNavigation();
        nav.setMaxVisitedNodesMultiplier(1.8F);
        try{
            var p=nav.createPath(aims,0);
            return p!=null&&p.canReach()&&aims.contains(p.getTarget())?p:null;
        }finally{nav.resetMaxVisitedNodesMultiplier();}
    }
    static Path route(ServerLevel level,Resident r,BlockPos site,boolean furniture){
        return exactPath(r,approaches(level,site,furniture));
    }
    static boolean sameSideOfWall(ServerLevel level,Resident r,BlockPos target){
        var goal=Vec3.atBottomCenterOf(target).add(0,.6,0);
        return level.clip(new net.minecraft.world.level.ClipContext(r.position().add(0,.6,0),goal,
            net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,r))
            .getType()==net.minecraft.world.phys.HitResult.Type.MISS;
    }
    static boolean close(Resident r,BlockPos p){
        return r.position().distanceToSqr(Vec3.atBottomCenterOf(p))<1.55;
    }

    CompoundTag save(HolderLookup.Provider registries){
        var tag=new CompoundTag();
        var basket=new ListTag();
        for(var item:food)basket.add(item.save(registries));
        tag.put("Basket",basket);
        if(!goods.isEmpty()) tag.put("Goods",goods.save(registries));
        tag.putBoolean("Consumable",consumable);
        tag.putBoolean("PortraitFrame",portraitFrame);return tag;
    }
    void load(HolderLookup.Provider reg,CompoundTag tag){
        invalidate();food.clear();
        for(Tag t:tag.getList("Basket",Tag.TAG_COMPOUND))addFood(ItemStack.parseOptional(reg,(CompoundTag)t));
        goods=ItemStack.parseOptional(reg,tag.getCompound("Goods"));
        portraitFrame=tag.getBoolean("PortraitFrame");
        consumable=tag.getBoolean("Consumable");
    }
}
