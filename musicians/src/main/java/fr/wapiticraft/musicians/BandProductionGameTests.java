package fr.wapiticraft.musicians;

import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("wapiticraft_production_qa")
@PrefixGameTestTemplate(false)
public final class BandProductionGameTests {
    @GameTest(template = "empty")
    public static void stageWardrobeHasEveryStableCombination(GameTestHelper h){
        UUID id=UUID.randomUUID();
        String chosen=MusicianWardrobe.forMusician("cyan_hoodie",id);
        h.assertTrue(chosen.startsWith("stage_cyan_hoodie_")&&MusicianWardrobe.forMusician("cyan_hoodie",id).equals(chosen)
            &&MusicianWardrobe.forMusician(chosen,UUID.randomUUID()).equals(chosen),"Stable wardrobe preserves base and existing outfit");
        int count=0;
        for(var base:MusicianWardrobe.BASES)for(int j=0;j<6;j++)for(int p=0;p<4;p++)for(int a=0;a<3;a++){
            String skin="stage_"+base+"_j"+j+"_p"+p+"_a"+a;
            h.assertTrue(MusicianWardrobe.isStageSkin(skin)&&MusicianWardrobe.class.getResource("/assets/wapiticraft_musicians/textures/entity/musician/"+skin+".png")!=null,"Missing "+skin);
            count++;
        }
        h.assertTrue(count==576,"576 stage outfits available");h.succeed();
    }

