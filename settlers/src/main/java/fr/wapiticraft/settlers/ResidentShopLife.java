package fr.wapiticraft.settlers;

import java.util.LinkedHashMap;
import java.util.UUID;
import fr.wapiticraft.settlers.domain.ResidentPreferences;
import fr.wapiticraft.settlers.domain.ResidentProfile.Interest;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** Preferences, needs and observed visits are deliberately separate. */
final class ResidentShopLife {
    enum Outcome { ENTERED, EMPTY, UNREACHABLE, TOOK }
    record Observation(String here, Visit visit, ShopCategory interest, ShopCategory secondary, String partner, boolean musicianSeen, boolean canRequestBooking) {}
    record Visit(UUID shopId, String name, ShopCategory category, Outcome outcome, ItemStack item, long at) {}

    private final LinkedHashMap<UUID, Visit> visits = new LinkedHashMap<>();
    private ShopCategory affinity,secondaryAffinity;
    private long nextMeal,nextFamilyMeal;
    boolean familyMealDue(long now){return now>=nextFamilyMeal;}
    void familyMeal(long now){nextFamilyMeal=now+38_000;}
    private long nextInterest,nextGear;
    private ItemStack possession = ItemStack.EMPTY;
    java.util.Collection<Visit> knownVisits(){return java.util.List.copyOf(visits.values());}
    private UUID current;
    private String currentName = "";


    void observeLocation(Resident resident, ServerLevel level) {
        if (!possession.isEmpty() && level.getGameTime() >= nextInterest) possession = ItemStack.EMPTY;
        ShopMarker place = ShopDirectory.get(level).at(level, resident.blockPosition());
        UUID now = place == null ? null : place.shopId();
        if (now == null ? current == null : now.equals(current)) return;
        current = now;
        currentName = place == null ? "" : place.name();
        if(place!=null){
            resident.lifeStory().visited(place,CivicBook.day(level));
            entered(place,level.getGameTime());
        }
    }

    private void entered(ShopMarker shop, long now) {
        Visit earlier = visits.get(shop.shopId());
        if (earlier == null) remember(shop, Outcome.ENTERED, ItemStack.EMPTY, now);
    }

    ShopCategory interest(Resident resident) {
        if (affinity == null) {
            affinity=category(resident.profile().interest());
        }
        return affinity;
    }

    ShopCategory secondary(Resident resident) {
        var first=interest(resident);
        if(secondaryAffinity==null||secondaryAffinity==first) {
            var primary=Interest.valueOf(first.name());
            secondaryAffinity=category(ResidentPreferences.secondary(resident.profile().personality(),primary,resident.getUUID()));
        }
        return secondaryAffinity;
    }

    private static ShopCategory category(Interest value) { return ShopCategory.valueOf(value.name()); }

    boolean varyFirst(Resident resident,ServerLevel level) {
        return ResidentPreferences.triesSecondaryFirst(resident.profile().personality(),resident.getUUID(),
            Math.floorDiv(level.getDayTime(),24000),nextInterest);
    }

    boolean fedForFamily(long now) { return nextMeal>0 && now<nextMeal+12000; }

    boolean due(ShopCategory intent, long now) {
        return intent == ShopCategory.GROCER ? now >= nextMeal : intent==ShopCategory.EQUIPMENT ? now>=nextGear : now >= nextInterest;
    }

    boolean foodFirst(Resident resident) {
        return resident.hunger().hungry() || Math.floorMod(resident.getUUID().hashCode(), 3) != 0;
    }

    int observedPriority(ShopMarker shop, long now) {
        Visit past = visits.get(shop.shopId());
        if (past == null) return 1;
        if (past.outcome() == Outcome.TOOK) return 0;
        if (past.outcome() == Outcome.EMPTY || past.outcome() == Outcome.UNREACHABLE)
            return now - past.at() < 140 ? 4 : 2;
        return 1;
    }

    double shopScore(Resident resident,ShopMarker shop,ShopCategory wanted,long now) {
        double walk=Math.sqrt(resident.blockPosition().distSqr(shop.entry()));
        var traits=resident.profile().personality();
        Visit past=visits.get(shop.shopId());
        double cost=walk+(shop.category()==wanted?0:10);
        if(wanted==ShopCategory.GROCER) return cost+(past==null?2:observedPriority(shop,now)*2);
        if(past==null) cost-=traits.curiosity()*.065;
        else if(past.outcome()==Outcome.TOOK && wanted.desired(past.item())) cost-=3+traits.patience()*.045;
        else if(past.outcome()==Outcome.EMPTY||past.outcome()==Outcome.UNREACHABLE) cost+=8;
        return cost;
    }

