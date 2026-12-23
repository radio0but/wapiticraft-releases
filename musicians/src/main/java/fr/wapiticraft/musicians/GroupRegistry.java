package fr.wapiticraft.musicians;

import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Persistent bands, keyed independently from their owners and shared across dimensions. */
public final class GroupRegistry extends SavedData {
    private static final Factory<GroupRegistry> FACTORY = new Factory<>(GroupRegistry::new, GroupRegistry::load, null);
    private final Map<UUID, Band> bands = new HashMap<>();

    private static final class Band {
        UUID id;
        UUID owner;
        String name;
        final Set<UUID> members = new HashSet<>();
        Band(UUID id, UUID owner, String name) { this.id = id; this.owner = owner; this.name = name; }
    }

    public static GroupRegistry get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "wapiticraft_musicians_groups");
    }

    void claimDemoOwner(UUID owner) {
        boolean changed=false;
        for (Band band:bands.values()) if(band.owner.equals(DemoWorldOwnership.UNCLAIMED)){
            band.owner=owner;changed=true;
        }
        if(changed)setDirty();
    }
    private Band byOwner(UUID owner) {
        return bands.values().stream().filter(b -> b.owner.equals(owner)).findFirst().orElse(null);
    }

    public static boolean hasMember(ServerLevel level, UUID musician) {
        return get(level).bands.values().stream().anyMatch(b -> b.members.contains(musician));
    }

    public static Set<UUID> membersForOwner(ServerLevel level, UUID owner) {
        Band band = get(level).byOwner(owner);
        return band == null ? Set.of() : Set.copyOf(band.members);
    }

    /** Read-only lookup for diagnostics: loads existing data but never creates an empty registry. */
    static Set<UUID> membersForOwnerReadOnly(ServerLevel level, UUID owner) {
        GroupRegistry registry = level.getServer().overworld().getDataStorage()
                .get(FACTORY, "wapiticraft_musicians_groups");
        if (registry == null) return Set.of();
        Band band = registry.byOwner(owner);
        return band == null ? Set.of() : Set.copyOf(band.members);
    }

    public static void onRecruit(ServerPlayer player, MusicianEntity musician) {
        GroupRegistry registry = get(player.serverLevel());
        Band band = registry.byOwner(player.getUUID());
        if (band == null) {
            band = new Band(UUID.randomUUID(), player.getUUID(), player.getGameProfile().getName() + " Band");
            registry.bands.put(band.id, band);
        }
        for (Band other : registry.bands.values()) if (other != band) other.members.remove(musician.getUUID());
        band.members.add(musician.getUUID());
        registry.setDirty();
    }

    public static void onDeath(ServerLevel level, UUID musician) {
        GroupRegistry registry = get(level);
        boolean changed = false;
        for (Band band : registry.bands.values()) changed |= band.members.remove(musician);
        if (changed) registry.setDirty();
    }

    public static void registerCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("musiciansgroup")
            .then(Commands.literal("status").executes(c -> status(c.getSource())))
            .then(Commands.literal("config").requires(source -> source.hasPermission(2))
                .executes(c -> MusicianConfigNetwork.open(c.getSource())))
            .then(Commands.literal("debug").requires(source -> source.hasPermission(2))
                .executes(c -> MusicianDebugCommand.execute(c.getSource(), null))
                .then(Commands.argument("target", EntityArgument.entity())
                    .executes(c -> MusicianDebugCommand.execute(c.getSource(), EntityArgument.getEntity(c, "target")))))
            .then(Commands.literal("rename").then(Commands.argument("name", StringArgumentType.greedyString())
                .executes(c -> rename(c.getSource(), StringArgumentType.getString(c, "name"))))));
    }

    private static int status(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        Band band = get(player.serverLevel()).byOwner(player.getUUID());
        if (band == null) { source.sendFailure(Component.translatable("command.wapiticraft_musicians.group.no_group")); return 0; }
        source.sendSuccess(() -> Component.translatable("command.wapiticraft_musicians.group.status", band.name, band.members.size()), false);
        return 1;
    }

    private static int rename(CommandSourceStack source, String raw) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        GroupRegistry registry = get(player.serverLevel());
        Band band = registry.byOwner(player.getUUID());
        String name = raw.strip();
        if (band == null || name.isEmpty() || name.length() > 32 || name.chars().anyMatch(Character::isISOControl)) {
            source.sendFailure(Component.translatable("command.wapiticraft_musicians.group.invalid_name")); return 0;
        }
        band.name = name;
        registry.setDirty();
        source.sendSuccess(() -> Component.translatable("command.wapiticraft_musicians.group.renamed", name), false);
        return 1;
    }

    private static GroupRegistry load(CompoundTag tag, HolderLookup.Provider provider) {
        GroupRegistry registry = new GroupRegistry();
        ListTag list = tag.getList("Bands", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            if (!entry.hasUUID("Id") || !entry.hasUUID("Owner")) continue;
            String name = entry.getString("Name");
            if (name.isBlank() || name.length() > 32) name = "Band";
            Band band = new Band(entry.getUUID("Id"), entry.getUUID("Owner"), name);
            ListTag members = entry.getList("Members", Tag.TAG_STRING);
            for (int j = 0; j < members.size(); j++) try { band.members.add(UUID.fromString(members.getString(j))); } catch (IllegalArgumentException ignored) { }
            registry.bands.put(band.id, band);
        }
        return registry;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        ListTag list = new ListTag();
        for (Band band : bands.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("Id", band.id); entry.putUUID("Owner", band.owner); entry.putString("Name", band.name);
            ListTag members = new ListTag();
            band.members.forEach(id -> members.add(StringTag.valueOf(id.toString())));
            entry.put("Members", members); list.add(entry);
        }
        tag.put("Bands", list);
        return tag;
    }
}
