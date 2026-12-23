package fr.wapiticraft.tools;

import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.decoration.PaintingVariant;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/** Serveur et client : objets et blocs partagés enregistrés par le mod. */
public final class ModRegistry {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(WapiticraftTools.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(WapiticraftTools.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, WapiticraftTools.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, WapiticraftTools.MOD_ID);
    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, WapiticraftTools.MOD_ID);

    public static final Supplier<SoundEvent> DRUM_KICK_SOUND = drumSound("drum_kick");
    public static final Supplier<SoundEvent> DRUM_SNARE_SOUND = drumSound("drum_snare");
    public static final Supplier<SoundEvent> DRUM_CLAP_SOUND = drumSound("drum_clap");
    public static final Supplier<SoundEvent> DRUM_CLOSED_HIHAT_SOUND = drumSound("drum_closed_hihat");
    public static final Supplier<SoundEvent> DRUM_OPEN_HIHAT_SOUND = drumSound("drum_open_hihat");
    public static final Supplier<SoundEvent> DRUM_FLOOR_TOM_SOUND = drumSound("drum_floor_tom");
    public static final Supplier<SoundEvent> DRUM_MID_TOM_SOUND = drumSound("drum_mid_tom");
    public static final Supplier<SoundEvent> DRUM_HIGH_TOM_SOUND = drumSound("drum_high_tom");
    public static final Supplier<SoundEvent> DRUM_CRASH_SOUND = drumSound("drum_crash");
    public static final Supplier<SoundEvent> DRUM_RIDE_SOUND = drumSound("drum_ride");

