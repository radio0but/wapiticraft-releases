package fr.wapiticraft.settlers;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import fr.wapiticraft.settlers.domain.ResidentProfile;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Persistent and exclusive. Unloading or failing to find lodging never ends a relationship. */
final class SettlerCouples extends SavedData {
    private static final Factory<SettlerCouples> FACTORY=new Factory<>(SettlerCouples::new,SettlerCouples::load);
    private static final long LAPSE=24000L*3;
    private static final double MEETING_RANGE=4.5;
    private record Key(UUID a,UUID b) {
        static Key of(UUID a,UUID b) { return a.compareTo(b)<0 ? new Key(a,b) : new Key(b,a); }
    }
    record Bond(UUID partner,String name,long since,boolean bereaved) {}
    private record History(int meetings,long last) {}
    private final Map<UUID,Bond> bonds=new HashMap<>();
    private final Map<Key,History> courtships=new HashMap<>();
    private long lastCleanup;

    static SettlerCouples get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,"wapiticraft_settlers_couples");
    }

    void clearRecords(){bonds.clear();courtships.clear();setDirty();}

    UUID partner(UUID resident) {
        Bond bond=bonds.get(resident);
        return bond==null||bond.bereaved() ? null : bond.partner();
    }

    Bond bond(UUID id) { return bonds.get(id); }

    Resident nearbyPartner(Resident resident,ServerLevel level) {
        var partner=partner(resident.getUUID());
        return partner!=null && level.getEntity(partner) instanceof Resident other && other.isAlive() ? other : null;
    }

    void observe(Resident self,ServerLevel level) {
        UUID who=self.getUUID();
        if(partner(who)!=null||self.interest().migrant()||self.isSleeping()||self.isBaby()||self.isInWaterOrBubble()||!self.isAlive()) return;
        long now=level.getServer().overworld().getGameTime();
        if(now-lastCleanup>1200) {
            lastCleanup=now;
            if(courtships.entrySet().removeIf(e->now-e.getValue().last()>LAPSE)) setDirty();
        }
        var candidates=level.getEntitiesOfClass(Resident.class,self.getBoundingBox().inflate(MEETING_RANGE,2.0,MEETING_RANGE),
            other->(bond(who)!=null ? bond(other.getUUID())==null
                    : bond(other.getUUID())==null && who.compareTo(other.getUUID())<0) && other.isAlive() && !other.isBaby() && !other.interest().migrant() && !other.isSleeping()
                && !other.isInWaterOrBubble()
                && self.distanceToSqr(other)<=MEETING_RANGE*MEETING_RANGE);
        candidates.sort(Comparator.comparingDouble(self::distanceToSqr));
        for(Resident other:candidates.stream().limit(6).toList()) {
            if(!self.hasLineOfSight(other)||!other.hasLineOfSight(self)) continue;
            var a=self.profile();var b=other.profile();
            if(!mutual(a,b)||CivicBook.get(level).parentRelated(who,other.getUUID(),a,b)) continue;
            var key=Key.of(who,other.getUUID());
            var memory=courtships.get(key);
            if(memory!=null && now-memory.last()<32) continue;
            if(memory==null && courtships.size()>=4096) {
                courtships.entrySet().stream().min(Comparator.comparingLong(e->e.getValue().last()))
                    .ifPresent(entry->courtships.remove(entry.getKey()));
            }
            int n=memory==null||now-memory.last()>LAPSE ? 1 : memory.meetings()+1;
            courtships.put(key,new History(n,now));
            setDirty();
            int threshold=12+Math.abs(a.personality().sociability()-b.personality().sociability())/18
                +(a.interest()==b.interest()?0:3);
            if(n>=threshold && pair(self,other,level,now)) return;
        }
    }

    boolean pair(Resident a,Resident b,ServerLevel level,long now) {
        var x=a.getUUID();var y=b.getUUID();
        if(x.equals(y)||!a.isAlive()||!b.isAlive()||a.isBaby()||b.isBaby()
                ||partner(x)!=null||bond(y)!=null||!mutual(a.profile(),b.profile())
                ||CivicBook.get(level).parentRelated(x,y,a.profile(),b.profile()))return false;
        var beds=SettlerBeds.get(level);
        var former=bond(x);
        boolean remarriage=former!=null;
        if(remarriage){
            var deceased=CivicBook.get(level).person(former.partner());
            if(deceased==null||deceased.alive()||!beds.joinWidowedHome(level,a,b))return false;
            b.homeChanged();
            a.homeLife().invalidate();
        }
        bonds.put(x,new Bond(y,b.getName().getString(),now,false));
        bonds.put(y,new Bond(x,a.getName().getString(),now,false));
        CivicBook.get(level).union(level,a,b);
        courtships.keySet().removeIf(k->k.a.equals(x)||k.b.equals(x)||k.a.equals(y)||k.b.equals(y));
        if(!remarriage){beds.release(x);beds.release(y);}
        for(Resident r:new Resident[]{a,b}) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.HEART,r.getX(),r.getY()+1.65,r.getZ(),6,.3,.25,.3,.03);
        }
        setDirty();
        return true;
    }

    void died(Resident resident,ServerLevel level) {
        var who=resident.getUUID();
        var bond=bonds.get(who);
        SettlerFamilies.get(level).parentDied(level,who);
        if(bond==null||bond.bereaved())return;
        bonds.put(who,new Bond(bond.partner(),bond.name(),bond.since(),true));
        var survivor=bonds.get(bond.partner());
        if(survivor!=null && survivor.partner().equals(who)) {
            bonds.put(bond.partner(),new Bond(who,resident.getName().getString(),survivor.since(),true));
        }
        SettlerBeds.get(level).release(who);
        if(level.getEntity(bond.partner()) instanceof Resident r)r.homeLife().invalidate();
        setDirty();
    }

    private static boolean mutual(ResidentProfile a,ResidentProfile b) {
        return openTo(a,b)&&openTo(b,a);
    }
    private static boolean openTo(ResidentProfile who,ResidentProfile other) {
        if(who.gender()==ResidentProfile.Gender.NON_BINARY||other.gender()==ResidentProfile.Gender.NON_BINARY) return true;
        return switch(who.orientation()) {
            case STRAIGHT -> who.gender()!=other.gender();
            case GAY -> who.gender()==other.gender();
            // Asexuality does not imply an absence of romantic attraction.
            case BI, ACE, UNSPECIFIED -> true;
        };
    }
    static SettlerCouples load(CompoundTag tag,HolderLookup.Provider provider) {
        var result=new SettlerCouples();
        for(Tag raw:tag.getList("Pairs",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)raw;
            if(!row.hasUUID("A")||!row.hasUUID("B")) continue;
            UUID a=row.getUUID("A"),b=row.getUUID("B");
            if(a.equals(b)||result.bonds.containsKey(a)||result.bonds.containsKey(b)) continue;
            long since=row.getLong("Since");boolean bereaved=row.getBoolean("Bereaved");
            result.bonds.put(a,new Bond(b,row.getString("NameB"),since,bereaved));
            result.bonds.put(b,new Bond(a,row.getString("NameA"),since,bereaved));
        }
        for(Tag raw:tag.getList("Meetings",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)raw;
            if(!row.hasUUID("A")||!row.hasUUID("B")||result.courtships.size()>=4096) continue;
            UUID a=row.getUUID("A"),b=row.getUUID("B");
            if(a.equals(b)||result.partner(a)!=null||result.partner(b)!=null) continue;
            result.courtships.put(Key.of(a,b),new History(Math.clamp(row.getInt("Count"),0,24),row.getLong("At")));
        }
        return result;
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider provider) {
        var pairs=new ListTag();
        bonds.forEach((a,bond)->{
            UUID b=bond.partner();
            if(a.compareTo(b)>=0) return;
            Bond reverse=bonds.get(b);
            if(reverse==null||!reverse.partner().equals(a)) return;
            var row=new CompoundTag();row.putUUID("A",a);row.putUUID("B",b);
            row.putString("NameA",reverse.name());row.putString("NameB",bond.name());
            row.putLong("Since",bond.since());row.putBoolean("Bereaved",bond.bereaved());pairs.add(row);
        });
        var history=new ListTag();
        courtships.forEach((key,seen)->{
            var row=new CompoundTag();row.putUUID("A",key.a);row.putUUID("B",key.b);
            row.putInt("Count",seen.meetings());row.putLong("At",seen.last());history.add(row);
        });
        tag.putInt("Format",1);tag.put("Pairs",pairs);tag.put("Meetings",history);
        return tag;
    }
}
