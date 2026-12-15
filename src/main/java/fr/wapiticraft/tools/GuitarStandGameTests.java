package fr.wapiticraft.tools;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(WapiticraftTools.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GuitarStandGameTests {
    private GuitarStandGameTests() {}

    @GameTest(template = "empty")
    public static void guitarStandPlacementCreatesSupportedTwoBlockStandAndStorage(GameTestHelper helper) {
        BlockPos lower = new BlockPos(2, 1, 2);
        // The stand is a DoublePlantBlock and requires a solid support below
        // its lower half. Place the halves through the world so normal BE
        // creation runs, instead of attaching a BE manually in the fixture.
        helper.setBlock(lower.below(), Blocks.STONE);
        helper.setBlock(lower, standState(DoubleBlockHalf.LOWER, false, false));
        helper.setBlock(upper(lower), standState(DoubleBlockHalf.UPPER, false, false));

        BlockState placedLower = helper.getBlockState(lower);
        BlockState placedUpper = helper.getBlockState(upper(lower));
        if (!placedLower.is(ModRegistry.GUITAR_STAND.get())
                || placedLower.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.LOWER
                || !placedUpper.is(ModRegistry.GUITAR_STAND.get())
                || placedUpper.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.UPPER) {
            helper.fail("A supported guitar stand must remain as matching lower and upper halves"); return;
        }
        if (!(helper.getLevel().getBlockEntity(helper.absolutePos(lower)) instanceof InstrumentStorageBlockEntity)) {
            helper.fail("A valid placed guitar stand must create its storage block entity at the lower half"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void guitarStandReservationAndTransferAreAtomic(GameTestHelper helper) {
        BlockPos lower = new BlockPos(2, 1, 2);
        setupStand(helper, lower);
        ItemStack original = new ItemStack(ModRegistry.ELECTRIC_GUITAR.get());
        original.set(DataComponents.CUSTOM_NAME, Component.literal("Exact test guitar"));
        setContents(helper, lower, original);

        UUID owner = UUID.randomUUID();
        UUID competitor = UUID.randomUUID();
        BlockPos upper = lower.above();
        if (!GuitarStandBlock.tryReserveInstrument(helper.getLevel(), absolute(helper, upper), owner)) {
            helper.fail("Could not reserve occupied stand through its upper half"); return;
        }
        if (GuitarStandBlock.tryReserveInstrument(helper.getLevel(), absolute(helper, lower), competitor)
                || GuitarStandBlock.tryReserveEmptyStand(helper.getLevel(), absolute(helper, lower), owner)) {
            helper.fail("Exclusive take lease allowed a competing or conflicting reservation"); return;
        }
        if (!GuitarStandBlock.takeReservedInstrument(helper.getLevel(), absolute(helper, lower), competitor).isEmpty()) {
            helper.fail("Non-owner took the reserved guitar"); return;
        }
        if (!isOccupied(helper, lower)) { helper.fail("Rejected transaction changed the stand"); return; }

        ItemStack taken = GuitarStandBlock.takeReservedInstrument(helper.getLevel(), absolute(helper, upper), owner);
        if (!ItemStack.isSameItemSameComponents(original, taken) || taken.getCount() != 1) {
            helper.fail("Take did not return the exact stored stack"); return;
        }
        if (isOccupied(helper, lower) || !storage(helper, lower).instrument().isEmpty()
                || storage(helper, lower).hasInstrumentReservation()) {
            helper.fail("Successful take did not synchronize the BE and both stand halves"); return;
        }

        if (!GuitarStandBlock.tryReserveEmptyStand(helper.getLevel(), absolute(helper, upper), owner)) {
            helper.fail("Could not reserve newly emptied stand through its upper half"); return;
        }
        ItemStack source = taken.copy();
        if (!GuitarStandBlock.storeReservedInstrument(helper.getLevel(), absolute(helper, lower), owner, source)) {
            helper.fail("Reserved store failed for a valid exact stack"); return;
        }
        if (!ItemStack.isSameItemSameComponents(source, taken) || !source.getHoverName().getString().equals("Exact test guitar")) {
            helper.fail("Store mutated the caller's stack"); return;
        }
        if (!isOccupied(helper, lower) || !ItemStack.isSameItemSameComponents(storage(helper, lower).instrument(), source)
                || storage(helper, lower).hasInstrumentReservation()) {
            helper.fail("Successful store did not synchronize the BE and both stand halves"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void guitarStandRejectsInvalidCommitsAndReleasesLease(GameTestHelper helper) {
        BlockPos lower = new BlockPos(2, 1, 2);
        setupStand(helper, lower);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        if (!GuitarStandBlock.tryReserveEmptyStand(helper.getLevel(), absolute(helper, lower), first)) {
            helper.fail("Could not reserve empty stand"); return;
        }
        ItemStack invalid = new ItemStack(Items.APPLE);
        if (GuitarStandBlock.storeReservedInstrument(helper.getLevel(), absolute(helper, lower), first, invalid)
                || isOccupied(helper, lower) || !storage(helper, lower).instrument().isEmpty()) {
            helper.fail("Invalid store was not an atomic failure"); return;
        }
        if (GuitarStandBlock.tryReserveEmptyStand(helper.getLevel(), absolute(helper, lower), second)) {
            helper.fail("Invalid commit unexpectedly released the first owner's lease"); return;
        }
        GuitarStandBlock.releaseReservation(helper.getLevel(), absolute(helper, upper(lower)), second);
        if (GuitarStandBlock.tryReserveEmptyStand(helper.getLevel(), absolute(helper, lower), second)) {
            helper.fail("A non-owner released another entity's lease"); return;
        }
        GuitarStandBlock.releaseReservation(helper.getLevel(), absolute(helper, upper(lower)), first);
        if (storage(helper, lower).hasInstrumentReservation()
                || !GuitarStandBlock.tryReserveEmptyStand(helper.getLevel(), absolute(helper, lower), second)) {
            helper.fail("Owner release did not make the stand reservable"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void guitarStandRequiresBothLoadedCoherentHalves(GameTestHelper helper) {
        BlockPos lower = new BlockPos(2, 1, 2);
        setupStand(helper, lower);
        UUID owner = UUID.randomUUID();
        helper.setBlock(upper(lower), Blocks.AIR);
        if (GuitarStandBlock.tryReserveEmptyStand(helper.getLevel(), absolute(helper, lower), owner)
                || helper.getLevel().getBlockEntity(helper.absolutePos(lower)) instanceof InstrumentStorageBlockEntity storage
                    && storage.hasInstrumentReservation()) {
            helper.fail("Incomplete two-block stand was reserved"); return;
        }

        BlockState upper = standState(DoubleBlockHalf.UPPER, false, false);
        helper.setBlock(upper(lower), upper);
        helper.setBlock(lower, standState(DoubleBlockHalf.LOWER, false, false).setValue(GuitarStandBlock.FACING, Direction.NORTH));
        helper.setBlock(upper(lower), upper.setValue(GuitarStandBlock.FACING, Direction.SOUTH));
        if (GuitarStandBlock.tryReserveEmptyStand(helper.getLevel(), absolute(helper, lower), owner)) {
            helper.fail("Mismatched halves were reserved"); return;
        }
        helper.succeed();
    }

    private static void setupStand(GameTestHelper helper, BlockPos lower) {
        helper.setBlock(lower.below(), Blocks.STONE);
        helper.setBlock(lower, standState(DoubleBlockHalf.LOWER, false, false));
        helper.setBlock(upper(lower), standState(DoubleBlockHalf.UPPER, false, false));
    }

    private static BlockState standState(DoubleBlockHalf half, boolean occupied, boolean custom) {
        return ModRegistry.GUITAR_STAND.get().defaultBlockState()
            .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, half)
            .setValue(GuitarStandBlock.FACING, Direction.NORTH)
            .setValue(GuitarStandBlock.HAS_GUITAR, occupied)
            .setValue(GuitarStandBlock.CUSTOM_INSTRUMENT, custom);
    }

    private static void setContents(GameTestHelper helper, BlockPos lower, ItemStack stack) {
        storage(helper, lower).setInstrument(stack);
        helper.setBlock(lower, standState(DoubleBlockHalf.LOWER, true, false));
        helper.setBlock(upper(lower), standState(DoubleBlockHalf.UPPER, true, false));
    }

    private static boolean isOccupied(GameTestHelper helper, BlockPos lower) {
        return helper.getBlockState(lower).getValue(GuitarStandBlock.HAS_GUITAR)
            && helper.getBlockState(upper(lower)).getValue(GuitarStandBlock.HAS_GUITAR);
    }

    private static InstrumentStorageBlockEntity storage(GameTestHelper helper, BlockPos lower) {
        return (InstrumentStorageBlockEntity) helper.getLevel().getBlockEntity(helper.absolutePos(lower));
    }

    private static BlockPos absolute(GameTestHelper helper, BlockPos pos) { return helper.absolutePos(pos); }

    private static BlockPos upper(BlockPos lower) { return lower.above(); }
}
