package fr.wapiticraft.musicians;

import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.InterModComms;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/** Advertises the authoritative show schedule to compatible Settlers versions, without linking classes. */
final class SettlersAudienceBridge {
    static void offer(FMLCommonSetupEvent e){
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
            response.putString("Title",data.stageNames().getOrDefault(stage,""));
        }
        return response;
    }
}
