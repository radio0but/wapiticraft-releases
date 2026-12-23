package fr.wapiticraft.musicians;

import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.InterModComms;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/** Advertises the authoritative show schedule to compatible Settlers versions, without linking classes. */
final class SettlersAudienceBridge {
    private static volatile BiFunction<ServerLevel,CompoundTag,Integer> hall;
    static int hall(ServerLevel level,BlockPos stage,String operation,UUID id){
        if(hall==null&&net.neoforged.fml.ModList.get().isLoaded("wapiticraft_settlers")) loadHall();
        if(hall==null)return 0;
        var request=new CompoundTag();request.putLong("Stage",stage.asLong());request.putString("Operation",operation);
        if(id!=null)request.putUUID(operation.equals("present")?"Player":"Show",id);
        return hall.apply(level,request);
    }
    @SuppressWarnings("unchecked")
    private static synchronized void loadHall(){
        if(hall!=null)return;
        InterModComms.getMessages(Musicians.ID,"encore-hall-v1"::equals)
            .filter(msg->"wapiticraft_settlers".equals(msg.senderModId())).forEach(msg->{
                if(msg.messageSupplier().get() instanceof BiFunction<?,?,?> fn)
                    hall=(BiFunction<ServerLevel,CompoundTag,Integer>)fn;
            });
    }
    static void offer(FMLCommonSetupEvent e){
        InterModComms.sendTo(Musicians.ID,"wapiticraft_settlers","encore-watch-v1",
            ()->(java.util.function.BiConsumer<ServerLevel,CompoundTag>)( (level,n) -> {
                if(n.hasUUID("Show")) SecretEncore.audienceFinished(level,n.getUUID("Show"),n.getBoolean("Applause"));
            }));
        InterModComms.sendTo(Musicians.ID,"wapiticraft_settlers","show-social-v1",
            ()->(java.util.function.BiPredicate<net.minecraft.world.entity.Mob,UUID>)
                ((mob,guest)->mob instanceof MusicianEntity artist&&artist.greeting(guest)));
        InterModComms.sendTo(Musicians.ID,"wapiticraft_settlers","show-musician-v1",
            ()->(java.util.function.Predicate<net.minecraft.world.entity.Mob>)(mob->mob instanceof MusicianEntity));
        InterModComms.sendTo(Musicians.ID,"wapiticraft_settlers","show-status-v1",
            ()->(BiFunction<ServerLevel,UUID,CompoundTag>)SettlersAudienceBridge::status);
        InterModComms.sendTo(Musicians.ID,"wapiticraft_settlers","show-contract-v1",
            ()->(Function<ItemStack,Optional<UUID>>)(stack->stack.getItem() instanceof PerformanceContractItem
                ?ContractIdentity.canonicalId(stack):Optional.empty()));
    }
    private static CompoundTag status(ServerLevel level,UUID id){
        var response=new CompoundTag();
        var data=ScheduledShowData.get(level);
        var show=data.findByContract(id).orElse(null);
        var stage=data.stage(id);
        if(show!=null&&stage!=null){
            response.putLong("Date",show.scheduledOverworldTick());
            response.putBoolean("Real",data.realTime(show)!=null);
            response.putLong("Stage",stage.asLong());
            response.putUUID("Owner",show.ownerId());
            response.putString("Status",show.status().name());
            response.putBoolean("Encore",SecretEncore.isEncore(level,id));
            response.putString("Title",data.stageNames().getOrDefault(stage,""));
        }
        return response;
    }
}
