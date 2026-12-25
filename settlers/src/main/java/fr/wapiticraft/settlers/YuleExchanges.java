package fr.wapiticraft.settlers;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import fr.wapiticraft.settlers.domain.YuleHours;

final class YuleExchanges {
    private static final Map<ServerLevel,YuleExchanges> STATE=new WeakHashMap<>();
    private final Map<UUID,Place> places=new LinkedHashMap<>();
    private final Map<UUID,List<net.minecraft.world.item.ItemStack>> startingStock=new HashMap<>();
    private final Set<UUID> exchanged=new HashSet<>(),present=new HashSet<>();
    private static final boolean TRACE=Boolean.getBoolean("wapiticraft.yule.trace");
    private long day=Long.MIN_VALUE;
    private int year=Integer.MIN_VALUE;
    record Place(BlockPos tree,BlockPos aim){}
    private static YuleExchanges get(ServerLevel l){return STATE.computeIfAbsent(l,x->new YuleExchanges());}
    static Place place(ServerLevel l,Resident r){
        return YuleHours.hour(l.getDayTime())<YuleHours.TREE_END?get(l).places.get(r.getUUID()):null;
    }
    static void arrive(ServerLevel l,Resident r){
        if(get(l).present.add(r.getUUID())){
            r.interest().yuleCheer(10);
            if(TRACE)com.mojang.logging.LogUtils.getLogger().info("[Yule QA] At the tree: {}",r.getName().getString());
        }
    }
    private static HouseholdStock cupboard(ServerLevel l,Resident r){
        if(!r.isBaby())return r.homeLife().wardrobe(l,r);
        var c=r.childhood();
        if(c==null)return null;
        for(var id:new UUID[]{r.profile().parentA(),r.profile().parentB()})
            if(id!=null&&l.getEntity(id) instanceof Resident parent){
                var w=parent.homeLife().wardrobe(l,parent);
                if(w!=null&&w.accepts(l,parent))return w;
            }
        return null;
    }
    static List<net.minecraft.world.item.ItemStack> stock(ServerLevel l,Resident r){
        var wardrobe=cupboard(l,r);
        return wardrobe==null?List.of():wardrobe.yuleGiftStock(r.getUUID());
    }
    static boolean transfer(ServerLevel l,Resident from,Resident to,List<net.minecraft.world.item.ItemStack> eligible){
        var a=cupboard(l,from);var b=cupboard(l,to);
        if(a==null||b==null||(!from.isBaby()&&!a.accepts(l,from))||(!to.isBaby()&&!b.accepts(l,to)))return false;
        var gift=a.transferYuleGift(from.getUUID(),b,to.getUUID(),to.getName().getString(),eligible);
        if(gift.isEmpty())return false;
        if(TRACE)com.mojang.logging.LogUtils.getLogger().info("[Yule QA] Wardrobe gift: {} -> {} : {}",
            from.getName().getString(),to.getName().getString(),gift.getHoverName().getString());
        from.showYuleParcel(28);to.showYuleParcel(45);to.interest().yuleGift();
        to.lifeStory().collected(gift,CivicBook.day(l));
        l.sendParticles(ParticleTypes.HAPPY_VILLAGER,to.getX(),to.getEyeY(),to.getZ(),5,.2,.2,.2,.025);
        return true;
    }
    static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post e){
        if(e.getServer().getTickCount()%20!=0)return;
        var season=YuleSeason.current(e.getServer());
        for(var l:e.getServer().getAllLevels())get(l).run(l,season.orElse(Integer.MIN_VALUE));
    }
    private void run(ServerLevel l,int season){
        int hour=YuleHours.hour(l.getDayTime());
        if(season==Integer.MIN_VALUE||hour>=YuleHours.TREE_END||!l.dimensionType().hasSkyLight()){
            places.clear();present.clear();return;
        }
        long current=Math.floorDiv(l.getDayTime(),24000L);
        if(current!=day||season!=year){
            places.clear();present.clear();exchanged.clear();startingStock.clear();day=current;year=season;
        }
        if(hour<500&&l.getGameTime()%100<20){
            var residents=new TreeMap<UUID,Resident>();
            for(var player:l.players())for(var r:l.getEntitiesOfClass(Resident.class,AABB.ofSize(player.position(),150,34,150),YuleParties::available)){
                if(residents.size()>=160)break;
                residents.put(r.getUUID(),r);
            }
            var used=new HashSet<BlockPos>();
            for(var spot:places.values())used.add(spot.aim());
            for(var r:residents.values()){
                if(places.containsKey(r.getUUID())||YuleParties.get(l).forGuest(r)!=null)continue;
                var spots=TownCenters.get(l).meeting(l,r.blockPosition(),season);
                var target=spots.stream().filter(a->!used.contains(a.aim())).findFirst().orElse(null);
                if(target!=null){places.put(r.getUUID(),target);used.add(target.aim());startingStock.put(r.getUUID(),stock(l,r));}
            }
        }
        if(hour<280)return;
        Map<BlockPos,List<Resident>> groups=new HashMap<>();
        for(var id:present)if(places.containsKey(id)&&l.getEntity(id) instanceof Resident r
                &&YuleParties.available(r)&&ResidentHome.close(r,places.get(id).aim())){
            var spot=places.get(id);
            groups.computeIfAbsent(spot.tree(),x->new ArrayList<>()).add(r);
        }
        for(var group:groups.values()){
            group.sort(Comparator.comparing(Resident::getUUID));
            if(group.size()<2)continue;
            for(int i=0;i<group.size();i++){
                var from=group.get(i);
                if(exchanged.contains(from.getUUID()))continue;
                var tag=from.getPersistentData();
                if(tag.getInt("WapitiTreeGiftSeason")==season&&tag.contains("WapitiTreeGiftDay")&&tag.getLong("WapitiTreeGiftDay")==current)continue;
                for(int offset=1;offset<group.size();offset++)if(transfer(l,from,group.get((i+offset)%group.size()),startingStock.getOrDefault(from.getUUID(),List.of()))){
                    exchanged.add(from.getUUID());
                    tag.putInt("WapitiTreeGiftSeason",season);tag.putLong("WapitiTreeGiftDay",current);break;
                }
            }
        }
    }
}
