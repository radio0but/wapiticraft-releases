package fr.wapiticraft.settlers;

import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.InterModComms;
import net.neoforged.fml.ModList;

/** String/versioned IMC messages keep both mods independent at load and at runtime. */
final class ShowBridge {
    private static final String MUSICIANS="wapiticraft_musicians";
    private static volatile BiFunction<ServerLevel,UUID,CompoundTag> query;
    private static volatile Function<ItemStack,Optional<UUID>> identify;
    private static volatile java.util.function.BiConsumer<ServerLevel,CompoundTag> audience;
    static void completed(ServerLevel level, Show show, boolean applause) {
        if (audience==null) return;
        var tag=new CompoundTag();tag.putUUID("Show",show.id());tag.putBoolean("Applause",applause);
        audience.accept(level,tag);
    }
    private static volatile java.util.function.Predicate<net.minecraft.world.entity.Mob> musician;
    private static volatile java.util.function.BiPredicate<net.minecraft.world.entity.Mob,UUID> socialGuest;
    static boolean greetedBy(net.minecraft.world.entity.Mob musician,UUID resident){
        return socialGuest!=null&&socialGuest.test(musician,resident);
    }
    static boolean canRecognizeMusicians(){return available()&&musician!=null;}
    static boolean isMusician(net.minecraft.world.entity.Mob mob){return canRecognizeMusicians()&&musician.test(mob);}
    static boolean available(){
        if(query!=null&&identify!=null)return true;
        if(!ModList.get().isLoaded(MUSICIANS))return false;
        discover();
        return query!=null&&identify!=null;
    }
    @SuppressWarnings("unchecked")
    private static synchronized void discover(){
        if(query!=null&&identify!=null)return;
        // NeoForge 21.1 retains IMC queues but no longer dispatches the old IMC lifecycle events.
        InterModComms.getMessages(Settlers.ID,name->name.equals("show-status-v1")||name.equals("show-contract-v1")||name.equals("show-musician-v1")||name.equals("show-social-v1")||name.equals("encore-watch-v1"))
            .filter(m->MUSICIANS.equals(m.senderModId())).forEach(m->{
                var offer=m.messageSupplier().get();
                if(m.method().equals("show-status-v1")&&offer instanceof BiFunction<?,?,?> fn)
                    query=(BiFunction<ServerLevel,UUID,CompoundTag>)fn;
                if(m.method().equals("show-contract-v1")&&offer instanceof Function<?,?> fn)
                    identify=(Function<ItemStack,Optional<UUID>>)fn;
                if(m.method().equals("show-musician-v1")&&offer instanceof java.util.function.Predicate<?> check)
                    musician=(java.util.function.Predicate<net.minecraft.world.entity.Mob>)check;
                if(m.method().equals("encore-watch-v1")&&offer instanceof java.util.function.BiConsumer<?,?> observer)
                    audience=(java.util.function.BiConsumer<ServerLevel,CompoundTag>)observer;
                if(m.method().equals("show-social-v1")&&offer instanceof java.util.function.BiPredicate<?,?> visiting)
                    socialGuest=(java.util.function.BiPredicate<net.minecraft.world.entity.Mob,UUID>)visiting;
            });
    }
    record Show(UUID id,long date,boolean real,BlockPos stage,UUID owner,String status,String title,boolean encore){
        long remaining(ServerLevel s){return real?(date-System.currentTimeMillis())/50L:date-s.getDayTime();}
        boolean scheduled(){return status.equals("SCHEDULED");}
        boolean started(){return status.equals("STARTED");}
        boolean admission(ServerLevel s){return started()||scheduled()&&remaining(s)>=-20&&remaining(s)<=1200;}
    }
    static Show find(ServerLevel level,UUID contract){
        if(!available()||contract==null||level!=level.getServer().overworld())return null;
        var data=query.apply(level,contract);
        if(data.isEmpty()||!data.hasUUID("Owner"))return null;
        return new Show(contract,data.getLong("Date"),data.getBoolean("Real"),BlockPos.of(data.getLong("Stage")),
            data.getUUID("Owner"),data.getString("Status"),data.getString("Title"),data.getBoolean("Encore"));
    }
    static Optional<UUID> contract(ItemStack stack){return available()?identify.apply(stack):Optional.empty();}
    static ShopMarker venue(ServerLevel level,Show show){
        if(!level.hasChunkAt(show.stage())||!net.minecraft.core.registries.BuiltInRegistries.BLOCK
                .getKey(level.getBlockState(show.stage()).getBlock()).equals(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(MUSICIANS,"stage_tile")))return null;
        var marker=ShopDirectory.get(level).at(level,show.stage());
        return marker!=null&&marker.category()==ShopCategory.CONCERT_HALL?marker:null;
    }
}
