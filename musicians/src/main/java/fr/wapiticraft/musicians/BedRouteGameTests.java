// SPDX-License-Identifier: AGPL-3.0-only
package fr.wapiticraft.musicians;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Synthetic rooms, not the shared village or any real save. */
@GameTestHolder("wapiticraft_bed_route_qa")
@PrefixGameTestTemplate(false)
public final class BedRouteGameTests {
    private static void room(GameTestHelper h) {
        for (int x=1;x<=33;x++) for (int z=1;z<=16;z++)
            h.setBlock(new BlockPos(x,0,z),Blocks.STONE);
        // Tall solid boundaries, no artificial shortcut around walls or out of the test.
        for (int y=1;y<=9;y++) {
            for (int x=1;x<=33;x++) {
                h.setBlock(new BlockPos(x,y,1),Blocks.STONE);
                h.setBlock(new BlockPos(x,y,16),Blocks.STONE);
            }
            for (int z=1;z<=16;z++) {
                h.setBlock(new BlockPos(1,y,z),Blocks.STONE);
                h.setBlock(new BlockPos(33,y,z),Blocks.STONE);
            }
        }
    }
    private static MusicianEntity setup(GameTestHelper h, BlockPos start, BlockPos bedFoot, BlockPos centre) {
        var level=h.getLevel();
        var state=MusicianRegistry.MUSICIAN_BED.get().defaultBlockState()
            .setValue(MusicianBedBlock.FACING,Direction.EAST).setValue(MusicianBedBlock.PART,BedPart.FOOT)
            .setValue(MusicianBedBlock.OCCUPIED,false);
        h.setBlock(bedFoot,state);
        BlockPos absoluteFoot=h.absolutePos(bedFoot),bed=absoluteFoot.east();
        MusicianRegistry.MUSICIAN_BED.get().setPlacedBy(level,absoluteFoot,state,null,ItemStack.EMPTY);
        var musician=MusicianRegistry.MUSICIAN.get().create(level);
        if(musician==null){h.fail("Could not create fixture musician");return null;}
        var tag=new CompoundTag();tag.putBoolean("Recruited",true);musician.readAdditionalSaveData(tag);
        BlockPos startAbs=h.absolutePos(start);musician.moveTo(startAbs.getX()+.5,startAbs.getY()+.25,startAbs.getZ()+.5,0,0);
        musician.restrictTo(h.absolutePos(centre),16);musician.setNoAi(true);musician.setNoGravity(false);
        var needs=new CompoundTag();needs.putInt("Food",20);needs.putInt("Rest",20);
        musician.getPersistentData().put("WapiticraftNeeds",needs);
        if(!level.addFreshEntity(musician)){h.fail("Fixture musician not added");return null;}
        h.assertTrue(MusicianNeeds.BedClaims.get(level).claim(MusicianNeeds.bedKey(level,bed),musician.getUUID(),"Fixture"),"Assigned test bed must be claimed");
        MusicianNeeds.setBed(musician,level,bed);
        h.assertTrue(musician.isWithinRestriction(bed),"Bed must be in the same legitimate residential restriction");
        h.assertTrue(musician.getAttributeValue(Attributes.FOLLOW_RANGE)==16.0,"Keep ordinary FOLLOW_RANGE unchanged");
        h.assertTrue(musician.isWithinRestriction(startAbs),"Start must be in the same residential restriction");
        return musician;
    }
    private static void begin(GameTestHelper h,MusicianEntity m,BlockPos bed,boolean blocked) {
        // NoAI entities may not execute ordinary travel physics. Enable AI
        // before requiring a grounded state and let the quarter-block spawn
        // drop settle naturally, without setting the onGround flag.
        m.setNoAi(false);
        waitGrounded(h,m,bed,blocked,0);
    }
    private static void waitGrounded(GameTestHelper h,MusicianEntity m,BlockPos bed,boolean blocked,int ticks) {
        h.runAfterDelay(1,()->{
            if(!m.onGround()){
                if(ticks>=30){
                    h.fail("Fixture grounding failed at "+m.position()+" floor="+h.getLevel().getBlockState(m.blockPosition().below()));return;
                }
                waitGrounded(h,m,bed,blocked,ticks+1);return;
            }
            System.out.println("BED_ROUTE_QA grounded="+m.position()+" after="+ticks);
            h.getLevel().setDayTime(13000L);
            waitNightRequest(h,m,bed,blocked,0);
        });
    }
    private static void waitNightRequest(GameTestHelper h,MusicianEntity m,BlockPos bed,boolean blocked,int ticks) {
        h.runAfterDelay(1,()->{
            // isDay depends on sky darkening recalculated during a world tick.
            // The first test to set night must not assert before that update.
            MusicianNeeds.tickNeeds(m,h.getLevel());
            if(!MusicianNeeds.sleepReturnRequested(m)){
                if(ticks>=20){h.fail("Fixture did not establish nighttime assigned bed request");return;}
                waitNightRequest(h,m,bed,blocked,ticks+1);return;
            }
            System.out.println("BED_ROUTE_QA night request active="+m.position());
            if (m.blockPosition().getY() == h.absolutePos(new BlockPos(7,7,10)).getY()) {
                // Read-only navigation diagnostics in the synthetic upstairs fixture.
                var nav=m.getNavigation();
                nav.stop();
                for (int range:new int[]{64,96,128}) {
                    nav.setMaxVisitedNodesMultiplier(4);
                    for (BlockPos target:new BlockPos[]{new BlockPos(21,7,8),new BlockPos(22,7,8),
                            new BlockPos(23,6,8),new BlockPos(24,5,8),new BlockPos(27,2,8),
                            new BlockPos(28,1,8),new BlockPos(27,1,5),new BlockPos(22,1,5),new BlockPos(18,1,5),new BlockPos(14,1,5),new BlockPos(10,1,5),new BlockPos(8,1,5)}) {
                        var path=nav.createPath(h.absolutePos(target),0,range);
                        System.out.println("BED_ROUTE_QA PROBE range="+range+" target="+target
                                +" reach="+(path!=null&&path.canReach())+" nodes="+(path==null?0:path.getNodeCount())
                                +" end="+(path==null||path.getEndNode()==null?null:h.relativePos(path.getEndNode().asBlockPos())));
                    }
                }
                nav.resetMaxVisitedNodesMultiplier();
                nav.stop();
            }

            observe(h,m,h.absolutePos(bed),m.position(),0,blocked);
        });
    }
    private static void observe(GameTestHelper h,MusicianEntity m,BlockPos bed,Vec3 last,int elapsed,boolean blocked) {
        h.runAfterDelay(1,()->{
            h.assertTrue(m.isAlive(),"Musician must remain alive");
            // The normal near-bed sleep snap is bounded by the existing
            // <2-block sleep range; never teleport from a distant room.
            h.assertTrue(m.position().distanceTo(last)<2.5,"No remote teleport during bed route");
            if(m.isSleeping()){
                if(blocked){m.discard();h.fail("Musician slept despite sealed dividing wall");return;}
                h.assertTrue(h.getLevel().getBlockState(bed).getValue(MusicianBedBlock.OCCUPIED),"Correct assigned custom bed occupied");
                System.out.println("BED_ROUTE_QA PASS "+elapsed+" ticks to "+bed);
                m.discard();h.succeed();return;
            }
            // Exercise the real navigation recomputation while a long
            // bedtime route remains active. Vanilla ordinarily discards its
            // path and asks createPath(target, reachRange) again.
            if(!blocked&&elapsed==40&&!m.getNavigation().isDone()){
                m.getNavigation().recomputePath();
                var path=m.getNavigation().getPath();
                h.assertTrue(path!=null&&path.canReach(),"Bedtime replanning must preserve a reachable destination");
            }
            if(blocked&&elapsed>=180){
                h.assertTrue(m.blockPosition().getX()<h.absolutePos(new BlockPos(16,0,0)).getX(),"Never crossed sealed wall");
                m.discard();h.succeed();return;
            }
            if(elapsed>=480){
                System.out.println("BED_ROUTE_QA FAIL position="+m.position()+" bed="+bed+" navDone="+m.getNavigation().isDone()+" rest="+m.getPersistentData().getCompound("WapiticraftNeeds").getInt("Rest"));
                m.discard();h.fail("Assigned physically walkable bed not reached within 480 ticks");return;
            }
            observe(h,m,bed,m.position(),elapsed+1,blocked);
        });
    }

