package fr.wapiticraft.settlers;

import fr.wapiticraft.settlers.domain.ResidentAge;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.pathfinder.Path;

/** Short, interruptible errands for a biological or adoptive elderly parent.
 * A real basket is filled from existing retail stock and emptied at the parent's fridge.
 * No chunk loading, invulnerability, hunger suppression, teleports or permanent care promises.
 */
final class ElderCareGoal extends Goal {
    private enum Step { MEET, ESCORT, SHOP, DELIVER }
    private final Resident helper;
    private Resident parent;
    private HouseholdStock fridge;
    private ShopMarker shop;
    private ShopDisplay shelf;
    private Path path;
    private BlockPos target;
    private Step step;
    private long retry,deadline,missionDeadline,nextFollow;
    private boolean done,claimed;
    ElderCareGoal(Resident helper){this.helper=helper;setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));}

    static boolean isChildOf(ServerLevel l,Resident child,Resident parent){
        if(child==parent)return false;
        var id=parent.getUUID();var p=child.profile();var adoption=CivicBook.get(l).adoption(child.getUUID());
        return id.equals(p.parentA())||id.equals(p.parentB())||adoption!=null&&(id.equals(adoption.first())||id.equals(adoption.second()));
    }
    static boolean eligibleStage(Resident helper){return helper.lifeStage()==ResidentAge.Stage.ADULT||helper.lifeStage()==ResidentAge.Stage.TEEN;}
    private boolean available(ServerLevel l){
        if(!eligibleStage(helper)||!helper.isAlive()||helper.isSleeping()||helper.isPassenger()||helper.isTalking()
            ||helper.isInWaterOrBubble()||helper.getTarget()!=null||helper.hunger().points()<11||helper.interest().migrant()
            ||SettlerBedGoal.bedtime(l)||helper.homeCareActive(l))return false;
        if(helper.lifeStage()==ResidentAge.Stage.TEEN)return helper.childhood()!=null
            &&helper.childhood().home().dimension().equals(l.dimension())&&!helper.joiningCradle();
        var families=SettlerFamilies.get(l);
        if(families.isGuardian(l,helper)||families.childUrgent(l,helper))return false;
        var own=helper.homeLife().fridge(l,helper);
        return !families.hasDependent(l,helper.getUUID())||own!=null&&!own.low();
    }
    private boolean inRange(BlockPos p){
        var child=helper.childhood();
        return child==null?p.closerThan(helper.blockPosition(),SettlerTravel.RADIUS):p.closerThan(child.home().pos(),24);
    }
    private boolean parentValid(ServerLevel l){
        return parent!=null&&parent.isAlive()&&parent.level()==l&&parent.needsElderCare()&&isChildOf(l,helper,parent)
            &&fridge!=null&&!fridge.isRemoved()&&l.hasChunkAt(fridge.getBlockPos())
            &&l.getBlockEntity(fridge.getBlockPos())==fridge&&fridge.accepts(l,parent)&&inRange(fridge.getBlockPos());
    }
    private boolean homeNear(Resident p,ServerLevel l){
        return ResidentHome.approaches(l,fridge.getBlockPos(),true).stream()
            .anyMatch(a->p.blockPosition().closerThan(a,2.5)&&ResidentHome.sameSideOfWall(l,p,a));
    }
    private boolean closeParent(ServerLevel l){
        return helper.distanceToSqr(parent)<=6.25&&ResidentHome.sameSideOfWall(l,helper,parent.blockPosition());
    }
    private boolean needsEscort(ServerLevel l){
        return parent.needsEscort()&&!parent.isSleeping()&&!homeNear(parent,l)&&parent.hunger().points()>6&&inRange(parent.blockPosition());
    }
    @Override public boolean canUse(){
        if(!(helper.level() instanceof ServerLevel l)||!available(l)||l.getGameTime()<retry)return false;
        var temperament=helper.profile().personality();
        // Less social or patient relatives help less often; even they can provide care.
        retry=l.getGameTime()+100+(200-temperament.sociability()-temperament.patience())*2L+Math.floorMod(helper.getId(),31);
        var profile=helper.profile();var parents=new LinkedHashSet<UUID>();
        if(profile.parentA()!=null)parents.add(profile.parentA());
        if(profile.parentB()!=null)parents.add(profile.parentB());
        var adopt=CivicBook.get(l).adoption(helper.getUUID());
        if(adopt!=null){parents.add(adopt.first());parents.add(adopt.second());}
        var candidates=new ArrayList<Resident>();
        for(var id:parents)if(l.getEntity(id) instanceof Resident p&&p.needsElderCare()&&p.isAlive()
                &&p.elderCareAvailable(helper,l))candidates.add(p);
        candidates.sort(Comparator.comparingInt((Resident p)->p.hunger().points()).thenComparingDouble(helper::distanceToSqr));
        for(var p:candidates){
            parent=p;fridge=p.homeLife().fridge(l,p);
            if(!parentValid(l))continue;
            if((needsEscort(l)||parent.hunger().hungry()&&helper.homeLife().foodCarried()>0)
                &&inRange(parent.blockPosition())&&planMeet(l))return true;
            if(fridge.low()&&planSupply(l))return true;
        }
        parent=null;fridge=null;return false;
    }
    private boolean plan(ServerLevel l,Set<BlockPos> aims,Step phase){
        var local=aims.stream().filter(this::inRange).filter(a->l.hasChunkAt(a)).collect(java.util.stream.Collectors.toSet());
        target=local.stream().filter(a->ResidentHome.close(helper,a)&&ResidentHome.sameSideOfWall(l,helper,a)).findFirst().orElse(null);
        path=target==null?SettlerTravel.route(helper,local):null;
        if(target==null){if(path==null)return false;target=path.getTarget();}
        step=phase;return true;
    }
    private boolean planMeet(ServerLevel l){
        if(closeParent(l)){step=Step.MEET;target=helper.blockPosition();path=null;return true;}
        return plan(l,ResidentHome.approaches(l,parent.blockPosition(),false),Step.MEET);
    }
    private boolean planSupply(ServerLevel l){
        if(!parentValid(l)||!fridge.low())return false;
        if(helper.homeLife().foodCarried()>0)return plan(l,ResidentHome.approaches(l,fridge.getBlockPos(),true),Step.DELIVER);
        for(var market:ShopDirectory.get(l).nearby(l,helper.blockPosition(),helper.isBaby()?24:SettlerTravel.RADIUS).stream()
                .filter(m->m.category()==ShopCategory.GROCER||m.category()==ShopCategory.GENERAL)
                .sorted(Comparator.comparingDouble(m->m.getBlockPos().distSqr(helper.blockPosition()))).limit(6).toList()){
            if(!market.enabled()||market.entry()==null||!inRange(market.entry()))continue;
            for(var candidate:ShopDirectory.get(l).shelves(l,market,helper.blockPosition()).stream().limit(6).toList()){
                if(!candidate.stocks(ResidentMeals::edible)||!inRange(candidate.getBlockPos()))continue;
                var aims=ResidentHome.approaches(l,candidate.getBlockPos(),false);
                aims.removeIf(a->!market.inside(a));
                if(plan(l,aims,Step.SHOP)){shop=market;shelf=candidate;return true;}
            }
        }
        return false;
    }
    @Override public void start(){
        var l=(ServerLevel)helper.level();
        claimed=parentValid(l)&&parent.claimElderCare(helper,l);done=!claimed;missionDeadline=l.getGameTime()+3600;
        if(!done)startLeg(l);
    }
    private void startLeg(ServerLevel l){
        deadline=l.getGameTime()+SettlerTravel.timeBudget(helper,path,350,.9);
        if(path!=null){if(!helper.getNavigation().moveTo(path,.9))done=true;}
        else helper.getNavigation().stop();
    }
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public boolean canContinueToUse(){
        return helper.level() instanceof ServerLevel l&&!done&&claimed&&available(l)&&parentValid(l)&&l.getGameTime()<deadline&&l.getGameTime()<missionDeadline
            &&parent.renewElderCare(helper,l,step==Step.ESCORT);
    }
    @Override public void tick(){
        if(!(helper.level() instanceof ServerLevel l)||done||!claimed||!parentValid(l))return;
        boolean arrived=target!=null&&ResidentHome.close(helper,target)&&ResidentHome.sameSideOfWall(l,helper,target);
        if(step==Step.MEET){
            if(closeParent(l)){
                helper.getNavigation().stop();
                helper.homeLife().offerCareMeal(l,helper,parent);
                if(needsEscort(l)){
                    step=Step.ESCORT;nextFollow=0;deadline=l.getGameTime()+2600;
                    parent.renewElderCare(helper,l,true);
                }else if(planSupply(l))startLeg(l);else done=true;
            }else if(helper.getNavigation().isDone()){
                if(planMeet(l)&&path!=null)startLeg(l);else done=true;
            }
            return;
        }
        if(step==Step.ESCORT){
            if(homeNear(parent,l)){
                parent.renewElderCare(helper,l,false);
                if(planSupply(l))startLeg(l);else done=true;
                return;
            }
            if(l.getGameTime()>=nextFollow){
                nextFollow=l.getGameTime()+30;
                if(helper.distanceToSqr(parent)>9){
                    var aims=ResidentHome.approaches(l,parent.blockPosition(),false);aims.removeIf(a->!inRange(a));
                    var follow=SettlerTravel.route(helper,aims);
                    if(follow==null){done=true;return;}
                    helper.getNavigation().moveTo(follow,.95);
                }else helper.getNavigation().stop();
            }
            return;
        }
        if(!arrived){if(helper.getNavigation().isDone())done=true;return;}
        helper.getNavigation().stop();
        if(step==Step.SHOP){
            if(shop==null||shelf==null||!shop.enabled()||!shop.inside(helper.blockPosition())
              ||!l.hasChunkAt(shelf.getBlockPos())||l.getBlockEntity(shelf.getBlockPos())!=shelf){done=true;return;}
            int limit=Math.min(4,HouseholdStock.PORTABLE-helper.homeLife().foodCarried());
            ItemStack first=ItemStack.EMPTY;
            for(int i=0;i<limit;i++){
                var meal=shelf.preferred(ResidentMeals::edible,stack->ResidentMeals.nutrition(stack),true);
                if(meal.isEmpty())break;
                if(!helper.homeLife().addFood(meal)){
                    // The slot we just withdrew from has space; restore rather than lose an item.
                    for(int slot=0;slot<shelf.inventory().getSlots()&&!meal.isEmpty();slot++)meal=shelf.inventory().insertItem(slot,meal,false);
                    break;
                }
                if(first.isEmpty())first=meal;
            }
            if(!first.isEmpty())helper.shopLife().tookHome(helper,l,shop,ShopCategory.GROCER,first,l.getGameTime());
            if(helper.homeLife().foodCarried()>0&&plan(l,ResidentHome.approaches(l,fridge.getBlockPos(),true),Step.DELIVER))startLeg(l);
            else done=true;
        }else if(step==Step.DELIVER){
            helper.homeLife().deliverCare(l,helper,parent,fridge,target);
            done=true;
        }
    }
    @Override public void stop(){
        helper.getNavigation().stop();
        if(parent!=null&&claimed)parent.releaseElderCare(helper);
        if(helper.childhood()!=null&&!helper.blockPosition().closerThan(helper.childhood().home().pos(),6))helper.beginCradleArrival();
        parent=null;fridge=null;path=null;target=null;shop=null;shelf=null;claimed=false;
        retry=Math.max(retry,helper.level().getGameTime()+80);
    }
}