    int articleScore(Resident resident,ShopMarker shop,ItemStack stack,ItemStack avoid,boolean repeatPenalty) {
        int rank=taste(resident,stack);
        int nutrition=ResidentMeals.nutrition(stack);
        if(nutrition>0&&resident.hunger().urgent())return 12*nutrition+rank/8;
        var level=resident.level();
        if(nutrition>0&&level instanceof ServerLevel season&&YuleSeason.current(season.getServer()).isPresent()
            &&ResidentMeals.yulePoultry(stack))rank+=115;
        if(nutrition==0&&level instanceof ServerLevel server && shop.category()!=ShopCategory.EQUIPMENT){
            var wardrobe=resident.homeLife().wardrobe(server,resident);
            if(wardrobe!=null&&wardrobe.collected(resident.getUUID(),stack))rank-=110;
        }
        var previous=visits.get(shop.shopId());
        if(repeatPenalty&&previous!=null&&previous.outcome()==Outcome.TOOK&&ItemStack.isSameItemSameComponents(previous.item(),stack))rank-=38;
        if(!avoid.isEmpty()&&ItemStack.isSameItemSameComponents(avoid,stack))rank-=55;
        return rank;
    }

    private static int taste(Resident r,ItemStack item){
        var key=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem());
        int hash=key.hashCode() ^ r.getUUID().hashCode();
        hash=(hash^(hash>>>16))*0x7feb352d;
        hash=(hash^(hash>>>15))*0x846ca68b;
        return Math.floorMod(hash^(hash>>>16),48);
    }
    static net.minecraft.network.chat.Component specialRequest(Resident r,boolean meal){
        var items=net.minecraft.core.registries.BuiltInRegistries.ITEM;
        String[] names;
        if(meal)names=new String[]{"apple","bread","cooked_salmon","baked_potato","pumpkin_pie","mushroom_stew","cooked_beef","cookie","beetroot_soup"};
        else if(r.shopLife().interest(r)==ShopCategory.MUSIC||r.shopLife().secondary(r)==ShopCategory.MUSIC)
            names=new String[]{"music_disc_cat","music_disc_blocks","music_disc_chirp","music_disc_wait","music_disc_far","music_disc_13","music_disc_mall","music_disc_mellohi","music_disc_stal","music_disc_strad","music_disc_ward","music_disc_11","music_disc_pigstep","music_disc_otherside","music_disc_relic","music_disc_5","music_disc_creator","music_disc_creator_music_box","music_disc_precipice"};
        else if(r.shopLife().interest(r)==ShopCategory.BOOKS)
            names=new String[]{"book","writable_book","bookshelf","chiseled_bookshelf"};
        else names=new String[]{"flower_pot","painting","lantern","decorated_pot","orange_banner","purple_banner","blue_banner"};
        var options=java.util.Arrays.stream(names)
            .map(name->items.get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(name)).getDefaultInstance())
            .filter(item->!item.isEmpty()).sorted(java.util.Comparator.<ItemStack>comparingInt(item->taste(r,item)).reversed()).toList();
        var wardrobe=!meal&&r.level() instanceof ServerLevel server?r.homeLife().wardrobe(server,r):null;
        return options.stream().filter(item->wardrobe==null||!wardrobe.collected(r.getUUID(),item))
            .findFirst().orElse(options.getFirst()).getHoverName();
    }

    void homeMeal(Resident resident,long now){
        nextMeal=now+(resident.hunger().points()<=14?200:3200);
    }
    private void shopped(Resident resident,ServerLevel level,ShopMarker shop){
        if(!shop.shopId().equals(current)){
            current=shop.shopId();currentName=shop.name();resident.lifeStory().visited(shop,CivicBook.day(level));
        }
    }
    void tookHome(Resident resident,ServerLevel level,ShopMarker shop,ShopCategory intent,ItemStack item,long now){
        shopped(resident,level,shop);
        switch(intent){
            case GROCER -> nextMeal=now+200;
            case EQUIPMENT -> nextGear=now+6400;
            default -> nextInterest=now+6400;
        }
        remember(shop,Outcome.TOOK,item,now);
    }
    void took(Resident resident, ServerLevel level, ShopMarker shop, ShopCategory goal, ItemStack item, long now) {
        shopped(resident,level,shop);
        if (goal == ShopCategory.GROCER) {
            int nutrition=ResidentMeals.nutrition(item);
            if (nutrition>0) {
                int shared = SettlerFamilies.get(level).shareMeal(level, resident, nutrition);
                resident.hunger().eat(nutrition - shared);
            }
            // A hungry resident takes smaller meals more frequently until their reserve recovers.
            nextMeal = now + (resident.hunger().points() <= 14 ? 200 : 3200);
        } else {
            // Keep a non-food purchase in personal belongings until the next use cycle.
            possession = item.copy();
            nextInterest = now + 6400;
        }
        remember(shop, Outcome.TOOK, item, now);
    }

    void remember(ShopMarker shop, Outcome result, ItemStack item, long now) {
        var visit = new Visit(shop.shopId(), shop.name(), shop.category(), result, item.copy(), now);
        visits.remove(shop.shopId());
        visits.put(shop.shopId(), visit);
        while (visits.size() > 6) visits.pollFirstEntry();
    }

    Observation observation(Resident resident, ServerLevel level) {
        observeLocation(resident,level);
        var visit=visits.isEmpty() ? null : visits.lastEntry().getValue();
        var couples=SettlerCouples.get(level);
        var bond=couples.bond(resident.getUUID());
        var other=couples.nearbyPartner(resident,level);
        var name=bond==null||bond.bereaved() ? "" : other==null ? bond.name() : other.getName().getString();
        return new Observation(currentName,visit,interest(resident),secondary(resident),name,resident.musicMemory().hasMemory(),resident.musicMemory().canRequestBooking(resident));
    }

    CompoundTag save(HolderLookup.Provider provider) {
        var tag = new CompoundTag();
        if (affinity != null) tag.putString("Affinity", affinity.key());
        if (secondaryAffinity != null) tag.putString("SecondaryAffinity",secondaryAffinity.key());
        tag.putLong("NextMeal", nextMeal);
        tag.putLong("NextFamilyMeal",nextFamilyMeal);
        tag.putLong("NextInterest", nextInterest);
        tag.putLong("NextGear",nextGear);
        if (!possession.isEmpty()) tag.put("Possession", possession.save(provider));
        ListTag saved = new ListTag();
        for (Visit v : visits.values()) {
            var entry = new CompoundTag();
            entry.putUUID("ShopId", v.shopId());
            entry.putString("Name", v.name());
            entry.putString("Category", v.category().key());
            entry.putString("Outcome", v.outcome().name());
            entry.putLong("At", v.at());
            if (!v.item().isEmpty()) entry.put("Item", v.item().save(provider));
            saved.add(entry);
        }
        tag.put("Visits", saved);
        return tag;
    }

    void load(CompoundTag tag, HolderLookup.Provider provider) {
        affinity = tag.contains("Affinity") ? ShopCategory.parse(tag.getString("Affinity")) : null;
        if (affinity != null && affinity != ShopCategory.BOOKS && affinity != ShopCategory.MUSIC && affinity != ShopCategory.DECOR && affinity != ShopCategory.GENERAL) affinity = ShopCategory.BOOKS;
        secondaryAffinity=tag.contains("SecondaryAffinity") ? ShopCategory.parse(tag.getString("SecondaryAffinity")) : null;
        if(secondaryAffinity!=null && secondaryAffinity!=ShopCategory.BOOKS && secondaryAffinity!=ShopCategory.MUSIC && secondaryAffinity!=ShopCategory.DECOR && secondaryAffinity!=ShopCategory.GENERAL) secondaryAffinity=null;
        nextMeal = tag.getLong("NextMeal");
        nextFamilyMeal=tag.getLong("NextFamilyMeal");
        nextInterest = tag.getLong("NextInterest");
        nextGear=tag.getLong("NextGear");
        possession = ItemStack.parseOptional(provider, tag.getCompound("Possession"));
        visits.clear();
        for (Tag row : tag.getList("Visits", Tag.TAG_COMPOUND)) {
            CompoundTag data = (CompoundTag) row;
            if (!data.hasUUID("ShopId")) continue;
            try {
                UUID shopId = data.getUUID("ShopId");
                visits.put(shopId, new Visit(shopId, data.getString("Name"), ShopCategory.parse(data.getString("Category")),
                    Outcome.valueOf(data.getString("Outcome")), ItemStack.parseOptional(provider, data.getCompound("Item")),
                    data.getLong("At")));
                if (visits.size() > 6) visits.pollFirstEntry();
            } catch (IllegalArgumentException ignored) { /* A removed visit type is safe to forget. */ }
        }
    }
}
