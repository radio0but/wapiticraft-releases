package fr.wapiticraft.settlers;

import java.util.*;
import fr.wapiticraft.settlers.domain.ResidentProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("wapiticraft_settlers_qa")
@PrefixGameTestTemplate(false)
public final class WidowedHomeGameTests {

    @GameTest(template="household",timeoutTicks=100)
    public static void zoneUndoKeepsDraftAndCommittedRegion(GameTestHelper h) {
        var level=h.getLevel();
        var markerPos=new BlockPos(1,1,1);
        h.setBlock(markerPos,Settlers.SHOP_MARKER.get().defaultBlockState());
        var sign=(ShopMarker)level.getBlockEntity(h.absolutePos(markerPos));
        h.assertTrue(sign!=null,"Shop marker exists");
        for(int x=2;x<=5;x++)for(int z=2;z<=5;z++){
            h.setBlock(new BlockPos(x,0,z),Blocks.STONE.defaultBlockState());
            h.setBlock(new BlockPos(x,1,z),Blocks.AIR.defaultBlockState());
            h.setBlock(new BlockPos(x,2,z),Blocks.AIR.defaultBlockState());
        }
        var a=h.absolutePos(new BlockPos(2,1,2));
        var b=h.absolutePos(new BlockPos(4,1,4));
        var c=h.absolutePos(new BlockPos(3,1,2));
        var d=h.absolutePos(new BlockPos(5,1,5));
        h.assertTrue(sign.commit("Existing",ShopCategory.GENERAL,a,b,c,3).isEmpty(),"Committed zone fixture");
        var committed=sign.area();
        var draft=new ShopNetwork.Draft(level,sign,"Updated",ShopCategory.GENERAL);
        h.assertTrue(ShopNetwork.recordPick(draft,a).isEmpty()&&ShopNetwork.recordPick(draft,b).isEmpty()
            &&ShopNetwork.recordPick(draft,c).isEmpty()&&draft.count()==3,"Three picks");
        draft.undo();
        h.assertTrue(draft.count()==2&&draft.first.equals(a)&&draft.second.equals(b),"Undo entrance preserves both corners");
        draft.undo();
        h.assertTrue(draft.count()==1&&draft.first.equals(a),"Undo second corner preserves first");
        h.assertTrue(ShopNetwork.recordPick(draft,d).isEmpty(),"New second corner can be selected");
        draft.undo();draft.undo();draft.undo();
        h.assertTrue(draft.count()==0&&draft.name.equals("Updated")&&draft.category==ShopCategory.GENERAL,
            "Empty undo retains draft metadata");
        h.assertTrue(sign.area().equals(committed)&&sign.name().equals("Existing"),"Committed zone unchanged");
        h.succeed();
    }

