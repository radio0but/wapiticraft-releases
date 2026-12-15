package fr.wapiticraft.settlers.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalLong;

/** One chunk's flags in placement order. A later flag's calendar never pauses. */
public final class FoundingCampaign {
    public static final int DURATION_DAYS = 30;

    // Insertion order also breaks ties for flags placed on the same Minecraft day.
    private final Map<Long, Long> flags = new LinkedHashMap<>();
    private final Map<Long,Integer> durations=new LinkedHashMap<>();
    public int days(long flag){return durations.getOrDefault(flag,DURATION_DAYS);}
    private long lastArrivalDay = Long.MIN_VALUE;

    public Map<Long, Long> flags() { return Collections.unmodifiableMap(flags); }
    public long lastArrivalDay() { return lastArrivalDay; }

    public boolean place(long position,long today){return place(position,today,DURATION_DAYS);}
    public boolean place(long position,long today,int duration){
        if(flags.putIfAbsent(position,today)!=null)return false;
        durations.put(position,Math.clamp(duration,1,90));
        return true;
    }

    public boolean remove(long position) {
        durations.remove(position);return flags.remove(position) != null;
    }

    public boolean expired(long position, long today) {
        Long placed = flags.get(position);
        return placed != null && today - placed >= days(position);
    }

    public OptionalLong active(long today) {
        for (var flag : flags.entrySet()) {
            long placed = flag.getValue();
            if (today >= placed && today - placed < days(flag.getKey())) return OptionalLong.of(flag.getKey());
        }
        return OptionalLong.empty();
    }

    public boolean canArrive(long position, long today) {
        if (today <= lastArrivalDay) return false;
        OptionalLong active = active(today);
        return active.isPresent() && active.getAsLong() == position;
    }

    public void recordArrival(long day) {
        lastArrivalDay = Math.max(lastArrivalDay, day);
    }
}