    // Keep the legacy registry path so existing worlds retain their placed DAW blocks.
    public static final Supplier<Block> WAPITI_COMPUTER = BLOCKS.register("piano_roll_terminal",
        () -> new WapitiComputerBlock(BlockBehaviour.Properties.of().strength(2.0F).sound(SoundType.METAL).noOcclusion()));
    public static final Supplier<Item> WAPITI_COMPUTER_ITEM = ITEMS.register("piano_roll_terminal",
        () -> new BlockItem(WAPITI_COMPUTER.get(), new Item.Properties()));
    public static final Supplier<Block> PIANO = BLOCKS.register("piano",
        () -> new PianoBlock(BlockBehaviour.Properties.of().strength(2.0F).sound(SoundType.WOOD).noOcclusion()));
    public static final Supplier<Item> PIANO_ITEM = ITEMS.register("piano",
        () -> new BlockItem(PIANO.get(), new Item.Properties()));
    public static final Supplier<BlockEntityType<PianoBlockEntity>> PIANO_ENTITY = BLOCK_ENTITIES.register("piano",
        () -> BlockEntityType.Builder.of(PianoBlockEntity::new, PIANO.get()).build(null));
    public static final Supplier<Block> MIDI_SPEAKER = BLOCKS.register("midi_speaker",
        () -> new MusicSpeakerBlock(BlockBehaviour.Properties.of().strength(2.0F).sound(SoundType.WOOD).noOcclusion()));
    public static final Supplier<Item> MIDI_SPEAKER_ITEM = ITEMS.register("midi_speaker",
        () -> new BlockItem(MIDI_SPEAKER.get(), new Item.Properties()));
    public static final Supplier<Block> GUITAR_AMPLIFIER = BLOCKS.register("guitar_amplifier",
        () -> new GuitarAmplifierBlock(BlockBehaviour.Properties.of().strength(2.5F).sound(SoundType.WOOD).noOcclusion()));
    public static final Supplier<Item> GUITAR_AMPLIFIER_ITEM = ITEMS.register("guitar_amplifier",
        () -> new BlockItem(GUITAR_AMPLIFIER.get(), new Item.Properties()));
    public static final Supplier<Block> GUITAR_STAND = BLOCKS.register("guitar_stand",
        () -> new GuitarStandBlock(BlockBehaviour.Properties.of().strength(1.5F).sound(SoundType.WOOD).noOcclusion().noCollission()));
    public static final Supplier<Item> GUITAR_STAND_ITEM = ITEMS.register("guitar_stand",
        () -> new BlockItem(GUITAR_STAND.get(), new Item.Properties()));
    public static final Supplier<Block> DRUM_MAT = BLOCKS.register("drum_mat",
        () -> new DrumMatBlock(BlockBehaviour.Properties.of().strength(0.8F).sound(SoundType.WOOL).noOcclusion()));
    public static final Supplier<Item> DRUM_MAT_ITEM = ITEMS.register("drum_mat",
        () -> new BlockItem(DRUM_MAT.get(), new Item.Properties()));
    public static final Supplier<Block> DRUM_STAND = BLOCKS.register("drum_stand",
        () -> new DrumStandBlock(BlockBehaviour.Properties.of().strength(1.2F).sound(SoundType.METAL).noOcclusion().noCollission()));
    public static final Supplier<Item> DRUM_STAND_ITEM = ITEMS.register("drum_stand",
        () -> new BlockItem(DRUM_STAND.get(), new Item.Properties()));
    public static final Supplier<Item> WAPITICRAFT_TAB_ICON_ITEM = ITEMS.register("tab_icon",
        () -> new Item(new Item.Properties()));
    public static final Supplier<Item> ELECTRIC_GUITAR = ITEMS.register("electric_guitar",
        () -> new Item(new Item.Properties().stacksTo(1)));
    public static final Supplier<Item> DRUM_HEAD = ITEMS.register("drum_head", () -> new Item(new Item.Properties()));
    public static final Supplier<Item> VACUUM_TUBE = ITEMS.register("vacuum_tube", () -> new Item(new Item.Properties()));
    public static final Supplier<Item> INSTRUMENT_STRING = ITEMS.register("instrument_string", () -> new Item(new Item.Properties()));
    public static final Supplier<Item> MUSIC_PROCESSOR = ITEMS.register("music_processor", () -> new Item(new Item.Properties()));
    public static final Supplier<Item> COPPER_WIRE = ITEMS.register("copper_wire", () -> new Item(new Item.Properties()));
    public static final Supplier<Item> CIRCUIT_BOARD = ITEMS.register("circuit_board", () -> new Item(new Item.Properties()));
    public static final Supplier<Item> TREATED_HIDE = ITEMS.register("treated_hide", () -> new Item(new Item.Properties()));
    /** Workpiece used only while a Create sequenced assembly is in progress. */
    public static final Supplier<Item> INCOMPLETE_COMPONENT = ITEMS.register("incomplete_component",
        () -> new Item(new Item.Properties().stacksTo(1)));
    public static final Supplier<Block> SOUNDKIT_CONSOLE = BLOCKS.register("soundkit_console",
        () -> new SoundKitConsoleBlock(BlockBehaviour.Properties.of().strength(2.0F).sound(SoundType.WOOD).noOcclusion()));
    public static final Supplier<Item> SOUNDKIT_CONSOLE_ITEM = ITEMS.register("soundkit_console",
        () -> new BlockItem(SOUNDKIT_CONSOLE.get(), new Item.Properties()));
    public static final Supplier<Block> MICROPHONE = BLOCKS.register("microphone",
        () -> new MicrophoneBlock(BlockBehaviour.Properties.of().strength(1.5F).sound(SoundType.METAL).noOcclusion().noCollission()));
    public static final Supplier<Item> MICROPHONE_ITEM = ITEMS.register("microphone",
        () -> new BlockItem(MICROPHONE.get(), new Item.Properties()));
    public static final ResourceKey<PaintingVariant> PRACTICE_POSTER_1_KEY = posterKey("practice_poster_1");
    public static final ResourceKey<PaintingVariant> PRACTICE_POSTER_2_KEY = posterKey("practice_poster_2");
    public static final ResourceKey<PaintingVariant> PRACTICE_POSTER_3_KEY = posterKey("practice_poster_3");
    public static final Supplier<Item> PRACTICE_POSTER_1 = ITEMS.register("practice_poster_1", () -> new PosterItem("practice_poster_1"));
    public static final Supplier<Item> PRACTICE_POSTER_2 = ITEMS.register("practice_poster_2", () -> new PosterItem("practice_poster_2"));
    public static final Supplier<Item> PRACTICE_POSTER_3 = ITEMS.register("practice_poster_3", () -> new PosterItem("practice_poster_3"));
    public static final Supplier<Item> POSTER_BAND_LOGO = ITEMS.register("poster_band_logo", () -> new PosterItem("poster_band_logo"));
    public static final Supplier<Item> POSTER_ELK = ITEMS.register("poster_elk", () -> new PosterItem("poster_elk"));
    public static final Supplier<Item> POSTER_SELFIE = ITEMS.register("poster_selfie", () -> new PosterItem("poster_selfie"));
    public static final Supplier<BlockEntityType<MusicSpeakerBlockEntity>> MIDI_SPEAKER_ENTITY = BLOCK_ENTITIES.register("midi_speaker",
        () -> BlockEntityType.Builder.of(MusicSpeakerBlockEntity::new, MIDI_SPEAKER.get()).build(null));
    public static final Supplier<BlockEntityType<WapitiComputerBlockEntity>> WAPITI_COMPUTER_ENTITY = BLOCK_ENTITIES.register("piano_roll_terminal",
        () -> BlockEntityType.Builder.of(WapitiComputerBlockEntity::new, WAPITI_COMPUTER.get()).build(null));
    public static final Supplier<BlockEntityType<DrumMatBlockEntity>> DRUM_MAT_ENTITY = BLOCK_ENTITIES.register("drum_mat",
        () -> BlockEntityType.Builder.of(DrumMatBlockEntity::new, DRUM_MAT.get()).build(null));
    public static final Supplier<DrumPieceBlock> DRUM_KICK = drumPiece("drum_kick");
    public static final Supplier<DrumPieceBlock> DRUM_CLOSED_HIHAT = drumPiece("drum_closed_hihat");
    /** Legacy block remains registered for existing worlds; only the single combined hi-hat is in the tab. */
    public static final Supplier<DrumPieceBlock> DRUM_OPEN_HIHAT = drumPiece("drum_open_hihat");
    public static final Supplier<DrumPieceBlock> DRUM_CRASH = drumPiece("drum_crash");
    public static final Supplier<DrumPieceBlock> DRUM_RIDE = drumPiece("drum_ride");
    public static final Supplier<DrumPieceBlock> DRUM_FLOOR_TOM = drumPieceBlock("drum_floor_tom");
    public static final Supplier<Item> DRUM_SNARE_ITEM = ITEMS.register("drum_snare", () -> new Item(new Item.Properties()));
    public static final Supplier<Item> DRUM_LOW_TOM_ITEM = ITEMS.register("drum_low_tom",
        () -> new Item(new Item.Properties()));
    public static final Supplier<Item> DRUM_MID_TOM_ITEM = ITEMS.register("drum_mid_tom", () -> new Item(new Item.Properties()));
    public static final Supplier<Item> DRUM_HIGH_TOM_ITEM = ITEMS.register("drum_high_tom", () -> new Item(new Item.Properties()));
    public static final Supplier<BlockEntityType<InstrumentStorageBlockEntity>> INSTRUMENT_STORAGE_ENTITY = BLOCK_ENTITIES.register("instrument_storage",
        () -> BlockEntityType.Builder.of(InstrumentStorageBlockEntity::new, GUITAR_STAND.get(), DRUM_STAND.get(), DRUM_KICK.get(), DRUM_FLOOR_TOM.get()).build(null));
    public static final Supplier<CreativeModeTab> WAPITICRAFT_TAB = TABS.register("collection",
        () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.wapiticraft_tools.collection"))
            .icon(() -> new ItemStack(WAPITICRAFT_TAB_ICON_ITEM.get()))
            .displayItems((parameters, output) -> {
                output.accept(WAPITI_COMPUTER_ITEM.get());
                output.accept(PIANO_ITEM.get());
                output.accept(InstrumentSeatRegistry.PIANO_SEAT_ITEM.get());
                output.accept(InstrumentSeatRegistry.DRUM_SEAT_ITEM.get());
                output.accept(InstrumentSeatRegistry.DRUMSTICKS.get());
                output.accept(SOUNDKIT_CONSOLE_ITEM.get());
                output.accept(MICROPHONE_ITEM.get());
                output.accept(MIDI_SPEAKER_ITEM.get());
                output.accept(ELECTRIC_GUITAR.get());
                output.accept(GUITAR_AMPLIFIER_ITEM.get());
                output.accept(GUITAR_STAND_ITEM.get());
                output.accept(DRUM_MAT_ITEM.get());
                output.accept(DRUM_STAND_ITEM.get());
                output.accept(DRUM_KICK.get());
                output.accept(DRUM_SNARE_ITEM.get());
                output.accept(DRUM_LOW_TOM_ITEM.get());
                output.accept(DRUM_MID_TOM_ITEM.get());
                output.accept(DRUM_HIGH_TOM_ITEM.get());
                output.accept(DRUM_CLOSED_HIHAT.get());
                output.accept(DRUM_CRASH.get());
                output.accept(DRUM_RIDE.get());
                for (net.minecraft.world.item.DyeColor color : net.minecraft.world.item.DyeColor.values()) {
                    for (Item instrument : new Item[]{ELECTRIC_GUITAR.get(), DRUM_KICK.get().asItem(), DRUM_SNARE_ITEM.get(),
                        DRUM_LOW_TOM_ITEM.get(), DRUM_MID_TOM_ITEM.get(), DRUM_HIGH_TOM_ITEM.get()}) {
                        ItemStack colored = new ItemStack(instrument);
                        colored.set(net.minecraft.core.component.DataComponents.DYED_COLOR,
                            new net.minecraft.world.item.component.DyedItemColor(color.getFireworkColor(), true));
                        output.accept(colored);
                    }
                }
                output.accept(DRUM_HEAD.get());
                output.accept(VACUUM_TUBE.get());
                output.accept(INSTRUMENT_STRING.get());
                output.accept(MUSIC_PROCESSOR.get());
                output.accept(COPPER_WIRE.get());
                output.accept(CIRCUIT_BOARD.get());
                output.accept(TREATED_HIDE.get());
                output.accept(PRACTICE_POSTER_1.get());
                output.accept(PRACTICE_POSTER_2.get());
                output.accept(PRACTICE_POSTER_3.get());
                output.accept(POSTER_BAND_LOGO.get());
                output.accept(POSTER_ELK.get());
                output.accept(POSTER_SELFIE.get());
            })
            .build());

    private ModRegistry() {}

    static ResourceKey<PaintingVariant> posterKey(String id) {
        return ResourceKey.create(Registries.PAINTING_VARIANT,
            ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, id));
    }

    private static Supplier<DrumPieceBlock> drumPiece(String name) {
        Supplier<DrumPieceBlock> block = drumPieceBlock(name);
        ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()));
        return block;
    }

    private static Supplier<DrumPieceBlock> drumPieceBlock(String name) {
        return BLOCKS.register(name, () -> new DrumPieceBlock(BlockBehaviour.Properties.of().strength(1.2F)
            .sound(SoundType.METAL).noOcclusion().noCollission()));
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        TABS.register(modBus);
        SOUNDS.register(modBus);
    }

    private static Supplier<SoundEvent> drumSound(String id) {
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(WapiticraftTools.MOD_ID, id);
        return SOUNDS.register(id, () -> SoundEvent.createVariableRangeEvent(location));
    }
}
