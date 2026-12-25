package fr.wapiticraft.settlers.domain;

import java.util.Objects;
import java.util.SplittableRandom;
import java.util.UUID;

/** Saved identity, inherited traits and chosen presentation are separate gameplay concepts. */
public record ResidentProfile(
    String givenName, String familyName, Gender gender, Sex sex, Orientation orientation, Genes genes,
    Temperament personality, Interest interest, Look look, UUID parentA, UUID parentB, UUID surnameParent
) {
    public enum Gender { WOMAN, MAN, NON_BINARY }
    public enum Sex { FEMALE, MALE, INTERSEX }
    public enum Orientation { STRAIGHT, GAY, BI, ACE, UNSPECIFIED }
    public enum Interest { BOOKS, MUSIC, DECOR, GENERAL }
    public enum Tone { WARM, DRY, PLAYFUL, RESERVED, CURIOUS, PRACTICAL, CAUTIOUS, BUBBLY, DREAMY, HELPFUL, GRUMPY, ROCKER;
        public Tone voiceFor(String intent) {
            if(ordinal()<4 || switch(intent){case "intro","tastes","took","empty","hungry","starving" -> true; default -> false;}) return this;
            return switch(this) {
                case CURIOUS, DREAMY -> RESERVED;
                case PRACTICAL, CAUTIOUS, GRUMPY -> DRY;
                case BUBBLY, ROCKER -> PLAYFUL;
                default -> WARM;
            };
        }
    }
    public enum ParentRole { FATHER, OTHER }
    public enum Outfit { WORKER, TAILORED, ROCK, KNIT, SPORT, BRIGHT, CASUAL }
    public record Parent(UUID id, ResidentProfile profile, ParentRole role) {
        public Parent { Objects.requireNonNull(id); Objects.requireNonNull(profile); Objects.requireNonNull(role); }
    }

    /** Fictional diploid loci, not a biological model of human aging. */
    public record AgingGenes(int postureA,int postureB,int navigationA,int navigationB) {
        public AgingGenes {postureA=range(postureA,4);postureB=range(postureB,4);navigationA=range(navigationA,4);navigationB=range(navigationB,4);}
        public static AgingGenes founder(UUID id){
            var rng=rng(id.getMostSignificantBits()^Long.rotateLeft(id.getLeastSignificantBits(),27),0x280fd25fa78b3d1eL);
            return new AgingGenes(rng.nextInt(4),rng.nextInt(4),rng.nextInt(4),rng.nextInt(4));
        }
        static AgingGenes inherit(UUID id,AgingGenes a,AgingGenes b){
            var rng=rng(id.getMostSignificantBits()^Long.rotateLeft(id.getLeastSignificantBits(),27),0x6b2e8f8ef3a4b45cL);
            return new AgingGenes(pick(rng,a.postureA,a.postureB),pick(rng,b.postureA,b.postureB),pick(rng,a.navigationA,a.navigationB),pick(rng,b.navigationA,b.navigationB));
        }
        public int postureSeverity(ResidentAge.Stage stage){return stage==ResidentAge.Stage.ELDER?Math.max(0,postureA+postureB-3):0;}
        public int expression(ResidentAge.Stage stage){return stage!=ResidentAge.Stage.ELDER?0:(postureSeverity(stage)>0?1:0)|(navigationA+navigationB>=5?2:0);}
        public int visibleExpression(ResidentAge.Stage stage){return expression(stage)|(postureSeverity(stage)<<2);}
        public boolean hesitatesDuringLeisure(ResidentAge.Stage stage,long ticks,int phase){return (expression(stage)&2)!=0&&Math.floorMod(ticks+phase,1200L)<100;}
        public int[] alleles(){return new int[]{postureA,postureB,navigationA,navigationB};}
    }
    // Appearance and late-life predispositions are saved independently of presentation and temperament.
    public record Genes(int skin, int naturalHair, int eyes, int face, int frame, AgingGenes aging) {
        public Genes {
            skin=range(skin,8); naturalHair=range(naturalHair,7); eyes=range(eyes,6);
            face=range(face,4); frame=range(frame,2); Objects.requireNonNull(aging);
        }
    }

    public record Temperament(int sociability, int curiosity, int patience, int humor, int directness, int expressiveness) {
        public Temperament {
            sociability=range(sociability,101); curiosity=range(curiosity,101); patience=range(patience,101);
            humor=range(humor,101); directness=range(directness,101); expressiveness=range(expressiveness,101);
        }
        public int[] traits() { return new int[]{sociability,curiosity,patience,humor,directness,expressiveness}; }

    }

    /** Only this cosmetic descriptor, and the resident's public name, need to travel to clients. */
    public record Look(int skin, int hair, int eyes, int face, int frame, int cut, Outfit outfit, int color, int accessory) {
        public Look {
            skin=range(skin,8); hair=range(hair,13); eyes=range(eyes,6); face=range(face,4); frame=range(frame,2);
            cut=range(cut,8); outfit=outfit==null ? Outfit.CASUAL : outfit; color=range(color,12); accessory=range(accessory,6);
        }
        /** White hair is deliberately cosmetic: founders' Genes and inherited natural hair do not change. */
        public Look elderly() { return new Look(skin,12,eyes,face,frame,cut,outfit,color,accessory); }
        public int packed() {
            return skin | hair<<3 | eyes<<7 | face<<10 | frame<<12 | cut<<13 | outfit.ordinal()<<16 | color<<19 | accessory<<23;
        }
        public static Look unpack(int value) {
            return new Look(value&7,(value>>>3)&15,(value>>>7)&7,(value>>>10)&3,(value>>>12)&1,
                (value>>>13)&7,Outfit.values()[Math.min((value>>>16)&7,Outfit.values().length-1)],(value>>>19)&15,(value>>>23)&7);
        }
    }

    private static final String[] COMMON={"Camille","Charlie","Claude","Dominique","Éden","Jules","Lou","Morgan",
        "Noa","Sacha","Sol","Alex","Ange","Céleste","Lior","René","Jean","Romy","Soleil","Sam","Kim","Alix"};
    private static final String[] WOMEN={"Aïcha","Ana","Chloé","Éloïse","Fatima","Florence","Inès","Jeanne","Léa","Maya",
        "Naïma","Nora","Roxane","Maude","Violette","Mina","Juliette","Yasmine","Eva","Zoé","Louise","Samira","Sofia","Nadia"};
    private static final String[] MEN={"Amir","Antoine","Arthur","Édouard","Émile","Félix","Hugo","Idris","Isaac","Léo",
        "Loïc","Malik","Mateo","Milo","Nicolas","Nolan","Olivier","Raphaël","Rami","Rémi","Victor","Jamal","Milan","Thomas"};
    private static final String[] FAMILIES={"Tremblay","Bouchard","Roy","Lefebvre","Mercier","Gagnon","Lavallée",
        "Okafor","Nguyen","Diallo","Benali","Park","Santos","Haddad","Kaur","Méndez","Tanaka","Ouellet","Laurin",
        "Russo","Bélanger","Bertrand","Nadeau","Dufour","Boivin","Renaud","Caron","Fortin","Vega","Singh",
        "Moreau","Aziz","Morin","Sato","Flores","Benoît","Hamel","Zaman","Cloutier","Pereira"};

    public String fullName() { return givenName+" "+familyName; }
    public Tone tone() { return ResidentPreferences.voice(personality,interest); }
    public static ResidentProfile founder(UUID id) { return create(id,null,null,null); }
    public static ResidentProfile child(UUID id, Parent first, Parent second) { return child(id,first,second,null); }

    /** A household can retain an explicit choice (e.g. two fathers); the default never depends on child sex or order. */
    public static ResidentProfile child(UUID id, Parent first, Parent second, UUID householdSurnameParent) {
        Objects.requireNonNull(first);
        Objects.requireNonNull(second);
        if (id.equals(first.id) || id.equals(second.id) || first.id.equals(second.id))
            throw new IllegalArgumentException("Child and parents must be three different residents");
        Parent a=first.id.compareTo(second.id)<0 ? first : second;
        Parent b=a==first ? second : first;
        Parent surname;
        if (a.id.equals(householdSurnameParent)) surname=a;
        else if (b.id.equals(householdSurnameParent)) surname=b;
        else if (a.role==ParentRole.FATHER || b.role!=ParentRole.FATHER) surname=a;
        else surname=b;
        return create(id,a,b,surname);
    }

    private static ResidentProfile create(UUID id,Parent a,Parent b,Parent surname) {
        long seed=id.getMostSignificantBits()^Long.rotateLeft(id.getLeastSignificantBits(),27);
        SplittableRandom identity=rng(seed,0x34b0aa421351a1bbL), heredity=rng(seed,0xa2842a013da02f7cL);
        SplittableRandom choice=rng(seed,0x412457dec80b3433L);
        int g=identity.nextInt(100);
        Gender gender=g<43 ? Gender.WOMAN : g<86 ? Gender.MAN : Gender.NON_BINARY;
        int s=identity.nextInt(100);
        Sex sex=s<48 ? Sex.FEMALE : s<96 ? Sex.MALE : Sex.INTERSEX;
        Orientation orientation=choose(identity,new Orientation[]{Orientation.STRAIGHT,Orientation.STRAIGHT,
            Orientation.STRAIGHT,Orientation.GAY,Orientation.BI,Orientation.BI,Orientation.ACE,Orientation.UNSPECIFIED});
        String given=given(identity,gender);
        for (int attempt=0;a!=null && attempt<8 && (given.equals(a.profile.givenName)||given.equals(b.profile.givenName));attempt++)
            given=given(identity,gender);
        String family=surname==null ? choose(identity,FAMILIES) : surname.profile.familyName;
        AgingGenes aging=a==null?AgingGenes.founder(id):AgingGenes.inherit(id,a.profile.genes.aging,b.profile.genes.aging);
        Genes genes=a==null ? new Genes(heredity.nextInt(8),heredity.nextInt(7),heredity.nextInt(6),
            heredity.nextInt(4),heredity.nextInt(2),aging) : inheritGenes(heredity,a.profile.genes,b.profile.genes,aging);
        Temperament personality=a==null ? fresh(heredity) : inherit(heredity,a.profile.personality,b.profile.personality);
        int shopRoll=Math.floorMod(id.hashCode(),12);
        Interest interest=shopRoll<4 ? Interest.BOOKS : shopRoll<7 ? Interest.MUSIC : shopRoll<10 ? Interest.DECOR : Interest.GENERAL;
        return new ResidentProfile(given,family,gender,sex,orientation,genes,personality,interest,chooseLook(choice,genes,personality,interest),
            a==null ? null : a.id,b==null ? null : b.id,surname==null ? null : surname.id);
    }

    private static String given(SplittableRandom r,Gender g) {
        int pick=r.nextInt(100);
        if (pick<26 || g==Gender.NON_BINARY && pick<66) return choose(r,COMMON);
        if (pick>=91 || g==Gender.NON_BINARY) return choose(r,r.nextBoolean()?WOMEN:MEN);
        return choose(r,g==Gender.WOMAN?WOMEN:MEN);
    }

    private static Genes inheritGenes(SplittableRandom r,Genes a,Genes b,AgingGenes aging) {
        int pigment=r.nextBoolean() ? a.skin : b.skin;
        if (r.nextInt(4)==0) pigment=(a.skin+b.skin+r.nextInt(2))/2;
        return new Genes(pigment,pick(r,a.naturalHair,b.naturalHair),pick(r,a.eyes,b.eyes),pick(r,a.face,b.face),pick(r,a.frame,b.frame),aging);
    }

    private static Temperament fresh(SplittableRandom r) {
        return new Temperament(r.nextInt(12,93),r.nextInt(12,93),r.nextInt(12,93),r.nextInt(12,93),r.nextInt(12,93),r.nextInt(12,93));
    }

    private static Temperament inherit(SplittableRandom r,Temperament a,Temperament b) {
        int[] left=a.traits(), right=b.traits(), child=new int[6];
        for(int i=0;i<child.length;i++) child[i]=(left[i]+right[i]+r.nextInt(2))/2+r.nextInt(-14,15);
        return new Temperament(child[0],child[1],child[2],child[3],child[4],child[5]);
    }

    private static Look chooseLook(SplittableRandom r,Genes g,Temperament t,Interest i) {
        int[] weights={20, 10+t.directness/5, 8+t.expressiveness/5+(i==Interest.MUSIC?40:0),
            12+t.patience/5+(i==Interest.BOOKS?16:0), 13+t.curiosity/6, 9+t.expressiveness/4+(i==Interest.DECOR?20:0), 25};
        int total=0; for(int weight:weights) total+=weight;
        int roll=r.nextInt(total), outfit=0;
        while (roll>=weights[outfit]) roll-=weights[outfit++];
        int dye=r.nextInt(100)<t.expressiveness/3+(i==Interest.MUSIC?12:0) ? r.nextInt(7,12) : g.naturalHair;
        int cut=r.nextInt(8);
        if (i==Interest.MUSIC && r.nextInt(4)==0) cut=r.nextBoolean()?4:6;
        int color=r.nextInt(12);
        int accessory=r.nextInt(100)<24+t.expressiveness/3 ? r.nextInt(1,6) : 0;
        return new Look(g.skin,dye,g.eyes,g.face,g.frame,cut,Outfit.values()[outfit],color,accessory);
    }

    private static int pick(SplittableRandom r,int a,int b) { return r.nextBoolean()?a:b; }
    private static String choose(SplittableRandom r,String[] values) { return values[r.nextInt(values.length)]; }
    private static <T> T choose(SplittableRandom r,T[] values) { return values[r.nextInt(values.length)]; }
    private static SplittableRandom rng(long seed,long salt) { return new SplittableRandom(seed^salt); }
    private static int range(int value,int count) { return Math.max(0,Math.min(count-1,value)); }
}
