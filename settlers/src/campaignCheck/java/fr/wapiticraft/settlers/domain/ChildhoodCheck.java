package fr.wapiticraft.settlers.domain;

public final class ChildhoodCheck {
    public static void main(String[] args) {
        for(int c=3;c<=6;c++) for(int life=7*c;life<=9*c;life++){
            var clock=new ResidentAge(c,life,0);
            long childhood=(long)c*ResidentAge.DAY;
            check(clock.stage()==ResidentAge.Stage.CHILD&&clock.stage().scale()==.5f,"Newborn child");
            clock.advance(clock.teenStartTicks()-1);
            check(clock.stage()==ResidentAge.Stage.CHILD,"Last child tick");
            clock.advance(1);
            check(clock.stage()==ResidentAge.Stage.TEEN&&clock.stage().scale()==.75f&&!clock.fertile()&&!clock.adult(),"First teen tick");
            var restoredTeen=new ResidentAge(c,life,clock.ticks());
            check(restoredTeen.stage()==ResidentAge.Stage.TEEN,"Teen stage survives save/load");
            clock.advance(childhood-clock.ticks()-1);
            check(!clock.adult()&&!clock.fertile()&&!clock.oldAge(),"last childhood tick");
            clock.advance(1);
            check(clock.adult()&&clock.fertile()&&clock.stage()==ResidentAge.Stage.ADULT&&clock.stage().scale()==1f,"first adult tick");
            var restored=new ResidentAge(clock.cradleDays(),clock.lifespanDays(),clock.ticks());
            check(restored.ticks()==childhood&&restored.lifespanDays()==life,"persistence");
            restored.advance(5*childhood-1);
            check(restored.fertile(),"last fertile tick");
            restored.advance(1);
            check(!restored.fertile()&&!restored.oldAge()&&restored.stage()==ResidentAge.Stage.ELDER&&restored.stage().scale()==.9f,"infertile but alive and visibly elderly");
            restored.advance(restored.lifespanTicks()-restored.ticks()-1);
            check(!restored.oldAge(),"last living tick");
            restored.advance(Long.MAX_VALUE);
            check(restored.oldAge()&&restored.days()==life,"bounded lethal threshold");
        }
        System.out.println("All childhood, fertility and lifespan boundaries passed.");
    }

    private static void check(boolean condition,String test){
        if(!condition) throw new AssertionError(test);
    }
}
