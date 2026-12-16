package fr.wapiticraft.musicians;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.*;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

final class BandCommands {
    private static final String KEY = "commands.wapiticraft_musicians.band.";
    private BandCommands() {}
    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("musicband")
            .executes(BandCommands::list)
            .then(Commands.literal("list").executes(BandCommands::list))
            .then(Commands.literal("create").then(Commands.argument("name", StringArgumentType.string())
                .then(Commands.argument("genre", StringArgumentType.greedyString()).executes(BandCommands::create))))
            .then(Commands.literal("inspect").then(Commands.argument("band", UuidArgument.uuid()).executes(BandCommands::inspect)))
            .then(Commands.literal("archive").then(Commands.argument("band", UuidArgument.uuid()).executes(BandCommands::archive)))
            .then(Commands.literal("assign").then(Commands.argument("band", UuidArgument.uuid())
                .then(Commands.argument("musician", EntityArgument.entity())
                    .then(Commands.argument("role", StringArgumentType.word())
                        .suggests((ctx, picks) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                            java.util.Arrays.stream(MusicalSkill.values()).map(MusicalSkill::id), picks))
                        .executes(BandCommands::assign)))))
            .then(Commands.literal("remove").then(Commands.argument("band", UuidArgument.uuid())
                .then(Commands.argument("member", UuidArgument.uuid()).executes(BandCommands::remove)))));
    }
    private static int list(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        var source = ctx.getSource();
        var list = BandRegistry.get(source.getLevel()).owned(source.getPlayerOrException().getUUID());
        source.sendSuccess(() -> Component.translatable(KEY + "count", list.size()), false);
        for (var band : list) line(source, band);
        return list.size();
    }
    private static int inspect(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        var source = ctx.getSource();
        var registry = BandRegistry.get(source.getLevel());
        var band = registry.find(source.getPlayerOrException().getUUID(), UuidArgument.getUuid(ctx, "band"));
        if (band.isEmpty()) return fail(source, "missing");
        line(source, band.get());
        for (var member : band.get().members()) source.sendSuccess(() -> Component.translatable(KEY + "member",
            member.name(), Component.translatable(member.role().translationKey()), copyId(member.id())), false);
        source.sendSuccess(() -> Component.translatable(KEY + "history", band.get().history().size()), false);
        return 1;
    }
    private static MutableComponent copyId(UUID id) {
        return Component.literal(id.toString()).withStyle(s -> s.withClickEvent(new ClickEvent(
            ClickEvent.Action.COPY_TO_CLIPBOARD, id.toString())));
    }
    private static void line(CommandSourceStack source, BandRegistry.Band band) {
        source.sendSuccess(() -> Component.translatable(KEY + (band.archived() ? "archived" : "line"),
            band.name(), band.genre(), band.members().size(), copyId(band.id())), false);
    }
    private static int create(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        var source = ctx.getSource();
        var owner = source.getPlayerOrException().getUUID();
        try {
            var band = BandRegistry.get(source.getLevel()).create(owner, StringArgumentType.getString(ctx, "name"),
                StringArgumentType.getString(ctx, "genre"), source.getServer().overworld().getGameTime());
            line(source, band); return 1;
        } catch (IllegalArgumentException e) { return fail(source, e.getMessage()); }
    }
    private static int archive(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        var source = ctx.getSource();
        var owner = source.getPlayerOrException().getUUID();
        try {
            line(source, BandRegistry.get(source.getLevel()).archive(owner, UuidArgument.getUuid(ctx, "band"),
                source.getServer().overworld().getGameTime()));
            return 1;
        } catch (IllegalArgumentException e) { return fail(source, e.getMessage()); }
    }
    private static int assign(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        var source = ctx.getSource();
        var player = source.getPlayerOrException();
        if (!(EntityArgument.getEntity(ctx, "musician") instanceof MusicianEntity musician) ||
            !musician.isAlive() || !musician.isRecruited() ||
            !GroupRegistry.membersForOwner(source.getLevel(), player.getUUID()).contains(musician.getUUID()))
            return fail(source, "not_recruited");
        MusicalSkill role;
        try { role = MusicalSkill.valueOf(StringArgumentType.getString(ctx, "role").toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException e) { return fail(source, "role"); }
        if (MusicianProfiles.skill(musician, role) <= 0) return fail(source, "unskilled");
        try {
            line(source, BandRegistry.get(source.getLevel()).assign(player.getUUID(), UuidArgument.getUuid(ctx, "band"),
                musician.getUUID(), musician.getName().getString(), role, source.getServer().overworld().getGameTime()));
            return 1;
        } catch (IllegalArgumentException e) { return fail(source, e.getMessage()); }
    }
    private static int remove(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        var source = ctx.getSource();
        var player = source.getPlayerOrException();
        try {
            line(source, BandRegistry.get(source.getLevel()).remove(player.getUUID(), UuidArgument.getUuid(ctx, "band"),
                UuidArgument.getUuid(ctx, "member"), source.getServer().overworld().getGameTime()));
            return 1;
        } catch (IllegalArgumentException e) { return fail(source, e.getMessage()); }
    }
    private static int fail(CommandSourceStack source, String reason) {
        source.sendFailure(Component.translatable(KEY + reason)); return 0;
    }
}
