package fr.wapiticraft.settlers;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.network.chat.Component;

/** An authored voice, with a small recent-line history for each viewer. */
final class ResidentDialogue {
    private static final String ROOT="settlers.resident.talk.";
    private final LinkedHashMap<UUID,LinkedHashMap<String,Integer>> recent=new LinkedHashMap<>(16,.75f,true);

    Component line(Resident resident,UUID viewer,String intent,Object... facts) {
        String group=ROOT+resident.profile().tone().voiceFor(intent).name().toLowerCase(Locale.ROOT)+"."+intent;
        var memory=recent.computeIfAbsent(viewer,key->new LinkedHashMap<>(16,.75f,true));
        while(recent.size()>16) recent.pollFirstEntry();
        Integer last=memory.get(group);
        int variant=last==null ? resident.getRandom().nextInt(3) : (last+1+resident.getRandom().nextInt(2))%3;
        memory.put(group,variant);
        while(memory.size()>16) memory.pollFirstEntry();
        return Component.translatable(group+"."+variant,facts);
    }
}
