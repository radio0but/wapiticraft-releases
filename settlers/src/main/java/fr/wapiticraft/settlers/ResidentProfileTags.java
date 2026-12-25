package fr.wapiticraft.settlers;

import java.util.UUID;
import fr.wapiticraft.settlers.domain.ResidentProfile;
import fr.wapiticraft.settlers.domain.ResidentProfile.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

final class ResidentProfileTags {
    private ResidentProfileTags() {}

    static CompoundTag save(ResidentProfile profile) {
        var tag=new CompoundTag();
        tag.putInt("Version",2);
        tag.putString("Given",profile.givenName());
        tag.putString("Family",profile.familyName());
        tag.putString("Gender",profile.gender().name());
        tag.putString("Sex",profile.sex().name());
        tag.putString("Orientation",profile.orientation().name());
        tag.putString("Interest",profile.interest().name());
        var genes=profile.genes();
        tag.putIntArray("Genes",new int[]{genes.skin(),genes.naturalHair(),genes.eyes(),genes.face(),genes.frame()});
        tag.putIntArray("AgingGenes",genes.aging().alleles());
        tag.putIntArray("Traits",profile.personality().traits());
        tag.putInt("Look",profile.look().packed());
        putId(tag,"ParentA",profile.parentA());
        putId(tag,"ParentB",profile.parentB());
        putId(tag,"SurnameParent",profile.surnameParent());
        return tag;
    }

    static ResidentProfile read(CompoundTag tag, UUID resident) {
        ResidentProfile fallback=ResidentProfile.founder(resident);
        if (tag.isEmpty()) return fallback;
        int[] genes=tag.getIntArray("Genes"), traits=tag.getIntArray("Traits");
        int[] aging=tag.getIntArray("AgingGenes");
        // Legacy residents have no historic health alleles: seed once from their own UUID, preserving other genes.
        AgingGenes ageGenes=aging.length==4?new AgingGenes(aging[0],aging[1],aging[2],aging[3]):fallback.genes().aging();
        UUID a=id(tag,"ParentA",resident), b=id(tag,"ParentB",resident), surname=id(tag,"SurnameParent",resident);
        if (a!=null && a.equals(b)) b=null;
        if (surname!=null && !surname.equals(a) && !surname.equals(b)) surname=null;
        return new ResidentProfile(
            name(tag,"Given",fallback.givenName()), name(tag,"Family",fallback.familyName()),
            value(tag,"Gender",fallback.gender(),Gender.class),value(tag,"Sex",fallback.sex(),Sex.class),
            value(tag,"Orientation",fallback.orientation(),Orientation.class),
            genes.length==5 ? new Genes(genes[0],genes[1],genes[2],genes[3],genes[4],ageGenes) : fallback.genes(),
            traits.length==6 ? new Temperament(traits[0],traits[1],traits[2],traits[3],traits[4],traits[5]) : fallback.personality(),
            value(tag,"Interest",fallback.interest(),Interest.class),
            tag.contains("Look",Tag.TAG_INT) && tag.getInt("Look")>=0 ? Look.unpack(tag.getInt("Look")) : fallback.look(),
            a,b,surname);
    }

    private static String name(CompoundTag tag,String key,String fallback) {
        String name=tag.getString(key).replaceAll("[\\p{Cntrl}§]","").strip();
        return name.isEmpty() ? fallback : name.substring(0,name.offsetByCodePoints(0,Math.min(36,name.codePointCount(0,name.length()))));
    }
    private static UUID id(CompoundTag tag,String key,UUID resident) {
        UUID id=tag.hasUUID(key) ? tag.getUUID(key) : null;
        return resident.equals(id) ? null : id;
    }
    private static void putId(CompoundTag tag,String key,UUID id) { if(id!=null) tag.putUUID(key,id); }
    private static <E extends Enum<E>> E value(CompoundTag tag,String key,E fallback,Class<E> kind) {
        try { return Enum.valueOf(kind,tag.getString(key)); }
        catch (IllegalArgumentException ignored) { return fallback; }
    }
}