    @GameTest(template="household",timeoutTicks=100)
    public static void bedAndChairsPlaceInPlayerLookDirection(GameTestHelper h) {
        var level=h.getLevel();
        var player=creativeTestPlayer(h,"FurnitureQA");
        var floor=new BlockPos(3,0,3);
        for(int x=2;x<=4;x++)for(int z=2;z<=4;z++){
            h.setBlock(new BlockPos(x,0,z),Blocks.STONE);
            h.setBlock(new BlockPos(x,1,z),Blocks.AIR);
        }
        var at=h.absolutePos(floor);
        for(var direction:Direction.Plane.HORIZONTAL) {
            player.setYRot(direction.toYRot());
            for(var block:java.util.List.of(Settlers.BED.get(),Settlers.RESTAURANT_SEAT.get(),Settlers.CONCERT_SEAT.get())){
                var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(at).add(0,.5,0),Direction.UP,at,false);
                var ctx=new net.minecraft.world.item.context.BlockPlaceContext(player,net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(block),hit);
                var state=block.getStateForPlacement(ctx);
                h.assertTrue(state!=null&&state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)==direction,
                    "New furniture faces way player looks: "+direction+" "+block);
            }
        }
        h.succeed();
    }

    @GameTest(template="household",batch="town_center_migration",timeoutTicks=100)
    public static void oldYuleTreeBecomesPermanentTownCenter(GameTestHelper h){
        var l=h.getLevel();var server=l.getServer();var source=server.createCommandSourceStack();
        server.getCommands().performPrefixedCommand(source,"settlers yule date 2026-12-25");
        var footprint=new fr.wapiticraft.settlers.domain.YuleFootprint(h.absolutePos(new BlockPos(3,1,3)).getX(),h.absolutePos(new BlockPos(3,1,3)).getZ(),3);
        var base=new BlockPos(footprint.centerX(),h.absolutePos(new BlockPos(3,1,3)).getY(),footprint.centerZ());
        var old=new CompoundTag();old.putLong("Base",base.asLong());old.putInt("MinX",footprint.minX());old.putInt("MinZ",footprint.minZ());old.putInt("Width",3);
        old.putInt("Season",2026);old.putInt("Cursor",3);old.putBoolean("Clearing",false);old.putBoolean("Quiet",false);
        var bits=new java.util.BitSet();bits.set(0,3);old.putLongArray("Placed",bits.toLongArray());
        var rows=new net.minecraft.nbt.ListTag();rows.add(old);var legacy=new CompoundTag();legacy.put("Sites",rows);
        var centers=TownCenters.load(legacy,l.registryAccess());
        h.assertTrue(centers.isDirty(),"Legacy migration is saved even without another construction event");
        h.assertTrue(centers.hasSite()&&centers.centers().size()==1&&centers.centers().getFirst().base().equals(base)
            &&centers.centers().getFirst().footprint().equals(footprint),"Existing coordinates and square migrate unchanged");
        var same=centers.save(new CompoundTag(),l.registryAccess()).getList("Sites",10).getCompound(0);
        h.assertTrue(same.getInt("Season")==2026&&same.getInt("Cursor")==3&&Arrays.equals(same.getLongArray("Placed"),bits.toLongArray())
            &&same.getString("EventKind").equals("yule"),"Partially built legacy tree keeps exact bit positions and build cursor");
        var driver=new YuleTreeConstruction();var blue=driver.design(3);
        for(int i=0;i<3;i++)l.setBlockAndUpdate(blue.get(i).at(base),driver.block(blue.get(i).style()));
        var replacement=blue.get(1).at(base);l.setBlockAndUpdate(replacement,Blocks.STONE.defaultBlockState());
        centers.reconcileSeason(l);
        h.assertTrue(l.getBlockState(blue.get(0).at(base)).equals(driver.block(blue.get(0).style())),"Do not remove current-season construction");
        server.getCommands().performPrefixedCommand(source,"settlers yule date 2027-01-04");
        h.assertTrue(YuleSeason.current(server).isEmpty(),"Yule has ended");
        centers.reconcileSeason(l);
        h.assertTrue(l.isEmptyBlock(blue.get(0).at(base))&&l.isEmptyBlock(blue.get(2).at(base)),"Only original construction pieces are removed");
        h.assertTrue(l.getBlockState(replacement).is(Blocks.STONE),"Player replacement preserved");
        h.assertTrue(centers.hasSite()&&centers.centers().getFirst().footprint().equals(footprint),"Center persists through off-season");
        var clean=centers.save(new CompoundTag(),l.registryAccess()).getList("Sites",10).getCompound(0);
        h.assertTrue(clean.getInt("Cursor")==0&&clean.getLongArray("Placed").length==0,"Old tree removed without deleting the center");
        var later=TownCenters.load(centers.save(new CompoundTag(),l.registryAccess()),l.registryAccess());
        h.assertTrue(later.centers().equals(centers.centers()),"Permanent center survives a second reload");
        // Future event kinds are not understood by this version; keep their records intact.
        var unknown=old.copy();unknown.putString("EventKind","future_event");var more=new net.minecraft.nbt.ListTag();more.add(unknown);
        var future=new CompoundTag();future.put("Sites",more);
        h.assertTrue(TownCenters.load(future,l.registryAccess()).save(new CompoundTag(),l.registryAccess()).getList("Sites",10).getCompound(0).equals(unknown),"Unknown event records are preserved rather than erased");
        server.getCommands().performPrefixedCommand(source,"settlers yule real");
        h.succeed();
    }
    @GameTest(template="household",batch="town_center_designation",timeoutTicks=100)
    public static void townCenterCanBeDesignatedOutsideYule(GameTestHelper h){
        var l=h.getLevel();var server=l.getServer();var source=server.createCommandSourceStack();
        server.getCommands().performPrefixedCommand(source,"settlers yule date 2027-02-10");
        h.assertTrue(YuleSeason.current(server).isEmpty(),"Not Yule");
        for(int x=2;x<=6;x++)for(int z=2;z<=6;z++)for(int y=0;y<=2;y++)h.setBlock(new BlockPos(x,y,z),y==0?Blocks.STONE:Blocks.AIR);
        var origin=h.absolutePos(new BlockPos(3,1,3));var footprint=new fr.wapiticraft.settlers.domain.YuleFootprint(origin.getX(),origin.getZ(),3);
        var centers=new TownCenters();
        h.assertTrue(centers.designate(l,origin.getY(),footprint,p->true).equals("site_saved"),"A flat town center is valid even in February");
        h.assertTrue(centers.centers().getFirst().footprint().equals(footprint),"Permanent footprint stored");
        h.assertTrue(centers.designate(l,origin.getY(),footprint,p->true).equals("site_saved")&&centers.centers().size()==1,"Reselecting center never creates a duplicate");
        h.assertTrue(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(Settlers.CENTER_PLAN.get()).getPath().equals("yule_site_plan"),"Existing inventory item ID remains compatible");
        var roundTrip=TownCenters.load(centers.save(new CompoundTag(),l.registryAccess()),l.registryAccess());
        h.assertTrue(roundTrip.centers().equals(centers.centers()),"Off-season plan persists without generated decorations");
        server.getCommands().performPrefixedCommand(source,"settlers yule real");
        h.succeed();
    }

    @GameTest(template="household",batch="town_center_garden",timeoutTicks=100)
    public static void townGardenFitsAndSurvivesUntilYule(GameTestHelper h){
        var l=h.getLevel();var server=l.getServer();var source=server.createCommandSourceStack();
        var garden=new GardenConstruction();
        for(int width=3;width<=15;width++){
            var cells=new HashSet<BlockPos>();
            int low=-(width-1)/2,high=width+low-1;
            for(var piece:garden.design(width)){
                h.assertTrue(piece.x()>=low&&piece.x()<=high&&piece.z()>=low&&piece.z()<=high,"No garden piece outside footprint");
                h.assertTrue(cells.add(piece.at(BlockPos.ZERO)),"No duplicate block");
                if(piece.y()==1)h.assertTrue(cells.contains(piece.at(BlockPos.ZERO).below()),"Planter support precedes pot");
            }
            h.assertTrue(!cells.contains(BlockPos.ZERO),"Central path remains open");
        }
        var base=h.absolutePos(new BlockPos(4,1,4));
        for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++){
            l.setBlockAndUpdate(base.offset(x,-1,z),Blocks.STONE.defaultBlockState());
            l.setBlockAndUpdate(base.offset(x,0,z),Blocks.AIR.defaultBlockState());
            l.setBlockAndUpdate(base.offset(x,1,z),Blocks.AIR.defaultBlockState());
        }
        server.getCommands().performPrefixedCommand(source,"settlers yule date 2027-01-04");
        var design=garden.design(5);var bits=new BitSet();
        for(int i=0;i<design.size();i++){
            var piece=design.get(i);var pos=piece.at(base);
            h.assertTrue(garden.block(piece.style()).canSurvive(l,pos),"Garden fits a flat stone square");
            l.setBlockAndUpdate(pos,garden.block(piece.style()));bits.set(i);
        }
        var row=new CompoundTag();row.putLong("Base",base.asLong());row.putInt("MinX",base.getX()-2);row.putInt("MinZ",base.getZ()-2);row.putInt("Width",5);
        row.putString("EventKind","garden");row.putInt("Season",0);row.putInt("Cursor",design.size());row.putLongArray("Placed",bits.toLongArray());
        var rows=new net.minecraft.nbt.ListTag();rows.add(row);var saved=new CompoundTag();saved.put("Sites",rows);
        var centers=TownCenters.load(saved,l.registryAccess());
        centers.reconcileSeason(l);
        var first=design.getFirst();h.assertTrue(l.getBlockState(first.at(base)).equals(garden.block(first.style())),"Garden stays in off-season");
        server.getCommands().performPrefixedCommand(source,"settlers yule date 2027-07-01");
        centers.reconcileSeason(l);
        h.assertTrue(l.getBlockState(first.at(base)).equals(garden.block(first.style())),"Garden is not rebuilt in summer");
        // A player replacement must not be deleted at the seasonal transition.
        var last=design.getLast();var protectedPos=last.at(base);l.setBlockAndUpdate(protectedPos,Blocks.GOLD_BLOCK.defaultBlockState());
        server.getCommands().performPrefixedCommand(source,"settlers yule date 2027-12-20");
        centers.reconcileSeason(l);
        h.assertTrue(l.getBlockState(protectedPos).is(Blocks.GOLD_BLOCK),"Player's replacement survives");
        for(var piece:design)if(!piece.at(base).equals(protectedPos))h.assertTrue(l.isEmptyBlock(piece.at(base)),"Garden pieces removed for Yule");
        var next=centers.save(new CompoundTag(),l.registryAccess()).getList("Sites",10).getCompound(0);
        h.assertTrue(next.getLongArray("Placed").length==0&&next.getInt("Cursor")==0&&centers.centers().size()==1,"Center survives transition, no stale pieces");
        server.getCommands().performPrefixedCommand(source,"settlers yule real");
        h.succeed();
    }

    @GameTest(template="household", timeoutTicks=100)
    public static void yuleWeatherClearsStormAndRestoresVanillaCycle(GameTestHelper h) {
        var level=h.getLevel();
        var server=level.getServer();
        var rules=level.getGameRules();
        var rule=rules.getRule(net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE);
        boolean original=rule.get();
        var source=server.createCommandSourceStack();
        rule.set(false,server);
        server.getCommands().performPrefixedCommand(source,"settlers yule date 2026-12-20");
        h.assertTrue(YuleSeason.current(server).isPresent(),"December 20 enters Yule");
        level.setWeatherParameters(0,6000,true,true);
        level.setRainLevel(1.0F);
        level.setThunderLevel(1.0F);
        h.runAfterDelay(3,()->{
            h.assertTrue(level.getRainLevel(1.0F)==0 && level.getThunderLevel(1.0F)==0
                && !level.getLevelData().isRaining() && !level.getLevelData().isThundering(),
                "Existing storm was cleared during Yule, even with weather cycling disabled");
            h.assertTrue(!rule.get(),"Yule did not enable the disabled gamerule");
            rule.set(true,server);
            server.getCommands().performPrefixedCommand(source,"settlers yule date 2027-01-03");
            level.setWeatherParameters(0,1,false,false);
        });
        h.runAfterDelay(8,()->{
            h.assertTrue(YuleSeason.current(server).isPresent(),"January 3 remains in Yule");
            h.assertTrue(!level.getLevelData().isRaining() && !level.getLevelData().isThundering(),
                "Vanilla transition to storm was suppressed on the final day");
            h.assertTrue(rule.get(),"Yule did not disable the enabled gamerule");
            server.getCommands().performPrefixedCommand(source,"settlers yule date 2027-01-04");
            h.assertTrue(YuleSeason.current(server).isEmpty(),"January 4 ends Yule");
            level.setWeatherParameters(0,1,false,false);
        });
        h.runAfterDelay(14,()->{
            h.assertTrue(level.getLevelData().isRaining() && level.getLevelData().isThundering(),
                "Vanilla weather transition works again after Yule");
            rule.set(original,server);
            server.getCommands().performPrefixedCommand(source,"settlers yule real");
            h.succeed();
        });
    }

    private static Resident adult(GameTestHelper h,String name,BlockPos at,boolean care){
        var level=h.getLevel();
        var r=Settlers.RESIDENT.get().create(level);
        while(r.profile().gender()!=ResidentProfile.Gender.NON_BINARY){
            r=Settlers.RESIDENT.get().create(level);
        }
        var p=h.absolutePos(at);
        r.setCustomName(Component.literal(name));
        r.moveTo(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        r.setNoAi(!care);
        level.addFreshEntity(r);
        return r;
    }
    private static BlockPos bed(GameTestHelper h,int x,int z){
        var at=new BlockPos(x,1,z);
        var foot=Settlers.BED.get().defaultBlockState().setValue(SettlerBed.FACING,Direction.NORTH);
        h.setBlock(at.south(),foot);
        h.setBlock(at,foot.setValue(SettlerBed.PART,BedPart.HEAD));
        return h.absolutePos(at);
    }
    @GameTest(template="household",timeoutTicks=120)
    public static void wapitiBandRecognitionIsExactAndPropsStayVisual(GameTestHelper h) {
        h.assertTrue(WapitiFanRecognition.memberKey("manu42_______").equals("manu"),"Exact cached Manu account");
        h.assertTrue(WapitiFanRecognition.memberKey("uldarik").equals("marc"),"Exact Marc account");
        h.assertTrue(WapitiFanRecognition.memberKey("Manu42").isEmpty()
            &&WapitiFanRecognition.memberKey("").isEmpty()
            &&WapitiFanRecognition.memberKey("Joe").isEmpty()
            &&WapitiFanRecognition.memberKey("Vic").isEmpty(),"Ordinary players and dormant entries match nothing");
        var resident=Settlers.RESIDENT.get().create(h.getLevel());
        h.assertTrue(resident!=null,"Resident fixture");
        resident.wearingEncoreBeanie(true);
        h.assertTrue(resident.isWearingEncoreBeanie()
            &&resident.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).isEmpty(),"Synced prop is not equipment or loot");
        resident.wearingEncoreBeanie(false);
        h.assertTrue(!resident.isWearingEncoreBeanie(),"Prop flag clears immediately");
        h.succeed();
    }

    @GameTest(template="household",timeoutTicks=120)
    public static void encoreMemoryFadesWithoutSpoilingOrdinaryDialogue(GameTestHelper h){
        var rumors=new EncoreRumors();var stage=h.absolutePos(BlockPos.ZERO);
        h.assertTrue(EncoreRumors.strength(EncoreRumors.age(15,rumors.localDay(stage,15)))==0,"No gossip before the show");
        rumors.performed(stage,15);
        var restored=EncoreRumors.load(rumors.save(new CompoundTag(),h.getLevel().registryAccess()),h.getLevel().registryAccess());
        h.assertTrue(restored.localDay(stage,15)==15,"Town learns of a completed show and persists it");
        h.assertTrue(restored.localDay(stage.offset(100,0,0),15)==Long.MIN_VALUE,"No gossip in a distant town");
        h.assertTrue(EncoreRumors.strength(0)>EncoreRumors.strength(12)
            &&EncoreRumors.strength(12)>EncoreRumors.strength(23)&&EncoreRumors.strength(24)==0,"Gossip dies down in stages");
        h.assertTrue(EncoreRumors.digressionChance(24,80)>EncoreRumors.digressionChance(24,30)
            &&EncoreRumors.digressionChance(24,80)<50,"Expressive NPCs digress more, still under five percent");
        h.assertTrue(EncoreRumors.casual(SettlerDialogueGraph.Node.TASTES)
            &&!EncoreRumors.casual(SettlerDialogueGraph.Node.BOOK_ARTIST)
            &&!EncoreRumors.casual(SettlerDialogueGraph.Node.FOOD_REQUEST),"Essential answers never digress");
        h.assertTrue(WapitiFanRecognition.showsHearts("uldarik")&&WapitiFanRecognition.showsHearts("manu42_______")
            &&!WapitiFanRecognition.showsHearts("Vic")&&!WapitiFanRecognition.showsHearts("manu42"),"Only the two specified accounts see hearts");
        var life=new LifeStory();life.witnessedEncore(15);var reloaded=new LifeStory();reloaded.load(life.save());
        h.assertTrue(reloaded.encoreSeen()==15,"Witness memories survive a reload");
        h.succeed();
    }

    @GameTest(template="household",timeoutTicks=120)
    public static void nativeProgressLoadsAndRewardsCreativeOnce(GameTestHelper h) {
        var server = h.getLevel().getServer();
        // Detached players exercise vanilla progression without pretending to negotiate Create networking.
        var first = creativeTestPlayer(h,"NativeProgressA");
        var second = creativeTestPlayer(h,"NativeProgressB");
        record Check(String mod, String step, net.minecraft.world.item.Item reward, int amount) {}
        var blank = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
            net.minecraft.resources.ResourceLocation.parse("wapiticraft_musicians:blank_vinyl"));
        var checks = java.util.List.of(
            new Check("wapiticraft_tools", "first_play", Items.REDSTONE, 4),
            new Check("wapiticraft_settlers", "first_birth", Items.BREAD, 6),
            new Check("wapiticraft_musicians", "first_press", blank, 2));
        h.assertTrue(first.isCreative() && second.isCreative(), "Creative player fixture");
        for (var c : checks) {
            var registry = server.getAdvancements();
            var root = registry.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(c.mod(),"root"));
            var step = registry.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(c.mod(),c.step()));
            h.assertTrue(root != null && step != null, c.mod() + " advancement JSON loaded by Minecraft");
            h.assertTrue(!second.getAdvancements().getOrStartProgress(step).isDone(), "Second player starts locked");
            var before = first.getInventory().countItem(c.reward());
            h.assertTrue(first.getAdvancements().award(step,"done"), "Vanilla accepts the criterion");
            h.assertTrue(first.getInventory().countItem(c.reward()) == before + c.amount(), "Creative gets " + c.amount() + " reward items");
            h.assertTrue(!first.getAdvancements().award(step,"done"), "Already granted");
            h.assertTrue(first.getInventory().countItem(c.reward()) == before + c.amount(), "No duplicate reward");
            h.assertTrue(!second.getAdvancements().getOrStartProgress(step).isDone(), "No cross-player unlock");
        }
        var item=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
            net.minecraft.resources.ResourceLocation.parse("wapiticraft_musicians:antler_beanie"));
        h.assertTrue(item instanceof net.minecraft.world.item.Equipable wearable
            && wearable.getEquipmentSlot()==net.minecraft.world.entity.EquipmentSlot.HEAD,
            "Antler beanie fits the head slot");
        var secret=server.getAdvancements().get(net.minecraft.resources.ResourceLocation.parse("wapiticraft_musicians:secret_encore"));
        h.assertTrue(secret != null && secret.value().display().orElseThrow().isHidden(), "Secret success is hidden natively");
        h.assertTrue(first.getInventory().countItem(item)==0, "No bonnet before unlocking");
        h.assertTrue(first.getAdvancements().award(secret,"done"), "Vanilla can unlock the secret");
        h.assertTrue(first.getInventory().countItem(item)==1 && second.getInventory().countItem(item)==0, "Only the qualifying player gets the bonnet");
        h.assertTrue(!first.getAdvancements().award(secret,"done") && first.getInventory().countItem(item)==1, "Bonnet reward is not duplicated");
        h.succeed();
    }
    private static net.minecraft.server.level.ServerPlayer creativeTestPlayer(GameTestHelper h,String name) {
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),name);
        return new net.minecraft.server.level.ServerPlayer(h.getLevel().getServer(), h.getLevel(), profile,
                net.minecraft.server.level.ClientInformation.createDefault()) {
            @Override public boolean isCreative() { return true; }
        };
    }
    @GameTest(template="household",timeoutTicks=550)
    public static void survivingParentRemarriesAndSingleMovesIntoExistingHome(GameTestHelper h){
        var level=h.getLevel();
        level.setDayTime(1000);
        for(int x=0;x<10;x++)for(int z=0;z<8;z++)h.setBlock(new BlockPos(x,0,z),Blocks.STONE);
        var first=bed(h,2,2);var second=bed(h,3,2);var oldSingle=bed(h,7,5);
        var host=adult(h,"Camille",new BlockPos(2,1,4),false);
        var late=adult(h,"Nora",new BlockPos(3,1,4),false);
        var incoming=adult(h,"Jules",new BlockPos(7,1,6),true);
        var beds=SettlerBeds.get(level);var couples=SettlerCouples.get(level);
        var families=SettlerFamilies.get(level);var book=CivicBook.get(level);
        h.assertTrue(beds.claim(level,oldSingle,incoming.getUUID()),"The single starts in an independent room");
        h.assertTrue(couples.pair(host,late,level,level.getGameTime()),"The original couple forms");
        h.assertTrue(beds.claimPair(level,new SettlerBeds.SlotPair(first,second),host.getUUID(),late.getUUID(),false),"Original double bed");
        var fridge=new BlockPos(1,1,0);
        var lower=Settlers.HOUSE_FRIDGE.get().defaultBlockState().setValue(HomeFurniture.FACING,Direction.SOUTH);
        h.setBlock(fridge,lower);
        Settlers.HOUSE_FRIDGE.get().setPlacedBy(level,h.absolutePos(fridge),lower,null,ItemStack.EMPTY);
        var stock=(HouseholdStock)level.getBlockEntity(h.absolutePos(fridge));
        h.assertTrue(stock!=null,"Fridge fixture");
        for(int i=0;i<HouseholdStock.CAPACITY;i++)stock.deposit(i%2==0?host:late,new ItemStack(Items.BREAD));
        h.runAfterDelay(4,()->{
        host.homeLife().invalidate();late.homeLife().invalidate();
        h.assertTrue(host.homeLife().fridge(level,host)==stock&&late.homeLife().fridge(level,late)==stock,"Both beds resolve to the same loaded fridge");
        h.assertTrue(stock.foodCount()==HouseholdStock.CAPACITY&&stock.contributed(host.getUUID())&&stock.contributed(late.getUUID()),"The parents both filled the fridge");
        host.startSleeping(first);late.startSleeping(second);
        level.setDayTime(13000);
        h.assertTrue(SettlerBedGoal.bedtime(level)&&host.isSleeping()&&late.isSleeping()&&host.age().fertile()&&late.age().fertile(),"It is bedtime and both parents are eligible");
        families.visitHome(host.getUUID().compareTo(late.getUUID())<0?host:late,level);
        var baby=families.childOf(level,host);
        h.assertTrue(baby!=null,"Original couple gives birth in its actual home");
        var cradle=families.nurseryOf(level,host);var originalSurname=baby.profile().familyName();
        host.stopSleeping();
        h.assertTrue(!couples.pair(host,incoming,level,level.getGameTime()),"An existing couple is exclusive");
        level.setDayTime(27000);
        late.hurt(level.damageSources().genericKill(),9999);
        h.assertTrue(!late.isAlive()&&couples.partner(host.getUUID())==null,"Death frees the survivor to meet a new partner");
        h.assertTrue(beds.validClaim(level,host.getUUID()).pos().equals(first),"Widow keeps her half of the double");
        var safeStart=h.absolutePos(new BlockPos(5,1,4));
        incoming.moveTo(safeStart.getX()+.5,safeStart.getY(),safeStart.getZ()+.5,0,0);
        h.assertTrue(beds.ownerAt(level,second)==null,"Vacant half of the existing bed is unclaimed");
        h.assertTrue(!level.getBlockState(second).getValue(SettlerBed.OCCUPIED),"Vacant half of the existing bed is not occupied");
        h.assertTrue(SettlerBedGoal.route(level,incoming,second)!=null,"Fixture has a route from the market side to the original home");
        h.assertTrue(couples.pair(host,incoming,level,level.getGameTime()),"The widow can choose a single");
        h.assertTrue(beds.claimOf(incoming.getUUID()).pos().equals(second)&&beds.ownerAt(level,oldSingle)==null,"Only the single moves out");
        h.assertTrue(cradle.equals(families.nurseryOf(level,incoming))&&families.childOf(level,incoming)==baby,"The stepparent can care for the original child");
        var hunger=new CompoundTag();hunger.putInt("Food",4);baby.hunger().load(hunger);
        incoming.homeLife().invalidate();h.assertTrue(incoming.homeLife().fridge(level,incoming)==stock,"Newcomer shares the family's fridge");
        baby.moveTo(incoming.getX(),incoming.getY(),incoming.getZ(),0,0);
        h.assertTrue(families.shareMeal(level,incoming,6,8)==3,"The new partner feeds the original child");
        baby.moveTo(cradle.getX()+.5,cradle.getY()+.68,cradle.getZ()+.5,0,0);
        h.assertTrue(baby.profile().familyName().equals(originalSurname)&&book.adoption(baby.getUUID())==null,"Care never rewrites parentage or surname");
        book.seen(level,baby,true);
        var reloaded=CivicBook.load(book.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        // Other GameTest families share this world's civic registry. Verify our exact two unions,
        // rather than assuming no other unrelated residents have ever married.
        var hostUnions=reloaded.unions().stream().filter(u->u.pair().a().equals(host.getUUID())||u.pair().b().equals(host.getUUID())).toList();
        var formerPair=CivicBook.UnionKey.of(host.getUUID(),late.getUUID());
        var newPair=CivicBook.UnionKey.of(host.getUUID(),incoming.getUUID());
        h.assertTrue(hostUnions.size()==2&&hostUnions.stream().anyMatch(u->u.pair().equals(formerPair)&&u.start()==0&&u.end()==1)
            &&hostUnions.stream().anyMatch(u->u.pair().equals(newPair)&&u.start()==1&&u.end()<0),"Both dated unions survive the registry save/load");
        var graph=new CivicLineage(reloaded.tree(level,first,true),reloaded::adoption,reloaded.unions());
        var old=graph.roots().stream().filter(id->graph.family(id).spouse()!=null&&CivicBook.UnionKey.of(graph.family(id).first().id(),graph.family(id).spouse().id()).equals(formerPair)&&graph.family(id).end()>=0).findFirst().orElseThrow();
        var next=graph.roots().stream().filter(id->graph.family(id).spouse()!=null&&CivicBook.UnionKey.of(graph.family(id).first().id(),graph.family(id).spouse().id()).equals(newPair)&&graph.family(id).end()<0).findFirst().orElseThrow();
        h.assertTrue(graph.children(old).size()==1&&graph.children(next).isEmpty(),"Only the original union shows the original child");
        var restored=SettlerCouples.load(couples.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        h.assertTrue(incoming.getUUID().equals(restored.partner(host.getUUID())),"New partnership survives a reload");
        h.startSequence().thenWaitUntil(()->h.assertTrue(!incoming.movingOut(),"The newcomer really walks to the widow's house"))
            .thenExecute(()->{
                baby.advanceAge((long)baby.age().cradleDays()*24000L);
                h.assertTrue(!baby.isBaby()&&!families.hasDependent(level,host.getUUID()),"Existing child grows up and frees the child slot");
                var aside=h.absolutePos(new BlockPos(8,1,6));
                baby.moveTo(aside.getX()+.5,aside.getY(),aside.getZ()+.5,0,0);
                level.setDayTime(38000);
                stock.resetContributions();
                if(stock.foodCount()>=HouseholdStock.CAPACITY-1)stock.takeFood();
                if(stock.foodCount()>=HouseholdStock.CAPACITY-1)stock.takeFood();
                while(stock.foodCount()<HouseholdStock.CAPACITY){
                    h.assertTrue(stock.deposit(host,new ItemStack(Items.BREAD)),"Restock as the surviving parent");
                    if(stock.foodCount()<HouseholdStock.CAPACITY)
                        h.assertTrue(stock.deposit(incoming,new ItemStack(Items.BREAD)),"Restock as the new partner");
                }
                h.assertTrue(stock.contributed(incoming.getUUID()),"The new partner contributed to the household funds");
                host.startSleeping(first);incoming.startSleeping(second);
                families.visitHome(host.getUUID().compareTo(incoming.getUUID())<0?host:incoming,level);
                var newborn=families.childOf(level,host);
                h.assertTrue(newborn!=null&&newborn!=baby,"The new couple can start a family after the first child grows up");
                var parents=Set.of(newborn.profile().parentA(),newborn.profile().parentB());
                h.assertTrue(parents.equals(Set.of(host.getUUID(),incoming.getUUID())),"The newborn has the right parents");
                book.seen(level,newborn,true);
                var both=new CivicLineage(book.tree(level,first,true),book::adoption,book.unions());
                h.assertTrue(both.children(old).size()==1&&both.children(next).size()==1,"Each child's registry branch points to the correct union");
                var markerPos=new BlockPos(9,1,0);
                h.setBlock(markerPos,Settlers.SHOP_MARKER.get());
                var shop=(ShopMarker)level.getBlockEntity(h.absolutePos(markerPos));
                ShopDirectory.get(level).register(shop.getBlockPos(),false);
                var entrance=h.absolutePos(new BlockPos(8,1,2));
                h.assertTrue(shop.commit("La Mésange",ShopCategory.MUSIC,entrance,h.absolutePos(new BlockPos(9,1,4)),entrance,2).isBlank(),"Real shop zone");
                host.stopSleeping();
                host.moveTo(entrance.getX()+.5,entrance.getY(),entrance.getZ()+.5,0,0);
                host.shopLife().observeLocation(host,level);
                host.lifeStory().track(0);
                var wardrobePos=new BlockPos(5,1,0);
                var lowerWardrobe=Settlers.WARDROBE.get().defaultBlockState().setValue(HomeFurniture.FACING,Direction.SOUTH);
                h.setBlock(wardrobePos,lowerWardrobe);
                var at=h.absolutePos(wardrobePos);
                Settlers.WARDROBE.get().setPlacedBy(level,at,lowerWardrobe,null,ItemStack.EMPTY);
                var wardrobe=(HouseholdStock)level.getBlockEntity(at);
                host.homeLife().setGoods(new ItemStack(Items.MUSIC_DISC_CAT),false);
                host.homeLife().useWardrobe(level,host,wardrobe);
                h.assertTrue(wardrobe.collected(host.getUUID(),new ItemStack(Items.MUSIC_DISC_CAT)),"Collected through actual wardrobe");
                var artist=UUID.randomUUID();host.musicMemory().rememberArtist(artist,"Maya");
                var show=new ShowBridge.Show(UUID.randomUUID(),level.getDayTime(),false,entrance,host.getUUID(),"STARTED","Samedi au Studio",false);
                host.lifeStory().performance(show,"La Mésange",1);
                host.lifeStory().performance(show,"La Mésange",1); // Re-entry must not add a duplicate ticket to the journal.
                host.lifeStory().mourn(late.getUUID(),late.getName().getString(),1);
                var memory=host.lifeStory().save();
                host.lifeStory().load(memory);
                level.setDayTime(52000);
                host.hurt(level.damageSources().genericKill(),9999);
                h.assertTrue(!host.isAlive(),"Real death generates the portrait");
                var saved=CivicBook.load(book.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
                var portrait=saved.portrait(host.getUUID());
                h.assertTrue(portrait!=null&&portrait.look()==host.lookCode()&&portrait.love().equals("Nora")&&portrait.loveDay()==0,
                    "Actual appearance and first union survived the civic save");
                h.assertTrue(portrait.artists().equals(List.of("Maya")),"Preferred artist persisted");
                h.assertTrue(portrait.events().stream().anyMatch(e->e.kind()==LifeStory.Kind.SHOP&&e.name().equals("La Mésange")&&e.count()==1),
                    "Physical visit persisted");
                h.assertTrue(portrait.events().stream().anyMatch(e->e.kind()==LifeStory.Kind.OBJECT&&e.translation().contains("music_disc_cat")),
                    "Stored collection item persisted");
                h.assertTrue(portrait.events().stream().filter(e->e.kind()==LifeStory.Kind.SHOW&&e.name().equals("Samedi au Studio")).count()==1,
                    "One portrait entry per show");
                for(var kind:List.of(LifeStory.Kind.LOSS,LifeStory.Kind.MOURN))
                    h.assertTrue(portrait.events().stream().anyMatch(e->e.kind()==kind&&e.name().equals("Nora")),"Loss and grave visit are recorded separately");
            }).thenSucceed();
        });
    }

    @GameTest(template="household",timeoutTicks=500)
    public static void musicShopSellsPressedVinylWithItsEditionIntact(GameTestHelper h){
        var pressedId=net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("wapiticraft_musicians","pressed_vinyl");
        var items=net.minecraft.core.registries.BuiltInRegistries.ITEM;
        if(!items.containsKey(pressedId)){
            h.assertTrue(!net.neoforged.fml.ModList.get().isLoaded("wapiticraft_musicians"),"Musicians must register its pressed record");
            h.succeed();return;
        }
        var level=h.getLevel();level.setDayTime(1000);
        for(int x=0;x<10;x++)for(int z=0;z<8;z++)h.setBlock(new BlockPos(x,0,z),Blocks.STONE);
        var marker=new BlockPos(9,1,1);var shelfPos=new BlockPos(8,1,3);
        h.setBlock(marker,Settlers.SHOP_MARKER.get());
        h.setBlock(shelfPos,Settlers.SHOP_DISPLAY.get());
        var shop=(ShopMarker)level.getBlockEntity(h.absolutePos(marker));
        var shelf=(ShopDisplay)level.getBlockEntity(h.absolutePos(shelfPos));
        var entry=h.absolutePos(new BlockPos(6,1,3));
        ShopDirectory.get(level).register(shop.getBlockPos(),false);
        ShopDirectory.get(level).register(shelf.getBlockPos(),true);
        h.assertTrue(shop.commit("La Mésange",ShopCategory.MUSIC,h.absolutePos(new BlockPos(6,1,1)),
            h.absolutePos(new BlockPos(9,1,5)),entry,2).isBlank(),"Record store is marked and open");
        var vinyl=new ItemStack(items.get(pressedId));
        var blank=new ItemStack(items.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("wapiticraft_musicians","blank_vinyl")));
        var ref=new CompoundTag();ref.putUUID("Release",UUID.randomUUID());ref.putInt("Edition",2);
        var data=new CompoundTag();data.put("WapitiVinyl",ref);
        vinyl.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.of(data));
        vinyl.set(net.minecraft.core.component.DataComponents.ITEM_NAME,Component.literal("Le test du disquaire"));
        h.assertTrue(vinyl.has(net.minecraft.core.component.DataComponents.JUKEBOX_PLAYABLE),"Actual Musicians item is jukebox-playable");
        h.assertTrue(!blank.isEmpty()&&!shelf.inventory().insertItem(0,blank,false).isEmpty(),"A blank is not a published record for the music shop");
        h.assertTrue(shelf.inventory().insertItem(0,vinyl.copyWithCount(2),false).isEmpty(),"The shelf accepts actual pressed vinyl");
        var buyer=adult(h,"Fan du disquaire",new BlockPos(5,1,3),false);
        var tastes=new CompoundTag();tastes.putString("Affinity","music");tastes.putString("SecondaryAffinity","books");
        buyer.shopLife().load(tastes,level.registryAccess());
        var wardrobeAt=new BlockPos(4,1,0);
        var lower=Settlers.WARDROBE.get().defaultBlockState().setValue(HomeFurniture.FACING,Direction.SOUTH);
        h.setBlock(wardrobeAt,lower);
        var at=h.absolutePos(wardrobeAt);
        Settlers.WARDROBE.get().setPlacedBy(level,at,lower,null,ItemStack.EMPTY);
        var wardrobe=(HouseholdStock)level.getBlockEntity(at);
        var home=bed(h,2,2);
        h.assertTrue(SettlerBeds.get(level).claim(level,home,buyer.getUUID()),"Buyer has a home for the record");
        h.runAfterDelay(10,()->{
        buyer.homeLife().invalidate();
        h.assertTrue(buyer.homeLife().wardrobe(level,buyer)==wardrobe&&wardrobe!=null,"Buyer can store a collection at home");
        buyer.setNoAi(false);
        h.startSequence().thenWaitUntil(()->h.assertTrue(buyer.shopLife().knownVisits().stream().anyMatch(v ->
             v.shopId().equals(shop.shopId()) && v.outcome()==ResidentShopLife.Outcome.TOOK
                 && ItemStack.isSameItemSameComponents(v.item(),vinyl)),"The resident visits the store and chooses the pressed edition"))
            .thenExecute(()->h.assertTrue(shelf.inventory().getStackInSlot(0).getCount()==1,"One vinyl was withdrawn"))
            .thenWaitUntil(()->h.assertTrue(wardrobe.collected(buyer.getUUID(),vinyl),"The resident stores the intact edition in their collection"))
            .thenSucceed();
        });
    }

    @GameTest(template="household",timeoutTicks=120)
    public static void posterPreservesItsTreeWhenDismantled(GameTestHelper h){
        var level=h.getLevel();
        var face=Direction.NORTH;var start=new BlockPos(8,1,5);var at=h.absolutePos(start);
        for(int i=0;i<16;i++){
            var back=FamilyPosterBlock.cell(start,face,i).south();
            h.setBlock(back,Blocks.STONE);
        }
        var root=new FamilyPosterData.Card("Camille",0,"Nora",1,0,true,false);
        var cards=new ArrayList<FamilyPosterData.Card>();cards.add(root);
        var edges=new ArrayList<FamilyPosterData.Link>();
        for(int i=1;i<=15;i++){
            cards.add(new FamilyPosterData.Card("Enfant "+i,-1,"",-1,1,true,false));
            edges.add(new FamilyPosterData.Link(0,i,0));
        }
        var data=new FamilyPosterData(8,cards,edges,false);
        var tiny=new FamilyPosterData(8,List.of(root),List.of(),false);
        h.assertTrue(data.layout().getFirst().width()<tiny.layout().getFirst().width(),"More descendants shrink the cards");
        h.assertTrue(FamilyPosterData.load(data.save()).equals(data),"The frozen chart round-trips without losing names or branches");
        var item=FamilyPosterBlock.printed(data,false);
        var human=new net.minecraft.server.level.ServerPlayer(level.getServer(),level,
            new com.mojang.authlib.GameProfile(UUID.randomUUID(),"PosterQA"),net.minecraft.server.level.ClientInformation.createDefault());
        var center=net.minecraft.world.phys.Vec3.atCenterOf(at.south()).add(0,0,-.5);
        var hit=new net.minecraft.world.phys.BlockHitResult(center,face,at.south(),false);
        var context=new net.minecraft.world.item.context.BlockPlaceContext(human,net.minecraft.world.InteractionHand.MAIN_HAND,item,hit);
        var block=Settlers.FAMILY_POSTER.get();
        var unavailable=FamilyPosterBlock.cell(start,face,15);
        h.setBlock(unavailable,Blocks.STONE);
        h.assertTrue(block.getStateForPlacement(context)==null,"The controller cannot overwrite a block under any of its 16 cells");
        h.setBlock(unavailable,Blocks.AIR);
        var state=block.getStateForPlacement(context);
        h.assertTrue(state!=null,"A four by four wall accepts the poster");
        level.setBlock(at,state,3);block.setPlacedBy(level,at,state,human,item);
        for(int i=0;i<16;i++){
            var piece=FamilyPosterBlock.cell(at,face,i);var actual=level.getBlockState(piece);
            h.assertTrue(actual.is(block)&&actual.getValue(FamilyPosterBlock.PART)==i&&FamilyPosterBlock.anchor(piece,actual).equals(at),"Every panel belongs to the same controller: "+i);
        }
        h.assertTrue(((FamilyPosterBlock.Data)level.getBlockEntity(at)).poster().equals(data),"Placement copies the original chart");
        var edge=FamilyPosterBlock.cell(at,face,15);
        var part=level.getBlockState(edge);
        h.assertTrue(FamilyPosterBlock.at(level,edge,part).equals(data),"Any cell opens the same chart");
        block.playerWillDestroy(level,edge,part,human);
        level.removeBlock(edge,false);
        for(int i=0;i<16;i++)h.assertTrue(!level.getBlockState(FamilyPosterBlock.cell(at,face,i)).is(block),"No orphan pieces remain");
        var drops=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(edge).inflate(2));
        h.assertTrue(drops.size()==1&&FamilyPosterBlock.readItem(drops.getFirst().getItem()).equals(data),"Dismantling yields exactly one reusable, intact poster");
        var photoAt=h.absolutePos(new BlockPos(2,1,5));
        level.setBlock(photoAt.south(),Blocks.STONE.defaultBlockState(),3);
        var photo=Settlers.SETTLER_PHOTO.get();var photoItem=FamilyPosterBlock.printed(tiny,true);
        var photoState=photo.defaultBlockState().setValue(FamilyPosterBlock.FACING,face);
        level.setBlock(photoAt,photoState,3);photo.setPlacedBy(level,photoAt,photoState,human,photoItem);
        h.assertTrue(FamilyPosterBlock.at(level,photoAt,photoState).equals(tiny)&&level.getBlockState(photoAt.above()).isAir(),
            "A small picture is a single wall block and preserves its real portrait code");
        h.succeed();
    }

    @GameTest(template="household",timeoutTicks=850)
    public static void buysABlankFrameAndHangsFamilyPhoto(GameTestHelper h){
        h.runAfterDelay(130,()->{
            var level=h.getLevel();
            for(int x=0;x<10;x++)for(int z=0;z<8;z++)h.setBlock(new BlockPos(x,0,z),Blocks.STONE);
            var home=bed(h,2,2);
            var host=adult(h,"Éloi",new BlockPos(7,1,2),false);
            var other=adult(h,"Camille Test",new BlockPos(5,1,2),false);
            var child=adult(h,"Charlie Test",new BlockPos(2,1,4),false);
            child.inheritFrom(host,ResidentProfile.ParentRole.OTHER,other,ResidentProfile.ParentRole.OTHER,null);
            child.startChildhood(new SettlerChildhood(net.minecraft.core.GlobalPos.of(level.dimension(),h.absolutePos(new BlockPos(2,1,4)))));
            var grown=adult(h,"Zoé Test",new BlockPos(1,1,4),false);
            grown.inheritFrom(host,ResidentProfile.ParentRole.OTHER,other,ResidentProfile.ParentRole.OTHER,null);
            var book=CivicBook.get(level);book.seen(level,host,false);book.seen(level,child,true);book.seen(level,grown,false);
            h.assertTrue(SettlerBeds.get(level).claim(level,home,host.getUUID()),"Resident has a single house");
            var a=new BlockPos(2,2,6);var b=new BlockPos(3,2,6);
            h.setBlock(a,Blocks.STONE);h.setBlock(b,Blocks.STONE);
            var brush=Settlers.PORTRAIT_BRUSH.get();
            var stack=new ItemStack(brush);
            var painter=new net.minecraft.server.level.ServerPlayer(level.getServer(),level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(),"BrushQA"),net.minecraft.server.level.ClientInformation.createDefault()){
                    @Override public void displayClientMessage(Component text,boolean actionBar){}
                };
            painter.getInventory().setItem(0,stack);
            painter.getAbilities().mayBuild=true;
            for(var pos:List.of(h.absolutePos(a),h.absolutePos(b))){
                var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),Direction.NORTH,pos,false);
                brush.useOn(new net.minecraft.world.item.context.UseOnContext(painter,net.minecraft.world.InteractionHand.MAIN_HAND,hit));
            }
            var wall=FamilyPortraitWalls.get(level);
            var target=wall.target(level,host);
            h.assertTrue(target!=null&&target.relative().equals(child.getUUID()),"The marked wall belongs to the household and chooses its child");
            var marker=new BlockPos(9,1,3);var shelfAt=new BlockPos(8,1,2);
            h.setBlock(marker,Settlers.SHOP_MARKER.get());h.setBlock(shelfAt,Settlers.SHOP_DISPLAY.get());
            var shop=(ShopMarker)level.getBlockEntity(h.absolutePos(marker));
            var shelf=(ShopDisplay)level.getBlockEntity(h.absolutePos(shelfAt));
            ShopDirectory.get(level).register(shop.getBlockPos(),false);ShopDirectory.get(level).register(shelf.getBlockPos(),true);
            var entrance=h.absolutePos(new BlockPos(7,1,2));
            h.assertTrue(shop.commit("La Corderie",ShopCategory.DECOR,h.absolutePos(new BlockPos(6,1,1)),
                h.absolutePos(new BlockPos(9,1,4)),entrance,2).isBlank(),"Decor shop is recognized");
            var frame=new ItemStack(Settlers.EMPTY_FRAME.get(),2);
            h.assertTrue(shelf.inventory().insertItem(0,frame,false).isEmpty(),"Decor shelf accepts the blank frames");
            level.setDayTime(3000);
            host.setNoAi(false);
            h.startSequence()
                .thenWaitUntil(()->h.assertTrue(shelf.inventory().getStackInSlot(0).getCount()<=1,
                    "The resident walks to the shelf and buys a blank frame"))
                .thenWaitUntil(()->h.assertTrue(level.getBlockEntity(target.cell()) instanceof FamilyPosterBlock.Data tile
                    &&child.getUUID().equals(tile.subject()),"The resident returns to hang the first photo of the child"))
                .thenExecute(()->{
                    var tile=(FamilyPosterBlock.Data)level.getBlockEntity(target.cell());
                    h.assertTrue(tile.poster().cards().getFirst().face()==child.lookCode(),"The child's actual skin is captured");
                })
                .thenWaitUntil(()->h.assertTrue(level.getBlockEntity(target.cell().relative(Direction.WEST)) instanceof FamilyPosterBlock.Data tile
                    &&grown.getUUID().equals(tile.subject()),"The resident buys a second frame and hangs a portrait of the adult child"))
                .thenExecute(()->h.assertTrue(shelf.inventory().getStackInSlot(0).isEmpty()&&!host.homeLife().hasPortraitFrame()
                    &&wall.target(level,host)==null,"Exactly two frames spent, no duplicate family pictures"))
                .thenExecute(()->{
                    var block=Settlers.SETTLER_PHOTO.get();
                    var pos=target.cell();
                    var state=level.getBlockState(pos);
                    var original=((FamilyPosterBlock.Data)level.getBlockEntity(pos)).poster();
                    var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos.south()),
                        Direction.NORTH,pos.south(),false);
                    h.assertTrue(block.getCloneItemStack(state,hit,level,pos,painter).is(Settlers.EMPTY_FRAME.get()),
                        "Creative Pick Block returns a blank frame, never a portrait");
                    for(boolean creative:new boolean[]{false,true}){
                        var human=new net.minecraft.server.level.ServerPlayer(level.getServer(),level,
                            new com.mojang.authlib.GameProfile(UUID.randomUUID(),"FrameQA"),net.minecraft.server.level.ClientInformation.createDefault()){
                                @Override public boolean isCreative(){return creative;}
                            };
                        block.playerWillDestroy(level,pos,state,human);
                        level.removeBlock(pos,false);
                        var drops=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                            new net.minecraft.world.phys.AABB(pos).inflate(.9),e->e.getItem().is(Settlers.SETTLER_PHOTO_ITEM.get()));
                        h.assertTrue(drops.size()==1,"Removing a portrait yields exactly one keepsake, creative="+creative);
                        var keepsake=drops.getFirst().getItem().copy();
                        drops.getFirst().discard();
                        var custom=keepsake.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag();
                        h.assertTrue(custom.getUUID("Subject").equals(child.getUUID())&&FamilyPosterBlock.readItem(keepsake).equals(original),
                            "Keepsake retains the child's picture and identity");
                        var ctx=new net.minecraft.world.item.context.BlockPlaceContext(human,net.minecraft.world.InteractionHand.MAIN_HAND,keepsake,hit);
                        h.assertTrue(block.getStateForPlacement(ctx)!=null,"The same keepsake can be rehung");
                        var blank=new net.minecraft.world.item.context.BlockPlaceContext(human,net.minecraft.world.InteractionHand.MAIN_HAND,
                            new ItemStack(Settlers.SETTLER_PHOTO_ITEM.get()),hit);
                        h.assertTrue(block.getStateForPlacement(blank)==null,"A portrait item without a photograph cannot be placed");
                        human.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,keepsake);
                        level.setBlock(pos,state,3);block.setPlacedBy(level,pos,state,human,keepsake);
                        if(creative)h.assertTrue(human.getMainHandItem().isEmpty(),"Creative placement moves the keepsake instead of duplicating it");
                    }
                })
                .thenSucceed();
        });
    }

    @GameTest(template="household",batch="yule_frames",timeoutTicks=100)
    public static void wideYulePhotoSurvivesDetachingFromEitherHalf(GameTestHelper h){
        var l=h.getLevel();var a=h.absolutePos(new BlockPos(4,2,4));var f=Direction.NORTH;var b=FamilyPosterBlock.cell(a,f,1);
        l.setBlockAndUpdate(a.south(),Blocks.STONE.defaultBlockState());l.setBlockAndUpdate(b.south(),Blocks.STONE.defaultBlockState());
        var art=new FamilyPosterData(4,List.of(new FamilyPosterData.Card("Parent",3904550,"",-1,0,true,false),
            new FamilyPosterData.Card("Enfant",2397222,"",-1,0,true,false)),List.of(),false,2);
        var frame=Settlers.YULE_PHOTO.get();var state=frame.defaultBlockState().setValue(FamilyPosterBlock.FACING,f);
        var item=FamilyPosterBlock.printed(art,true);
        h.assertTrue(item.is(Settlers.YULE_PHOTO_ITEM.get())&&FamilyPosterBlock.readItem(item).equals(art),
            "The group uses the wide collectible and preserves the age and both skin snapshots");
        var person=new net.minecraft.server.level.ServerPlayer(l.getServer(),l,
            new com.mojang.authlib.GameProfile(UUID.randomUUID(),"WideFrameQA"),net.minecraft.server.level.ClientInformation.createDefault());
        for(int side=0;side<2;side++){
            l.setBlockAndUpdate(a,state);frame.setPlacedBy(l,a,state,person,item);
            h.assertTrue(l.getBlockState(b).is(frame)&&l.getBlockState(b).getValue(FamilyPosterBlock.PART)==1
                &&FamilyPosterBlock.at(l,b,l.getBlockState(b)).equals(art),"The right half refers to its controller");
            var hit=side==0?a:b;
            frame.playerWillDestroy(l,hit,l.getBlockState(hit),person);l.removeBlock(hit,false);
            h.assertTrue(l.getBlockState(a).isAir()&&l.getBlockState(b).isAir(),"Breaking either half takes down the whole frame");
            var drops=l.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(a).inflate(2),e->e.getItem().is(Settlers.YULE_PHOTO_ITEM.get()));
            h.assertTrue(drops.size()==1&&FamilyPosterBlock.readItem(drops.getFirst().getItem()).equals(art),"Exactly one intact keepsake drops");
            drops.getFirst().discard();
        }
        h.succeed();
    }
    @GameTest(template="household",batch="yule_home_table",timeoutTicks=100)
    public static void longHomeTableHasSixReachablePlaces(GameTestHelper h){
        var level=h.getLevel();
        var room=new HashSet<BlockPos>();
        for(int x=1;x<=7;x++)for(int z=1;z<=6;z++){
            var floor=new BlockPos(x,0,z);h.setBlock(floor,Blocks.STONE);
            room.add(h.absolutePos(floor.above()));
        }
        for(int x=2;x<=4;x++){
            var middle=new BlockPos(x,1,3);
            h.setBlock(middle,Blocks.SPRUCE_FENCE);
            h.setBlock(middle.above(),Settlers.DINING_TOP.get());
            h.setBlock(middle.north(),Settlers.RESTAURANT_SEAT.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,Direction.SOUTH));
            h.setBlock(middle.south(),Settlers.RESTAURANT_SEAT.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,Direction.NORTH));
        }
        h.succeedWhen(()->{
            var seats=YuleParties.homeSeats(level,room,h.absolutePos(new BlockPos(3,1,1)));
            h.assertTrue(seats.size()==6&&seats.stream().map(YuleParties.HomeSeat::approach).distinct().count()==6,
                "Six oriented places have six separate approaches, including the two middle chairs");
        });
    }
    private static void elderCareAge(Resident r,boolean elder){
        var saved=r.saveWithoutId(new CompoundTag());
        var profile=ResidentProfileTags.save(r.profile());
        profile.putIntArray("AgingGenes",new int[]{3,3,3,3});saved.put("ResidentProfile",profile);
        var age=new CompoundTag();age.putInt("CradleDays",3);age.putInt("LifespanDays",27);
        age.putLong("Ticks",(elder?18L:4L)*24000);saved.put("SettlerAge",age);r.load(saved);
    }
    private static HouseholdStock elderCareFridge(GameTestHelper h,Resident parent){
        var l=h.getLevel();var home=bed(h,2,2);
        h.assertTrue(SettlerBeds.get(l).claim(l,home,parent.getUUID()),"An elder owns their own bed");
        var pos=new BlockPos(1,1,0);
        var state=Settlers.HOUSE_FRIDGE.get().defaultBlockState().setValue(HomeFurniture.FACING,Direction.SOUTH);
        h.setBlock(pos,state);Settlers.HOUSE_FRIDGE.get().setPlacedBy(l,h.absolutePos(pos),state,null,ItemStack.EMPTY);
        return (HouseholdStock)l.getBlockEntity(h.absolutePos(pos));
    }
    private static void careParent(Resident helper,Resident parent){
        var n=helper.saveWithoutId(new CompoundTag());var p=ResidentProfileTags.save(helper.profile());
        p.putUUID("ParentA",parent.getUUID());p.remove("ParentB");n.put("ResidentProfile",p);helper.load(n);
    }
    @GameTest(template="household",batch="elder_care_grocery",timeoutTicks=1000)
    public static void elderCareActuallyShopsAndDelivers(GameTestHelper h){
        var l=h.getLevel();l.setDayTime(1000);
        for(int x=0;x<10;x++)for(int z=0;z<8;z++)for(int y=0;y<3;y++)
            h.setBlock(new BlockPos(x,y,z),y==0?Blocks.STONE:Blocks.AIR);
        var elder=adult(h,"Elder grocery parent",new BlockPos(1,1,1),false);
        elderCareAge(elder,true);
        var fridge=elderCareFridge(h,elder);
        var helper=adult(h,"Elder grocery adult child",new BlockPos(5,1,3),false);careParent(helper,elder);
        var stranger=adult(h,"Unrelated resident",new BlockPos(1,1,1),false);
        stranger.homeLife().addFood(new ItemStack(Items.BREAD));
        h.assertTrue(stranger.homeLife().deliverCare(l,stranger,elder,fridge,h.absolutePos(new BlockPos(1,1,1)))==0
            &&stranger.homeLife().foodCarried()==1&&fridge.foodCount()==0,"No outsider may deliver through the family care transaction");
        stranger.discard();
        var marker=new BlockPos(9,1,1);var shelfAt=new BlockPos(8,1,3);
        h.setBlock(marker,Settlers.SHOP_MARKER.get());h.setBlock(shelfAt,Settlers.SHOP_DISPLAY.get());
        var shop=(ShopMarker)l.getBlockEntity(h.absolutePos(marker));
        var shelf=(ShopDisplay)l.getBlockEntity(h.absolutePos(shelfAt));
        ShopDirectory.get(l).register(shop.getBlockPos(),false);ShopDirectory.get(l).register(shelf.getBlockPos(),true);
        h.assertTrue(shop.commit("Care grocery",ShopCategory.GROCER,h.absolutePos(new BlockPos(6,1,1)),h.absolutePos(new BlockPos(9,1,5)),h.absolutePos(new BlockPos(6,1,3)),2).isBlank(),"Grocery is configured");
        h.assertTrue(shelf.inventory().insertItem(0,new ItemStack(Items.BREAD,8),false).isEmpty(),"Eight actual items in store");
        h.runAfterDelay(8,()->{
            elder.homeLife().invalidate();h.assertTrue(elder.homeLife().fridge(l,elder)==fridge&&fridge.accepts(l,elder),"Elder's real household fridge");
            h.assertTrue(!elder.homeCareActive(l),"Empty fridge never makes elder dependent");
            helper.setNoAi(false);
            int[] last={-1,-1,-1};
            h.succeedWhen(()->{
                int[] current={shelf.portions(ResidentMeals::edible),fridge.foodCount(),helper.homeLife().foodCarried()};
                if(!java.util.Arrays.equals(last,current)){
                    System.arraycopy(current,0,last,0,3);
                    com.mojang.logging.LogUtils.getLogger().info("CARE_QA inventory {} helper {} goals {} elder {} goals {} nearby {}",
                        java.util.Arrays.toString(current),helper.blockPosition(),helper.activeGoalsForDiagnostics(),elder.blockPosition(),elder.activeGoalsForDiagnostics(),
                        l.getEntitiesOfClass(Resident.class,helper.getBoundingBox().inflate(30),r->r.isAlive()).stream()
                            .map(r->r.getName().getString()+":"+r.blockPosition()+":"+r.activeGoalsForDiagnostics()).toList());
                }
                h.assertTrue(fridge.foodCount()>=4,"Adult child physically brings four groceries; helper goals="+helper.activeGoalsForDiagnostics()+" position="+helper.blockPosition()+" basket="+helper.homeLife().foodCarried()+" shelf="+shelf.portions(ResidentMeals::edible));
                h.assertTrue(shelf.portions(ResidentMeals::edible)+fridge.foodCount()+helper.homeLife().foodCarried()==8,"No creation or loss of food: shelf="+shelf.portions(ResidentMeals::edible)+" fridge="+fridge.foodCount()+" basket="+helper.homeLife().foodCarried()+" parent hunger="+elder.hunger().points()+" helper hunger="+helper.hunger().points());
                h.assertTrue(elder.homeCareActive(l),"Severely impaired elder can prefer home after real delivery");
                var restored=Settlers.RESIDENT.get().create(l);restored.load(elder.saveWithoutId(new CompoundTag()));
                restored.setUUID(elder.getUUID());
                h.assertTrue(restored.homeCareActive(l),"A recent actual delivery survives reload while real stock exists");

                while(!fridge.takeFood().isEmpty()){}
                h.assertTrue(!elder.homeCareActive(l)&&!restored.homeCareActive(l),"Empty fridge restores autonomous behavior, including after reload");
                elder.discard();helper.discard();
            });
        });
    }
    @GameTest(template="household",batch="elder_care_escort",timeoutTicks=1000)
    public static void adultChildEscortsElderHome(GameTestHelper h){
        var l=h.getLevel();l.setDayTime(1000);
        for(int x=0;x<10;x++)for(int z=0;z<8;z++)for(int y=0;y<3;y++)h.setBlock(new BlockPos(x,y,z),y==0?Blocks.STONE:Blocks.AIR);
        var elder=adult(h,"Elder outside home",new BlockPos(7,1,6),false);elderCareAge(elder,true);
        var fridge=elderCareFridge(h,elder);
        var helper=adult(h,"Escorting child",new BlockPos(6,1,6),false);careParent(helper,elder);
        for(int i=0;i<4;i++)helper.homeLife().addFood(new ItemStack(Items.BREAD));
        h.runAfterDelay(8,()->{
            elder.homeLife().invalidate();helper.setNoAi(false);elder.setNoAi(false);
            h.succeedWhen(()->{
                h.assertTrue(elder.blockPosition().closerThan(fridge.getBlockPos(),3.0)&&fridge.foodCount()>0,
                    "Both residents walk home and child delivers food; parent="+elder.blockPosition()+" goals="+elder.activeGoalsForDiagnostics()+" helper="+helper.blockPosition()+" goals="+helper.activeGoalsForDiagnostics());
                h.assertTrue(fridge.foodCount()+helper.homeLife().foodCarried()<=4,"Only actual carried food reached the home");
                elder.discard();helper.discard();
            });
        });
    }
    @GameTest(template="household",batch="elder_care_teen",timeoutTicks=1000)
    public static void teenChildCanHelpOwnElderParent(GameTestHelper h){
        var l=h.getLevel();l.setDayTime(1000);
        for(int x=0;x<10;x++)for(int z=0;z<8;z++)for(int y=0;y<3;y++)h.setBlock(new BlockPos(x,y,z),y==0?Blocks.STONE:Blocks.AIR);
        var elder=adult(h,"Teen care parent",new BlockPos(1,1,1),false);elderCareAge(elder,true);
        var fridge=elderCareFridge(h,elder);
        var helper=adult(h,"Teen helper",new BlockPos(4,1,3),false);careParent(helper,elder);
        var crib=h.absolutePos(new BlockPos(4,1,4));
        helper.startChildhood(new SettlerChildhood(net.minecraft.core.GlobalPos.of(l.dimension(),crib)));
        h.assertTrue(!ElderCareGoal.eligibleStage(helper),"Small child is not a caregiver");
        helper.advanceAge(helper.age().teenStartTicks());
        h.assertTrue(ElderCareGoal.eligibleStage(helper)&&helper.isBaby(),"Adolescent is eligible but remains dependent");
        for(int i=0;i<4;i++)helper.homeLife().addFood(new ItemStack(Items.BREAD));
        h.runAfterDelay(8,()->{
            elder.homeLife().invalidate();helper.setNoAi(false);
            h.succeedWhen(()->{
                h.assertTrue(fridge.foodCount()==4&&helper.homeLife().foodCarried()==0,"Teen walks to parent's fridge and transfers four real food items; position="+helper.blockPosition()+" goals="+helper.activeGoalsForDiagnostics());
                elder.discard();helper.discard();
            });
        });
    }

    @GameTest(template="household",batch="elder_mobility",timeoutTicks=100)
    public static void elderMobilityAllDegreesAreActualAndPersisted(GameTestHelper h) {
        var l=h.getLevel();
        var attribute=net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED;
        for(int severity=0;severity<4;severity++){
            var r=Settlers.RESIDENT.get().create(l);
            var tag=r.saveWithoutId(new CompoundTag());
            var profile=ResidentProfileTags.save(r.profile());
            profile.putIntArray("AgingGenes",new int[]{3,severity,0,0});
            tag.put("ResidentProfile",profile);
            var time=new CompoundTag();time.putInt("CradleDays",3);time.putInt("LifespanDays",27);time.putLong("Ticks",4L*24000);
            tag.put("SettlerAge",time);r.load(tag);
            h.assertTrue(r.lifeStage()==fr.wapiticraft.settlers.domain.ResidentAge.Stage.ADULT
                &&Math.abs(r.getAttributeValue(attribute)-.25)<.00001,"Alleles remain dormant in adulthood");
            r.advanceAge(18L*24000-r.age().ticks());
            double expected=.25*Resident.mobilityScale(severity);
            h.assertTrue(r.bentBackSeverity()==severity&&Math.abs(r.getAttributeValue(attribute)-expected)<.00001,"Inherited severity "+severity+" changes actual movement");
            var restored=Settlers.RESIDENT.get().create(l);restored.load(r.saveWithoutId(new CompoundTag()));
            h.assertTrue(Math.abs(restored.getAttributeValue(attribute)-expected)<.00001,"Mobility persists without duplicate modifier: "+severity);
        }
        h.succeed();
    }

    @GameTest(template="household",batch="age_transition",timeoutTicks=100)
    public static void familyChildTeenAdultElderTransitionsPreserveOwnershipAndGenes(GameTestHelper h) {
        var level=h.getLevel();var server=level.getServer();
        for(int x=0;x<10;x++)for(int z=0;z<8;z++)h.setBlock(new BlockPos(x,0,z),Blocks.STONE);
        var a=bed(h,2,2);var b=bed(h,3,2);
        var host=adult(h,"LifeStage host",new BlockPos(2,1,4),false);
        var mate=adult(h,"LifeStage mate",new BlockPos(3,1,4),false);
        h.assertTrue(SettlerCouples.get(level).pair(host,mate,level,level.getGameTime()),"Real test couple");
        h.assertTrue(SettlerBeds.get(level).claimPair(level,new SettlerBeds.SlotPair(a,b),host.getUUID(),mate.getUUID(),false),"Parents claim double bed");
        var fridgeAt=new BlockPos(1,1,0);
        var fridge=Settlers.HOUSE_FRIDGE.get().defaultBlockState().setValue(HomeFurniture.FACING,Direction.SOUTH);
        h.setBlock(fridgeAt,fridge);Settlers.HOUSE_FRIDGE.get().setPlacedBy(level,h.absolutePos(fridgeAt),fridge,null,ItemStack.EMPTY);
        var reserve=(HouseholdStock)level.getBlockEntity(h.absolutePos(fridgeAt));
        for(int i=0;i<HouseholdStock.CAPACITY;i++)reserve.deposit(i%2==0?host:mate,new ItemStack(Items.BREAD));
        var pair=SettlerBeds.get(level).reservationPair(level,a);
        h.assertTrue(pair!=null,"Recognize real physical double bed for reservation");
        CradleReservations.Spot chosen=null;
        search:for(int x=0;x<10;x++)for(int z=0;z<8;z++)for(Direction direction:Direction.Plane.HORIZONTAL){
            var spot=new CradleReservations.Spot(h.absolutePos(new BlockPos(x,1,z)),direction);
            if(SettlerFamilies.validReservation(level,a,b,spot)){chosen=spot;break search;}
        }
        h.assertTrue(chosen!=null,"Room has a safe invisible two-block nursery reservation");
        var reserved=chosen;var reservations=CradleReservations.get(level);
        h.assertTrue(reservations.reserve(level,pair,reserved)&&level.isEmptyBlock(reserved.pos())&&level.isEmptyBlock(reserved.foot()),"Reservation changes no blocks before birth");
        var persisted=CradleReservations.load(reservations.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        h.assertTrue(reserved.equals(persisted.forPair(level,b,a)),"Reservation survives save/load and canonical pair order");
        level.setBlockAndUpdate(reserved.foot(),Blocks.STONE.defaultBlockState());
        h.assertTrue(!SettlerFamilies.validReservation(level,a,b,reserved)&&!reservations.reserve(level,pair,reserved)&&reserved.equals(reservations.forPair(level,a,b)),"Blocked extension refuses reservation change without erasing existing preference");
        h.assertTrue(level.getBlockState(reserved.foot()).is(Blocks.STONE),"No destruction of player's obstruction");
        level.setBlockAndUpdate(reserved.foot(),Blocks.AIR.defaultBlockState());

        h.runAfterDelay(4,()->{
            level.setDayTime(13000);host.homeLife().invalidate();mate.homeLife().invalidate();
            host.startSleeping(a);mate.startSleeping(b);
            var families=SettlerFamilies.get(level);
            h.assertTrue(SettlerFamilies.validReservation(level,a,b,reserved),"Reserved nursery still clear at birth time");
            families.visitHome(host.getUUID().compareTo(mate.getUUID())<0?host:mate,level);
            var child=families.childOf(level,host);
            h.assertTrue(child!=null,"Actual birth generated child and cradle");
            var crib=child.childhood().home().pos();
            h.assertTrue(crib.equals(reserved.pos())&&level.getBlockState(crib).getValue(SettlerCradle.FACING)==reserved.facing(),"Real birth respects invisible reserved position and orientation");
            var genes=child.profile().genes();var look=child.profile().look();var personality=child.profile().personality();
            var owned=child.getUUID();var stage=fr.wapiticraft.settlers.domain.ResidentAge.Stage.CHILD;
            h.assertTrue(child.lifeStage()==stage&&child.isBaby()&&child.getAgeScale()==.5f,"Child stage and hitbox scale");
            h.assertTrue(!child.hasBentBack()&&!child.hasOrientationDifficulty(),"Inherited health predisposition dormant in child");
            var legacy=ResidentProfileTags.save(child.profile());legacy.remove("AgingGenes");
            var migrated=ResidentProfileTags.read(legacy,child.getUUID());
            h.assertTrue(migrated.look().equals(look)&&migrated.personality().equals(personality)&&migrated.equals(ResidentProfileTags.read(legacy,child.getUUID())),"Stable legacy migration preserves personality and presentation");
            h.assertTrue(SettlerCradle.belongs(level,crib,owned)&&!level.getBlockState(crib).getValue(SettlerCradle.TEEN_BED),"Normal owned cradle");
            var initialFacing=level.getBlockState(crib).getValue(SettlerCradle.FACING);
            var initialFoot=crib.relative(initialFacing.getOpposite());
            var alternateFoot=crib.relative(initialFacing.getClockWise().getOpposite());
            var initialState=level.getBlockState(initialFoot);var alternateState=level.getBlockState(alternateFoot);
            var alternateSupport=level.getBlockState(alternateFoot.below());
            level.setBlockAndUpdate(initialFoot,Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(alternateFoot.below(),Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(alternateFoot,Blocks.AIR.defaultBlockState());
            child.advanceAge(child.age().teenStartTicks()-child.age().ticks());
            h.assertTrue(level.getBlockState(crib).getValue(SettlerCradle.FACING)==initialFacing.getClockWise()
                &&level.getBlockState(crib).getValue(SettlerCradle.LONG_TEEN_BED)&&level.getBlockState(initialFoot).is(Blocks.STONE),"Choose clear alternative orientation during transformation without destroying an obstruction");
            level.setBlockAndUpdate(initialFoot,initialState);level.setBlockAndUpdate(alternateFoot,alternateState);level.setBlockAndUpdate(alternateFoot.below(),alternateSupport);
            h.assertTrue(child.lifeStage()==fr.wapiticraft.settlers.domain.ResidentAge.Stage.TEEN&&child.isBaby()&&!child.age().fertile()
                &&child.getAgeScale()==.75f,"Adolescent is intermediate size, dependent, infertile");
            h.assertTrue(SettlerCradle.belongs(level,crib,owned)&&level.getBlockState(crib).getValue(SettlerCradle.TEEN_BED),"Same owned block becomes adolescent bed");
            var foot=crib.relative(level.getBlockState(crib).getValue(SettlerCradle.FACING).getOpposite());
            var previousFoot=level.getBlockState(foot);var previousSupport=level.getBlockState(foot.below());
            level.setBlockAndUpdate(foot.below(),Blocks.STONE.defaultBlockState());level.setBlockAndUpdate(foot,Blocks.AIR.defaultBlockState());
            SettlerCradle.setTeenBed(level,crib,owned,true);
            h.assertTrue(level.getBlockState(crib).getValue(SettlerCradle.LONG_TEEN_BED),"Extend foot visually if the adjacent space is clear and supported");
            level.setBlockAndUpdate(foot,Blocks.STONE.defaultBlockState());SettlerCradle.setTeenBed(level,crib,owned,true);
            h.assertTrue(!level.getBlockState(crib).getValue(SettlerCradle.LONG_TEEN_BED)&&level.getBlockState(foot).is(Blocks.STONE),"Obstruction shrinks visual bed without replacing a block");
            level.setBlockAndUpdate(foot,previousFoot);level.setBlockAndUpdate(foot.below(),previousSupport);SettlerCradle.setTeenBed(level,crib,owned,true);

            h.assertTrue(child.getSleepingPos().filter(crib::equals).isPresent()&&level.getBlockState(crib).getValue(SettlerCradle.OCCUPIED),"The sleeping teen's owned bed remains occupied");
            h.assertTrue(families.hasDependent(level,host.getUUID())&&child.profile().look().equals(look),"Still dependent; original appearance preserved");
            var saved=child.saveWithoutId(new CompoundTag());var restored=Settlers.RESIDENT.get().create(level);
            restored.load(saved);
            h.assertTrue(restored.lifeStage()==fr.wapiticraft.settlers.domain.ResidentAge.Stage.TEEN&&restored.profile().genes().equals(genes)
                &&restored.childhood().home().pos().equals(crib),"Teen stage derives from persisted age and owned home");
            child.advanceAge((long)child.age().cradleDays()*24000L-child.age().ticks());
            h.assertTrue(child.lifeStage()==fr.wapiticraft.settlers.domain.ResidentAge.Stage.ADULT&&!child.isBaby()&&child.movingOut()
                &&child.getAgeScale()==1f&&child.age().fertile(),"Adult starts moving out at original age");
            h.assertTrue(level.getBlockState(crib).isAir()&&!families.hasDependent(level,host.getUUID()),"Only temporary bed removed; family can renew");
            h.assertTrue(reserved.equals(reservations.forPair(level,a,b)),"Reservation remains for next child after temporary bed is removed");
            reservations.clear(level,pair);
            h.assertTrue(reservations.forPair(level,a,b)==null,"Explicit clear releases the invisible reservation");
            h.assertTrue(SettlerBed.hasLoadedPair(level,a)&&SettlerBed.hasLoadedPair(level,b),"Parents' double bed preserved");
            child.advanceAge((long)child.age().fertilityEndDays()*24000L-child.age().ticks());
            h.assertTrue(child.lifeStage()==fr.wapiticraft.settlers.domain.ResidentAge.Stage.ELDER&&!child.age().fertile()
                &&child.isAlive()&&child.getAgeScale()==.9f,"Elder alive but infertile");
            h.assertTrue(ResidentProfile.Look.unpack(child.lookCode()).hair()==12&&child.profile().look().equals(look)
                &&child.profile().genes().equals(genes)&&child.profile().personality().equals(personality),"White hair only changes rendering, not inherited traits");
            int expression=genes.aging().expression(fr.wapiticraft.settlers.domain.ResidentAge.Stage.ELDER);
            h.assertTrue(child.hasBentBack()==((expression&1)!=0)&&child.hasOrientationDifficulty()==((expression&2)!=0),"Elder phenotype follows inherited alleles exactly");
            h.assertTrue(child.bentBackSeverity()==genes.aging().postureSeverity(fr.wapiticraft.settlers.domain.ResidentAge.Stage.ELDER),"Visible severity matches inherited gene dosage");
            h.assertTrue(Resident.mobilityScale(0)==1.0&&Resident.mobilityScale(1)<1.0
                &&Resident.mobilityScale(2)<Resident.mobilityScale(1)&&Resident.mobilityScale(3)<Resident.mobilityScale(2),"Inherited mobility severity is progressively slower");
            double speed=child.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            h.assertTrue(Math.abs(speed-.25*Resident.mobilityScale(child.bentBackSeverity()))<.00001,"Elder movement attribute actually slows with gene expression");
            h.assertTrue(SettlerTravel.timeBudget(child,null,150,.8)==(long)Math.ceil(150/child.mobilityScale()),"Route deadline accounts for actual speed");

            var elderRestored=Settlers.RESIDENT.get().create(level);elderRestored.load(child.saveWithoutId(new CompoundTag()));
            h.assertTrue(Math.abs(elderRestored.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)-speed)<.00001,"Transient mobility modifier re-derived on load");
            h.assertTrue(elderRestored.profile().genes().equals(genes)&&elderRestored.hasBentBack()==child.hasBentBack()&&elderRestored.hasOrientationDifficulty()==child.hasOrientationDifficulty()&&elderRestored.bentBackSeverity()==child.bentBackSeverity(),"Elder genes and phenotype survive save/load without reroll");
            host.stopSleeping();mate.stopSleeping();
            h.succeed();
        });
    }

    @GameTest(template="household",batch="yule_cradle",timeoutTicks=800)
    public static void yuleChildLeavesRestaurantChairSleepsAndReturns(GameTestHelper h){
        var l=h.getLevel();var server=l.getServer();
        for(int x=0;x<10;x++)for(int z=0;z<8;z++)h.setBlock(new BlockPos(x,0,z),Blocks.STONE);
        var a=bed(h,2,2);var b=bed(h,3,2);
        var host=adult(h,"Test host",new BlockPos(2,1,4),false);
        var mate=adult(h,"Test mate",new BlockPos(3,1,4),false);
        h.assertTrue(SettlerCouples.get(l).pair(host,mate,l,l.getGameTime()),"Test family forms");
        h.assertTrue(SettlerBeds.get(l).claimPair(l,new SettlerBeds.SlotPair(a,b),host.getUUID(),mate.getUUID(),false),"Stable home");
        var stockAt=new BlockPos(1,1,0);
        var fridge=Settlers.HOUSE_FRIDGE.get().defaultBlockState().setValue(HomeFurniture.FACING,Direction.SOUTH);
        h.setBlock(stockAt,fridge);Settlers.HOUSE_FRIDGE.get().setPlacedBy(l,h.absolutePos(stockAt),fridge,null,ItemStack.EMPTY);
        var stock=(HouseholdStock)l.getBlockEntity(h.absolutePos(stockAt));
        for(int i=0;i<HouseholdStock.CAPACITY;i++)stock.deposit(i%2==0?host:mate,new ItemStack(Items.BREAD));
        h.runAfterDelay(4,()->{
            l.setDayTime(13000);host.homeLife().invalidate();mate.homeLife().invalidate();
            host.startSleeping(a);mate.startSleeping(b);
            var families=SettlerFamilies.get(l);
            families.visitHome(host.getUUID().compareTo(mate.getUUID())<0?host:mate,l);
            var child=families.childOf(l,host);
            h.assertTrue(child!=null,"The child uses a real claimed cradle");
            host.stopSleeping();mate.stopSleeping();
            var restaurant=new BlockPos(9,1,3);h.setBlock(restaurant,Settlers.SHOP_MARKER.get());
            var shop=(ShopMarker)l.getBlockEntity(h.absolutePos(restaurant));
            var entry=h.absolutePos(new BlockPos(6,1,4));
            h.assertTrue(shop.commit("Bistro QA",ShopCategory.RESTAURANT,entry.offset(0,0,-3),
                entry.offset(3,0,3),entry,2).isBlank(),"The restaurant is configured");
            var chair=new BlockPos(8,1,4);var second=new BlockPos(8,1,2);
            h.setBlock(chair.north(),Blocks.SPRUCE_FENCE);h.setBlock(chair.west(),Blocks.SPRUCE_FENCE);
            h.setBlock(chair,Settlers.RESTAURANT_SEAT.get());h.setBlock(second,Settlers.RESTAURANT_SEAT.get());
            var childSeat=h.absolutePos(chair);var hostSeat=h.absolutePos(second);
            child.moveTo(childSeat.getX()+.5,childSeat.getY(),childSeat.getZ()+.5,0,0);
            com.simibubi.create.content.contraptions.actors.seat.SeatBlock.sitDown(l,childSeat,child);
            h.assertTrue(child.isPassenger(),"The child starts genuinely mounted in the restaurant chair");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"settlers yule date 2026-12-20");
            l.setDayTime(13000);
            var p=new YuleParties.Party(2026,host.getUUID(),shop.getBlockPos(),shop.getBlockPos(),null,
                Map.of(child.getUUID(),new YuleParties.Place(childSeat.west(),childSeat),host.getUUID(),new YuleParties.Place(hostSeat.west(),hostSeat)),
                Map.of(child.getUUID(),host.getUUID()),Set.of(),l.getGameTime());
            p.evening=0;p.dinner=l.getGameTime();p.present.addAll(p.guests.keySet());
            p.offered.addAll(p.guests.keySet());
            YuleParties.get(l).register(p);
            var cradle=child.childhood().home().pos();
            h.startSequence().thenWaitUntil(()->h.assertTrue(!child.isPassenger()&&child.getSleepingPos().filter(cradle::equals).isPresent(),
                "The child gets out of its actual chair and reaches its claimed cradle"))
                .thenExecute(()->l.setDayTime(17000))
                .thenWaitUntil(()->h.assertTrue(!child.isSleeping()&&child.isPassenger()&&child.venueChair().equals(childSeat),
                    "The child wakes at 23:00 and returns to the original restaurant chair"))
                .thenExecute(()->l.setDayTime(18000))
                .thenWaitUntil(()->h.assertTrue(!child.isPassenger()&&child.getSleepingPos().filter(cradle::equals).isPresent(),
                    "The child leaves a second time and sleeps after midnight"))
                .thenExecute(()->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"settlers yule real"))
                .thenSucceed();
        });
    }
}
