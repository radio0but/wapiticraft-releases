package fr.wapiticraft.musicians;

import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = Musicians.ID, bus = EventBusSubscriber.Bus.MOD)
public record ContractDocument(Component edition, Component date, Component status) implements CustomPacketPayload {
    public static final String KEY = "document.wapiticraft_musicians.contract.";
    private static final Type<ContractDocument> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            Musicians.ID, "read_contract"));
    private static final StreamCodec<RegistryFriendlyByteBuf, ContractDocument> CODEC = StreamCodec.composite(
            ComponentSerialization.STREAM_CODEC, ContractDocument::edition,
            ComponentSerialization.STREAM_CODEC, ContractDocument::date,
            ComponentSerialization.STREAM_CODEC, ContractDocument::status, ContractDocument::new);

    @Override
    public Type<ContractDocument> type() { return TYPE; }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT) {
                fr.wapiticraft.musicians.client.ContractDocumentScreen.open(payload);
            }
        }));
    }

    static void open(ServerPlayer player, ItemStack contract, UUID id) {
        boolean copy = ContractIdentity.isCopy(contract);
        Component date = Component.translatable(KEY + "undated");
        Component status = Component.translatable(KEY + "pending");
        var level = player.serverLevel();
        var data = ScheduledShowData.get(level);
        var show = data.findByContract(id).orElse(null);
        if (show != null) {
            var clock = ConcertClock.forServer(level.getServer());
            show = clock.assessAndRecord(data, show, clock.snapshot(level)).show();
            status = Component.translatable(KEY + (show.status() == ScheduledShowData.Status.SCHEDULED
                    ? "scheduled" : show.status() == ScheduledShowData.Status.SHORTENED ? "shortened" : show.status() == ScheduledShowData.Status.FINISHED ? "finished" : show.status() == ScheduledShowData.Status.STARTED ? "started" : show.status() == ScheduledShowData.Status.CANCELLED ? "cancelled" : "reschedule"));
            long tick = show.scheduledOverworldTick();
            var time = ConcertClock.tickOfDayToHourMinute((int)Math.floorMod(tick, ConcertClock.TICKS_PER_DAY));
            date = Component.translatable(KEY + "date", Long.toString(Math.floorDiv(tick, ConcertClock.TICKS_PER_DAY)),
                    String.format(java.util.Locale.ROOT, "%02d:%02d", time.hour(), time.minute()));
        }
        if (show != null && data.realTime(show) != null)
            date = Component.translatable(KEY + "real_date", data.realTime(show).display());
        if (copy) {
            var lines = contract.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
            date = lines.stream().filter(line -> line.getContents() instanceof TranslatableContents translation
                            && (translation.getKey().equals("item.wapiticraft_musicians.performance_contract.copy_schedule")
                            || translation.getKey().equals(KEY + "real_date")))
                    .findFirst().orElse(Component.translatable(KEY + "undated"));
        }
        var end = copy ? contract.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents translation
                        && translation.getKey().equals(ShowEndTime.KEY)).findFirst().orElse(Component.empty())
                : ShowEndTime.label(level, data, show);
        if (!end.getString().isEmpty()) status = status.copy().append("\n").append(end);
        var stage = data.stage(id);
        if (stage != null) {
            var names = data.stageNames();
            String name = StageInstruments.tiles(level.getServer().overworld(), stage).stream()
                    .map(names::get).filter(java.util.Objects::nonNull).findFirst().orElse(names.get(stage));
            if (name != null) status = status.copy().append("\n").append(Component.translatable(KEY + "stage", name));
        }
        if (data.hasWarpTime(id)) status = status.copy().append("\n").append(Component.translatable(KEY + "warp"));
        PacketDistributor.sendToPlayer(player, new ContractDocument(
                Component.translatable(KEY + (copy ? "copy" : "original")), date, status));
    }
}
