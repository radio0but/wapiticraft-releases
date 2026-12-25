package fr.wapiticraft.settlers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
@GameTestHolder("wapiticraft_printer_qa")
@PrefixGameTestTemplate(false)
public final class TicketPrinterRenderGameTests {
 @GameTest(template="household", timeoutTicks=100)
 public static void createCushionUsesExistingChairVisualHeight(GameTestHelper h) {
  var level=h.getLevel();
  var ordinary=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("create","green_seat"));
  BlockPos cushion=h.absolutePos(new BlockPos(4,1,4)), restaurant=h.absolutePos(new BlockPos(6,1,4));
  level.setBlockAndUpdate(cushion,ordinary.defaultBlockState());
  level.setBlockAndUpdate(restaurant,Settlers.RESTAURANT_SEAT.get().defaultBlockState());
  var resident=Settlers.RESIDENT.get().create(level);
  h.assertTrue(resident!=null,"Resident created");
  resident.setNoAi(true); resident.moveTo(cushion.getX()+.5,cushion.getY(),cushion.getZ()+.5,0,0);
  level.addFreshEntity(resident);
  com.simibubi.create.content.contraptions.actors.seat.SeatBlock.sitDown(level,cushion,resident);
  h.assertTrue(cushion.equals(resident.createSeatPosition()),"Generic Create cushion detected through real mount");
  h.assertTrue(resident.venueChair()==null,"Generic cushion does not count as a venue chair");
  double expected=cushion.getY()+.5-.62;
  h.assertTrue(Math.abs(resident.seatVisualOriginY(cushion)-expected)<.0001,"Adult cushion visual origin matches half-block surface");
  resident.stopRiding();
  h.assertTrue(resident.createSeatPosition()==null,"Dismount clears seating offset");
  resident.moveTo(restaurant.getX()+.5,restaurant.getY(),restaurant.getZ()+.5,0,0);
  com.simibubi.create.content.contraptions.actors.seat.SeatBlock.sitDown(level,restaurant,resident);
  h.assertTrue(restaurant.equals(resident.venueChair())&&restaurant.equals(resident.createSeatPosition()),"Restaurant chair classification and seating unchanged");
  h.assertTrue(Math.abs(resident.seatVisualOriginY(restaurant)-(restaurant.getY()+.5-.62))<.0001,"Venue seat uses original calibrated height");
  resident.stopRiding();resident.discard();h.succeed();
 }
 @GameTest(template="household", timeoutTicks=100)
 public static void hungrySettlerLeavesUnplannedCreateCushion(GameTestHelper h){
  var l=h.getLevel();var seat=h.absolutePos(new BlockPos(4,1,4));
  for(var dir:Direction.Plane.HORIZONTAL)l.setBlockAndUpdate(seat.relative(dir).below(),Blocks.STONE.defaultBlockState());
  l.setBlockAndUpdate(seat.below(),Blocks.STONE.defaultBlockState());
  var ordinary=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("create","green_seat"));
  l.setBlockAndUpdate(seat,ordinary.defaultBlockState());
  var r=Settlers.RESIDENT.get().create(l);h.assertTrue(r!=null,"Settler created");
  r.moveTo(seat.getX()+.5,seat.getY(),seat.getZ()+.5,0,0);l.addFreshEntity(r);
  r.hunger().eat(0);var hunger=new net.minecraft.nbt.CompoundTag();hunger.putInt("Food",2);r.hunger().load(hunger);
  com.simibubi.create.content.contraptions.actors.seat.SeatBlock.sitDown(l,seat,r);
  h.assertTrue(r.isPassenger(),"Real Create cushion mounted");
  h.runAfterDelay(5,()->{h.assertTrue(!r.isPassenger(),"Hungry resident left ordinary cushion without player intervention");
   h.assertTrue(!r.blockPosition().equals(seat),"Resident is no longer on original cushion");r.discard();h.succeed();});
 }
 @GameTest(template="household", timeoutTicks=100)
 public static void failedGroceryProbeDoesNotReplaceActiveHomeRoute(GameTestHelper h){
  var level=h.getLevel();var start=h.absolutePos(new BlockPos(3,1,3));var home=h.absolutePos(new BlockPos(6,1,3));var blocked=h.absolutePos(new BlockPos(8,1,8));
  for(int x=2;x<=9;x++)for(int z=2;z<=9;z++){
   var p=h.absolutePos(new BlockPos(x,1,z));level.setBlockAndUpdate(p.below(),Blocks.STONE.defaultBlockState());
   level.setBlockAndUpdate(p,Blocks.AIR.defaultBlockState());level.setBlockAndUpdate(p.above(),Blocks.AIR.defaultBlockState());
  }
  for(int x=-1;x<=1;x++)for(int y=0;y<=2;y++)for(int z=-1;z<=1;z++)level.setBlockAndUpdate(blocked.offset(x,y,z),Blocks.STONE.defaultBlockState());
  var r=Settlers.RESIDENT.get().create(level);h.assertTrue(r!=null,"Settler created");r.setNoAi(true);
  r.moveTo(start.getX()+.5,start.getY(),start.getZ()+.5,0,0);level.addFreshEntity(r);r.setOnGround(true);
  var nav=r.getNavigation();var route=SettlerTravel.route(r,home);
  h.assertTrue(route!=null&&nav.moveTo(route,1.0),"Reachable home route committed");
  h.assertTrue(home.equals(nav.getTargetPos()),"Live route targets home");
  var failed=SettlerTravel.route(r,blocked);
  h.assertTrue(failed==null,"Solid occupied destination produces no accepted route");
  h.assertTrue(home.equals(nav.getTargetPos())&&nav.getPath()!=null&&home.equals(nav.getPath().getTarget()),"Failed probe leaves the active home route intact");
  r.discard();h.succeed();
 }
 @GameTest(template="household", timeoutTicks=100)
 public static void replacingGoalKeepsNewNavigationTarget(GameTestHelper h){
  var l=h.getLevel();var start=h.absolutePos(new BlockPos(5,1,5));
  var home=h.absolutePos(new BlockPos(2,1,5));var grocery=h.absolutePos(new BlockPos(8,1,5));
  var outing=h.absolutePos(new BlockPos(5,1,8));
  for(int x=1;x<=9;x++)for(int z=1;z<=9;z++){
   var p=h.absolutePos(new BlockPos(x,1,z));l.setBlockAndUpdate(p.below(),Blocks.STONE.defaultBlockState());
   l.setBlockAndUpdate(p,Blocks.AIR.defaultBlockState());l.setBlockAndUpdate(p.above(),Blocks.AIR.defaultBlockState());
  }
  var r=Settlers.RESIDENT.get().create(l);h.assertTrue(r!=null,"Resident created");r.setNoAi(true);
  r.moveTo(start.getX()+.5,start.getY(),start.getZ()+.5,0,0);l.addFreshEntity(r);r.setOnGround(true);
  var nav=r.getNavigation();var atHome=SettlerTravel.route(r,home);
  h.assertTrue(atHome!=null&&nav.moveTo(atHome,1),"Old goal commits home");
  var next=SettlerTravel.route(r,grocery);h.assertTrue(next!=null,"New hungry goal plans grocery");
  var unused=SettlerTravel.route(r,outing);h.assertTrue(unused!=null,"Another query does not overwrite proposal");
  nav.stop(); // GoalSelector stops old home after the new goal's canUse().
  h.assertTrue(nav.moveTo(next,1),"Selected grocery proposal survives previous goal stop");
  h.assertTrue(grocery.equals(nav.getTargetPos())&&grocery.equals(nav.getPath().getTarget()),"Live target and path both grocery, not obsolete home");
  var local=nav.createPath(outing,0);h.assertTrue(local!=null,"Ordinary navigation probe succeeds");
  h.assertTrue(grocery.equals(nav.getTargetPos()),"Ordinary uncommitted probe cannot redirect grocery journey");
  nav.recomputePath();
  h.assertTrue(grocery.equals(nav.getTargetPos())&&nav.getPath()!=null&&grocery.equals(nav.getPath().getTarget()),"Block update recalculation targets grocery too");
  r.discard();h.succeed();
 }
 @GameTest(template="household", timeoutTicks=100)
 public static void adultBedWakeUsesReachableEntrySide(GameTestHelper h){
  var l=h.getLevel();var bed=h.absolutePos(new BlockPos(7,1,6));var approach=h.absolutePos(new BlockPos(7,1,4));
  var meal=h.absolutePos(new BlockPos(3,1,6));
  for(int x=2;x<=9;x++)for(int z=2;z<=9;z++){
   var p=h.absolutePos(new BlockPos(x,1,z));l.setBlockAndUpdate(p.below(),Blocks.STONE.defaultBlockState());
   l.setBlockAndUpdate(p,Blocks.AIR.defaultBlockState());l.setBlockAndUpdate(p.above(),Blocks.AIR.defaultBlockState());
  }
  var state=Settlers.BED.get().defaultBlockState().setValue(SettlerBed.FACING,Direction.SOUTH);
  l.setBlockAndUpdate(bed.north(),state);l.setBlockAndUpdate(bed,state.setValue(SettlerBed.PART,net.minecraft.world.level.block.state.properties.BedPart.HEAD));
  var wardrobe=h.absolutePos(new BlockPos(5,1,7));var furniture=Settlers.WARDROBE.get().defaultBlockState();
  l.setBlockAndUpdate(wardrobe,furniture);Settlers.WARDROBE.get().setPlacedBy(l,wardrobe,furniture,null,net.minecraft.world.item.ItemStack.EMPTY);
  var r=Settlers.RESIDENT.get().create(l);h.assertTrue(r!=null,"Adult created");r.setNoAi(true);
  r.moveTo(approach.getX()+.5,approach.getY(),approach.getZ()+.5,0,0);l.addFreshEntity(r);r.setOnGround(true);
  r.sleepInBed(bed,approach);h.assertTrue(r.isSleeping(),"Adult really in custom bed");r.stopSleeping();
  h.assertTrue(approach.equals(r.blockPosition())&&l.noCollision(r,r.getBoundingBox()),"Wake on the actual clear entry side, not the cramped opposite corner");
  var route=SettlerTravel.route(r,meal);h.assertTrue(route!=null&&route.canReach(),"Open floor route is available immediately after waking");
  r.discard();h.succeed();
 }
 @GameTest(template="household", timeoutTicks=100)
 public static void cradleRailIsNotWalkableFloorToFridge(GameTestHelper h){
  var l=h.getLevel();var crib=h.absolutePos(new BlockPos(5,1,6));var start=h.absolutePos(new BlockPos(6,1,6));
  var target=h.absolutePos(new BlockPos(3,1,7));
  for(int x=2;x<=9;x++)for(int z=2;z<=9;z++){
   var p=h.absolutePos(new BlockPos(x,1,z));l.setBlockAndUpdate(p.below(),Blocks.STONE.defaultBlockState());
   l.setBlockAndUpdate(p,Blocks.AIR.defaultBlockState());l.setBlockAndUpdate(p.above(),Blocks.AIR.defaultBlockState());
  }
  l.setBlockAndUpdate(crib,Settlers.CRADLE.get().defaultBlockState());
  var wardrobe=crib.south();var furniture=Settlers.WARDROBE.get().defaultBlockState();
  l.setBlockAndUpdate(wardrobe,furniture);Settlers.WARDROBE.get().setPlacedBy(l,wardrobe,furniture,null,net.minecraft.world.item.ItemStack.EMPTY);
  var r=Settlers.RESIDENT.get().create(l);h.assertTrue(r!=null,"Parent created");r.setNoAi(true);
  r.moveTo(start.getX()+.2375,start.getY(),start.getZ()+.4968,0,0);l.addFreshEntity(r);r.setOnGround(true);
  h.assertTrue(l.getBlockState(crib).getBlockPathType(l,crib,r)==net.minecraft.world.level.pathfinder.PathType.FENCE,
      "Physical 10/16 rail is not a walkable cell or jumpable shortcut");
  var route=SettlerTravel.route(r,target);h.assertTrue(route!=null&&route.canReach(),"Fridge approach reachable by a real detour");
  for(int i=0;i<route.getNodeCount();i++){var n=route.getNode(i);
   h.assertTrue(n.x!=crib.getX()||n.z!=crib.getZ(),"Never walk or jump over any part of a crib");}
  r.discard();h.succeed();
 }
 @GameTest(template="household", timeoutTicks=400)
 public static void hungryChildWakesBothParentsAndConsumesCarriedFood(GameTestHelper h){
  var l=h.getLevel();l.setDayTime(1000);
  for(int x=0;x<10;x++)for(int z=0;z<8;z++)h.setBlock(new BlockPos(x,0,z),Blocks.STONE);
  var left=new BlockPos(2,1,2);var right=new BlockPos(3,1,2);
  var foot=Settlers.BED.get().defaultBlockState().setValue(SettlerBed.FACING,Direction.NORTH);
  for(var at:java.util.List.of(left,right)){
   h.setBlock(at.south(),foot);h.setBlock(at,foot.setValue(SettlerBed.PART,net.minecraft.world.level.block.state.properties.BedPart.HEAD));
  }
  var a=Settlers.RESIDENT.get().create(l);var b=Settlers.RESIDENT.get().create(l);
  while(a.profile().gender()!=fr.wapiticraft.settlers.domain.ResidentProfile.Gender.NON_BINARY)a=Settlers.RESIDENT.get().create(l);
  while(b.profile().gender()!=fr.wapiticraft.settlers.domain.ResidentProfile.Gender.NON_BINARY)b=Settlers.RESIDENT.get().create(l);
  final var parent=a; final var mate=b;
  var first=h.absolutePos(left);var second=h.absolutePos(right);
  var pa=h.absolutePos(new BlockPos(2,1,4));var pb=h.absolutePos(new BlockPos(3,1,4));
  parent.moveTo(pa.getX()+.5,pa.getY(),pa.getZ()+.5,0,0);mate.moveTo(pb.getX()+.5,pb.getY(),pb.getZ()+.5,0,0);
  parent.setNoAi(true);mate.setNoAi(true);l.addFreshEntity(parent);l.addFreshEntity(mate);
  h.assertTrue(SettlerCouples.get(l).pair(parent,mate,l,l.getGameTime()),"Parents form a real couple");
  h.assertTrue(SettlerBeds.get(l).claimPair(l,new SettlerBeds.SlotPair(first,second),parent.getUUID(),mate.getUUID(),false),"Real shared bed");
  var fp=new BlockPos(1,1,0);var state=Settlers.HOUSE_FRIDGE.get().defaultBlockState().setValue(HomeFurniture.FACING,Direction.SOUTH);
  h.setBlock(fp,state);Settlers.HOUSE_FRIDGE.get().setPlacedBy(l,h.absolutePos(fp),state,null,net.minecraft.world.item.ItemStack.EMPTY);
  var stock=(HouseholdStock)l.getBlockEntity(h.absolutePos(fp));
  for(int i=0;i<HouseholdStock.CAPACITY;i++)stock.deposit(i%2==0?parent:mate,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD));
  h.runAfterDelay(4,()->{
   parent.homeLife().invalidate();mate.homeLife().invalidate();l.setDayTime(13000);
   parent.startSleeping(first);mate.startSleeping(second);
   var family=SettlerFamilies.get(l);family.visitHome(parent.getUUID().compareTo(mate.getUUID())<0?parent:mate,l);
   var child=family.childOf(l,parent);h.assertTrue(child!=null,"Child is born in the actual nursery");
   while(stock.foodCount()>0)stock.takeFood();
   for(int i=0;i<6;i++)h.assertTrue(mate.homeLife().addFood(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD)),"Real provisions carried");
   var hunger=new net.minecraft.nbt.CompoundTag();hunger.putInt("Food",3);child.hunger().load(hunger);
   h.assertTrue(parent.hunger().points()>6&&mate.hunger().points()>6&&parent.isSleeping()&&mate.isSleeping(),"Both fed parents start sleeping while child is urgently hungry");
   parent.setNoAi(false);mate.setNoAi(false);
   h.runAfterDelay(3,()->h.assertTrue(!mate.isSleeping(),"Parent with real food wakes for the child even in a couple"));
   h.succeedWhen(()->{
    h.assertTrue(child.hunger().points()>6&&mate.homeLife().foodCarried()<6,"Child receives actual carried food during night");
    h.assertTrue(stock.foodCount()==0,"No food materializes in the empty fridge");
   });
  });
 }
 @GameTest(template="household", timeoutTicks=100)
 public static void ticketHandoffInvalidatesOldCopies(GameTestHelper h){
  var key=new ShowTickets.Key(java.util.UUID.randomUUID(),30000,false,1,2);
  var ticket=new ShowTickets.Ticket(key,java.util.UUID.randomUUID());
  var root=new net.minecraft.nbt.CompoundTag();var list=new net.minecraft.nbt.ListTag();list.add(ticket.encode());root.put("Tickets",list);
  var book=ShowTickets.load(root,h.getLevel().registryAccess());
  var transferred=book.transfer(ticket);
  h.assertTrue(transferred!=null&&book.valid(transferred)&&!book.valid(ticket),"Only the new serial is usable");
  h.assertTrue(book.transfer(ticket)==null&&!book.release(ticket),"Stale copy cannot be transferred or returned again");
  h.assertTrue(book.redeem(transferred)&&book.transfer(transferred)==null&&!book.release(transferred),"Used tickets are not eligible");
  var other=ShowTickets.load(root,h.getLevel().registryAccess());
  h.assertTrue(other.release(ticket)&&!other.valid(ticket),"Full tray can release one unspent seat");h.succeed();
 }
 @GameTest(template="household", timeoutTicks=100)
 public static void printerDoesNotOccludeNeighborFaces(GameTestHelper h) {
  var level=h.getLevel();
  BlockPos printer=h.absolutePos(new BlockPos(4,3,4));
  level.setBlockAndUpdate(printer,Settlers.PRINTER.get().defaultBlockState());
  h.assertTrue(!level.getBlockState(printer).canOcclude(),"Ticket printer is not a full opaque cube");
  for (Direction face : Direction.values()) {
   var neighbor=printer.relative(face);
   for (var block : new Block[]{Blocks.DARK_OAK_PLANKS,Blocks.POLISHED_DEEPSLATE,Blocks.GLASS}) {
    level.setBlockAndUpdate(neighbor,block.defaultBlockState());
    h.assertTrue(Block.shouldRenderFace(level.getBlockState(neighbor),level,neighbor,face.getOpposite(),printer),"Neighbor face must render toward printer: "+block+" "+face);
   }
  }
  h.assertTrue(level.getBlockEntity(printer) instanceof TicketPrinter.Stock,"Printer retains its stock block entity");
  h.succeed();
 }
}
