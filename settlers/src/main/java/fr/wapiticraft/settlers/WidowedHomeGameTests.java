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
        h.assertTrue(reloaded.unions().size()==2&&reloaded.unions().stream().anyMatch(u->u.start()==0&&u.end()==1)
            &&reloaded.unions().stream().anyMatch(u->u.start()==1&&u.end()<0),"Both dated unions survive the registry save/load");
        var graph=new CivicLineage(reloaded.tree(level,first,true),reloaded::adoption,reloaded.unions());
        var old=graph.roots().stream().filter(id->graph.family(id).end()>=0).findFirst().orElseThrow();
        var next=graph.roots().stream().filter(id->graph.family(id).spouse()!=null&&graph.family(id).end()<0).findFirst().orElseThrow();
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
                var show=new ShowBridge.Show(UUID.randomUUID(),level.getDayTime(),false,entrance,host.getUUID(),"STARTED","Samedi au Studio");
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
}
