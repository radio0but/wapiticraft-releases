package fr.wapiticraft.settlers;

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import java.util.Comparator;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.InterModComms;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/** Optional Hall-side adapter: surprise guests still use ordinary tickets, pathfinding and seats. */
final class EncoreHall {
    static void offer(FMLCommonSetupEvent event) {
        InterModComms.sendTo(Settlers.ID,"wapiticraft_musicians","encore-hall-v1",
            () -> (java.util.function.BiFunction<ServerLevel,CompoundTag,Integer>) EncoreHall::request);
    }

    private static int request(ServerLevel level,CompoundTag req) {
        if (level!=level.getServer().overworld() || !req.contains("Stage")) return 0;
        var stage=BlockPos.of(req.getLong("Stage"));
        if(req.getString("Operation").equals("clear")&&req.hasUUID("Show")){
            ShowTickets.get(level).clearInvitations(req.getUUID("Show"));
            return 1;
        }
        if (!level.hasChunkAt(stage)) return 0;
        var hall=ShopDirectory.get(level).at(level,stage);
        if (hall==null || hall.category()!=ShopCategory.CONCERT_HALL) return 0;
        var op=req.getString("Operation");
        if (op.equals("remember")&&req.hasUUID("Show")){
            var show=ShowBridge.find(level,req.getUUID("Show"));
            if(show==null||!show.encore()||!show.status().equals("FINISHED")||!show.stage().equals(stage))return 0;
            EncoreRumors.get(level).performed(stage,CivicBook.day(level));
            return 1;
        }
        if (op.equals("present") && req.hasUUID("Player")) {
            var player=level.getServer().getPlayerList().getPlayer(req.getUUID("Player"));
            return player!=null && player.level()==level && !player.isSpectator() && hall.inside(player.blockPosition()) ? 1 : 0;
        }
        var seats=VenueDirectory.get(level).seats(level,hall,stage,true);
        if (op.equals("ready")) return seats.stream().anyMatch(p->!SeatBlock.isSeatOccupied(level,p))?1:0;
        if(op.equals("seated") && req.hasUUID("Show")){
            var show=ShowBridge.find(level,req.getUUID("Show"));
            return show==null?0:ShowTickets.get(level).redeemed(show,seats.stream().filter(p->SeatBlock.isSeatOccupied(level,p)).toList());
        }
        if (!op.equals("invite") || !req.hasUUID("Show")) return 0;
        var show=ShowBridge.find(level,req.getUUID("Show"));
        if (show==null || !show.scheduled() || !show.stage().equals(stage) || !show.encore()) return 0;
        var book=ShowTickets.get(level);
        var guests=level.getEntitiesOfClass(Resident.class,new AABB(stage).inflate(48,10,48), r->
                r.isAlive() && !r.isSleeping() && !r.isBaby() && !r.isPassenger() && !r.hunger().urgent()
                && !r.interest().returningHome() && r.interest().ticket()==null
                && !SettlerFamilies.get(level).isGuardian(level,r));
        guests.sort(Comparator.comparingDouble(r->stage.distToCenterSqr(r.position())));
        int invited=0;
        for(var guest:guests) {
            if (invited>=Math.min(32,seats.size())) break;
            var ticket=book.invite(level,show,hall,seats,guest.getUUID());
            if(ticket==null) continue;
            guest.interest().ticket(ticket);invited++;
        }
        return invited;
    }
}
