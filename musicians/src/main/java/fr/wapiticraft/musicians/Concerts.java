package fr.wapiticraft.musicians;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import fr.wapiticraft.tools.api.GuitarInstruments;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Small, server-authoritative concert prototype. It never generates emeralds. */
public final class Concerts {
    private Concerts() {}

    public static void registerCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("musiciansconcert")
            .requires(source -> source.hasPermission(2))
            .then(Commands.literal("start").then(Commands.argument("price", IntegerArgumentType.integer(0, 64))
                .executes(c -> start(c.getSource(), IntegerArgumentType.getInteger(c, "price")))))
            .then(Commands.literal("status").executes(c -> status(c.getSource())))
            .then(Commands.literal("assign").executes(c -> assign(c.getSource())))
            .then(Commands.literal("unassign").executes(c -> unassign(c.getSource())))
            .then(Commands.literal("stop").executes(c -> stop(c.getSource())))
            .then(Commands.literal("collect").executes(c -> collect(c.getSource()))));
    }

    private static MusicianEntity nearbyMusician(ServerPlayer player) {
        return player.serverLevel().getEntitiesOfClass(MusicianEntity.class, player.getBoundingBox().inflate(5), MusicianEntity::isRecruited)
            .stream().min(java.util.Comparator.comparingDouble(player::distanceToSqr)).orElse(null);
    }

    /** Assigns a real Toolkit guitar, without starting music or synthesizing audio. */
    private static int assign(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        MusicianEntity musician = nearbyMusician(player);
        if (musician == null || !GuitarInstruments.isGuitar(player.getMainHandItem())) {
            source.sendFailure(Component.translatable("command.wapiticraft_musicians.concert.assign.no_guitar_or_musician")); return 0;
        }
        if (!musician.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()) {
            source.sendFailure(Component.translatable("command.wapiticraft_musicians.concert.assign.hands_occupied")); return 0;
        }
        ItemStack instrument = player.getMainHandItem().copyWithCount(1);
        if (!player.getAbilities().instabuild) player.getMainHandItem().shrink(1);
        musician.setItemSlot(EquipmentSlot.MAINHAND, instrument);
        musician.setDropChance(EquipmentSlot.MAINHAND, 1.0f);
        source.sendSuccess(() -> Component.translatable("command.wapiticraft_musicians.concert.assign.success"), false);
        return 1;
    }

    private static int unassign(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        MusicianEntity musician = nearbyMusician(player);
        if (musician == null || !GuitarInstruments.isGuitar(musician.getItemBySlot(EquipmentSlot.MAINHAND))) {
            source.sendFailure(Component.translatable("command.wapiticraft_musicians.concert.unassign.none")); return 0;
        }
        ItemStack instrument = musician.getItemBySlot(EquipmentSlot.MAINHAND).copy();
        musician.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        player.getInventory().add(instrument);
        if (!instrument.isEmpty()) player.drop(instrument, false);
        source.sendSuccess(() -> Component.translatable("command.wapiticraft_musicians.concert.unassign.success"), false);
        return 1;
    }

    private static int start(CommandSourceStack source, int price) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ConcertData data = ConcertData.get(source.getLevel());
        if (data.active || data.revenue > 0) {
            source.sendFailure(Component.translatable("command.wapiticraft_musicians.concert.start.already_active_or_unclaimed"));
            return 0;
        }
        data.owner = player.getUUID();
        data.stage = player.blockPosition();
        data.price = price;
        data.spectators.clear();
        data.active = true;
        data.setDirty();
        source.sendSuccess(() -> Component.translatable("command.wapiticraft_musicians.concert.start.success", price), false);
        return 1;
    }

    private static boolean allowed(CommandSourceStack source, ConcertData data) {
        return source.getEntity() instanceof ServerPlayer player && player.getUUID().equals(data.owner);
    }

    private static int status(CommandSourceStack source) {
        ConcertData data = ConcertData.get(source.getLevel());
        source.sendSuccess(() -> Component.translatable("command.wapiticraft_musicians.concert.status",
                Component.translatable(data.active ? "command.wapiticraft_musicians.concert.state.active" : "command.wapiticraft_musicians.concert.state.stopped"),
                data.spectators.size(), data.revenue), false);
        return 1;
    }

    private static int stop(CommandSourceStack source) {
        ConcertData data = ConcertData.get(source.getLevel());
        if (!allowed(source, data)) { source.sendFailure(Component.translatable("command.wapiticraft_musicians.concert.stop.not_owner")); return 0; }
        data.active = false;
        data.setDirty();
        source.sendSuccess(() -> Component.translatable("command.wapiticraft_musicians.concert.stop.success"), false);
        return 1;
    }

    private static int collect(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ConcertData data = ConcertData.get(source.getLevel());
        if (!allowed(source, data)) { source.sendFailure(Component.translatable("command.wapiticraft_musicians.concert.collect.not_owner")); return 0; }
        ServerPlayer player = source.getPlayerOrException();
        int amount = data.revenue;
        data.revenue = 0;
        data.setDirty();
        while (amount > 0) {
            int count = Math.min(64, amount);
            ItemStack stack = new ItemStack(Items.EMERALD, count);
            player.getInventory().add(stack);
            if (!stack.isEmpty()) player.drop(stack, false);
            amount -= count;
        }
        source.sendSuccess(() -> Component.translatable("command.wapiticraft_musicians.concert.collect.success"), false);
        return 1;
    }

    public static void tick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 100 != 0) return;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            ConcertData data = ConcertData.get(level);
            if (!data.active || data.stage == null || !level.hasChunkAt(data.stage)) continue;
            AABB area = new AABB(data.stage).inflate(24);
            for (Villager villager : level.getEntitiesOfClass(Villager.class, area, v -> v.isAlive() && !v.isBaby())) {
                if (data.spectators.contains(villager.getUUID())) {
                    if (villager.distanceToSqr(data.stage.getX() + .5, data.stage.getY(), data.stage.getZ() + .5) > 64)
                        villager.getNavigation().moveTo(data.stage.getX() + .5, data.stage.getY(), data.stage.getZ() + .5, .8);
                    continue;
                }
                if (data.spectators.size() >= 16) continue;
                SimpleContainer inv = villager.getInventory();
                int emeralds = 0;
                for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(Items.EMERALD)) emeralds += inv.getItem(i).getCount();
                if (emeralds < data.price) continue;
                if (villager.distanceToSqr(data.stage.getX() + .5, data.stage.getY(), data.stage.getZ() + .5) > 16) {
                    villager.getNavigation().moveTo(data.stage.getX() + .5, data.stage.getY(), data.stage.getZ() + .5, .8);
                    continue;
                }
                int remaining = data.price;
                for (int i = 0; i < inv.getContainerSize() && remaining > 0; i++) {
                    ItemStack stack = inv.getItem(i);
                    if (!stack.is(Items.EMERALD)) continue;
                    int removed = Math.min(remaining, stack.getCount());
                    inv.removeItem(i, removed);
                    remaining -= removed;
                }
                data.revenue += data.price;
                data.spectators.add(villager.getUUID());
                data.setDirty();
            }
        }
    }

    static final class ConcertData extends SavedData {
        private static final Factory<ConcertData> FACTORY = new Factory<>(ConcertData::new, ConcertData::load, null);
        boolean active;
        BlockPos stage;
        UUID owner;
        int price, revenue;
        final Set<UUID> spectators = new HashSet<>();
        static ConcertData get(ServerLevel level) { return level.getDataStorage().computeIfAbsent(FACTORY, "wapiticraft_musicians_concert"); }
        static ConcertData load(CompoundTag tag, HolderLookup.Provider provider) {
            ConcertData data = new ConcertData();
            data.active = tag.getBoolean("Active");
            if (tag.contains("Stage")) data.stage = BlockPos.of(tag.getLong("Stage"));
            if (tag.hasUUID("Owner")) data.owner = tag.getUUID("Owner");
            data.price = Math.max(0, Math.min(64, tag.getInt("Price")));
            data.revenue = Math.max(0, tag.getInt("Revenue"));
            ListTag list = tag.getList("Spectators", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) try { data.spectators.add(UUID.fromString(list.getString(i))); } catch (IllegalArgumentException ignored) { }
            if (data.stage == null || data.owner == null) data.active = false;
            return data;
        }
        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
            tag.putBoolean("Active", active);
            if (stage != null) tag.putLong("Stage", stage.asLong());
            if (owner != null) tag.putUUID("Owner", owner);
            tag.putInt("Price", price); tag.putInt("Revenue", revenue);
            ListTag list = new ListTag();
            spectators.forEach(id -> list.add(StringTag.valueOf(id.toString())));
            tag.put("Spectators", list);
            return tag;
        }
    }
}