    @GameTest(template = "empty")
    public static void temporaryStageDisplacementDoesNotCutMusic(GameTestHelper h){
        h.assertTrue(!OggStagePlayback.readinessExpired(1,150,100,0),"One temporarily displaced performer may regain the station");
        h.assertTrue(OggStagePlayback.readinessExpired(1,200,100,0),"Continuous absence eventually shortens the show");
        h.assertTrue(!OggStagePlayback.readinessExpired(0,200,100,0),"All ready resets loss");
        h.assertTrue(!OggStagePlayback.readinessExpired(1,599,100,600)&&OggStagePlayback.readinessExpired(1,600,100,600),"Original thirty-minute replacement grace unchanged");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void oneMissingMemberUsesTemporaryStandIn(GameTestHelper h){
        var owner=UUID.randomUUID();var contract=UUID.randomUUID();var band=UUID.randomUUID();
        var a=new BandBookingPlan.Assignment(UUID.randomUUID(),"Arrived",MusicalSkill.GUITAR,new net.minecraft.core.BlockPos(1,1,1));
        var b=new BandBookingPlan.Assignment(UUID.randomUUID(),"Late",MusicalSkill.SINGING,new net.minecraft.core.BlockPos(2,1,1));
        var reserve=new BandBookingPlan.Assignment(UUID.randomUUID(),"Reserve",MusicalSkill.SINGING,b.position());
        var plan=new BandBookingPlan.Confirmed(contract,band,"Test",new BandBookingPlan.Window(BandBookingPlan.Clock.WORLD,1000,2000),
            java.util.List.of(a,b),"Set",java.util.List.of(new BandSetlists.ListEntry("a".repeat(64),10000)));
        var data=new ScheduledShowData();data.scheduleIfAbsent(contract,owner,1000,0,0);
        h.assertTrue(data.setStage(contract,owner,a.position()),"Stage linked");
        h.assertTrue(data.freezeBandPlan(owner,plan),"Original signed band accepted");
        h.assertTrue(!OggStagePlayback.canStartPartial(1,1)&&!OggStagePlayback.canStartPartial(4,2)&&OggStagePlayback.canStartPartial(4,1),"Only one late member may use grace");
        h.assertTrue(OggStagePlayback.REPLACEMENT_GRACE_TICKS==500,"30 Minecraft minutes");
        h.assertTrue(data.startBandAt(contract,1000),"Show can start at due time");
        h.assertTrue(data.replaceLiveMember(plan,b,reserve),"Stand-in is called");
        h.assertTrue(data.bandCall(reserve.musician(),null,1001,0,false)!=null&&data.bandCall(b.musician(),null,1001,0,false)==null,"Only substitute receives role");
        h.assertTrue(data.bandPlan(contract).orElseThrow().equals(plan),"Signed plan unchanged");
        h.assertTrue(!data.replaceLiveMember(plan,b,reserve),"No duplicate call");
        data.finishPlayback(contract);data.clearLiveLineup(contract);
        h.assertTrue(!data.hasBandBooking(reserve.musician())&&data.liveLineup(plan).equals(plan.lineup()),"Reserve released at end");h.succeed();
    }

    @GameTest(template = "empty")
    public static void demoClaimTransfersOnlyUnclaimedRecords(GameTestHelper helper) {
        UUID placeholder=DemoWorldOwnership.UNCLAIMED, host=UUID.randomUUID(), outsider=UUID.randomUUID();
        var bands=new BandRegistry();var demo=bands.create(placeholder,"Demo","Blues",1);
        var unrelated=bands.create(outsider,"Other","Rock",1);
        var lists=new BandSetlists();
        var track=new BandSetlists.ListEntry("a".repeat(64),3500,"Demo tune");
        var list=lists.saveList(placeholder,demo,null,"Demo",java.util.List.of(track),java.util.List.of());
        var albums=new AlbumCatalog();
        var draft=albums.create(placeholder,demo,"Demo",AlbumCatalog.Format.SINGLE);
        albums.update(placeholder,draft.id(),draft.title(),draft.format(),java.util.List.of(new AlbumCatalog.Track(track.hash(),track.title(),track.duration())));
        albums.publish(placeholder,draft.id(),demo,java.util.Set.of(track.hash()),2);
        var schedules=new ScheduledShowData();var contract=UUID.randomUUID();
        var show=schedules.scheduleIfAbsent(contract,placeholder,30000,1,0);
        var otherShow=schedules.scheduleIfAbsent(UUID.randomUUID(),outsider,30001,1,0);
        bands.claimDemoOwner(host);lists.claimDemoOwner(host);albums.claimDemoOwner(host);schedules.claimDemoOwner(host);
        bands.claimDemoOwner(outsider);lists.claimDemoOwner(outsider);albums.claimDemoOwner(outsider);schedules.claimDemoOwner(outsider);
        helper.assertTrue(bands.find(host,demo.id()).isPresent()&&bands.find(outsider,unrelated.id()).isPresent(),"Claim only the neutral band");
        helper.assertTrue(lists.find(host,demo.id(),list.id()).isPresent(),"Preserve setlist");
        helper.assertTrue(albums.draft(host,draft.id()).isPresent()&&albums.edition(draft.id(),1).orElseThrow().tracks().size()==1,"Preserve published music");
        helper.assertTrue(schedules.findByContract(contract).orElseThrow().ownerId().equals(host)&&schedules.find(otherShow.showId()).orElseThrow().ownerId().equals(outsider),"Claim only the neutral show");
        helper.assertTrue(schedules.reschedule(show.showId(),host,40000,1,1000).isPresent(),"New host can reschedule");
        helper.assertTrue(schedules.reschedule(show.showId(),outsider,45000,1,1000).isEmpty(),"Unrelated player cannot reschedule");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void multipleBandsAndFormerMemberKeepIndependentHistory(GameTestHelper helper) {
        UUID owner = UUID.randomUUID(), musician = UUID.randomUUID();
        var registry = new BandRegistry();
        var first = registry.create(owner, "The Blue Oggs", "Rock", 10);
        var second = registry.create(owner, "The River Band", "Blues", 11);
        registry.assign(owner, first.id(), musician, "Guide QA", MusicalSkill.GUITAR, 12);
        registry.assign(owner, second.id(), musician, "Guide QA", MusicalSkill.PIANO, 13);
        var thirdParty = registry.find(UUID.randomUUID(), first.id());
        var archived = registry.archive(owner, first.id(), 14);
        var saved = registry.save(new CompoundTag(), helper.getLevel().registryAccess());
        var restored = BandRegistry.load(saved, helper.getLevel().registryAccess());
        var reopened = restored.find(owner, first.id()).orElseThrow();
        var other = restored.find(owner, second.id()).orElseThrow();
        if (!thirdParty.isEmpty() || !archived.archived() || !reopened.archived() || reopened.history().size() != 1 ||
            reopened.history().getFirst().member().role() != MusicalSkill.GUITAR ||
            other.members().size() != 1 || other.members().getFirst().role() != MusicalSkill.PIANO ||
            !other.members().getFirst().id().equals(musician)) helper.fail("Band independence or member credits not preserved");
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void oldEditionRetainsTrackOrderAndCredits(GameTestHelper helper) {
        UUID owner = UUID.randomUUID(), firstPlayer = UUID.randomUUID(), laterPlayer = UUID.randomUUID();
        var bands = new BandRegistry();
        var band = bands.create(owner, "Wapiti Band", "Rock", 1);
        band = bands.assign(owner, band.id(), firstPlayer, "First musician", MusicalSkill.GUITAR, 2);
        var store = new AlbumCatalog();
        var draft = store.create(owner, band, "First session", AlbumCatalog.Format.EP);
        var a = new AlbumCatalog.Track("a".repeat(64), "Intro", 3500);
        var b = new AlbumCatalog.Track("b".repeat(64), "Finale", 8000);
        var available = java.util.Set.of(a.hash(), b.hash());
        store.update(owner, draft.id(), draft.title(), draft.format(), java.util.List.of(a, b));
        var original = store.publish(owner, draft.id(), band, available, 3);
        band = bands.remove(owner, band.id(), firstPlayer, 4);
        band = bands.assign(owner, band.id(), laterPlayer, "Later musician", MusicalSkill.SINGING, 5);
        store.update(owner, draft.id(), "Encore", draft.format(), java.util.List.of(b, a));
        var second = store.publish(owner, draft.id(), band, available, 6);
        var restored = AlbumCatalog.load(store.save(new CompoundTag(), helper.getLevel().registryAccess()),
            helper.getLevel().registryAccess());
        if (!restored.edition(draft.id(), 1).filter(original::equals).isPresent() ||
            !restored.edition(draft.id(), 2).filter(second::equals).isPresent() || original.duration() != 11500 ||
            !original.credits().getFirst().musician().equals(firstPlayer) || !second.credits().getFirst().musician().equals(laterPlayer) ||
            !original.tracks().equals(java.util.List.of(a, b)) || !second.tracks().equals(java.util.List.of(b, a)))
            helper.fail("Published album edition changed after the lineup and tracks were edited");
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void bandBookingRejectsConflictsAndInsufficientSeats(GameTestHelper helper) {
        UUID owner=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID(),id=UUID.randomUUID();
        var bands=new BandRegistry();
        var band=bands.create(owner,"The Test Band","Blues",1);
        band=bands.assign(owner,band.id(),a,"Maya",MusicalSkill.DRUMS,2);
        band=bands.assign(owner,band.id(),b,"Noah",MusicalSkill.DRUMS,3);
        final var lineup=band;
        var lists=new BandSetlists();
        var main=new BandSetlists.ListEntry("a".repeat(64),12_000);
        var encore=new BandSetlists.ListEntry("b".repeat(64),9_000);
        var setlist=lists.saveList(owner,band,null,"Friday",java.util.List.of(main),java.util.List.of(encore));
        var after=BandSetlists.load(lists.save(new CompoundTag(),helper.getLevel().registryAccess()),helper.getLevel().registryAccess());
        if(!after.forBand(owner,band.id()).equals(java.util.List.of(setlist))) helper.fail("Setlist did not persist");
        var window=new BandBookingPlan.Window(BandBookingPlan.Clock.REAL,60_000,90_000);
        var slots=java.util.List.of(new BandBookingPlan.Slot(new net.minecraft.core.BlockPos(1,1,1),MusicalSkill.DRUMS),
            new BandBookingPlan.Slot(new net.minecraft.core.BlockPos(2,1,1),MusicalSkill.DRUMS));
        var eligible=java.util.Set.of(a,b);
        var contract=BandBookingPlan.plan(owner,id,band,setlist,window,slots,java.util.List.of(),eligible);
        if(contract.lineup().size()!=2||!contract.tracks().equals(java.util.List.of(main,encore))||
           contract.lineup().getFirst().position().equals(contract.lineup().getLast().position()))
            helper.fail("Band settlement did not reserve distinct compatible positions and the encore");
        expectPlanFailure(helper,"stage_capacity",()->
            BandBookingPlan.plan(owner,id,lineup,setlist,window,slots.subList(0,1),java.util.List.of(),eligible));
        expectPlanFailure(helper,"booking_conflict",()->
            BandBookingPlan.plan(owner,id,lineup,setlist,window,slots,java.util.List.of(
                new BandBookingPlan.Reserved(UUID.randomUUID(),a,
                    new BandBookingPlan.Window(BandBookingPlan.Clock.REAL,85_000,100_000),false)),eligible));
        expectPlanFailure(helper,"booking_conflict",()->
            BandBookingPlan.plan(owner,id,lineup,setlist,window,slots,java.util.List.of(
                new BandBookingPlan.Reserved(UUID.randomUUID(),a,
                    new BandBookingPlan.Window(BandBookingPlan.Clock.WORLD,500,900),false)),eligible));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void signedBandPlanSurvivesReloadAndBlocksConflicts(GameTestHelper helper) {
        var owner=UUID.randomUUID();var contract=UUID.randomUUID();var other=UUID.randomUUID();
        var performer=UUID.randomUUID();var bandId=UUID.randomUUID();
        var lineup=java.util.List.of(new BandBookingPlan.Assignment(performer,"Maya",MusicalSkill.DRUMS,
            new net.minecraft.core.BlockPos(1,1,1)));
        var audio=java.util.List.of(new BandSetlists.ListEntry("a".repeat(64),12_000));
        var window=new BandBookingPlan.Window(BandBookingPlan.Clock.WORLD,1_000,2_000);
        var first=new BandBookingPlan.Confirmed(contract,bandId,"Les Woops",window,lineup,"Friday",audio);
        var shows=new ScheduledShowData();
        var event=shows.scheduleIfAbsent(contract,owner,1_000,0,0);
        if(shows.freezeBandPlan(UUID.randomUUID(),first)||!shows.freezeBandPlan(owner,first))
            helper.fail("Booking was not restricted to its organizer");
        var provider=helper.getLevel().registryAccess();
        shows=ScheduledShowData.load(shows.save(new CompoundTag(),provider),provider);
        if(!shows.bandPlan(contract).filter(first::equals).isPresent()||!shows.findByContract(contract).filter(event::equals).isPresent())
            helper.fail("Signed booking was altered by save/reload");
        if(shows.reschedule(event.showId(),owner,3_000,0,0).isPresent()) helper.fail("Legacy scheduling could desync the snapshot");
        var nextWindow=new BandBookingPlan.Window(BandBookingPlan.Clock.WORLD,1_800,3_000);
        var overlapping=new BandBookingPlan.Confirmed(other,bandId,"Second band",nextWindow,lineup,"Saturday",audio);
        shows.scheduleIfAbsent(other,owner,1_800,0,0);
        if(shows.freezeBandPlan(owner,overlapping)||shows.bandPlan(other).isPresent())
            helper.fail("Persisted conflict failed to protect the first reservation");
        if(!shows.cancel(contract,owner)||!shows.freezeBandPlan(owner,overlapping))
            helper.fail("Cancelled booking did not release the musician");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 280)
    public static void contractBindingUsesActualSingerAndStage(GameTestHelper helper) {
        var level=helper.getLevel();
        var owner=UUID.randomUUID();
        var player=new net.minecraft.server.level.ServerPlayer(level.getServer(),level,
            new com.mojang.authlib.GameProfile(owner,"BookingQA"),net.minecraft.server.level.ClientInformation.createDefault());
        for(int x=0;x<=4;x++)for(int z=0;z<=4;z++)
            helper.setBlock(new net.minecraft.core.BlockPos(x,0,z),net.minecraft.world.level.block.Blocks.STONE);
        var newHome=new net.minecraft.core.BlockPos(1,1,1);
        var pad=new net.minecraft.core.BlockPos(3,1,2);
        var mic=pad.south();
        helper.setBlock(pad.below(),MusicianRegistry.STAGE_TILE.get());
        helper.setBlock(mic.below(),MusicianRegistry.STAGE_TILE.get());
        helper.setBlock(pad,MusicianRegistry.STAGE_POSITION_MAT.get().defaultBlockState().setValue(StagePositionMat.SINGER,true));
        helper.setBlock(mic,fr.wapiticraft.tools.ModRegistry.MICROPHONE.get());
        var npc=helper.spawn(MusicianRegistry.MUSICIAN.get(),newHome);
        npc.goalSelector.removeAllGoals(goal -> !(goal instanceof ShowTravelGoal));
        npc.restrictTo(helper.absolutePos(newHome),16);
        player.setPos(npc.position());
        if(!npc.tryRecruit(player))helper.fail("The singer could not join the organizer's commune");
        MusicianProfiles.setSkill(npc,MusicalSkill.SINGING,60);
        var registry=BandRegistry.get(level);
        var band=registry.create(owner,"The Booking Band","Rock",1);
        band=registry.assign(owner,band.id(),npc.getUUID(),"Booking singer",MusicalSkill.SINGING,2);
        var tracks=BandSetlists.get(level);
        var song=new BandSetlists.ListEntry("c".repeat(64),15_000,"Headliner");
        var setlist=tracks.saveList(owner,band,null,"Friday",java.util.List.of(song),java.util.List.of());
        var id=UUID.randomUUID();
        var shows=ScheduledShowData.get(level);
        long now=level.getDayTime();
        shows.scheduleIfAbsent(id,owner,now+1_000,0,now);
        shows.setStage(id,owner,helper.absolutePos(pad.below()));
        var bandId=band.id();
        expectPlanFailure(helper,"unavailable_track",()->BandContractBooking.bind(level,owner,id,bandId,setlist.id(),t->false));
        if(shows.bandPlan(id).isPresent())helper.fail("A missing file created a reservation");
        var plan=BandContractBooking.bind(level,owner,id,bandId,setlist.id(),song::equals);
        if(!plan.lineup().getFirst().position().equals(helper.absolutePos(pad))
                ||!plan.lineup().getFirst().musician().equals(npc.getUUID())||!plan.tracks().getFirst().equals(song))
            helper.fail("Booking did not preserve real stage position, singer and audio");
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(
            npc.goalSelector.getAvailableGoals().stream().filter(net.minecraft.world.entity.ai.goal.WrappedGoal::isRunning).map(net.minecraft.world.entity.ai.goal.WrappedGoal::getGoal)
                .anyMatch(g->g instanceof ShowTravelGoal travel&&travel.waitingAtBandStation(id)),
            "Singer must walk to the saved microphone station"))
            .thenExecute(()->{
                helper.assertTrue(ShowTravelGoal.individualAssignment(npc)==null,"Band call cannot overwrite individual assignment");
                helper.assertTrue(shows.cancel(id,owner),"Band booking must cancel");
            })
            .thenWaitUntil(()->helper.assertTrue(npc.distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(newHome)))<=4.0,
                "Cancelling the booking must return the singer to the home anchor"))
            .thenSucceed();
    }

    @GameTest(template="vinyl_plant",timeoutTicks=480)
    public static void createMixesCompoundAndPressesBlankVinyl(GameTestHelper helper) {
        var motor=createBlock("creative_motor");
        var basin=new net.minecraft.core.BlockPos(2,1,2);
        var mixer=basin.above(2);
        var depot=new net.minecraft.core.BlockPos(5,1,2);
        var press=depot.above(2);
        var dir=net.minecraft.core.Direction.EAST;
        var facing=net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
        var horizontal=net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        helper.setBlock(basin,createBlock("basin"));
        helper.setBlock(mixer,createBlock("mechanical_mixer"));
        helper.setBlock(mixer.west(),createBlock("cogwheel").defaultBlockState()
            .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS,net.minecraft.core.Direction.Axis.Y));
        helper.setBlock(mixer.west().below(),motor.defaultBlockState().setValue(facing,net.minecraft.core.Direction.UP));
        helper.setBlock(depot,net.minecraft.world.level.block.Blocks.STONE);
        helper.setBlock(press,createBlock("mechanical_press").defaultBlockState().setValue(horizontal,dir));
        helper.setBlock(press.west(),motor.defaultBlockState().setValue(facing,dir));
        var world=helper.getLevel();
        helper.runAfterDelay(2,()->{
            for(var pos:java.util.List.of(mixer.west().below(),press.west())){
                var drive=(com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity)
                    world.getBlockEntity(helper.absolutePos(pos));
                drive.generatedSpeed.setValue(64);
            }
        });
        var bowl=(com.simibubi.create.content.processing.basin.BasinBlockEntity)world.getBlockEntity(helper.absolutePos(basin));
        var in=bowl.getInputInventory();
        var out=bowl.getOutputInventory();
        in.setStackInSlot(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SLIME_BALL));
        in.setStackInSlot(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BLACK_DYE));
        in.setStackInSlot(2,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.HONEYCOMB));
        helper.startSequence().thenWaitUntil(()->helper.assertTrue(out.getStackInSlot(0).is(MusicianRegistry.VINYL_COMPOUND.get()),
            "Create mixer must use the three raw ingredients"))
            .thenExecute(()->{
                var compound=out.extractItem(0,1,false);
                var machine=(com.simibubi.create.content.kinetics.press.MechanicalPressBlockEntity)
                    world.getBlockEntity(helper.absolutePos(press));
                helper.assertTrue(machine.getKineticSpeed()!=0,"Press must receive rotational power");
                helper.assertTrue(machine.getRecipe(compound).isPresent(),"Press must find the blank vinyl recipe");
                var at=net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(depot.above())).add(0,0.05,0);
                var piece=new net.minecraft.world.entity.item.ItemEntity(world,at.x,at.y,at.z,compound);
                piece.setDeltaMovement(0,0,0);piece.setPickUpDelay(200);
                world.addFreshEntity(piece);
            })
            .thenWaitUntil(()->helper.assertTrue(world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(helper.absolutePos(depot.above())).inflate(.3))
                    .stream().anyMatch(e->e.getItem().is(MusicianRegistry.BLANK_VINYL.get())),
                "Create's powered press must turn the loose compound item into a blank"))
            .thenSucceed();
    }

    @GameTest(template="vinyl_plant",timeoutTicks=360)
    public static void poweredEngraverMakesAnImmutableRecord(GameTestHelper helper){
        var world=helper.getLevel();
        UUID owner=UUID.randomUUID();
        var player=new net.minecraft.server.level.ServerPlayer(world.getServer(),world,
            new com.mojang.authlib.GameProfile(owner,"VinylQA"),net.minecraft.server.level.ClientInformation.createDefault());
        var band=BandRegistry.get(world).create(owner,"The Vinyl Test","Rock",1);
        var catalog=AlbumCatalog.get(world);
        var draft=catalog.create(owner,band,"First edition",AlbumCatalog.Format.SINGLE);
        var song=new AlbumCatalog.Track("a".repeat(64),"Opening",5_000);
        catalog.update(owner,draft.id(),draft.title(),draft.format(),java.util.List.of(song));
        var album=catalog.publish(owner,draft.id(),band,java.util.Set.of(song.hash()),2);
        var pos=new net.minecraft.core.BlockPos(4,2,3);
        var drive=pos.west();
        helper.setBlock(pos,MusicianRegistry.VINYL_ENGRAVER.get().defaultBlockState()
            .setValue(com.simibubi.create.content.kinetics.base.HorizontalKineticBlock.HORIZONTAL_FACING,net.minecraft.core.Direction.EAST));
        var machine=(VinylEngraverEntity)world.getBlockEntity(helper.absolutePos(pos));
        helper.assertTrue(machine.configure(player,album.id(),album.version()),"A published album is accepted");
        var below=world.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,
            helper.absolutePos(pos),net.minecraft.core.Direction.DOWN);
        helper.assertTrue(below!=null&&below.insertItem(0,new net.minecraft.world.item.ItemStack(MusicianRegistry.BLANK_VINYL.get(),2),false)
            .isEmpty(),"The engraver takes vinyl blanks from below");
        helper.startSequence().thenIdle(6).thenExecute(()->{
            helper.assertTrue(machine.progress()==0&&machine.outputCount()==0,"No rotation means no engraving");
            helper.setBlock(drive,createBlock("creative_motor").defaultBlockState().setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING,net.minecraft.core.Direction.EAST));
        }).thenIdle(4).thenExecute(()->{
            var power=(com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity)world.getBlockEntity(helper.absolutePos(drive));
            power.generatedSpeed.setValue(128);
        }).thenWaitUntil(()->helper.assertTrue(machine.outputCount()==2,"Create power must engrave both blanks"))
          .thenExecute(()->{
              helper.assertTrue(machine.inputCount()==0,"Both blanks must be consumed once");
              catalog.update(owner,draft.id(),"Second edition",draft.format(),java.util.List.of(song));
              catalog.publish(owner,draft.id(),band,java.util.Set.of(song.hash()),3);
              var disc=below.extractItem(1,1,false);
              helper.assertTrue(VinylDisc.read(disc).filter(ref->ref.id().equals(draft.id())&&ref.edition()==1).isPresent(),
                  "Previously made discs keep release id and edition one");
              helper.assertTrue("First edition".equals(disc.getHoverName().getString()),"The original title stays on the disc");
          }).thenSucceed();
    }

    @GameTest(template="empty",timeoutTicks=400)
    public static void pressedAlbumPlaysInVanillaJukebox(GameTestHelper helper){
        var world=helper.getLevel();
        var root=world.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("wapiticraft-music");
        var library=new fr.wapiticraft.musicians.production.TrackStore(root);
        fr.wapiticraft.musicians.production.TrackStore.Track a,b;
        try {
            library.prepare();
            for(var n:java.util.List.of("vinyl-a.ogg","vinyl-b.ogg"))
                java.nio.file.Files.copy(java.nio.file.Path.of(n),root.resolve("inbox").resolve(n),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            a=library.importOgg("vinyl-a.ogg",32_000_000).track();
            b=library.importOgg("vinyl-b.ogg",32_000_000).track();
        }catch(java.io.IOException e){helper.fail(e.toString());return;}
        UUID owner=UUID.randomUUID();
        var band=BandRegistry.get(world).create(owner,"Vinyl jukebox","Rock",1);
        var catalog=AlbumCatalog.get(world);
        var draft=catalog.create(owner,band,"Jukebox A and B",AlbumCatalog.Format.EP);
        catalog.update(owner,draft.id(),draft.title(),draft.format(),java.util.List.of(AlbumCatalog.Track.of(a),AlbumCatalog.Track.of(b)));
        var edition=catalog.publish(owner,draft.id(),band,java.util.Set.of(a.id(),b.id()),2);
        var at=new net.minecraft.core.BlockPos(1,1,1);
        helper.setBlock(at,net.minecraft.world.level.block.Blocks.JUKEBOX);
        var pos=helper.absolutePos(at);
        var player=helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var stack=VinylDisc.make(edition);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,stack);
        var box=(net.minecraft.world.level.block.entity.JukeboxBlockEntity)world.getBlockEntity(pos);
        helper.assertTrue(box.canPlaceItem(0,stack),"Standard jukebox accepts vinyl through inventory automation");
        helper.useBlock(at,player);
        helper.assertTrue(stack.isEmpty()&&box.getSongPlayer().isPlaying(),"Use on the standard block inserts one physical disc and starts");
        helper.assertTrue(VinylPlayback.cue(java.util.List.of(a.milliseconds(),b.milliseconds()),a.milliseconds()+100)
            .equals(new VinylPlayback.Cue(1,100)),"A late listener seeks to the right song and offset");
        helper.startSequence()
            .thenWaitUntil(()->helper.assertTrue(VinylPlayback.hasPreparedDisc(world,pos),"The jukebox prepares the exact published audio files"))
            .thenWaitUntil(()->helper.assertTrue(!box.getSongPlayer().isPlaying(),"Playback stops at the actual end of the album"))
            .thenExecute(()->{
                helper.useBlock(at,player);
                helper.assertTrue(box.getTheItem().isEmpty(),"A vanilla click ejects the vinyl after playback");
                helper.assertTrue(world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(pos).inflate(2)).stream().filter(e->VinylDisc.read(e.getItem())
                        .filter(ref->ref.id().equals(edition.id())&&ref.edition()==edition.version()).isPresent()).count()==1,
                    "Ejection preserves the pressed edition and drops exactly one disc");
                var ordinary=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.MUSIC_DISC_CAT);
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,ordinary);helper.useBlock(at,player);
            }).thenIdle(10).thenExecute(()->helper.assertTrue(box.getSongPlayer().isPlaying(),
                "Regular vanilla records remain musical and are not stopped by the custom mixin")).thenSucceed();
    }

    private static net.minecraft.world.level.block.Block createBlock(String id){
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("create",id));
    }

    private static void expectPlanFailure(GameTestHelper helper,String reason,Runnable action) {
        try{action.run();helper.fail("Allowed an invalid band booking: "+reason);}
        catch(IllegalArgumentException e){if(!reason.equals(e.getMessage()))helper.fail("Unexpected booking result: "+e.getMessage());}
    }
}
