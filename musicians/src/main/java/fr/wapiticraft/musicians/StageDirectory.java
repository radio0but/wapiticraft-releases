package fr.wapiticraft.musicians;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class StageDirectory {
    public static final String KEY = "screen.wapiticraft_musicians.stage.";

    private StageDirectory() {}

    static void register(PayloadRegistrar registrar) {
        registrar.playToClient(View.TYPE, View.CODEC, (view, context) -> context.enqueueWork(() ->
                fr.wapiticraft.musicians.client.StageDirectoryScreen.open(view)));
    }

    static void list(ServerPlayer player) {
        var level = player.serverLevel().getServer().overworld();
        var data = ScheduledShowData.get(level);
        var entries = data.stageNames().entrySet().stream()
                .filter(entry -> !StageInstruments.find(level, entry.getKey()).isEmpty())
                .sorted(java.util.Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER)).limit(128)
                .map(entry -> new Row(entry.getKey(), Component.literal(entry.getValue()))).toList();
        PacketDistributor.sendToPlayer(player, new View(true, BlockPos.ZERO, "", entries));
    }

    static void rename(ServerPlayer player, BlockPos pos, String requested) {
        var level = player.serverLevel();
        if (level != level.getServer().overworld() || !level.hasChunkAt(pos)
                || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)) > 36) return;
        var tiles = StageInstruments.tiles(level, pos).stream().sorted().toList();
        String name = requested.strip();
        if (tiles.isEmpty() || name.isEmpty() || name.length() > 40 || name.chars().anyMatch(Character::isISOControl)) return;
        ScheduledShowData.get(level).nameStage(tiles, name);
        open(player, pos);
    }

    static void open(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        var tiles = StageInstruments.tiles(level, pos);
        if (tiles.isEmpty()) return;
        var data = ScheduledShowData.get(level);
        var names = data.stageNames();
        String name = tiles.stream().map(names::get).filter(java.util.Objects::nonNull).findFirst().orElse("");
        var layout = StageInstruments.scan(level, tiles);
        var instruments = layout.instruments().values();
        var seats = layout.seats().values();
        var rows = new java.util.ArrayList<Row>();
        rows.add(new Row(pos, Component.translatable(KEY + "blocks", tiles.size())));
        rows.add(new Row(pos, Component.translatable(KEY + "instruments",
                java.util.Collections.frequency(instruments, StageInstruments.Role.PIANO),
                java.util.Collections.frequency(instruments, StageInstruments.Role.DRUMS),
                java.util.Collections.frequency(instruments, StageInstruments.Role.GUITAR))));
        rows.add(new Row(pos, Component.translatable(KEY + "seats",
                java.util.Collections.frequency(seats, StageInstruments.Role.PIANO),
                java.util.Collections.frequency(seats, StageInstruments.Role.DRUMS))));
        var standing = layout.standing().values();
        rows.add(new Row(pos, Component.translatable(KEY + "standing",
                standing.stream().filter(station -> station.role() == StageInstruments.Role.GUITAR).count(),
                standing.stream().filter(station -> station.role() == StageInstruments.Role.SINGING).count())));
        var bookings = data.stageBookings(tiles);
        if (bookings.isEmpty()) rows.add(new Row(pos, Component.translatable(KEY + "empty_schedule")));
        for (var show : bookings.stream().limit(124).toList()) {
            var real = data.realTime(show);
            long tick = show.scheduledOverworldTick();
            var time = ConcertClock.tickOfDayToHourMinute((int) Math.floorMod(tick, ConcertClock.TICKS_PER_DAY));
            var text = real != null ? Component.literal(real.display()) : Component.translatable(KEY + "minecraft_date",
                    Math.floorDiv(tick, ConcertClock.TICKS_PER_DAY),
                    String.format(java.util.Locale.ROOT, "%02d:%02d", time.hour(), time.minute()));
            rows.add(new Row(pos, text));
        }
        PacketDistributor.sendToPlayer(player, new View(false, pos, name, rows));
    }

    public record Row(BlockPos pos, Component text) {}

    public record View(boolean choosing, BlockPos pos, String name, List<Row> rows) implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID, "stage_directory"));
        static final StreamCodec<RegistryFriendlyByteBuf, View> CODEC = StreamCodec.of((buf, view) -> {
            buf.writeBoolean(view.choosing());
            buf.writeBlockPos(view.pos());
            buf.writeUtf(view.name(), 40);
            buf.writeVarInt(view.rows().size());
            for (Row row : view.rows()) {
                buf.writeBlockPos(row.pos());
                ComponentSerialization.STREAM_CODEC.encode(buf, row.text());
            }
        }, buf -> {
            boolean choosing = buf.readBoolean();
            BlockPos pos = buf.readBlockPos();
            String name = buf.readUtf(40);
            int count = buf.readVarInt();
            if (count < 0 || count > 128) throw new IllegalArgumentException("Invalid stage row count");
            var rows = new java.util.ArrayList<Row>(count);
            for (int i = 0; i < count; i++)
                rows.add(new Row(buf.readBlockPos(), ComponentSerialization.STREAM_CODEC.decode(buf)));
            return new View(choosing, pos, name, List.copyOf(rows));
        });
        @Override public Type<View> type() { return TYPE; }
    }
}
