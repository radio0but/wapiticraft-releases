package fr.wapiticraft.settlers;

import java.util.LinkedHashMap;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

/** The town talks about a completed performance, not about a reservation or a player visit. */
final class EncoreRumors extends SavedData {
    private static final Factory<EncoreRumors> FACTORY=new Factory<>(EncoreRumors::new,EncoreRumors::load,null);
    private static final WeakHashMap<ServerPlayer,Long> NEXT_DIGRESSION=new WeakHashMap<>();
    private static final int MAX_VENUES=256;
    private static final int FADE_DAYS=24;
    private final LinkedHashMap<BlockPos,Long> shows=new LinkedHashMap<>();

    static EncoreRumors get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY,"wapiticraft_encore_rumors");
    }
    static EncoreRumors load(CompoundTag tag,HolderLookup.Provider provider) {
        var rumors=new EncoreRumors();
        for(var row:tag.getList("Shows",Tag.TAG_COMPOUND)){
            if(rumors.shows.size()>=MAX_VENUES)break;
            var value=(CompoundTag)row;
            if(value.contains("Pos",Tag.TAG_LONG)&&value.contains("Day",Tag.TAG_LONG))
                rumors.shows.put(BlockPos.of(value.getLong("Pos")),value.getLong("Day"));
        }
        return rumors;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider provider){
        var rows=new ListTag();
        shows.forEach((pos,day)->{
            var row=new CompoundTag();row.putLong("Pos",pos.asLong());row.putLong("Day",day);rows.add(row);
        });
        tag.put("Shows",rows);
        return tag;
    }
    void performed(BlockPos stage,long day) {
        if(shows.getOrDefault(stage,Long.MIN_VALUE)>=day)return;
        shows.remove(stage);
        shows.put(stage.immutable(),day);
        if(shows.size()>MAX_VENUES)shows.pollFirstEntry();
        setDirty();
    }
    long localDay(BlockPos pos,long today) {
        long newest=Long.MIN_VALUE;
        for(var row:shows.entrySet())
            if(row.getValue()<=today && row.getValue()>newest && row.getKey().distSqr(pos)<=80*80)
                newest=row.getValue();
        return newest;
    }
    static long age(long today,long memory) {
        return memory==Long.MIN_VALUE||memory>today?Long.MAX_VALUE:today-memory;
    }
    static int strength(long age) {
        return age>=0&&age<FADE_DAYS ? FADE_DAYS-(int)age : 0;
    }
    private static int intensity(Resident resident,ServerLevel level){
        long today=CivicBook.day(level);
        long day=Math.max(resident.lifeStory().encoreSeen(),get(level).localDay(resident.blockPosition(),today));
        return strength(age(today,day));
    }
    private static String style(Resident r){
        return switch(r.profile().tone()){
            case BUBBLY,ROCKER,PLAYFUL,CURIOUS->"excited";
            case RESERVED,DRY,PRACTICAL,CAUTIOUS,GRUMPY->"dry";
            default->"warm";
        };
    }
    static Component ambient(Resident resident,ServerLevel level) {
        int strength=intensity(resident,level);
        if(strength==0||resident.isBaby())return null;
        int factor=resident.musicMemory().fan(resident)?2:1;
        // Per-resident only once in a while; the shared listener delay prevents crowd spam.
        if(resident.getRandom().nextInt(192)>=strength*factor)return null;
        return remark(resident,strength);
    }
    static Component digression(Resident resident,ServerPlayer player,SettlerDialogueGraph.Node topic,
                                boolean alreadySidetracked) {
        if(alreadySidetracked||resident.isBaby()||resident.hunger().hungry()
                ||!WapitiFanRecognition.memberKey(player.getGameProfile().getName()).isEmpty()
                ||!casual(topic))return null;
        long now=player.serverLevel().getGameTime();
        if(now<NEXT_DIGRESSION.getOrDefault(player,0L))return null;
        int strength=intensity(resident,player.serverLevel());
        int expression=resident.profile().personality().expressiveness();
        if(strength==0||resident.getRandom().nextInt(1000)>=digressionChance(strength,expression))return null;
        NEXT_DIGRESSION.put(player,now+12_000);
        return remark(resident,strength).append(" ").append(Component.translatable("settlers.encore.back."+style(resident)));
    }
    static int digressionChance(int strength,int expression){
        return strength<=0?0:Math.max(1,strength*(expression>=65?2:1));
    }
    static boolean casual(SettlerDialogueGraph.Node topic){
        return topic==SettlerDialogueGraph.Node.TASTES||topic==SettlerDialogueGraph.Node.OTHER_TASTE
            ||topic==SettlerDialogueGraph.Node.FEELING;
    }
    private static net.minecraft.network.chat.MutableComponent remark(Resident r,int strength){
        String style=style(r);
        String source=r.lifeStory().encoreSeen()!=Long.MIN_VALUE?"witness":"heard";
        String age=strength<=8?"faded":source;
        return Component.translatable("settlers.encore."+age+"."+style);
    }
}
