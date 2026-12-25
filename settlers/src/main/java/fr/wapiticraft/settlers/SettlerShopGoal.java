package fr.wapiticraft.settlers;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

final class SettlerShopGoal extends Goal {
    private final Resident resident;
    private final boolean urgentOnly;
    private static final boolean DEBUG = Boolean.getBoolean("wapiti.shop.debug");
    private void trace(String line) {
        if (DEBUG && resident.hunger().urgent()) com.mojang.logging.LogUtils.getLogger().info("Settlers shop {} {} {}", resident.getUUID(), resident.blockPosition(), line);
    }
    private ShopMarker shop;
    private ShopDisplay display;
    private ShopCategory intent;
    private BlockPos destination;
    private Path path;
    private long nextTry;
    private long deadline;
    private boolean headingInside;
    private boolean done;

    SettlerShopGoal(Resident resident) { this(resident,false); }
    SettlerShopGoal(Resident resident,boolean urgentOnly) {
        this.resident = resident;
        this.urgentOnly = urgentOnly;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    private boolean portraitSupply;

    @Override public boolean canUse() {
        if (!(resident.level() instanceof ServerLevel level) || !level.dimensionType().natural()
                || resident.isBaby() || resident.isSleeping() || resident.isPassenger() || resident.isInWater() || level.getGameTime() < nextTry
                || urgentOnly&&!resident.hunger().urgent()&&!SettlerFamilies.get(level).childUrgent(level,resident)
                || (!shoppingHour(level) && !resident.hunger().urgent()&&!SettlerFamilies.get(level).childUrgent(level,resident))) return false;
        long now = level.getGameTime();
        nextTry = now + 40 + Math.floorMod(resident.getId(), 19);
        shop = null;
        path = null;
        portraitSupply=false;
        var life = resident.shopLife();
        var home=resident.homeLife();
        var families=SettlerFamilies.get(level);
        boolean urgent=resident.hunger().urgent();
        boolean childEmergency=families.childUrgent(level,resident);
        if(!urgent&&!childEmergency&&resident.homeCareActive(level))return false;
        if(childEmergency&&!urgent){
            var fridge=home.fridge(level,resident);
            if(home.foodCarried()>0||fridge!=null&&fridge.foodCount()>0)return false;
        }
        // Without storage, an otherwise full resident must not buy and immediately waste a meal.
        // A parent who actually carries food for a hungry child is a separate, valid need.
        boolean canUseGroceries=home.fridge(level,resident)!=null||resident.hunger().hungry()
            ||childEmergency||families.carryToChild(level,resident);
        boolean grocery=canUseGroceries&&(home.reserveNeedsFood(level,resident)||urgent&&home.foodCarried()==0)
            &&(urgent||life.due(ShopCategory.GROCER,now)||childEmergency);
        if(families.isGuardian(level,resident))
            // Keep a guardian home ordinarily, but do not sacrifice the caregiver to starvation.
            return (families.canFetchAsSurvivor(level,resident)||urgent&&home.foodCarried()==0)&&grocery&&choose(level,ShopCategory.GROCER,now);
        if(urgent||childEmergency)return grocery&&choose(level,ShopCategory.GROCER,now);
        if(resident.interest().returningHome())return false;
        if((home.fridge(level,resident)!=null||life.foodFirst(resident))&&grocery&&choose(level,ShopCategory.GROCER,now))return true;
        if(home.hasGoods())return false;
        if(home.canBuyGear(level,resident)&&life.due(ShopCategory.EQUIPMENT,now)&&choose(level,ShopCategory.EQUIPMENT,now))return true;
        if(!home.hasPortraitFrame(level,resident)&&FamilyPortraitWalls.get(level).target(level,resident)!=null){
            portraitSupply=true;
            if(choose(level,ShopCategory.DECOR,now))return true;
            portraitSupply=false;
        }
        ShopCategory first=life.interest(resident), second=life.secondary(resident);
        if(life.varyFirst(resident,level)) { var swap=first;first=second;second=swap; }
        if(life.due(first,now) && (choose(level,first,now)||choose(level,second,now))) return true;
        return !life.foodFirst(resident)&&grocery&&choose(level,ShopCategory.GROCER,now);
    }

    private static boolean shoppingHour(ServerLevel level) {
        return level.dimensionType().natural() && Math.floorMod(level.getDayTime(), 24000L) < 12000;
    }

    private boolean choose(ServerLevel level, ShopCategory category, long now) {
        var life = resident.shopLife();
        var shops = ShopDirectory.get(level).nearby(level, resident.blockPosition(), SettlerTravel.RADIUS);
        if (DEBUG) trace("looking for "+category+" from "+shops.stream().map(ShopMarker::name).toList());
        shops.removeIf(s -> (s.category() != category && (portraitSupply||s.category() != ShopCategory.GENERAL))
            || !resident.hunger().urgent()&&life.observedPriority(s, now) >= 4);
        var yuleStock=new java.util.HashSet<BlockPos>();
        if(category==ShopCategory.GROCER&&!resident.hunger().urgent()&&YuleSeason.current(level.getServer()).isPresent()){
            for(var market:shops.stream().limit(16).toList())if(ShopDirectory.get(level).shelves(level,market,resident.blockPosition())
                .stream().limit(12).anyMatch(shelf->shelf.stocks(ResidentMeals::yulePoultry)))yuleStock.add(market.getBlockPos());
        }
        shops.sort(Comparator.comparingDouble((ShopMarker s)->life.shopScore(resident,s,category,now)-(yuleStock.contains(s.getBlockPos())?18:0))
            .thenComparingLong(s->s.getBlockPos().asLong()));
        int routeAttempts = 0;
        for (ShopMarker candidate : shops.stream().limit(16).toList()) {
            if(portraitSupply){
                if(ShopDirectory.get(level).shelves(level,candidate,resident.blockPosition()).stream()
                        .noneMatch(d->!d.preferred(stack->stack.is(Settlers.EMPTY_FRAME.get()),i->0,false).isEmpty()))continue;
            }else if(category==ShopCategory.EQUIPMENT){
                if(ShopDirectory.get(level).shelves(level,candidate,resident.blockPosition()).stream()
                    .noneMatch(d->d.stocks(resident::wantsGear)))continue;
            }else if (!ResidentInterest.hasStock(level, candidate, category)) continue;
            if (routeAttempts++ >= 6) break;
            BlockPos entry = candidate.entry();
            if (entry == null || !level.hasChunkAt(entry)) continue;
            boolean alreadyInside = candidate.inside(resident.blockPosition());
            Path candidatePath = alreadyInside ? null : SettlerTravel.route(resident, entry);
            if (DEBUG) trace("route to "+candidate.name()+" "+entry+": "+(candidatePath == null ? "none" :
                candidatePath.canReach()+", end="+candidatePath.getEndNode()+", nodes="+candidatePath.getNodeCount()));
            if (!alreadyInside && (candidatePath == null || !candidatePath.canReach() || !entry.equals(candidatePath.getTarget()))) continue;
            shop = candidate;
            path = candidatePath;
            intent = category;
            destination = entry;
            headingInside = !alreadyInside;
            return true;
        }
        return false;
    }

    @Override public void start() {
        double pace=urgentOnly?1.15D:.85D;
        deadline = resident.level().getGameTime() + SettlerTravel.timeBudget(resident,path, 400, pace);
        done = false;
        display = null;
        if (DEBUG) trace("starting "+shop.name()+", entry "+destination);
        if (path != null) resident.getNavigation().moveTo(path, pace);
        tick();
    }

    @Override public boolean canContinueToUse() {
        if (!(resident.level() instanceof ServerLevel level) || done || resident.isBaby() || resident.isSleeping() || resident.isPassenger() || resident.isInWater()
                || level.getGameTime() >= deadline || shop == null || !shop.enabled()) return false;
        var family=SettlerFamilies.get(level);
        if(intent==ShopCategory.GROCER&&resident.homeLife().fridge(level,resident)==null&&!resident.hunger().hungry()
            &&!family.childUrgent(level,resident)&&!family.carryToChild(level,resident))return false;
        if(family.isGuardian(level,resident)&&!(intent==ShopCategory.GROCER&&(family.canFetchAsSurvivor(level,resident)||resident.hunger().urgent()&&resident.homeLife().foodCarried()==0)))return false;
        if (intent != ShopCategory.GROCER && (resident.hunger().urgent()||family.childUrgent(level,resident))) return false;
        if (!shoppingHour(level) && !(intent==ShopCategory.GROCER&&(resident.hunger().urgent()||family.childUrgent(level,resident)))) return false;
        return level.hasChunkAt(shop.getBlockPos()) && level.getBlockEntity(shop.getBlockPos()) == shop;
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public void tick() {
        if (!(resident.level() instanceof ServerLevel level) || done || shop == null || !shop.enabled()) return;
        if (headingInside) {
            if (shop.inside(resident.blockPosition()) && closeTo(destination)) {
                headingInside = false;
                beginBrowse(level);
            } else if (resident.getNavigation().isDone()) {
                trace("entry navigation finished outside the destination");
                done = true;
            }
            return;
        }
        if (display == null) {
            beginBrowse(level);
            return;
        }
        if (!shop.inside(resident.blockPosition()) && resident.getNavigation().isDone()) { done = true; return; }
        if (shop.inside(resident.blockPosition()) && closeTo(destination)) {
            var pos = display.getBlockPos();
            if (!level.hasChunkAt(pos) || level.getBlockEntity(pos) != display) {
                finish(level, ResidentShopLife.Outcome.EMPTY);
                return;
            }
            var article = display.preferred(this::matches,this::rank,true);
            if (article.isEmpty()) finish(level, ResidentShopLife.Outcome.EMPTY);
            else {
                var home=resident.homeLife();
                var fridge=home.fridge(level,resident);
                if(portraitSupply&&article.is(Settlers.EMPTY_FRAME.get())){
                    home.boughtPortraitFrame(level,resident,article);
                    resident.shopLife().tookHome(resident,level,shop,intent,article,level.getGameTime());
                }else if(intent==ShopCategory.GROCER&&fridge!=null){
                    home.addFood(article);
                    int batch=SettlerFamilies.get(level).stockingForChildren(level,resident)?HouseholdStock.PORTABLE:6;
                    int limit=Math.min(batch,home.reserveTarget(level,resident,fridge)-fridge.foodCount());
                    var last=article;
                    while(home.foodCarried()<limit){
                        var avoid=last;
                        var more=display.preferred(this::matches,s->resident.shopLife().articleScore(resident,shop,s,avoid,false),true);
                        if(more.isEmpty()||!home.addFood(more))break;
                        last=more;
                    }
                    resident.shopLife().tookHome(resident,level,shop,intent,article,level.getGameTime());
                } else if(intent==ShopCategory.GROCER&&SettlerFamilies.get(level).carryToChild(level,resident)) {
                    home.addFood(article);
                    resident.shopLife().tookHome(resident,level,shop,intent,article,level.getGameTime());
                } else if(intent!=ShopCategory.GROCER&&home.wardrobe(level,resident)!=null){
                    if(intent==ShopCategory.EQUIPMENT&&CombatEquipment.arrow(article)){
                        int amount=1;
                        while(amount<8&&resident.combatArrows()+amount<32){
                            var more=display.preferred(CombatEquipment::arrow,i->0,true);
                            if(more.isEmpty())break;amount++;
                        }
                        home.setGoods(article.copyWithCount(amount),false);
                    }else home.setGoods(article,intent==ShopCategory.GENERAL);
                    resident.shopLife().tookHome(resident,level,shop,intent,article,level.getGameTime());
                } else {
                    resident.shopLife().took(resident,level,shop,intent,article,level.getGameTime());
                    if(intent==ShopCategory.GROCER)resident.playSound(net.minecraft.sounds.SoundEvents.GENERIC_EAT,.4F,1.0F);
                }
                if(intent==resident.shopLife().interest(resident)||intent==resident.shopLife().secondary(resident))
                    resident.interest().storeVisit();
                done = true;
            }
        } else if (resident.getNavigation().isDone()) {
            finish(level, ResidentShopLife.Outcome.UNREACHABLE);
        }
    }

    private boolean closeTo(BlockPos pos) {
        return resident.position().distanceToSqr(Vec3.atBottomCenterOf(pos)) < 1.25D;
    }

    private boolean matches(ItemStack item){
        return portraitSupply?item.is(Settlers.EMPTY_FRAME.get())
            :!item.is(Settlers.EMPTY_FRAME.get())&&intent.desired(item)&&shop.category().accepts(item)&&(intent!=ShopCategory.EQUIPMENT||resident.wantsGear(item));
    }

    private int rank(ItemStack stack){return intent==ShopCategory.EQUIPMENT?resident.gearRank(stack):resident.shopLife().articleScore(resident,shop,stack,ItemStack.EMPTY,true);}

    private void beginBrowse(ServerLevel level) {
        if (DEBUG) trace("browsing "+shop.name());
        resident.shopLife().observeLocation(resident, level);
        boolean availability = false;
        var stocked=ShopDirectory.get(level).shelves(level,shop,resident.blockPosition()).stream()
            .limit(12).map(s->java.util.Map.entry(s,s.preferred(this::matches,this::rank,false)))
            .filter(e->!e.getValue().isEmpty())
            .sorted(Comparator.<java.util.Map.Entry<ShopDisplay,ItemStack>>comparingInt(e->rank(e.getValue())).reversed())
            .toList();
        for(var choice:stocked){
            var candidate=choice.getKey();
            availability = true;
            var pos = candidate.getBlockPos();
            Set<BlockPos> destinations = new HashSet<>();
            for (Direction face : Direction.Plane.HORIZONTAL) {
                BlockPos step = pos.relative(face);
                if (shop.inside(step) && level.hasChunkAt(step)
                        && level.getFluidState(step).isEmpty() && level.getFluidState(step.above()).isEmpty()
                        && level.noCollision(resident, resident.getBoundingBox().move(Vec3.atBottomCenterOf(step).subtract(resident.position()))))
                    destinations.add(step);
            }
            Path desired = destinations.isEmpty() ? null : resident.getNavigation().createPath(destinations, 0);
            if (desired != null && desired.canReach() && destinations.contains(desired.getTarget())) {
                display = candidate;
                destination = desired.getTarget();
                deadline = Math.max(deadline, level.getGameTime() + SettlerTravel.timeBudget(resident,desired,150,urgentOnly?1.05D:.80D));
                resident.getNavigation().moveTo(desired, urgentOnly?1.05D:.80D);
                return;
            }
        }
        finish(level, availability ? ResidentShopLife.Outcome.UNREACHABLE : ResidentShopLife.Outcome.EMPTY);
    }

    private void finish(ServerLevel level, ResidentShopLife.Outcome why) {
        resident.shopLife().remember(shop, why, ItemStack.EMPTY, level.getGameTime());
        done = true;
    }

    @Override public void stop() {
        resident.getNavigation().stop();
        shop = null; display = null; path = null;
        nextTry = Math.max(nextTry, resident.level().getGameTime() + 40);
    }
}
