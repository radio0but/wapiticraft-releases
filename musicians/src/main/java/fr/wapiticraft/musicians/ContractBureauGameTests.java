package fr.wapiticraft.musicians;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Musicians.ID)
@PrefixGameTestTemplate(false)
public final class ContractBureauGameTests {
    private ContractBureauGameTests() {}

    @GameTest(template = "empty")
    public static void bureauPersistsOriginalAndCopiesKeepCanonicalIdentity(GameTestHelper helper) {
        BlockPos pos = new BlockPos(2, 1, 2);
        helper.setBlock(pos, MusicianRegistry.CONTRACT_BUREAU.get().defaultBlockState());
        if (!(helper.getLevel().getBlockEntity(helper.absolutePos(pos)) instanceof ContractBureauBlockEntity bureau)) {
            helper.fail("Contract Bureau block must create its block entity");
            return;
        }

        ItemStack original = new ItemStack(MusicianRegistry.PERFORMANCE_CONTRACT.get());
        UUID canonical = ContractIdentity.getOrCreateOriginal(original);
        if (!bureau.setOriginal(original) || !bureau.hasOriginal()
                || !canonical.equals(ContractIdentity.canonicalId(bureau.original()).orElse(null))) {
            helper.fail("Bureau did not retain the authored original contract");
            return;
        }

        var registries = helper.getLevel().registryAccess();
        var saved = bureau.saveWithoutMetadata(registries);
        ContractBureauBlockEntity restored = new ContractBureauBlockEntity(helper.absolutePos(pos),
                MusicianRegistry.CONTRACT_BUREAU.get().defaultBlockState());
        restored.loadAdditional(saved, registries);
        if (!restored.hasOriginal()
                || !canonical.equals(ContractIdentity.canonicalId(restored.original()).orElse(null))
                || ContractIdentity.isCopy(restored.original())) {
            helper.fail("Original identity or original/copy marker did not survive block entity save/load");
            return;
        }

        long scheduled = ConcertClock.absoluteOverworldTick(3L, 19, 30);
        var originalBeforePrinting = restored.original().save(registries);
        java.util.List<ItemStack> copies = PerformanceContractItem.createTwoDatedCopies(restored.original(), scheduled);
        if (copies.size() != 2) {
            helper.fail("The bureau copy action must produce at least two paper copies");
            return;
        }
        ItemStack first = copies.get(0);
        ItemStack second = copies.get(1);
        for (ItemStack copy : new ItemStack[] { first, second }) {
            if (!ContractIdentity.isCopy(copy)
                    || !canonical.equals(ContractIdentity.canonicalId(copy).orElse(null))
                    || !hasExpectedCopyLore(copy)
                    || copy.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME) == null) {
                helper.fail("A dated paper copy must retain its canonical identity and visible schedule lore");
                return;
            }
        }
        if (!originalBeforePrinting.equals(restored.original().save(registries))) {
            helper.fail("Printing copies must not mutate the stored original contract item");
            return;
        }
        if (first == second || first == restored.original() || second == restored.original()) {
            helper.fail("Paper copies must be distinct physical item stacks");
            return;
        }
        long copyTarget = ConcertClock.absoluteOverworldTick(3L, 19, 30);
        ScheduledShowData shows = new ScheduledShowData();
        UUID owner = UUID.randomUUID();
        ScheduledShowData.Show originalShow = shows.scheduleIfAbsent(canonical, owner, copyTarget, 3, 0L);
        ScheduledShowData.Show copyShow = shows.scheduleIfAbsent(
                ContractIdentity.canonicalId(first).orElseThrow(), UUID.randomUUID(), copyTarget, 3, 0L);
        if (!originalShow.showId().equals(copyShow.showId()) || ScheduledShowData.showCount(shows) != 1) {
            helper.fail("A dated copy must resolve to the one original show instead of creating another");
            return;
        }
        ItemStack persistedCopy = ItemStack.parse(registries, first.save(registries)).orElse(ItemStack.EMPTY);
        if (!ContractIdentity.isCopy(persistedCopy)
                || !canonical.equals(ContractIdentity.canonicalId(persistedCopy).orElse(null))
                || !hasExpectedCopyLore(persistedCopy)) {
            helper.fail("Dated copy identity and visible schedule information must survive item save/load");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void bureauPaperSlotClicksAndIssuesOneOriginal(GameTestHelper helper) {
        BlockPos pos = new BlockPos(2, 1, 2);
        helper.setBlock(pos, MusicianRegistry.CONTRACT_BUREAU.get().defaultBlockState());
        var level = helper.getLevel();
        var bureau = (ContractBureauBlockEntity) level.getBlockEntity(helper.absolutePos(pos));
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "BureauTester"));
        var menu = new ContractBureauMenu(1, player.getInventory(), bureau);

