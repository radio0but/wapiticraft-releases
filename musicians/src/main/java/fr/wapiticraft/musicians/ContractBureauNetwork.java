package fr.wapiticraft.musicians;
import net.minecraft.network.chat.Component;

import java.util.Optional;
import java.util.UUID;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server-authoritative actions and display snapshot for the Contract Bureau. */
public final class ContractBureauNetwork {
    private static final String KEY = "screen.wapiticraft_musicians.contract_bureau.";
    private static final Map<UUID, Long> LAST_REFRESH_TICK = new HashMap<>();

    private ContractBureauNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("11");
        ShowLiveInput.register(registrar);
        StageDirectory.register(registrar);
        BandBookingMenu.register(registrar);
        registrar
                .playToServer(Request.TYPE, Request.CODEC,
                        (payload, context) -> context.enqueueWork(() -> handle(context, payload)))
                .playToClient(Snapshot.TYPE, Snapshot.CODEC, (payload, context) -> context.enqueueWork(() -> {
                    if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
                        fr.wapiticraft.musicians.client.ContractBureauScreen.open(payload);
                }));
    }

    public static void open(ServerPlayer player, BlockPos pos) {
        if (!isValidBureau(player, player.serverLevel(), pos)) return;
        ContractBureauBlockEntity bureau = (ContractBureauBlockEntity) player.serverLevel().getBlockEntity(pos);
        var provider = new net.minecraft.world.SimpleMenuProvider(
                (id, inventory, viewer) -> new ContractBureauMenu(id, inventory, bureau),
                net.minecraft.network.chat.Component.translatable(KEY + "title"));
        if (player.openMenu(provider).isPresent()) {
            LAST_REFRESH_TICK.put(player.getUUID(), player.serverLevel().getGameTime());
            sendSnapshot(player, pos, "");
        }
    }

    private static void handle(IPayloadContext context, Request request) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        ServerLevel level = player.serverLevel();
        BlockPos pos = request.pos();
        if (request.action() == Action.NAME_STAGE) {
            StageDirectory.rename(player, pos, request.zone());
            return;
        }
        if (!(player.containerMenu instanceof ContractBureauMenu menu) || menu.containerId != request.menuId()
                || !menu.isAt(pos) || !menu.stillValid(player) || !isValidBureau(player, level, pos)) return;
        if (request.action() == Action.REFRESH) {
            long nowTick = level.getGameTime();
            long previous = LAST_REFRESH_TICK.getOrDefault(player.getUUID(), Long.MIN_VALUE);
            if (previous != Long.MIN_VALUE && nowTick - previous < 20L) return;
            LAST_REFRESH_TICK.put(player.getUUID(), nowTick);
            sendSnapshot(player, pos, "");
            return;
        }
        ContractBureauBlockEntity bureau = (ContractBureauBlockEntity) level.getBlockEntity(pos);
        if (request.action() == Action.READ_ORIGINAL) {
            var entries = bureau.archivedContracts();
            int index = request.day();
            if (request.revision() == bureau.archiveRevision() && index >= 0 && index < entries.size()) {
                ContractDocument.open(player, ItemStack.EMPTY, entries.get(index));
            }
            return;
        }
        String status;
        switch (request.action()) {
            case CREATE_ORIGINAL -> status = createOriginal(player, bureau);
            case PROGRAM_REAL -> status = programReal(player, level, bureau, request.localDate(), request.zone());
            case PROGRAM -> status = program(player, level, bureau, request.day(), request.hour(), request.minute());
            case CANCEL -> {
                var id = ContractIdentity.canonicalId(bureau.original());
                status = id.filter(value -> value.equals(request.contract()))
                        .filter(value -> ScheduledShowData.get(level).cancel(value, player.getUUID()))
                        .isPresent() ? KEY + "show_status.cancelled" : KEY + "status.cancel_failed";
            }
            case PURGE -> {
                bureau.purgeCancelled(ScheduledShowData.get(level), player.getUUID());
                status = "";
            }
            case LIVE_MODE, START_LIVE, FINISH_LIVE -> {
                var id = ContractIdentity.canonicalId(bureau.original());
                boolean updated = id.filter(contract -> switch (request.action()) {
                    case LIVE_MODE -> ScheduledShowData.get(level).setLive(contract, player.getUUID());
                    case START_LIVE -> ShowLiveInput.begin(player, contract, pos);
                    case FINISH_LIVE -> ShowLiveInput.end(player, contract);
                    default -> false;
                }).isPresent();
                status = KEY + (!updated ? "live_unavailable" : switch (request.action()) {
                    case LIVE_MODE -> "live_saved";
                    case START_LIVE -> "live_on";
                    default -> "show_status.finished";
                });
            }
            case SET_LIVE_MINUTES -> {
                var data = ScheduledShowData.get(level);
                status = ContractIdentity.canonicalId(bureau.original())
                        .filter(id -> data.setLiveMinutes(id, player.getUUID(), request.day())).isPresent()
                        ? KEY + "duration_saved" : KEY + "duration_invalid";
            }
            case TOGGLE_WARP -> {
                var data = ScheduledShowData.get(level);
                status = ContractIdentity.canonicalId(bureau.original())
                        .filter(id -> data.toggleWarpTime(id, player.getUUID())).isPresent() ? "" : KEY + "warp_unavailable";
            }
            case SET_MIDI -> {
                String name = request.zone();
                var id = ContractIdentity.canonicalId(bureau.original());
                status = ShowMidiPlayback.file(level.getServer(), name) != null && id.filter(value ->
                        ScheduledShowData.get(level).setMidiFile(value, player.getUUID(), name)).isPresent()
                        ? KEY + "midi_saved" : KEY + "midi_invalid";
            }
            case LIST_STAGES -> {
                StageDirectory.list(player);
                return;
            }
            case LINK_NAMED_STAGE -> {
                var overworld = level.getServer().overworld();
                var data = ScheduledShowData.get(level);
                BlockPos target;
                try { target = BlockPos.of(Long.parseLong(request.zone())); }
                catch (NumberFormatException invalid) { return; }
                boolean linked = data.stageNames().containsKey(target)
                        && !StageInstruments.find(overworld, target).isEmpty()
                        && ContractIdentity.canonicalId(bureau.original())
                                .filter(id -> data.setStage(id, player.getUUID(), target)).isPresent();
                status = KEY + (linked ? "stage_linked" : "stage_unavailable");
            }
            case LINK_STAGE -> {
                var selection = player.getPersistentData();
                var id = ContractIdentity.canonicalId(bureau.original());
                var overworld = level.getServer().overworld();
                boolean linked = selection.contains(ShowStageBlock.SELECTION)
                        && id.filter(value -> {
                            var stage = BlockPos.of(selection.getLong(ShowStageBlock.SELECTION));
                            return !StageInstruments.find(overworld, stage).isEmpty()
                                    && ScheduledShowData.get(level).setStage(value, player.getUUID(), stage);
                        }).isPresent();
                status = KEY + (linked ? "stage_linked" : "stage_unavailable");
            }
            case LIST_BANDS, LIST_BAND_SETLISTS, BIND_BAND -> {
                BandBookingMenu.handle(player, menu, bureau, request);
                return;
            }
            case COPY_TWO -> status = createCopies(player, level, bureau);
            default -> { return; }
        }
        menu.broadcastChanges();
        sendSnapshot(player, pos, status);
    }

    static boolean isValidBureau(ServerPlayer player, ServerLevel level, BlockPos pos) {
        return pos != null && player.distanceToSqr(pos.getX() + .5D, pos.getY() + .5D, pos.getZ() + .5D) <= 64.0D
                && level.hasChunkAt(pos) && level.getBlockState(pos).is(MusicianRegistry.CONTRACT_BUREAU.get())
                && level.getBlockEntity(pos) instanceof ContractBureauBlockEntity;
    }

    static String createOriginal(ServerPlayer player, ContractBureauBlockEntity bureau) {
        if (bureau.hasOriginal()) return KEY + "status.contract_exists";
        ItemStack input = bureau.document();
        if (ContractIdentity.isCopy(input)) return KEY + "status.copy_cannot_schedule";
        if (!ContractBureauBlockEntity.canAuthor(input)) return KEY + "status.need_contract";
        ItemStack original = new ItemStack(MusicianRegistry.PERFORMANCE_CONTRACT.get());
        ContractIdentity.getOrCreateOriginal(original);
        if (!bureau.setOriginal(original)) return KEY + "status.contract_exists";
        return KEY + "status.original_created";
    }

    private static String program(ServerPlayer player, ServerLevel level, ContractBureauBlockEntity bureau,
                                  int day, int hour, int minute) {
        if (ContractIdentity.isCopy(bureau.document())) return KEY + "status.copy_cannot_schedule";
        if (!bureau.hasOriginal()) return KEY + "status.original_missing";
        ItemStack original = bureau.original();
        UUID contractId = ContractIdentity.canonicalId(original).orElse(null);
        if (contractId == null) return KEY + "status.original_missing";
        if (day < 0 || hour < 0 || hour > 23 || minute < 0 || minute > 59) return KEY + "status.target_in_past";

        ConcertClock clock = ConcertClock.forServer(level.getServer());
        ConcertClock.Snapshot now = clock.snapshot(level, System.nanoTime());
        final long target;
        try {
            target = ConcertClock.absoluteOverworldTick(day, hour, minute);
        } catch (IllegalArgumentException | ArithmeticException invalidDate) {
            return KEY + "status.target_in_past";
        }
        if (target <= now.currentOverworldTick()) return KEY + "status.target_in_past";

        ScheduledShowData shows = ScheduledShowData.get(level);
        // Capture the current clock-jump cutoff before this request can create a post-jump show.
        shows.reconcileScheduled(clock, now, ScheduledShowData.MAX_RECONCILE_BATCH_SIZE);
        Optional<ScheduledShowData.Show> existing = shows.findByContract(contractId);
        int delayDays = ConcertClock.delayDaysUntil(now.currentOverworldTick(), target);
        if (delayDays > 36_500) return KEY + "status.target_too_far";
        if (existing.isEmpty()) {
            shows.scheduleIfAbsent(contractId, player.getUUID(), target, delayDays, now.currentOverworldTick());
            return KEY + "status.show_scheduled";
        }
        ScheduledShowData.Show show = existing.get();
        if (!show.ownerId().equals(player.getUUID())) return KEY + "status.not_owner";
        boolean band=shows.bandPlan(contractId).isPresent();
        var updated=(band?shows.rescheduleBand(show.showId(),player.getUUID(),target,delayDays,
                now.currentOverworldTick(),BandBookingPlan.Clock.WORLD):shows.reschedule(show.showId(),
                player.getUUID(),target,delayDays,now.currentOverworldTick())).orElse(null);
        if(updated==null)return KEY+(band?"band_reschedule_blocked":"status.not_owner");
        shows.useMinecraftTime(updated);
        return KEY + "status.show_rescheduled";
    }

    private static String programReal(ServerPlayer player, ServerLevel level, ContractBureauBlockEntity bureau,
                                      String local, String zone) {
        if (!bureau.hasOriginal()) return KEY + "status.original_missing";
        var id = ContractIdentity.canonicalId(bureau.original()).orElseThrow();
        RealShowTime target;
        try {
            target = RealShowTime.parse(local, zone);
        } catch (java.time.DateTimeException | IllegalArgumentException | ArithmeticException invalid) {
            return KEY + "invalid_real_time";
        }
        long now = System.currentTimeMillis();
        if (target.epochMillis() <= now) return KEY + "status.target_in_past";
        if (target.epochMillis() - now > 36500L * 86400000L) return KEY + "status.target_too_far";
        var data = ScheduledShowData.get(level);
        var old = data.findByContract(id).orElse(null);
        boolean band=data.bandPlan(id).isPresent();
        if(old!=null&&!old.ownerId().equals(player.getUUID()))return KEY+"status.not_owner";
        var show=old==null?data.scheduleIfAbsent(id,player.getUUID(),target.epochMillis(),0,now):
            (band?data.rescheduleBand(old.showId(),player.getUUID(),target.epochMillis(),0,now,BandBookingPlan.Clock.REAL):
                data.reschedule(old.showId(),player.getUUID(),target.epochMillis(),0,now)).orElse(null);
        if(show==null)return KEY+(band?"band_reschedule_blocked":"status.not_owner");
        data.useRealTime(show, target.zone());
        return KEY + (old == null ? "status.show_scheduled" : "status.show_rescheduled");
    }

    private static String createCopies(ServerPlayer player, ServerLevel level, ContractBureauBlockEntity bureau) {
        if (!bureau.hasOriginal()) return KEY + "status.original_missing";
        ItemStack original = bureau.original();
        UUID contractId = ContractIdentity.canonicalId(original).orElse(null);
        if (contractId == null || ContractIdentity.isCopy(original)) return KEY + "status.original_missing";
        if (ScheduledShowData.get(level).findByContract(contractId).isEmpty()) return KEY + "status.no_show_to_copy";
        ScheduledShowData.Show show = ScheduledShowData.get(level).findByContract(contractId).orElse(null);
        if (show == null || show.status() == ScheduledShowData.Status.CANCELLED) return KEY + "status.no_show_to_copy";
        var real = ScheduledShowData.get(level).realTime(show);
        var plannedEnd = ShowEndTime.label(level, ScheduledShowData.get(level), show);
        for (ItemStack copy : real == null ? PerformanceContractItem.createTwoDatedCopies(original, show.scheduledOverworldTick())
                : java.util.List.of(PerformanceContractItem.realCopy(original, real), PerformanceContractItem.realCopy(original, real))) {
            if (!plannedEnd.getString().isEmpty()) {
                var lore = new java.util.ArrayList<>(copy.getOrDefault(net.minecraft.core.component.DataComponents.LORE,
                        net.minecraft.world.item.component.ItemLore.EMPTY).lines());
                lore.add(plannedEnd);
                copy.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(lore));
            }
            if (!player.getInventory().add(copy) && !copy.isEmpty()) player.drop(copy, false);
        }
        player.getInventory().setChanged();
        return KEY + "status.copies_created";
    }

    static void sendSnapshot(ServerPlayer player, BlockPos pos, String messageKey) {
        ServerLevel level = player.serverLevel();
        ContractBureauBlockEntity bureau = (ContractBureauBlockEntity) level.getBlockEntity(pos);
        ConcertClock clock = ConcertClock.forServer(level.getServer());
        ConcertClock.Snapshot now = clock.snapshot(level, System.nanoTime());
        long currentDay = now.currentDay();
        ConcertClock.TimeOfDay currentTime = ConcertClock.tickOfDayToHourMinute(now.tickOfDay());
        int currentHour = currentTime.hour();
        int currentMinute = currentTime.minute();
        UUID contractId = ContractIdentity.canonicalId(bureau.document()).orElse(null);
        ScheduledShowData.Show show = contractId == null ? null
                : ScheduledShowData.get(level).findByContract(contractId).orElse(null);
        String showStatusKey = KEY + "show_status.none";
        String reasonKey = KEY + "reason.none";
        long etaSeconds = -1L;
        int delayDays = 0;
        boolean reliable = now.reliable();
        int targetDay = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, currentDay + 1L));
        int targetHour = 12;
        int targetMinute = 0;
        var real = show == null ? null : ScheduledShowData.get(level).realTime(show);
        if (show != null) {
            if (real == null) {
            targetDay = (int) Math.min(Integer.MAX_VALUE,
                    Math.max(0L, Math.floorDiv(show.scheduledOverworldTick(), ConcertClock.TICKS_PER_DAY)));
            int targetTickOfDay = (int) Math.floorMod(show.scheduledOverworldTick(), ConcertClock.TICKS_PER_DAY);
            ConcertClock.TimeOfDay targetTime = ConcertClock.tickOfDayToHourMinute(targetTickOfDay);
            targetHour = targetTime.hour();
            targetMinute = targetTime.minute();
            }
            ScheduledShowData data = ScheduledShowData.get(level);
            ConcertClock.Reconciliation reconciliation = clock.assessAndRecord(data, show, now);
            ConcertClock.Assessment assessment = reconciliation.assessment();
            show = reconciliation.show();
            if (real == null) delayDays = ConcertClock.delayDaysUntil(now.currentOverworldTick(), show.scheduledOverworldTick());
            if (show.status() == ScheduledShowData.Status.CANCELLED) {
                showStatusKey = KEY + "show_status.cancelled";
            } else if (show.status() == ScheduledShowData.Status.SHORTENED) {
                showStatusKey = KEY + "show_status.shortened";
            } else if (show.status() == ScheduledShowData.Status.FINISHED) {
                showStatusKey = KEY + "show_status.finished";
            } else if (show.status() == ScheduledShowData.Status.STARTED) {
                showStatusKey = KEY + "show_status.started";
            } else if (show.status() == ScheduledShowData.Status.NEEDS_RESCHEDULE) {
                showStatusKey = KEY + "show_status.needs_reschedule";
                reasonKey = KEY + "reason." + show.rescheduleReason().name().toLowerCase(java.util.Locale.ROOT);
            } else {
                showStatusKey = KEY + "show_status.scheduled";
            }
            reliable = show.status() == ScheduledShowData.Status.SCHEDULED
                    && assessment.decision() == ConcertClock.Decision.KEEP_SCHEDULED
                    && assessment.clockReliable();
            if (real != null && show.status() == ScheduledShowData.Status.SCHEDULED) {
                reliable = true;
                etaSeconds = Math.max(0, (real.epochMillis() - System.currentTimeMillis() + 999) / 1000);
            } else if (reliable) {
                long remainingTicks = Math.max(0L, show.scheduledOverworldTick() - now.currentOverworldTick());
                etaSeconds = Math.max(0L, Math.round(remainingTicks / now.smoothedTps()));
            }
        }
        if (show == null) {
            long target = ConcertClock.absoluteOverworldTick(targetDay, targetHour, targetMinute);
            delayDays = ConcertClock.delayDaysUntil(now.currentOverworldTick(), target);
        }
        Snapshot snapshot = new Snapshot(pos, player.containerMenu.containerId, bureau.hasOriginal(), show != null, currentDay,
                currentHour, currentMinute, targetDay, targetHour, targetMinute,
                delayDays, reliable, etaSeconds, showStatusKey, reasonKey,
                messageKey == null ? "" : messageKey, bureau.archivedContracts().size(), bureau.archiveRevision(), real == null ? "" : real.display(), contractId != null && ScheduledShowData.get(level).hasWarpTime(contractId),
                ShowEndTime.label(level, ScheduledShowData.get(level), show));
        PacketDistributor.sendToPlayer(player, snapshot);
    }

    public enum Action { CREATE_ORIGINAL, PROGRAM, COPY_TWO, REFRESH, READ_ORIGINAL, CANCEL, PURGE, LINK_STAGE, PROGRAM_REAL, SET_MIDI, LIVE_MODE, START_LIVE, FINISH_LIVE, TOGGLE_WARP, NAME_STAGE, LIST_STAGES, LINK_NAMED_STAGE, SET_LIVE_MINUTES, LIST_BANDS, LIST_BAND_SETLISTS, BIND_BAND }

    public static void onLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_REFRESH_TICK.remove(event.getEntity().getUUID());
    }

    public record Request(Action action, BlockPos pos, int menuId, int day, int hour, int minute,
                          int revision, UUID contract, String localDate, String zone) implements CustomPacketPayload {
        public Request(Action action, BlockPos pos, int menuId, int day, int hour, int minute) {
            this(action, pos, menuId, day, hour, minute, 0, null);
        }

        public Request(Action action, BlockPos pos, int menuId, int day, int hour, int minute, int revision, UUID contract) {
            this(action, pos, menuId, day, hour, minute, revision, contract, "", "");
        }
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID, "contract_bureau_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeVarInt(value.action().ordinal());
            buf.writeBlockPos(value.pos());
            buf.writeVarInt(value.menuId());
            buf.writeVarInt(value.day());
            buf.writeByte(value.hour());
            buf.writeByte(value.minute());
            buf.writeVarInt(value.revision());
            buf.writeBoolean(value.contract() != null);
            if (value.contract() != null) buf.writeUUID(value.contract());
            buf.writeUtf(value.localDate(), 40);
            buf.writeUtf(value.zone(), 80);
        }, buf -> {
            int ordinal = buf.readVarInt();
            if (ordinal < 0 || ordinal >= Action.values().length) throw new IllegalArgumentException("Invalid bureau action");
            return new Request(Action.values()[ordinal], buf.readBlockPos(), buf.readVarInt(), buf.readVarInt(), buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readVarInt(), buf.readBoolean() ? buf.readUUID() : null, buf.readUtf(40), buf.readUtf(80));
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Snapshot(BlockPos pos, int menuId, boolean hasOriginal, boolean hasShow,
                           long currentDay, int currentHour, int currentMinute,
                           int targetDay, int targetHour, int targetMinute,
                           int delayDays, boolean reliable, long etaSeconds, String showStatusKey,
                           String reasonKey, String messageKey, int archiveSize, int archiveRevision, String realDisplay, boolean warpTime, Component plannedEnd) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID, "contract_bureau_snapshot"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeBlockPos(value.pos());
            buf.writeVarInt(value.menuId()); buf.writeBoolean(value.hasOriginal()); buf.writeBoolean(value.hasShow());
            buf.writeLong(value.currentDay()); buf.writeByte(value.currentHour()); buf.writeByte(value.currentMinute());
            buf.writeVarInt(value.targetDay()); buf.writeByte(value.targetHour()); buf.writeByte(value.targetMinute());
            buf.writeVarInt(value.delayDays()); buf.writeBoolean(value.reliable()); buf.writeLong(value.etaSeconds());
            buf.writeUtf(value.showStatusKey(), 160); buf.writeUtf(value.reasonKey(), 160); buf.writeUtf(value.messageKey(), 160);
            buf.writeVarInt(value.archiveSize());
            buf.writeVarInt(value.archiveRevision());
            buf.writeUtf(value.realDisplay(), 160);
            buf.writeBoolean(value.warpTime());
            net.minecraft.network.chat.ComponentSerialization.STREAM_CODEC.encode(buf, value.plannedEnd());
        }, buf -> new Snapshot(buf.readBlockPos(), buf.readVarInt(), buf.readBoolean(), buf.readBoolean(),
                buf.readLong(), buf.readUnsignedByte(), buf.readUnsignedByte(),
                buf.readVarInt(), buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readVarInt(),
                buf.readBoolean(), buf.readLong(), buf.readUtf(160), buf.readUtf(160), buf.readUtf(160), buf.readVarInt(), buf.readVarInt(), buf.readUtf(160), buf.readBoolean(), net.minecraft.network.chat.ComponentSerialization.STREAM_CODEC.decode(buf)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
