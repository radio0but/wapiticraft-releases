package fr.wapiticraft.settlers;

import java.util.WeakHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Dialogue Easter egg only. Use the authenticated game-profile name, not a nickname or chat text. */
final class WapitiFanRecognition {
    private record Member(String username,String firstName,String key) {}
    // Enter an exact Java username to enable another WapitiWoop member; blank entries stay dormant.
    private static final Member[] MEMBERS={
        new Member("manu42_______","Wapiti-Manu","manu"),
        new Member("uldarik","Wapiti-Marc","marc"),
        new Member("","Wapiti-Joe","member"),
        new Member("","Wapiti-Vic","member")
    };
    private static final WeakHashMap<ServerPlayer,Long> NEXT_AMBIENT=new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer,Long> NEXT_HEARTS=new WeakHashMap<>();

    static boolean showsHearts(String username){
        return memberKey(username).equals("manu")||memberKey(username).equals("marc");
    }

    static String memberKey(String name) {
        var member=lookup(name);
        return member==null?"":member.key;
    }
    private static Member lookup(String name) {
        if(name==null||name.isEmpty())return null;
        for(var member:MEMBERS)
            if(!member.username.isEmpty()&&member.username.equalsIgnoreCase(name))return member;
        return null;
    }
    static Component greeting(Resident resident,ServerPlayer player) {
        if(!resident.musicMemory().fan(resident))return null;
        var member=lookup(player.getGameProfile().getName());
        return member==null?null:Component.translatable("settlers.wapiti_fan."+member.key,member.firstName);
    }
    static boolean nearby(Resident resident,ServerLevel level,long now) {
        if(!resident.musicMemory().superFan(resident)||resident.isSleeping()||resident.isTalking()||resident.isSilent())return false;
        boolean spoke=false;
        for(var player:level.players()) {
            if(player.isSpectator()||!player.isAlive()||player.distanceToSqr(resident)>36||!resident.hasLineOfSight(player))continue;
            if(player.distanceToSqr(resident)<=16 && now>=NEXT_HEARTS.getOrDefault(player,0L)
                    && showsHearts(player.getGameProfile().getName())){
                level.sendParticles(player,net.minecraft.core.particles.ParticleTypes.HEART,false,
                    resident.getX(),resident.getY()+resident.getBbHeight()+.12,resident.getZ(),3,.22,.15,.22,.025);
                NEXT_HEARTS.put(player,now+800);
            }
            if(now<NEXT_AMBIENT.getOrDefault(player,0L))continue;
            var line=greeting(resident,player);
            if(line==null)continue;
            player.sendSystemMessage(Component.translatable("settlers.resident.talk.speaker",resident.getName(),line));
            NEXT_AMBIENT.put(player,now+3600);
            spoke=true;
        }
        return spoke;
    }
}
