package fr.wapiticraft.settlers;

import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(Settlers.ID)
public final class Settlers {
    public static final String ID = "wapiticraft_settlers";
    private static final DeferredRegister<net.minecraft.sounds.SoundEvent> SOUNDS=DeferredRegister.create(Registries.SOUND_EVENT,ID);
    static final Supplier<net.minecraft.sounds.SoundEvent> AUDIENCE_CLAP=SOUNDS.register("audience.clap",
        ()->net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(ID,"audience.clap")));
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, ID);
    public static final Supplier<MenuType<ShopShelfMenu>> SHOP_SHELF_MENU = MENUS.register("shop_shelf",
        () -> new MenuType<>(ShopShelfMenu::new, FeatureFlags.DEFAULT_FLAGS));
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ID);
    private static final DeferredRegister<net.minecraft.world.entity.EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);
    public static final Supplier<net.minecraft.world.entity.EntityType<Resident>> RESIDENT = ENTITIES.register("settler",
        () -> net.minecraft.world.entity.EntityType.Builder.of(Resident::new, net.minecraft.world.entity.MobCategory.CREATURE)
            .sized(0.6F, 1.8F).build("wapiticraft_settlers:settler"));
    public static final Supplier<net.minecraft.world.entity.EntityType<YuleSinger>> YULE_SINGER=ENTITIES.register("yule_visitor",
        ()->net.minecraft.world.entity.EntityType.Builder.of(YuleSinger::new,net.minecraft.world.entity.MobCategory.MISC)
            .sized(.42f,1.21f).noSave().build(ID+":yule_visitor"));
    static final Supplier<net.minecraft.sounds.SoundEvent> YULE_SONG=SOUNDS.register("winter.melody",
        ()->net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(ID,"winter.melody")));
    private static final Supplier<Item> SETTLER_SPAWN_EGG = ITEMS.register("settler_spawn_egg",
        () -> new DeferredSpawnEggItem(RESIDENT, 0x33566F, 0xE2BF72, new Item.Properties()));
    static final Supplier<YulePiece> YULE_PIECE = BLOCKS.register("yule_decoration",()->new YulePiece(
        BlockBehaviour.Properties.of().strength(.3F).sound(SoundType.WOOD).noOcclusion().lightLevel(s->s.getValue(YulePiece.STYLE)==4?15:s.getValue(YulePiece.STYLE)>=2?10:0)
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    static final Supplier<Item> CENTER_PLAN = ITEMS.register("yule_site_plan",()->new TownCenterPlan(new Item.Properties().stacksTo(1)));
    public static final Supplier<Item> YULE_PARCEL = ITEMS.register("yule_gift_parcel",()->new Item(new Item.Properties().stacksTo(16)));
    static final Supplier<Item> YULE_DECOR = ITEMS.register("yule_decoration",()->new YuleDecorItem(YULE_PIECE.get(),new Item.Properties()));
    static final Supplier<SettlementFlag> BLOCK = BLOCKS.register("settlement_flag", SettlementFlag::new);
    private static final Supplier<Item> FLAG = ITEMS.register("settlement_flag",
        () -> new net.minecraft.world.item.BlockItem(BLOCK.get(), new Item.Properties().stacksTo(1)));
    static final Supplier<SettlerBed> BED = BLOCKS.register("settler_bed", () -> new SettlerBed(
        net.minecraft.world.level.block.state.BlockBehaviour.Properties.of().strength(0.5F)
            .sound(net.minecraft.world.level.block.SoundType.WOOL).noOcclusion()
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    static final Supplier<SettlerCradle> CRADLE=BLOCKS.register("settler_cradle",()->new SettlerCradle(
        BlockBehaviour.Properties.of().strength(.65F).sound(SoundType.WOOD).noOcclusion()
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    static final Supplier<BlockEntityType<SettlerCradle.Claim>> CRADLE_ENTITY=BLOCK_ENTITIES.register("settler_cradle",
        () -> BlockEntityType.Builder.of(SettlerCradle.Claim::new,CRADLE.get()).build(null));
    private static final Supplier<Item> BED_ITEM = ITEMS.register("settler_bed",
        () -> new net.minecraft.world.item.BlockItem(BED.get(), new Item.Properties()));
    static final Supplier<HomeFurniture> HOUSE_FRIDGE=BLOCKS.register("settler_fridge",()->new HomeFurniture(
        BlockBehaviour.Properties.of().strength(1.6F).sound(SoundType.METAL).pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK),true));
    static final Supplier<HomeFurniture> WARDROBE=BLOCKS.register("settler_wardrobe",()->new HomeFurniture(
        BlockBehaviour.Properties.of().strength(1.1F).sound(SoundType.WOOD).pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK),false));
    static final Supplier<BlockEntityType<HouseholdStock>> HOUSE_STORAGE=BLOCK_ENTITIES.register("household_stock",
        ()->BlockEntityType.Builder.of(HouseholdStock::new,HOUSE_FRIDGE.get(),WARDROBE.get()).build(null));
    private static final Supplier<Item> HOUSE_FRIDGE_ITEM=ITEMS.register("settler_fridge",
        ()->new BlockItem(HOUSE_FRIDGE.get(),new Item.Properties()));
    private static final Supplier<Item> WARDROBE_ITEM=ITEMS.register("settler_wardrobe",
        ()->new BlockItem(WARDROBE.get(),new Item.Properties()));
    static final Supplier<CivicPanelBlock> CIVIC_PANEL=BLOCKS.register("civic_panel",
        ()->new CivicPanelBlock(BlockBehaviour.Properties.of().strength(1.8F).sound(SoundType.WOOD)));
    static final Supplier<FamilyPosterBlock> FAMILY_POSTER=BLOCKS.register("family_poster",()->new FamilyPosterBlock(
        BlockBehaviour.Properties.of().strength(.35F).sound(SoundType.WOOD).noCollission().noOcclusion()
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    static final Supplier<Item> FAMILY_POSTER_ITEM=ITEMS.register("family_poster",
        ()->new BlockItem(FAMILY_POSTER.get(),new Item.Properties().stacksTo(1)));
    static final Supplier<FamilyPosterBlock> SETTLER_PHOTO=BLOCKS.register("settler_photo",()->new FamilyPosterBlock(
        BlockBehaviour.Properties.of().strength(.35F).sound(SoundType.WOOD).noCollission().noOcclusion()
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK),true));
    static final Supplier<FamilyPosterBlock> YULE_PHOTO=BLOCKS.register("yule_group_photo",()->new FamilyPosterBlock(
        BlockBehaviour.Properties.of().strength(.35F).sound(SoundType.WOOD).noCollission().noOcclusion()
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK),true,true));
    static final Supplier<Item> YULE_PHOTO_ITEM=ITEMS.register("yule_group_photo",
        ()->new BlockItem(YULE_PHOTO.get(),new Item.Properties().stacksTo(1)));
    static final Supplier<Item> EMPTY_FRAME=ITEMS.register("empty_portrait_frame",()->new Item(new Item.Properties()));
    static final Supplier<Item> PORTRAIT_BRUSH=ITEMS.register("portrait_brush",()->new PortraitBrush(new Item.Properties().stacksTo(1)));
    static final Supplier<Item> SETTLER_PHOTO_ITEM=ITEMS.register("settler_photo",
        ()->new BlockItem(SETTLER_PHOTO.get(),new Item.Properties().stacksTo(1)));
    public static final Supplier<BlockEntityType<FamilyPosterBlock.Data>> FAMILY_POSTER_DATA=BLOCK_ENTITIES.register("family_poster",
        ()->BlockEntityType.Builder.of(FamilyPosterBlock.Data::new,FAMILY_POSTER.get(),SETTLER_PHOTO.get(),YULE_PHOTO.get()).build(null));
    static final Supplier<GraveMarker> GRAVE=BLOCKS.register("settler_grave",
        ()->new GraveMarker(BlockBehaviour.Properties.of().strength(1.5F).sound(SoundType.STONE).noOcclusion()));
    static final Supplier<BlockEntityType<GraveMarker.Data>> GRAVE_DATA=BLOCK_ENTITIES.register("settler_grave",
        ()->BlockEntityType.Builder.of(GraveMarker.Data::new,GRAVE.get()).build(null));
    private static final Supplier<Item> CIVIC_PANEL_ITEM=ITEMS.register("civic_panel",
        ()->new BlockItem(CIVIC_PANEL.get(),new Item.Properties()));
    static final Supplier<ShopBlock> SHOP_MARKER = BLOCKS.register("shop_marker",
        () -> new ShopBlock(BlockBehaviour.Properties.of().strength(1.25F).sound(SoundType.WOOD).noOcclusion(), false));
    static final Supplier<ShopBlock> SHOP_DISPLAY = BLOCKS.register("shop_display",
        () -> new ShopBlock(BlockBehaviour.Properties.of().strength(1.5F).sound(SoundType.WOOD).noOcclusion(), true));
    private static final Supplier<Item> SHOP_MARKER_ITEM = ITEMS.register("shop_marker",
        () -> new BlockItem(SHOP_MARKER.get(), new Item.Properties()));
    private static final Supplier<Item> SHOP_DISPLAY_ITEM = ITEMS.register("shop_display",
        () -> new BlockItem(SHOP_DISPLAY.get(), new Item.Properties()));
    public static final Supplier<BlockEntityType<ShopMarker>> SHOP_MARKER_ENTITY = BLOCK_ENTITIES.register("shop_marker",
        () -> BlockEntityType.Builder.of(ShopMarker::new, SHOP_MARKER.get()).build(null));
    public static final Supplier<BlockEntityType<ShopDisplay>> SHOP_DISPLAY_ENTITY = BLOCK_ENTITIES.register("shop_display",
        () -> BlockEntityType.Builder.of(ShopDisplay::new, SHOP_DISPLAY.get()).build(null));
    static final Supplier<DiningTop> DINING_TOP=BLOCKS.register("dining_top",
        ()->new DiningTop(BlockBehaviour.Properties.of().strength(.5F).sound(SoundType.WOOD).noOcclusion()));
    public static final Supplier<BlockEntityType<DiningTop.Data>> DINING_TOP_DATA=BLOCK_ENTITIES.register("dining_top",
        ()->BlockEntityType.Builder.of(DiningTop.Data::new,DINING_TOP.get()).build(null));
    private static final Supplier<Item> DINING_TOP_ITEM=ITEMS.register("dining_top",
        ()->new BlockItem(DINING_TOP.get(),new Item.Properties()));
    static final Supplier<VenueSeat> RESTAURANT_SEAT=BLOCKS.register("restaurant_chair",
        ()->new VenueSeat(BlockBehaviour.Properties.of().strength(1).sound(SoundType.WOOD).noOcclusion()
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK),false));
    static final Supplier<VenueSeat> CONCERT_SEAT=BLOCKS.register("concert_chair",
        ()->new VenueSeat(BlockBehaviour.Properties.of().strength(1).sound(SoundType.WOOL).noOcclusion()
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK),true));
    static final Supplier<TicketPrinter> PRINTER=BLOCKS.register("ticket_printer",
        ()->new TicketPrinter(BlockBehaviour.Properties.of().strength(2).sound(SoundType.METAL).noOcclusion()
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    static final Supplier<BlockEntityType<VenueSeat.Index>> VENUE_SEAT_INDEX=BLOCK_ENTITIES.register("venue_seat",
        ()->BlockEntityType.Builder.of(VenueSeat.Index::new,RESTAURANT_SEAT.get(),CONCERT_SEAT.get()).build(null));
    static final Supplier<BlockEntityType<TicketPrinter.Stock>> PRINTER_STOCK=BLOCK_ENTITIES.register("ticket_printer",
        ()->BlockEntityType.Builder.of(TicketPrinter.Stock::new,PRINTER.get()).build(null));
    private static final Supplier<Item> DINING_CHAIR_ITEM=ITEMS.register("restaurant_chair",
        ()->new BlockItem(RESTAURANT_SEAT.get(),new Item.Properties()));
    private static final Supplier<Item> CONCERT_CHAIR_ITEM=ITEMS.register("concert_chair",
        ()->new BlockItem(CONCERT_SEAT.get(),new Item.Properties()));
    private static final Supplier<Item> PRINTER_ITEM=ITEMS.register("ticket_printer",
        ()->new BlockItem(PRINTER.get(),new Item.Properties()));
    static final Supplier<Item> SHOW_TICKET=ITEMS.register("show_ticket",()->new Item(new Item.Properties().stacksTo(1)));
    private static final ResourceKey<CreativeModeTab> COLLECTION = ResourceKey.create(
        Registries.CREATIVE_MODE_TAB, ResourceLocation.fromNamespaceAndPath("wapiticraft_tools", "collection"));

    public Settlers(IEventBus bus) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT
                && net.neoforged.fml.ModList.get().isLoaded("ponder")) {
            fr.wapiticraft.settlers.client.SettlersPonder.register();
        }
        BLOCKS.register(bus);
        MENUS.register(bus);
        SOUNDS.register(bus);
        ENTITIES.register(bus);
        BLOCK_ENTITIES.register(bus);
        ITEMS.register(bus);
        bus.addListener((net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent e) ->
            {e.put(RESIDENT.get(), Resident.residentAttributes().build());e.put(YULE_SINGER.get(),YuleSinger.attributes().build());});
        bus.addListener(Settlers::addCreativeItems);
        bus.addListener(EncoreHall::offer);
        bus.addListener(ShopNetwork::register);
        bus.addListener(CivicNetwork::register);
        bus.addListener(CradleReservationNetwork::register);
        bus.addListener(YuleSeason::registerNetwork);
        bus.addListener(SettlerConversation::register);
        bus.addListener((net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent event) -> {
            event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, SHOP_DISPLAY_ENTITY.get(), ShopDisplay::allows);
            event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, PRINTER_STOCK.get(), TicketPrinter.Stock::port);
        });
        NeoForge.EVENT_BUS.addListener(ShopNetwork::pick);
        NeoForge.EVENT_BUS.addListener(ShowTickets::watch);
        NeoForge.EVENT_BUS.addListener(ShowTickets::leave);
        NeoForge.EVENT_BUS.addListener(CivicNetwork::pick);
        NeoForge.EVENT_BUS.addListener(CradleReservationNetwork::pick);
        NeoForge.EVENT_BUS.addListener(CivicFunerals::tick);
        NeoForge.EVENT_BUS.addListener(Resident::civicJoin);
        NeoForge.EVENT_BUS.addListener(SettlerMonsterTargeting::tick);
        NeoForge.EVENT_BUS.addListener(SettlerMonsterTargeting::change);
        NeoForge.EVENT_BUS.addListener(SettlerAgeCommands::register);
        NeoForge.EVENT_BUS.addListener(YuleSeason::commands);
        NeoForge.EVENT_BUS.addListener(SettlerWardrobeTestCommands::register);
        NeoForge.EVENT_BUS.addListener(YuleSeason::tick);
        NeoForge.EVENT_BUS.addListener(YuleWeather::beforeWeather);
        NeoForge.EVENT_BUS.addListener(YuleWeather::afterWeather);
        NeoForge.EVENT_BUS.addListener(YuleSeason::login);
        NeoForge.EVENT_BUS.addListener(YuleSeason::dimension);
        NeoForge.EVENT_BUS.addListener(TownCenters::tick);
        NeoForge.EVENT_BUS.addListener(YuleLooseDecor::tick);
        NeoForge.EVENT_BUS.addListener(YuleParties::tick);
        NeoForge.EVENT_BUS.addListener(YuleVisitors::tick);
        NeoForge.EVENT_BUS.addListener(YuleExchanges::tick);
        NeoForge.EVENT_BUS.addListener(SettlerConversation::interact);
        NeoForge.EVENT_BUS.addListener(SettlerConversation::heartbeat);
        NeoForge.EVENT_BUS.addListener(SettlerConversation::loggedOut);
        NeoForge.EVENT_BUS.addListener(SettlerConversation::changedDimension);
    }

    private static void addCreativeItems(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(COLLECTION)) {
            event.accept(FLAG.get());
            event.accept(CENTER_PLAN.get());
            if(net.neoforged.fml.loading.FMLEnvironment.dist==net.neoforged.api.distmarker.Dist.CLIENT
                    &&fr.wapiticraft.settlers.client.YuleClient.active()){event.accept(YULE_DECOR.get());event.accept(YULE_PARCEL.get());}
            event.accept(CIVIC_PANEL_ITEM.get());
            event.accept(EMPTY_FRAME.get());event.accept(PORTRAIT_BRUSH.get());
            event.accept(SETTLER_SPAWN_EGG.get());
            event.accept(BED_ITEM.get());
            event.accept(HOUSE_FRIDGE_ITEM.get());
            event.accept(WARDROBE_ITEM.get());
            event.accept(SHOP_MARKER_ITEM.get());
            event.accept(SHOP_DISPLAY_ITEM.get());
            event.accept(DINING_TOP_ITEM.get());
            event.accept(DINING_CHAIR_ITEM.get());
            if(ShowBridge.available()){
                event.accept(CONCERT_CHAIR_ITEM.get());event.accept(PRINTER_ITEM.get());
            }
        }
    }
}
