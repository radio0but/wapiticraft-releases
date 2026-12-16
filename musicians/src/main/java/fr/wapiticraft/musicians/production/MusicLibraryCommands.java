package fr.wapiticraft.musicians.production;

import com.mojang.brigadier.arguments.StringArgumentType;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

public final class MusicLibraryCommands {
    private static final String KEY = "commands.wapiticraft_musicians.library.";
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    public static final ModConfigSpec CONFIG;
    private static final ModConfigSpec.IntValue QUOTA_MB;
    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        QUOTA_MB = builder.comment("Total storage for imported music in this world (decimal MB).",
            "Zero disables new imports. Lowering the quota does not delete existing songs.")
            .defineInRange("audioLibraryQuotaMb", 500, 0, 100000);
        CONFIG = builder.build();
    }
    private MusicLibraryCommands() {}

    private static TrackStore store(MinecraftServer server) {
        return new TrackStore(server.getWorldPath(LevelResource.ROOT).resolve("wapiticraft-music"));
    }

    public static void prepare(ServerStartedEvent event) {
        try { store(event.getServer()).prepare(); }
        catch (IOException e) {
            org.slf4j.LoggerFactory.getLogger(MusicLibraryCommands.class).warn("Music library unavailable", e);
        }
    }

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("musiclibrary")
            .requires(source -> source.hasPermission(2))
            .executes(ctx -> list(ctx.getSource()))
            .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
            .then(Commands.literal("preview").then(Commands.argument("title", StringArgumentType.greedyString())
                .executes(ctx -> preview(ctx.getSource(), StringArgumentType.getString(ctx, "title")))))
            .then(Commands.literal("stop").executes(ctx -> {
                MusicPreview.stop(ctx.getSource().getPlayerOrException()); return 1;
            }))
            .then(Commands.literal("import").then(Commands.argument("file", StringArgumentType.greedyString())
                .executes(ctx -> run(ctx.getSource(), StringArgumentType.getString(ctx, "file"))))));
    }

    private static int preview(CommandSourceStack source, String name) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!BUSY.compareAndSet(false, true)) { source.sendFailure(Component.translatable(KEY + "busy")); return 0; }
        MinecraftServer server = source.getServer();
        TrackStore trackStore = store(server);
        CompletableFuture.runAsync(() -> {
            try {
                var matches = trackStore.snapshot().tracks().stream().filter(t ->
                    t.id().equals(name) || t.title().equalsIgnoreCase(name)).limit(2).toList();
                if (matches.size() != 1) {
                    server.execute(() -> source.sendFailure(Component.translatable(KEY +
                        (matches.isEmpty() ? "error.missing_track" : "error.ambiguous_track")))); return;
                }
                var track = matches.getFirst();
                var audio = trackStore.audio(track);
                server.execute(() -> {
                    if (!player.hasDisconnected() && !MusicPreview.start(player, track, audio))
                        source.sendFailure(Component.translatable(KEY + "busy"));
                });
            } catch (IOException e) {
                server.execute(() -> source.sendFailure(Component.translatable(KEY + "error.io")));
            } finally { BUSY.set(false); }
        }, net.minecraft.Util.ioPool());
        return 1;
    }

    private static int list(CommandSourceStack source) { return run(source, null); }

    private static int run(CommandSourceStack source, String name) {
        if (!BUSY.compareAndSet(false, true)) {
            source.sendFailure(Component.translatable(KEY + "busy"));
            return 0;
        }
        MinecraftServer server = source.getServer();
        TrackStore trackStore = store(server);
        long quota = QUOTA_MB.get() * 1_000_000L;
        CompletableFuture.runAsync(() -> {
            try {
                if (name == null) {
                    TrackStore.Snapshot snapshot = trackStore.snapshot();
                    server.execute(() -> {
                        source.sendSuccess(() -> Component.translatable(KEY + "usage", snapshot.tracks().size(),
                            String.format(Locale.ROOT, "%.2f", snapshot.bytes() / 1_000_000d), quota / 1_000_000), false);
                        for (TrackStore.Track track : snapshot.tracks().stream().limit(12).toList()) {
                            long seconds = track.milliseconds() / 1000;
                            source.sendSuccess(() -> Component.translatable(KEY + "entry", track.title(),
                                String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)), false);
                        }
                        if (snapshot.tracks().size() > 12) source.sendSuccess(() -> Component.translatable(
                            KEY + "more", snapshot.tracks().size() - 12), false);
                    });
                } else {
                    TrackStore.Import imported = trackStore.importOgg(name, quota);
                    server.execute(() -> source.sendSuccess(() -> Component.translatable(
                        KEY + (imported.alreadyPresent() ? "duplicate" : "imported"), imported.track().title()), false));
                }
            } catch (TrackStore.Rejected e) {
                server.execute(() -> source.sendFailure(Component.translatable(KEY + "error." + e.reason())));
            } catch (IOException e) {
                org.slf4j.LoggerFactory.getLogger(MusicLibraryCommands.class).warn("Music library I/O failed", e);
                server.execute(() -> source.sendFailure(Component.translatable(KEY + "error.io")));
            } finally {
                BUSY.set(false);
            }
        }, net.minecraft.Util.ioPool());
        return 1;
    }
}
