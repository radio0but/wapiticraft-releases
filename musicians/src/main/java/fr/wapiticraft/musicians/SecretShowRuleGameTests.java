package fr.wapiticraft.musicians;

import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("wapiticraft_encore_qa")
@PrefixGameTestTemplate(false)
public final class SecretShowRuleGameTests {
    @GameTest(template="empty")
    public static void surpriseShowGuards(GameTestHelper h) {
        long evening=7*24_000L+12_000;
        h.assertTrue(SecretShowRules.canRoll(evening,6,0,228_000,true,true,true,true,true,true),"Seventh eligible evening");
        h.assertTrue(!SecretShowRules.canRoll(evening,7,0,228_000,true,true,true,true,true,true),"No reroll after reconnect");
        h.assertTrue(!SecretShowRules.canRoll(evening,6,1,228_000,true,true,true,true,true,true),"Seven days between shows");
        h.assertTrue(!SecretShowRules.canRoll(evening,6,0,228_000,true,true,true,true,false,true),"Missing approved audio never starts");
        h.assertTrue(!SecretShowRules.canRoll(evening,6,0,228_000,true,true,true,true,true,false),"An already running show blocks an encore");
        h.assertTrue(!SecretShowRules.canRoll(evening-1,6,0,228_000,true,true,true,true,true,true),"Cannot roll before evening");
        h.assertTrue(SecretShowRules.wins(0)&&!SecretShowRules.wins(9),"One roll in ten wins");
        var booking=new BandBookingPlan.Window(BandBookingPlan.Clock.WORLD,20,30);
        h.assertTrue(!SecretShowRules.conflicts(booking,10,20,0,0),"Adjacent shows do not conflict");
        h.assertTrue(SecretShowRules.conflicts(booking,10,21,0,0),"Overlapping future show is identified for rescheduling");
        h.succeed();
    }
    @GameTest(template="empty")
    public static void eachGuestCanSponsorOnlyOnce(GameTestHelper h){
        var history=new EncoreHistory();
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        h.assertTrue(!history.alreadySponsored(a)&&!history.alreadySponsored(b),"New players can both trigger a return");
        history.useSponsor(a);
        var tag=history.save(new net.minecraft.nbt.CompoundTag(),h.getLevel().registryAccess());
        var restored=EncoreHistory.load(tag,h.getLevel().registryAccess());
        h.assertTrue(restored.alreadySponsored(a)&&!restored.alreadySponsored(b),"Only the first sponsor is consumed, even after reload");
        h.succeed();
    }
    @GameTest(template="empty")
    public static void unexpectedEncoreKeepsOriginalBookingRebookable(GameTestHelper h){
        var world=h.getLevel();long now=Math.max(0,world.getDayTime());
        var data=ScheduledShowData.get(world);
        var id=UUID.randomUUID();var owner=UUID.randomUUID();
        var show=data.scheduleIfAbsent(id,owner,now+200,0,now);
        var stage=h.absolutePos(net.minecraft.core.BlockPos.ZERO);
        h.assertTrue(data.setStage(id,owner,stage),"Store the booked stage");
        var lineup=new BandBookingPlan.Assignment(UUID.randomUUID(),"Drummer",MusicalSkill.DRUMS,stage);
        var song=new BandSetlists.ListEntry("a".repeat(64),2000,"Soundcheck");
        var plan=new BandBookingPlan.Confirmed(id,UUID.randomUUID(),"Test band",
            new BandBookingPlan.Window(BandBookingPlan.Clock.WORLD,now+200,now+260),
            java.util.List.of(lineup),"Rehearsal",java.util.List.of(song));
        h.assertTrue(data.freezeBandPlan(owner,plan)&&data.preemptForEncore(id,now),"Release the slot, not the contract");
        var bumped=data.findByContract(id).orElseThrow();
        h.assertTrue(bumped.status()==ScheduledShowData.Status.NEEDS_RESCHEDULE
            &&bumped.rescheduleReason()==ScheduledShowData.RescheduleReason.SLOT_TAKEN,"Booking office gets the cancelled-slot reason");
        var rebooked=data.rescheduleBand(show.showId(),owner,now+500,0,now,BandBookingPlan.Clock.WORLD);
        h.assertTrue(rebooked.isPresent()&&rebooked.get().contractId().equals(id),"Same contract can be rebooked");
        var saved=data.bandPlan(id).orElseThrow();
        h.assertTrue(saved.lineup().equals(plan.lineup())&&saved.tracks().equals(plan.tracks()),"Band and setlist are intact");
        h.assertTrue(data.startBandAt(id,now+500)&&!data.preemptForEncore(id,now+501),"Never touch a show already underway");
        h.succeed();
    }

    @GameTest(template="empty")
    public static void surpriseAttendanceMeasuresListening(GameTestHelper h) {
        var a=new SecretShowRules.Attendance();
        UUID listener=UUID.randomUUID(), late=UUID.randomUUID(), gone=UUID.randomUUID();
        for (int i=0;i<=10_000;i+=50) {
            a.sample(listener,i,i<=3000||i>=7500);
            a.sample(late,i,i>=8000);
            a.sample(gone,i,i<=9000);
        }
        h.assertTrue(a.qualifies(listener,10_000,true),"Reconnect retains real listening time");
        h.assertTrue(!a.qualifies(late,10_000,true),"Showing up for the ending is not enough");
        h.assertTrue(!a.qualifies(gone,10_000,false),"Presence at the ending is required");
        h.succeed();
    }
}