        menu.setCarried(new ItemStack(Items.STICK));
        menu.clicked(0, 0, ClickType.PICKUP, player);
        helper.assertTrue(!bureau.hasPaper() && menu.getCarried().is(Items.STICK), "Input must reject non-paper");
        menu.setCarried(new ItemStack(Items.PAPER, 2));
        menu.clicked(0, 0, ClickType.PICKUP, player);
        helper.assertTrue(bureau.hasPaper() && menu.getCarried().getCount() == 1, "Click must deposit exactly one sheet");
        menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(!bureau.hasPaper() && player.getInventory().countItem(Items.PAPER) == 1,
                "Shift-clicking input must return the sheet");

        player.getInventory().setItem(9, new ItemStack(Items.PAPER, 3));
        menu.clicked(1, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(bureau.hasPaper() && player.getInventory().getItem(9).getCount() == 2,
                "Shift-clicking inventory must deposit exactly one sheet");
        var saved = bureau.saveWithoutMetadata(level.registryAccess());
        var restored = new ContractBureauBlockEntity(helper.absolutePos(pos), bureau.getBlockState());
        restored.loadAdditional(saved, level.registryAccess());
        helper.assertTrue(restored.hasPaper(), "Deposited paper must survive a reload");

        ContractBureauNetwork.createOriginal(player, bureau);
        var identity = ContractIdentity.canonicalId(bureau.original());
        helper.assertTrue(identity.isPresent() && !bureau.hasPaper(), "Issuing must consume paper and assign an identity");
        ContractBureauNetwork.createOriginal(player, bureau);
        helper.assertTrue(identity.equals(ContractIdentity.canonicalId(bureau.original())),
                "Repeated issuing must retain the original identity");
        menu.clicked(1, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(!bureau.hasPaper() && player.getInventory().countItem(Items.PAPER) == 3,
                "An occupied Bureau must preserve all player paper");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void bureauAcceptsBlankContractsAndReturnsTheIssuedOriginal(GameTestHelper helper) {
        BlockPos pos = new BlockPos(2, 1, 2);
        helper.setBlock(pos, MusicianRegistry.CONTRACT_BUREAU.get().defaultBlockState());
        var level = helper.getLevel();
        var bureau = (ContractBureauBlockEntity) level.getBlockEntity(helper.absolutePos(pos));
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "BlankTester"));
        var menu = new ContractBureauMenu(1, player.getInventory(), bureau);
        var contract = MusicianRegistry.PERFORMANCE_CONTRACT.get();
        menu.setCarried(new ItemStack(contract, 2));
        menu.clicked(0, 0, ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().getCount() == 1 && menu.getSlot(0).getItem().is(contract),
                "A blank contract must occupy the input with the second blank left on the cursor");
        menu.clicked(1, 0, ClickType.PICKUP, player);
        ContractBureauNetwork.createOriginal(player, bureau);
        var id = ContractIdentity.canonicalId(bureau.original()).orElseThrow();
        menu.clicked(1, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(id.equals(ContractIdentity.canonicalId(bureau.original()).orElse(null))
                && player.getInventory().countItem(contract) == 1, "An occupied slot must preserve both contracts");
        menu.clicked(0, 0, ClickType.PICKUP, player);
        helper.assertTrue(menu.getSlot(0).getItem().isEmpty() && menu.getCarried().getCount() == 1
                && id.equals(ContractIdentity.canonicalId(menu.getCarried()).orElse(null)),
                "Normal pickup must return the issued original with its identity");
        menu.clicked(0, 0, ClickType.PICKUP, player);
        ContractBureauNetwork.createOriginal(player, bureau);
        menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(!bureau.hasOriginal() && menu.getSlot(0).getItem().isEmpty()
                && player.getInventory().countItem(contract) == 2
                && player.getInventory().items.stream().filter(stack -> id.equals(ContractIdentity.canonicalId(stack)
                        .orElse(null))).mapToInt(ItemStack::getCount).sum() == 1,
                "Restoring and quick-moving the original must return exactly one item with the same identity");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void bureauRestoresOldOriginalAndAcceptsDatedCopy(GameTestHelper helper) {
        BlockPos pos = new BlockPos(2, 1, 2);
        helper.setBlock(pos, MusicianRegistry.CONTRACT_BUREAU.get().defaultBlockState());
        var level = helper.getLevel();
        var bureau = (ContractBureauBlockEntity) level.getBlockEntity(helper.absolutePos(pos));
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "LegacyTester"));
        var menu = new ContractBureauMenu(1, player.getInventory(), bureau);
        ItemStack old = new ItemStack(MusicianRegistry.PERFORMANCE_CONTRACT.get());
        UUID id = ContractIdentity.getOrCreateOriginal(old);
        var legacy = new net.minecraft.nbt.CompoundTag();
        legacy.put("OriginalContract", old.save(level.registryAccess()));
        bureau.loadAdditional(legacy, level.registryAccess());
        helper.assertTrue(id.equals(ContractIdentity.canonicalId(menu.getSlot(0).getItem()).orElse(null)),
                "Old OriginalContract data must appear in the input slot");
        menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(menu.getSlot(0).getItem().isEmpty() && player.getInventory().items.stream()
                .anyMatch(stack -> id.equals(ContractIdentity.canonicalId(stack).orElse(null))),
                "The migrated original must be retrievable");
        ItemStack copy = PerformanceContractItem.datedCopy(old, ConcertClock.absoluteOverworldTick(3L, 19, 30));
        player.getInventory().setItem(9, copy.copy());
        menu.clicked(1, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(player.getInventory().getItem(9).isEmpty()
                && ItemStack.matches(copy, menu.getSlot(0).getItem()), "A dated copy must enter the Bureau intact");
        ContractBureauNetwork.createOriginal(player, bureau);
        menu.clicked(0, 0, ClickType.PICKUP, player);
        helper.assertTrue(ItemStack.matches(copy, menu.getCarried()) && menu.getSlot(0).getItem().isEmpty()
                && player.getInventory().countItem(MusicianRegistry.PERFORMANCE_CONTRACT.get()) == 1,
                "A deposited copy must retain its identity, date and copy flag and never mint an original");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void bureauArchiveMigratesDeduplicatesAndPersistsPerDesk(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        var state = MusicianRegistry.CONTRACT_BUREAU.get().defaultBlockState();
        BlockPos pos = new BlockPos(2, 1, 2);
        var desk = new ContractBureauBlockEntity(pos, state);
        var old = new ItemStack(MusicianRegistry.PERFORMANCE_CONTRACT.get());
        UUID oldId = ContractIdentity.getOrCreateOriginal(old);
        var oldSave = new net.minecraft.nbt.CompoundTag();
        oldSave.put("OriginalContract", old.save(registries));
        desk.loadAdditional(oldSave, registries);
        helper.assertTrue(desk.archivedContracts().equals(java.util.List.of(oldId)),
                "A legacy desk must index its stored original exactly once");
        desk.removeOriginal();
        helper.assertTrue(desk.setOriginal(old), "The original can return to the same desk");
        desk.removeOriginal();
        var second = new ItemStack(MusicianRegistry.PERFORMANCE_CONTRACT.get());
        UUID secondId = ContractIdentity.getOrCreateOriginal(second);
        helper.assertTrue(desk.setOriginal(second), "Desk must accept the second original");
        desk.removeOriginal();
        var save = desk.saveWithoutMetadata(registries);
        var reopened = new ContractBureauBlockEntity(pos, state);
        reopened.loadAdditional(save, registries);
        helper.assertTrue(!reopened.hasOriginal() && reopened.archivedContracts().equals(java.util.List.of(oldId, secondId)),
                "Reloading an empty desk must preserve both distinct IDs in insertion order");
        var other = new ContractBureauBlockEntity(pos.offset(1, 0, 0), state);
        helper.assertTrue(other.archivedContracts().isEmpty(), "Another desk must have an independent archive");
        helper.succeed();
    }

    private static boolean hasExpectedCopyLore(ItemStack stack) {
        var lore = stack.get(net.minecraft.core.component.DataComponents.LORE);
        if (lore == null || lore.lines().size() != 2) return false;
        var schedule = lore.lines().get(0).getContents();
        var warning = lore.lines().get(1).getContents();
        return schedule instanceof net.minecraft.network.chat.contents.TranslatableContents scheduleLine
                && scheduleLine.getKey().equals("item.wapiticraft_musicians.performance_contract.copy_schedule")
                && java.util.Arrays.equals(scheduleLine.getArgs(), new Object[] { "3", "19", "30" })
                && warning instanceof net.minecraft.network.chat.contents.TranslatableContents warningLine
                && warningLine.getKey().equals("item.wapiticraft_musicians.performance_contract.copy_may_be_outdated");
    }
}
