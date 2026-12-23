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
