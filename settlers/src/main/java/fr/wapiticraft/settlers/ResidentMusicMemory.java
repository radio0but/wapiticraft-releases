package fr.wapiticraft.settlers;

import java.util.UUID;
import java.util.LinkedHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** Remembers a genuine line-of-sight encounter; never requires Musicians to load Settlers. */
final class ResidentMusicMemory {
    private UUID last;
    private String name="";
    private long seenAt,nextNotice,nextGreeting,announceUntil,nextBooking;
    private record Artist(String name,int meetings){}
    private final LinkedHashMap<UUID,Artist> roster=new LinkedHashMap<>();
    private UUID favorite;

    void rememberArtist(UUID id,String canonicalName){
        if(id==null||canonicalName.isBlank())return;
        var earlier=roster.remove(id);
        roster.put(id,new Artist(canonicalName,earlier==null?1:Math.min(100,earlier.meetings()+1)));
        if(favorite==null||!roster.containsKey(favorite)||roster.get(id).meetings()>roster.get(favorite).meetings())favorite=id;
        while(roster.size()>6){
            UUID removable=roster.keySet().stream().filter(other->!other.equals(favorite)).findFirst().orElseThrow();
            roster.remove(removable);
        }
    }

    java.util.List<String> favoriteNames(){
        if(favorite==null||!roster.containsKey(favorite))return java.util.List.of();
        return roster.entrySet().stream()
            .sorted(java.util.Comparator.<java.util.Map.Entry<UUID,Artist>>comparingInt(e->e.getKey().equals(favorite)?0:1)
                .thenComparing(e->-e.getValue().meetings()).thenComparing(e->e.getValue().name()))
            .map(e->LifeStory.label(e.getValue().name())).distinct().limit(3).toList();
    }
    boolean canRequestBooking(Resident resident){return hasMemory()&&fan(resident)&&favorite!=null&&roster.containsKey(favorite);}
    boolean suggestBooking(Resident resident,long now){
        if(!canRequestBooking(resident)||now<nextBooking)return false;
        nextBooking=now+24_000;return true;
    }
    Component bookingLine(Resident resident,UUID viewer){
        Artist artist=roster.get(favorite);
        return resident.dialogue().line(resident,viewer,"book_favorite",artist.name());
    }

    boolean hasMemory(){return last!=null&&!name.isBlank()&&ShowBridge.canRecognizeMusicians();}
    boolean fan(Resident resident){return !resident.isBaby()&&resident.shopLife().interest(resident)==ShopCategory.MUSIC;}

    private boolean superFan(Resident r){return fan(r)&&r.profile().personality().expressiveness()>=65;}

    Component greeting(Resident r,UUID viewer){
        if(!superFan(r))return line(r,viewer);
        return r.dialogue().line(r,viewer,"met_musician_super_intro",name);
    }

    void observe(Resident resident,ServerLevel level){
        if(!ShowBridge.canRecognizeMusicians()||resident.isBaby()||resident.isSleeping())return;
        boolean fan=fan(resident);
        long now=level.getGameTime();
        if(now<nextNotice)return;
        nextNotice=now+(fan?32:120)+Math.floorMod(resident.getId(),19);
        // One ambient reaction per resident every few minutes. Seeing the same musician
        // repeatedly in one day does not make an infinite source of interest.
        if(last!=null&&now-seenAt<3600)return;
        double range=fan?12:7;
        var here=resident.getEyePosition();
        var look=resident.getLookAngle();
        Mob noticed=null;double shortest=range*range;
        for(var other:level.getEntitiesOfClass(Mob.class,resident.getBoundingBox().inflate(range),ShowBridge::isMusician)){
            if(!other.isAlive()||other.isInvisible())continue;
            if(last!=null&&last.equals(other.getUUID())&&now-seenAt<24_000)continue;
            Vec3 delta=other.getEyePosition().subtract(here);
            double distance=delta.lengthSqr();
            if(distance>=shortest||!resident.hasLineOfSight(other))continue;
            boolean faceToFace=distance<=9.0&&ShowBridge.greetedBy(other,resident.getUUID());
            if(!faceToFace&&look.dot(delta.normalize())<.30)continue;
            shortest=distance;noticed=other;
        }
        if(noticed==null)return;
        last=noticed.getUUID();
        name=ShopMarker.trimName(noticed.getName().getString());
        seenAt=now;
        nextGreeting=now;
        if(fan){
            rememberArtist(last,name);
            resident.interest().noticedMusician();
            announceUntil=now+1600;
            if(!resident.isSilent())level.sendParticles(net.minecraft.core.particles.ParticleTypes.NOTE,
                resident.getX(),resident.getY()+resident.getBbHeight()+.25,resident.getZ(),5,.24,.22,.24,0);
        }
    }
    boolean wantsToAnnounce(Resident resident,long now){return fan(resident)&&hasMemory()&&announceUntil>now;}
    void announced(){announceUntil=0;}
    boolean leadWithIt(Resident r,long now){
        if(!fan(r)||!hasMemory()||now-seenAt>24_000||now<nextGreeting)return false;
        nextGreeting=now+1800;
        return true;
    }
    Component line(Resident r,UUID viewer){
        return r.dialogue().line(r,viewer,fan(r)?"met_musician_fan":"met_musician_neutral",name);
    }
    CompoundTag save(){
        var tag=new CompoundTag();
        if(last!=null){
            tag.putUUID("Musician",last);tag.putString("Name",name);tag.putLong("SeenAt",seenAt);
            tag.putLong("NextGreeting",nextGreeting);tag.putLong("NextBooking",nextBooking);
        }
        if(favorite!=null&&roster.containsKey(favorite)){
            tag.putUUID("Favorite",favorite);tag.putString("FavoriteName",roster.get(favorite).name());
            var artists=new net.minecraft.nbt.ListTag();
            roster.forEach((id,artist)->{
                var row=new CompoundTag();row.putUUID("ID",id);row.putString("Name",artist.name());
                row.putInt("Meetings",artist.meetings());artists.add(row);
            });
            tag.put("Artists",artists);
        }
        return tag;
    }
    void load(CompoundTag tag){
        last=tag.hasUUID("Musician")?tag.getUUID("Musician"):null;
        name=last==null?"":ShopMarker.trimName(tag.getString("Name"));
        seenAt=tag.getLong("SeenAt");nextGreeting=tag.getLong("NextGreeting");nextBooking=tag.getLong("NextBooking");
        announceUntil=0;nextNotice=0;
        roster.clear();favorite=null;
        for(var raw:tag.getList("Artists",net.minecraft.nbt.Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;var artistName=ShopMarker.trimName(row.getString("Name"));
            if(roster.size()==6)break;
            if(row.hasUUID("ID")&&!artistName.isBlank())
                roster.put(row.getUUID("ID"),new Artist(artistName,Math.clamp(row.getInt("Meetings"),1,100)));
        }
        if(tag.hasUUID("Favorite")&&roster.containsKey(tag.getUUID("Favorite")))favorite=tag.getUUID("Favorite");
        else if(!roster.isEmpty())favorite=roster.entrySet().stream()
            .max(java.util.Comparator.comparingInt(row->row.getValue().meetings())).orElseThrow().getKey();
    }
    void useLegacyFavorite(Resident resident){
        if(favorite==null&&canRememberOld(resident))rememberArtist(last,name);
    }
    private boolean canRememberOld(Resident r){return hasMemory()&&fan(r);}
}
