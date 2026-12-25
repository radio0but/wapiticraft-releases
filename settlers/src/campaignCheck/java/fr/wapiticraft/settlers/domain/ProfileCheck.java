package fr.wapiticraft.settlers.domain;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.SplittableRandom;
import java.util.UUID;
import fr.wapiticraft.settlers.domain.ResidentProfile.*;

public final class ProfileCheck {
    private static int total;
    private static void check(boolean condition,String message) {
        if(!condition) throw new AssertionError(message);
        total++;
    }

    public static void main(String[] args) {
        var rng=new SplittableRandom(91351);
        UUID idA=new UUID(12,86), idB=new UUID(97,51);
        ResidentProfile pa=ResidentProfile.founder(idA), pb=ResidentProfile.founder(idB);
        check(pa.equals(ResidentProfile.founder(idA)),"same UUID keeps existing settler's identity and style");
        var a=new Parent(idA,pa,ParentRole.OTHER);
        var b=new Parent(idB,pb,ParentRole.FATHER);
        var otherB=new Parent(idB,pb,ParentRole.OTHER);
        var fatherA=new Parent(idA,pa,ParentRole.FATHER);
        var looks=new HashSet<Integer>();
        var names=new HashSet<String>();
        var genders=EnumSet.noneOf(Gender.class);
        var tones=EnumSet.noneOf(Tone.class);
        var interests=EnumSet.noneOf(Interest.class);
        var styles=EnumSet.noneOf(Outfit.class);
        var presentation=new java.util.EnumMap<Gender,EnumSet<Outfit>>(Gender.class);
        int wiggle=0, musicCount=0, musicRocker=0, otherCount=0, otherRocker=0;
        for (int i=0;i<450;i++) {
            var id=new UUID(rng.nextLong(),rng.nextLong());
            var founder=ResidentProfile.founder(id);
            var child=ResidentProfile.child(id,a,b);
            check(child.equals(ResidentProfile.child(id,b,a)),"reversing parent order doesn't change child");
            check(child.familyName().equals(pb.familyName()) && child.surnameParent().equals(idB),"father passes on surname");
            check(child.parentA().equals(idA) && child.parentB().equals(idB),"parents stored by UUID, not names");
            check(ResidentProfile.child(id,a,otherB).familyName().equals(pa.familyName()),"stable fallback without a father");
            check(ResidentProfile.child(id,fatherA,b,idB).familyName().equals(pb.familyName()),"two fathers can set the household choice");
            var genes=child.genes();
            check(genes.naturalHair()==pa.genes().naturalHair() || genes.naturalHair()==pb.genes().naturalHair(),"natural hair inherited");
            check(genes.eyes()==pa.genes().eyes() || genes.eyes()==pb.genes().eyes(),"eyes inherited");
            check(genes.skin()>=Math.min(pa.genes().skin(),pb.genes().skin())&&genes.skin()<=Math.max(pa.genes().skin(),pb.genes().skin()),"skin in parental palette");
            var ag=genes.aging();var aa=pa.genes().aging();var bb=pb.genes().aging();
            check((ag.postureA()==aa.postureA()||ag.postureA()==aa.postureB())&&(ag.postureB()==bb.postureA()||ag.postureB()==bb.postureB()),"One posture allele from each parent");
            check((ag.navigationA()==aa.navigationA()||ag.navigationA()==aa.navigationB())&&(ag.navigationB()==bb.navigationA()||ag.navigationB()==bb.navigationB()),"One orientation allele from each parent");
            check(ag.expression(ResidentAge.Stage.CHILD)==0&&ag.expression(ResidentAge.Stage.TEEN)==0&&ag.expression(ResidentAge.Stage.ADULT)==0,"Dormant until elderly");
            var stats=child.personality().traits();
            for(int j=0;j<stats.length;j++) {
                double mean=(pa.personality().traits()[j]+pb.personality().traits()[j])/2.0;
                check(Math.abs(stats[j]-mean)<=14.5,"bounded trait variation around parents' average");
                if(Math.abs(stats[j]-mean)>1) wiggle++;
            }
            var look=founder.look();
            check(Look.unpack(look.packed()).equals(look),"lossless descriptor");
            check(Look.unpack(child.look().packed()).equals(child.look()),"lossless inherited descriptor");
            var secondary=ResidentPreferences.secondary(founder.personality(),founder.interest(),id);
            check(secondary!=founder.interest()&&secondary==ResidentPreferences.secondary(founder.personality(),founder.interest(),id),
                "a distinct and stable secondary taste");
            interests.add(founder.interest());
            looks.add(look.packed()); names.add(founder.fullName()); genders.add(founder.gender()); tones.add(founder.tone()); styles.add(look.outfit());
            presentation.computeIfAbsent(founder.gender(),g->EnumSet.noneOf(Outfit.class)).add(look.outfit());
            if(founder.interest()==Interest.MUSIC){musicCount++;if(look.outfit()==Outfit.ROCK)musicRocker++;}
            else {otherCount++;if(look.outfit()==Outfit.ROCK)otherRocker++;}
            if(i<25) {
                var elder=look.elderly();
                check(elder.hair()==12&&Look.unpack(elder.packed()).equals(elder)&&founder.look().equals(look),"White hair is a separate cosmetic descriptor");
                check(ResidentSkin.pixels(elder).length==4096&&!Arrays.equals(ResidentSkin.pixels(elder),ResidentSkin.pixels(look)),"Elder hairstyle texture");
                var pixels=ResidentSkin.pixels(look);
                check(pixels.length==4096 && Arrays.equals(pixels,ResidentSkin.pixels(look)),"stable complete texture");
                long opaque=Arrays.stream(pixels).filter(p->(p>>>24)==255).count();
                check(opaque>=1500 && opaque<2700,"base faces opaque, overlay area remains mostly transparent");
                check((pixels[8+8*64]>>>24)==255 && (pixels[8+12*64]>>>24)==255,"visible head surface filled");
            }
        }
        var healthy=new AgingGenes(0,1,1,2);var curved=new AgingGenes(3,3,0,1);var hesitant=new AgingGenes(0,1,3,3);var both=new AgingGenes(3,3,3,3);
        var mild=new AgingGenes(2,2,0,0);var moderate=new AgingGenes(2,3,0,0);
        check(healthy.postureSeverity(ResidentAge.Stage.ELDER)==0&&mild.postureSeverity(ResidentAge.Stage.ELDER)==1&&moderate.postureSeverity(ResidentAge.Stage.ELDER)==2&&curved.postureSeverity(ResidentAge.Stage.ELDER)==3,"Three levels of hereditary curvature and healthy elders");
        check(curved.visibleExpression(ResidentAge.Stage.ADULT)==0&&(curved.visibleExpression(ResidentAge.Stage.ELDER)>>>2)==3,"Severity synchronizes only at elder stage");
        check(healthy.expression(ResidentAge.Stage.ELDER)==0&&curved.expression(ResidentAge.Stage.ELDER)==1&&hesitant.expression(ResidentAge.Stage.ELDER)==2&&both.expression(ResidentAge.Stage.ELDER)==3,"All health phenotypes and combinations");
        check(hesitant.hesitatesDuringLeisure(ResidentAge.Stage.ELDER,2,0)&&!hesitant.hesitatesDuringLeisure(ResidentAge.Stage.ELDER,130,0)&&!hesitant.hesitatesDuringLeisure(ResidentAge.Stage.ADULT,2,0),"Only elders with inherited orientation difficulty pause temporarily");
        check(AgingGenes.inherit(new UUID(1,2),both,both).equals(both)&&AgingGenes.inherit(new UUID(1,2),healthy,healthy).expression(ResidentAge.Stage.ELDER)==0,"Inherited rather than rerolled at old age");
        check(wiggle>1600,"siblings not identical personality averages");
        check(looks.size()>400&&names.size()>275,"plenty of visual and name variation");
        check(genders.size()==3 && tones.size()==Tone.values().length && interests.size()==Interest.values().length && styles.size()==7,"each type represented");
        for(var options:presentation.values()) check(options.size()==7,"no style locked to gender");
        check(musicRocker*otherCount>otherRocker*musicCount,"music affinity nudges, rather than dictates, rocker style");
        try {
            ResidentProfile.child(idA,a,b);
            throw new AssertionError("reject self-parent");
        } catch(IllegalArgumentException e){total++;}
        System.out.println(total+" profile, heredity, variety and skin checks passed");
    }
}
