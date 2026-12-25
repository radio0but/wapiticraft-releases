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
    private int yuleGiftSeason=Integer.MIN_VALUE;
    private ItemStack yuleGift=ItemStack.EMPTY;
    boolean hasYuleGift(int season){return yuleGiftSeason==season;}
    boolean receiveYuleGift(int season,ItemStack gift,boolean alreadyStored){
        if(hasYuleGift(season)||gift.isEmpty())return false;
        yuleGift=alreadyStored?ItemStack.EMPTY:gift.copyWithCount(1);yuleGiftSeason=season;return true;
    }
    boolean hasPortraitFrame(){return portraitFrame;}
    boolean hasPortraitFrame(ServerLevel l,Resident r){
        var stock=wardrobe(l,r);
        return portraitFrame||stock!=null&&stock.accepts(l,r)&&stock.collected(r.getUUID(),new ItemStack(Settlers.EMPTY_FRAME.get()));
    }
    void boughtPortraitFrame(ServerLevel l,Resident r,ItemStack frame){
        var stock=wardrobe(l,r);
        if(stock==null||!stock.accepts(l,r)||!stock.catalogue(r.getUUID(),r.getName().getString(),frame,true))portraitFrame=true;
    }
    void usedPortraitFrame(ServerLevel l,Resident r){
        var stock=wardrobe(l,r);
        if(stock==null||!stock.accepts(l,r)||stock.takeYuleRecord(r.getUUID(),new ItemStack(Settlers.EMPTY_FRAME.get())).isEmpty())portraitFrame=false;
    }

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
        if(YuleSeason.current(level.getServer()).isPresent()&&Math.floorMod(level.getDayTime(),24000)<11000
                &&f.foodCount()<Math.min(6,reserveTarget(level,r,f)))return true;
        return family.stockingForChildren(level,r)?f.foodCount()<reserveTarget(level,r,f):f.low();
    }
    int reserveTarget(ServerLevel level,Resident r,HouseholdStock f){
        return SettlerFamilies.get(level).reserveTarget(level,r,f);
    }
    boolean addFood(ItemStack one){
        if(food.size()>=HouseholdStock.PORTABLE||!ResidentMeals.edible(one))return false;
        food.add(one.copyWithCount(1));return true;
    }
    int foodCarried(){return food.size();}
    /** Only a present relative may gift real items from the portable basket. No direct stock creation. */
    int deliverCare(ServerLevel level,Resident helper,Resident parent,HouseholdStock target,BlockPos approach){
        if(!valid(level,target)||!target.accepts(level,parent)||!ElderCareGoal.isChildOf(level,helper,parent)
            ||!approaches(level,target.getBlockPos(),true).contains(approach)||!close(helper,approach)
            ||!sameSideOfWall(level,helper,approach))return 0;
        int delivered=0;
        while(delivered<4&&!food.isEmpty()&&target.deposit(helper,food.getFirst())){
            food.removeFirst();delivered++;
        }
        if(delivered>0)parent.elderSupplied(level);
        return delivered;
    }
    boolean offerCareMeal(ServerLevel level,Resident helper,Resident parent){
        if(food.isEmpty()||!parent.isAlive()||!parent.hunger().hungry()||!ElderCareGoal.isChildOf(level,helper,parent)
            ||helper.distanceToSqr(parent)>6.25||!sameSideOfWall(level,helper,parent.blockPosition()))return false;
        parent.homeLife().eat(level,parent,food.removeFirst());return true;
    }

    void setGoods(ItemStack item,boolean consumable){goods=item.copyWithCount(CombatEquipment.arrow(item)?Math.min(item.getCount(),8):1);this.consumable=consumable;}
    boolean hasGoods(){return !goods.isEmpty();}
    boolean canBuyGear(ServerLevel level,Resident r){
        return !hasGoods()&&wardrobe(level,r)!=null;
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
        int supply=ResidentMeals.nutrition(item);
        if(supply<=0)return;
        int shared=SettlerFamilies.get(level).shareMeal(level,r,supply,8);
        r.hunger().eat(supply-shared);
        r.shopLife().homeMeal(r,level.getGameTime());
        r.playSound(net.minecraft.sounds.SoundEvents.GENERIC_EAT,.4F,1.0F);
    }
    void emergencyFood(ServerLevel level,Resident r){
        if(r.hunger().urgent()&&!food.isEmpty())eat(level,r,food.removeFirst());
    }
    void feedAtCradle(ServerLevel level,Resident r){
        var child=SettlerFamilies.get(level).childOf(level,r);
        // Carry actual provisions to the nursery; an empty but registered fridge is not a reason to withhold food.
        if(!food.isEmpty()&&child!=null&&child.distanceToSqr(r)<=64&&child.hunger().hungry()
                &&(fridge(level,r)==null||child.hunger().urgent()))eat(level,r,food.removeFirst());
    }
    void useFridge(ServerLevel level,Resident r,HouseholdStock f){useFridge(level,r,f,null);}
    void useFridge(ServerLevel level,Resident r,HouseholdStock f,BlockPos chair){
        if(!valid(level,f)||!f.accepts(level,r)){invalidate();return;}
        for(int bites=0;bites<2&&wantsMeal(level,r);bites++){
            var meal=f.takeFood();
            if(meal.isEmpty()&&!food.isEmpty())meal=food.removeFirst();
            if(meal.isEmpty())break;
            var child=SettlerFamilies.get(level).childOf(level,r);
            if(child!=null&&child.hunger().urgent()&&child.distanceToSqr(r)>64&&foodCarried()<HouseholdStock.PORTABLE){
                if(addFood(meal))break;
            }
            eat(level,r,meal);
            if(chair!=null&&r.venueChair()!=null&&r.venueChair().equals(chair)){
                var top=YuleParties.tabletop(level,chair);
                if(top!=null)top.serve(YuleParties.front(level,chair).getOpposite(),meal);
            }
        }
        int target=reserveTarget(level,r,f);
        while(!food.isEmpty()&&f.foodCount()<target&&f.deposit(r,food.getFirst()))food.removeFirst();
    }
    void useWardrobe(ServerLevel level,Resident r,HouseholdStock w){
        if(!valid(level,w)||!hasGoods()||!w.accepts(level,r)){invalidate();return;}
        if(CombatEquipment.accepts(goods)&&r.wantsGear(goods)){
            var old=r.purchaseGear(goods);
            if(!old.isEmpty())w.catalogue(r.getUUID(),r.getName().getString(),old,false);
            if(!CombatEquipment.arrow(goods))w.markEquipped(r.getUUID(),r.getName().getString(),goods);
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
        // Home candidates are also speculative (fridge, wardrobe, nursery); use the side-effect-free planner.
        return SettlerTravel.route(r,aims);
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
        if(yuleGiftSeason!=Integer.MIN_VALUE)tag.putInt("YuleGiftSeason",yuleGiftSeason);
        if(!yuleGift.isEmpty())tag.put("YuleGift",yuleGift.save(registries));
        var basket=new ListTag();
        for(var item:food)basket.add(item.save(registries));
        tag.put("Basket",basket);
        if(!goods.isEmpty()) tag.put("Goods",goods.save(registries));
        tag.putBoolean("Consumable",consumable);
        tag.putBoolean("PortraitFrame",portraitFrame);return tag;
    }
    void load(HolderLookup.Provider reg,CompoundTag tag){
        yuleGiftSeason=tag.contains("YuleGiftSeason")?tag.getInt("YuleGiftSeason"):Integer.MIN_VALUE;
        yuleGift=tag.contains("YuleGift")?ItemStack.parse(reg,tag.get("YuleGift")).orElse(ItemStack.EMPTY):ItemStack.EMPTY;
        invalidate();food.clear();
        for(Tag t:tag.getList("Basket",Tag.TAG_COMPOUND))addFood(ItemStack.parseOptional(reg,(CompoundTag)t));
        goods=ItemStack.parseOptional(reg,tag.getCompound("Goods"));
        portraitFrame=tag.getBoolean("PortraitFrame");
        consumable=tag.getBoolean("Consumable");
    }
}
