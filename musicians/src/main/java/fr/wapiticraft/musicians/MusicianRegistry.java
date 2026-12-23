package fr.wapiticraft.musicians;

import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import fr.wapiticraft.tools.ModRegistry;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class MusicianRegistry {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Musicians.ID);
    private static final DeferredRegister<net.minecraft.world.inventory.MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, Musicians.ID);
    public static final Supplier<net.minecraft.world.inventory.MenuType<ContractBureauMenu>> BUREAU_MENU =
            MENUS.register("contract_bureau", () -> new net.minecraft.world.inventory.MenuType<>(
                    ContractBureauMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Musicians.ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Musicians.ID);
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, Musicians.ID);
    public static final Supplier<Block> FRIDGE = BLOCKS.register("fridge", () -> new FridgeBlock(BlockBehaviour.Properties.of().strength(3.0f).sound(SoundType.METAL)));
    public static final Supplier<Item> FRIDGE_ITEM = ITEMS.register("fridge", () -> new BlockItem(FRIDGE.get(), new Item.Properties()));
    public static final Supplier<Block> MUSICIAN_BED = BLOCKS.register("musician_bed", () -> new MusicianBedBlock(BlockBehaviour.Properties.of().strength(0.5f).sound(SoundType.WOOL).noOcclusion()));
    public static final Supplier<Item> MUSICIAN_BED_ITEM = ITEMS.register("musician_bed", () -> new BlockItem(MUSICIAN_BED.get(), new Item.Properties()));
    public static final Supplier<Block> STAGE_TILE = BLOCKS.register("stage_tile",
            () -> new ShowStageBlock(BlockBehaviour.Properties.of().strength(2.0f).sound(SoundType.WOOD)));
    public static final Supplier<BlockEntityType<com.simibubi.create.content.decoration.copycat.CopycatBlockEntity>>
            STAGE_TILE_ENTITY = BLOCK_ENTITIES.register("stage_tile", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new com.simibubi.create.content.decoration.copycat.CopycatBlockEntity(
                            stageTileEntityType(), pos, state), STAGE_TILE.get()).build(null));

    private static BlockEntityType<com.simibubi.create.content.decoration.copycat.CopycatBlockEntity> stageTileEntityType() {
        return STAGE_TILE_ENTITY.get();
    }

    public static final Supplier<Item> STAGE_TILE_ITEM = ITEMS.register("stage_tile",
            () -> new BlockItem(STAGE_TILE.get(), new Item.Properties()));
    public static final Supplier<Block> STAGE_POSITION_MAT = BLOCKS.register("stage_position_mat",
            () -> new StagePositionMat(BlockBehaviour.Properties.of().strength(0.1f).sound(SoundType.WOOL)));
    public static final Supplier<Item> STAGE_POSITION_MAT_ITEM = ITEMS.register("stage_position_mat",
            () -> new BlockItem(STAGE_POSITION_MAT.get(), new Item.Properties()));
    public static final Supplier<Block> CONTRACT_BUREAU = BLOCKS.register("contract_bureau", () -> new ContractBureauBlock(BlockBehaviour.Properties.of().strength(2.5f).sound(SoundType.WOOD).noOcclusion()));
    public static final Supplier<Item> CONTRACT_BUREAU_ITEM = ITEMS.register("contract_bureau", () -> new BlockItem(CONTRACT_BUREAU.get(), new Item.Properties()));
    public static final Supplier<Block> PRODUCER_DESK = BLOCKS.register("producer_desk",
        () -> new ProducerDeskBlock(BlockBehaviour.Properties.of().strength(2.5f).sound(SoundType.WOOD).noOcclusion()));
    public static final Supplier<Item> PRODUCER_DESK_ITEM = ITEMS.register("producer_desk",
        () -> new BlockItem(PRODUCER_DESK.get(), new Item.Properties()));
    public static final Supplier<Item> ANTLER_BEANIE = ITEMS.register("antler_beanie", AntlerBeanieItem::new);
    public static final Supplier<Item> VINYL_DISC=ITEMS.register("pressed_vinyl",()->new Item(new Item.Properties().stacksTo(16).component(net.minecraft.core.component.DataComponents.JUKEBOX_PLAYABLE,VinylPlayback.playable())));
    public static final Supplier<Block> VINYL_ENGRAVER=BLOCKS.register("vinyl_engraver",
        ()->new VinylEngraverBlock(BlockBehaviour.Properties.of().strength(2.5f).sound(SoundType.METAL)
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final Supplier<Item> VINYL_ENGRAVER_ITEM=ITEMS.register("vinyl_engraver",
        ()->new BlockItem(VINYL_ENGRAVER.get(),new Item.Properties()));
    public static final Supplier<BlockEntityType<VinylEngraverEntity>> VINYL_ENGRAVER_ENTITY=BLOCK_ENTITIES.register("vinyl_engraver",
        ()->BlockEntityType.Builder.of(VinylEngraverEntity::new,VINYL_ENGRAVER.get()).build(null));
    public static final Supplier<Item> VINYL_COMPOUND=ITEMS.register("vinyl_compound",()->new Item(new Item.Properties()));
    public static final Supplier<Item> BLANK_VINYL=ITEMS.register("blank_vinyl",()->new Item(new Item.Properties()));
    public static final Supplier<Item> PERFORMANCE_CONTRACT = ITEMS.register("performance_contract", () -> new PerformanceContractItem(new Item.Properties().stacksTo(16)));
    public static final Supplier<BlockEntityType<FridgeBlockEntity>> FRIDGE_ENTITY = BLOCK_ENTITIES.register("fridge", () -> BlockEntityType.Builder.of(FridgeBlockEntity::new, FRIDGE.get()).build(null));
    public static final Supplier<BlockEntityType<ContractBureauBlockEntity>> CONTRACT_BUREAU_ENTITY = BLOCK_ENTITIES.register("contract_bureau", () -> BlockEntityType.Builder.of(ContractBureauBlockEntity::new, CONTRACT_BUREAU.get()).build(null));
    public static final Supplier<EntityType<MusicianEntity>> MUSICIAN = ENTITIES.register("musician", () -> EntityType.Builder.of(MusicianEntity::new, MobCategory.CREATURE).sized(0.6f, 1.8f).clientTrackingRange(8).build("musician"));
    public static final Supplier<Item> MUSICIAN_SPAWN_EGG = ITEMS.register("musician_spawn_egg",
        () -> new DeferredSpawnEggItem(MUSICIAN, 0xB51E2B, 0xD6AD4B, new Item.Properties()));
    private static void addToCollection(BuildCreativeModeTabContentsEvent output) {
        if (output.getTab() != ModRegistry.WAPITICRAFT_TAB.get()) return;
        output.accept(FRIDGE_ITEM.get());
        output.accept(MUSICIAN_BED_ITEM.get());
        output.accept(MUSICIAN_SPAWN_EGG.get());
        output.accept(CONTRACT_BUREAU_ITEM.get());
        output.accept(PRODUCER_DESK_ITEM.get());
        output.accept(VINYL_COMPOUND.get());
        output.accept(BLANK_VINYL.get());
        output.accept(VINYL_ENGRAVER_ITEM.get());
        output.accept(STAGE_TILE_ITEM.get());
        output.accept(STAGE_POSITION_MAT_ITEM.get());
        ItemStack example = new ItemStack(PERFORMANCE_CONTRACT.get());
        Component hint = Component.translatable("item.wapiticraft_musicians.performance_contract.bureau_hint")
                .withStyle(net.minecraft.ChatFormatting.RED);
        example.set(net.minecraft.core.component.DataComponents.LORE,
                new net.minecraft.world.item.component.ItemLore(java.util.List.of(hint)));
        output.accept(example);
    }
    public static void register(IEventBus bus) {
        MENUS.register(bus);
        BLOCKS.register(bus); ITEMS.register(bus); BLOCK_ENTITIES.register(bus); ENTITIES.register(bus);
        bus.addListener(MusicianRegistry::addToCollection);
        bus.addListener(MusicianRegistry::attributes);
        bus.addListener(MusicianRegistry::capabilities);
    }
    private static void capabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK,VINYL_ENGRAVER_ENTITY.get(),VinylEngraverEntity::port);
        event.registerBlock(Capabilities.ItemHandler.BLOCK, (level, pos, state, blockEntity, side) -> {
            if (state.getValue(FridgeBlock.HALF) == DoubleBlockHalf.UPPER) {
                var lower = pos.below();
                if (!level.hasChunkAt(lower) || !level.getBlockState(lower).is(FRIDGE.get())) return null;
                blockEntity = level.getBlockEntity(lower);
            }
            return blockEntity instanceof FridgeBlockEntity fridge ? fridge.itemHandler() : null;
        }, FRIDGE.get());
    }
    private static void attributes(EntityAttributeCreationEvent event) { event.put(MUSICIAN.get(), MusicianEntity.attributes().build()); }
}