    @GameTest(template="room",timeoutTicks=590)
    public static void deskToDistantAssignedBed(GameTestHelper h){
        room(h);
        h.setBlock(new BlockPos(3,1,8),MusicianRegistry.PRODUCER_DESK.get());
        BlockPos start=new BlockPos(3,2,8),foot=new BlockPos(27,1,8),centre=new BlockPos(16,1,8);
        var m=setup(h,start,foot,centre);if(m!=null)begin(h,m,foot.east(),false);
    }

    @GameTest(template="room",timeoutTicks=590)
    public static void upstairsDetourToGroundFloorAssignedBed(GameTestHelper h){
        room(h);
        // Full 6-block height; the only safe descent is the 3-wide staircase
        // at the opposite end. Short straight-line distance hides long walk.
        for(int x=2;x<=21;x++)for(int z=3;z<=13;z++)h.setBlock(new BlockPos(x,6,z),Blocks.SPRUCE_PLANKS);
        for(int step=0;step<6;step++)for(int z=7;z<=9;z++)h.setBlock(new BlockPos(27-step,1+step,z),
            Blocks.SPRUCE_STAIRS.defaultBlockState().setValue(StairBlock.FACING,Direction.WEST).setValue(StairBlock.HALF,Half.BOTTOM));
        BlockPos start=new BlockPos(7,7,10),foot=new BlockPos(7,1,4),centre=new BlockPos(16,1,8);
        var m=setup(h,start,foot,centre);if(m!=null)begin(h,m,foot.east(),false);
    }

    @GameTest(template="room",timeoutTicks=320)
    public static void solidWallStillBlocksDistantBed(GameTestHelper h){
        room(h);
        for(int y=1;y<=9;y++)for(int z=1;z<=16;z++)h.setBlock(new BlockPos(16,y,z),Blocks.STONE);
        BlockPos start=new BlockPos(3,1,8),foot=new BlockPos(27,1,8),centre=new BlockPos(16,1,8);
        var m=setup(h,start,foot,centre);if(m!=null)begin(h,m,foot.east(),true);
    }
}
