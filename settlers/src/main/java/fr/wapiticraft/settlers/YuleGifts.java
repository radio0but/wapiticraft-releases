package fr.wapiticraft.settlers;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

final class YuleGifts {
    private YuleGifts(){}
    static void give(ServerPlayer player,Resident r,ItemStack parcel){
        var level=player.serverLevel();
        var season=YuleSeason.current(level.getServer());
        if(season.isEmpty()) {tell(player,"gift_offseason");return;}
        var data=r.getPersistentData();long day=Math.floorDiv(level.getDayTime(),24000);
        if(data.contains("WapitiYulePlayerGiftSeason")&&data.getInt("WapitiYulePlayerGiftSeason")==season.getAsInt()
            &&data.getLong("WapitiYulePlayerGiftDay")>=day){tell(player,"gift_once",r.getName());return;}
        int before=r.interest().score();
        if(!r.interest().yuleGift()){tell(player,"gift_full",r.getName());return;}
        data.putInt("WapitiYulePlayerGiftSeason",season.getAsInt());data.putLong("WapitiYulePlayerGiftDay",day);
        if(!player.getAbilities().instabuild)parcel.shrink(1);
        r.showYuleParcel(65);
        level.sendParticles(ParticleTypes.HEART,r.getX(),r.getEyeY()+.35,r.getZ(),4,.25,.1,.25,.02);
        tell(player,"gift_thanks",r.getName(),r.interest().score()-before);
    }
    private static void tell(ServerPlayer p,String key,Object... args){
        p.displayClientMessage(Component.translatable("settlers.yule."+key,args),true);
    }
}
