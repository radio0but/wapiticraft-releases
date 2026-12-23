package fr.wapiticraft.settlers;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Nearby remarks share the same authored voice as the conversation window. */
final class ResidentHungerSpeech {
    private static final Map<ServerPlayer, Long> NEXT_REMARK = new WeakHashMap<>();
    private long next,nextInterest;
    private int lastSeverity;
    private static final long PER_RESIDENT = 1800;
    private static final long PER_LISTENER = 300;
    private static final double RANGE_SQUARED = 36;

    static String topic(Resident resident) {
        return resident.hunger().points() == 0 ? "starving" : "hungry";
    }

    private boolean fanTalk(Resident r,ServerLevel level){
        long now=level.getGameTime();
        if(!r.musicMemory().wantsToAnnounce(r,now)||r.isSleeping()||r.isTalking()||r.isSilent())return false;
        boolean heard=false;
        for(var p:level.players()){
            if(p.isSpectator()||!p.isAlive()||p.distanceToSqr(r)>RANGE_SQUARED||now<NEXT_REMARK.getOrDefault(p,0L))continue;
            p.sendSystemMessage(Component.translatable("settlers.resident.talk.speaker",r.getName(),r.musicMemory().line(r,p.getUUID())));
            NEXT_REMARK.put(p,now+300);heard=true;
        }
        if(heard)r.musicMemory().announced();
        return heard;
    }

    private boolean encoreTalk(Resident r,ServerLevel level){
        if(r.isSleeping()||r.isTalking()||r.isSilent())return false;
        long now=level.getGameTime();
        var near=level.players().stream().filter(p->!p.isSpectator()&&p.isAlive()
            &&p.distanceToSqr(r)<=RANGE_SQUARED&&now>=NEXT_REMARK.getOrDefault(p,0L)).toList();
        if(near.isEmpty())return false;
        var line=EncoreRumors.ambient(r,level);
        if(line==null)return false;
        for(var p:near){
            p.sendSystemMessage(Component.translatable("settlers.resident.talk.speaker",r.getName(),line));
            NEXT_REMARK.put(p,now+2400);
        }
        return true;
    }
    private void interests(Resident r,ServerLevel level){
        long now=level.getGameTime();
        if(r.isBaby()||!r.interest().low()||now<nextInterest||r.isSleeping()||r.isTalking()||r.isSilent())return;
        nextInterest=now+120;
        var nearby=level.players().stream().filter(p->!p.isSpectator()&&p.isAlive()
            &&p.distanceToSqr(r)<=RANGE_SQUARED&&now>=NEXT_REMARK.getOrDefault(p,0L)).toList();
        if(nearby.isEmpty())return;
        var wanted=r.shopLife().interest(r);
        var missing=ResidentInterest.absence(level,wanted,ShopDirectory.get(level).nearby(level,r.blockPosition(),SettlerTravel.RADIUS));
        if(missing.isEmpty()&&!r.interest().migrant())return;
        var topic=r.interest().migrant()?"moving":missing.equals("empty")?"interest_empty":"interest_missing";
        for(var p:nearby){
            var line=r.dialogue().line(r,p.getUUID(),topic,r.interest().preferred(r));
            p.sendSystemMessage(Component.translatable("settlers.resident.talk.speaker",r.getName(),line));
            NEXT_REMARK.put(p,now+300);
        }
        nextInterest=now+2400;
    }

    void tick(Resident resident, ServerLevel level) {
        if (!resident.hunger().hungry()) {
            lastSeverity = 0;
            if(!WapitiFanRecognition.nearby(resident,level,level.getGameTime())
                &&!encoreTalk(resident,level)&&!fanTalk(resident,level))interests(resident,level);
            return;
        }
        if (resident.isSleeping() || resident.isTalking() || resident.isSilent()) return;
        int severity = resident.hunger().points() == 0 ? 2 : 1;
        long now = level.getGameTime();
        if (now < next && severity <= lastSeverity) return;
        boolean heard = false;
        for (var player : level.players()) {
            if (player.isSpectator() || !player.isAlive() || player.distanceToSqr(resident) > RANGE_SQUARED
                    || now < NEXT_REMARK.getOrDefault(player, 0L)) continue;
            var line = resident.dialogue().line(resident, player.getUUID(), topic(resident));
            player.sendSystemMessage(Component.translatable("settlers.resident.talk.speaker", resident.getName(), line));
            NEXT_REMARK.put(player, now + PER_LISTENER);
            heard = true;
        }
        if (heard) {
            next = now + PER_RESIDENT;
            lastSeverity = severity;
        }
    }
}
