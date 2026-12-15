package fr.wapiticraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import java.util.*;

/** Frequencies are ordered pairs of item IDs, stored independently for each dimension. */
public final class FrequencyNetwork extends SavedData {
    public enum Capability { MICROPHONE, PIANO, DRUM, AMPLIFIER }
    private record Pair(String first, String second) {
        boolean complete() { return !first.isEmpty() || !second.isEmpty(); }
    }
    private record MobileKey(UUID contraption, BlockPos localPos) {}
    private final Map<BlockPos, Pair> devices = new HashMap<>();
    private final Map<MobileKey, Pair> mobileDevices = new HashMap<>();
    private final Set<BlockPos> pendingDisplayCleanup = new HashSet<>();
    private static final Factory<FrequencyNetwork> FACTORY = new Factory<>(FrequencyNetwork::new, FrequencyNetwork::load, null);
    private static FrequencyNetwork get(ServerLevel level) { return level.getDataStorage().computeIfAbsent(FACTORY, "wapiticraft_frequencies"); }

    /** Transfers world-position frequency links into Create's captured carriage-local addresses. */
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)
            || !(event.getEntity() instanceof com.simibubi.create.content.contraptions.AbstractContraptionEntity moving)
            || moving.getContraption() == null || moving.getContraption().anchor == null) return;
        FrequencyNetwork data = get(level);
        boolean changed = false;
        var contraption = moving.getContraption();
        for (var entry : contraption.getBlocks().entrySet()) {
            if (!isConfigurableState(entry.getValue().state())) continue;
            BlockPos sourcePos = contraption.anchor.offset(entry.getKey()).immutable();
            Pair pair = data.devices.remove(sourcePos);
            if (pair == null || (!pair.complete())) continue;
            MobileKey key = new MobileKey(moving.getUUID(), entry.getKey().immutable());
            data.mobileDevices.put(key, pair);
            data.pendingDisplayCleanup.add(sourcePos);
            changed = true;
        }
        if (changed) data.setDirty();
    }

    /** Returns mobile links to world coordinates when Create places a carriage back into the world. */
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)
            || !(event.getEntity() instanceof com.simibubi.create.content.contraptions.AbstractContraptionEntity moving)
            || moving.getContraption() == null || !moving.getContraption().disassembled) return;
        FrequencyNetwork data = get(level);
        UUID id = moving.getUUID();
        boolean changed = false;
        var iterator = data.mobileDevices.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            MobileKey key = entry.getKey();
            if (!key.contraption().equals(id)) continue;
            Vec3 worldCenter = moving.toGlobalVector(new Vec3(key.localPos().getX() + .5,
                key.localPos().getY() + .5, key.localPos().getZ() + .5), 1.0F);
            BlockPos worldPos = BlockPos.containing(worldCenter);
            if (level.getBlockState(worldPos).is(ModRegistry.PIANO.get())
                && level.getBlockState(worldPos).getValue(PianoBlock.HALF)
                    == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER) {
                worldPos = worldPos.below();
            }
            Pair pair = entry.getValue();
            if (isConfigurable(level, worldPos)) {
                data.devices.put(worldPos.immutable(), pair);
                FrequencySlotDisplays.setSlot(level, worldPos, 0, pair.first());
                FrequencySlotDisplays.setSlot(level, worldPos, 1, pair.second());
                GuitarAmplifierBlock.refreshAll(level, worldPos);
            }
            FrequencySlotDisplays.setSlot(level, StudioTarget.contraption(id, key.localPos()), 0, "");
            FrequencySlotDisplays.setSlot(level, StudioTarget.contraption(id, key.localPos()), 1, "");
            iterator.remove();
            changed = true;
        }
        if (changed) data.setDirty();
    }

    private static boolean isConfigurableState(net.minecraft.world.level.block.state.BlockState state) {
        return state.is(ModRegistry.WAPITI_COMPUTER.get()) || state.is(ModRegistry.GUITAR_AMPLIFIER.get())
            || state.is(ModRegistry.MICROPHONE.get()) || (state.is(ModRegistry.PIANO.get())
            && state.getValue(PianoBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER
            && !state.getValue(PianoBlock.LEFT));
    }

    public static void cleanupMovedDisplays(ServerLevel level) {
        FrequencyNetwork data = get(level);
        for (BlockPos staleDisplayPos : data.pendingDisplayCleanup) {
            FrequencySlotDisplays.remove(level, staleDisplayPos);
        }
        data.pendingDisplayCleanup.clear();
    }
    private static FrequencyNetwork load(CompoundTag tag, HolderLookup.Provider registries) {
        FrequencyNetwork data = new FrequencyNetwork();
        ListTag list = tag.getList("Devices", 10);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            data.devices.put(BlockPos.of(entry.getLong("Pos")), new Pair(entry.getString("First"), entry.getString("Second")));
        }
        ListTag mobile = tag.getList("MobileDevices", 10);
        for (int i = 0; i < mobile.size(); i++) {
            CompoundTag entry = mobile.getCompound(i);
            if (!entry.hasUUID("Contraption")) continue;
            data.mobileDevices.put(new MobileKey(entry.getUUID("Contraption"), BlockPos.of(entry.getLong("Pos"))),
                new Pair(entry.getString("First"), entry.getString("Second")));
        }
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        devices.forEach((pos, pair) -> {
            CompoundTag entry = new CompoundTag(); entry.putLong("Pos", pos.asLong());
            entry.putString("First", pair.first()); entry.putString("Second", pair.second()); list.add(entry);
        });
        ListTag mobile = new ListTag();
        mobileDevices.forEach((key, pair) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("Contraption", key.contraption());
            entry.putLong("Pos", key.localPos().asLong());
            entry.putString("First", pair.first());
            entry.putString("Second", pair.second());
            mobile.add(entry);
        });
        tag.put("Devices", list);
        tag.put("MobileDevices", mobile);
        return tag;
    }
    public static String[] read(ServerLevel level, BlockPos pos) {
        Pair pair = get(level).devices.getOrDefault(pos, new Pair("", ""));
        return new String[]{pair.first(), pair.second()};
    }
    public static String[] read(ServerLevel level, StudioTarget target) {
        Pair pair = target.isContraption()
            ? get(level).mobileDevices.getOrDefault(new MobileKey(target.contraptionId(), target.position()), new Pair("", ""))
            : get(level).devices.getOrDefault(target.position(), new Pair("", ""));
        return new String[]{pair.first(), pair.second()};
    }
    public static void set(ServerLevel level, BlockPos pos, int slot, String id) {
        FrequencyNetwork data = get(level); Pair old = data.devices.getOrDefault(pos, new Pair("", ""));
        Pair next = slot == 0 ? new Pair(id, old.second()) : new Pair(old.first(), id);
        if (old.equals(next)) return;
        if (next.first().isEmpty() && next.second().isEmpty()) data.devices.remove(pos.immutable());
        else data.devices.put(pos.immutable(), next);
        data.setDirty();
        FrequencySlotDisplays.setSlot(level, pos, slot, id);
        GuitarAmplifierBlock.refreshAll(level, pos);
    }
    public static void set(ServerLevel level, StudioTarget target, int slot, String id) {
        if (!target.isContraption()) {
            set(level, target.position(), slot, id);
            return;
        }
        if (slot < 0 || slot > 1 || !isConfigurable(level, target)) return;
        FrequencyNetwork data = get(level);
        MobileKey key = new MobileKey(target.contraptionId(), target.position());
        Pair old = data.mobileDevices.getOrDefault(key, new Pair("", ""));
        String safeId = id == null ? "" : id;
        Pair next = slot == 0 ? new Pair(safeId, old.second()) : new Pair(old.first(), safeId);
        if (old.equals(next)) return;
        if (!next.first().isEmpty() || !next.second().isEmpty()) data.mobileDevices.put(key, next);
        else data.mobileDevices.remove(key);
        data.setDirty();
        FrequencySlotDisplays.setSlot(level, target, slot, safeId);
    }
    public static void remove(ServerLevel level, BlockPos pos) {
        FrequencyNetwork data = get(level); if (data.devices.remove(pos) != null) data.setDirty();
        FrequencySlotDisplays.remove(level, pos);
        GuitarAmplifierBlock.refreshAll(level, pos);
    }
    public static void pruneLoaded(ServerLevel level) {
        FrequencyNetwork data = get(level);
        boolean removed = false;
        var iterator = data.devices.keySet().iterator();
        while (iterator.hasNext()) {
            BlockPos pos = iterator.next();
            if (level.hasChunkAt(pos) && !isConfigurable(level, pos)) {
                iterator.remove();
                FrequencySlotDisplays.remove(level, pos);
                removed = true;
            }
        }
        if (removed) data.setDirty();
        if (removed) GuitarAmplifierBlock.refreshAll(level, null);
    }
    public static boolean isConfigurable(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        return path.equals("wapiticraft_tools:piano_roll_terminal") || (path.equals("wapiticraft_tools:piano")
            && state.getValue(PianoBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER
            && !state.getValue(PianoBlock.LEFT))
            || path.equals("wapiticraft_tools:guitar_amplifier") || path.equals("wapiticraft_tools:microphone");
    }
    public static boolean isConfigurable(ServerLevel level, StudioTarget target) {
        if (!target.isContraption()) return isConfigurable(level, target.position());
        var entity = level.getEntity(target.contraptionId());
        if (!(entity instanceof com.simibubi.create.content.contraptions.AbstractContraptionEntity moving)
            || moving.getContraption() == null) return false;
        var info = moving.getContraption().getBlocks().get(target.position());
        if (info == null) return false;
        var state = info.state();
        return state.is(ModRegistry.WAPITI_COMPUTER.get()) || state.is(ModRegistry.GUITAR_AMPLIFIER.get())
            || state.is(ModRegistry.MICROPHONE.get()) || (state.is(ModRegistry.PIANO.get())
            && state.getValue(PianoBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER
            && !state.getValue(PianoBlock.LEFT));
    }

    /** Keeps the physical Create-style frequency link on the assembled piano's current left end. */
    public static void reconcilePianoAssembly(ServerLevel level, List<BlockPos> sections) {
        if (sections.isEmpty()) return;
        FrequencyNetwork data = get(level);
        BlockPos first = sections.getFirst().immutable();
        Pair firstPair = data.devices.getOrDefault(first, new Pair("", ""));
        for (int i = 1; i < sections.size(); i++) {
            BlockPos section = sections.get(i).immutable();
            Pair pair = data.devices.remove(section);
            if (pair == null) continue;
            firstPair = new Pair(firstPair.first().isEmpty() ? pair.first() : firstPair.first(),
                firstPair.second().isEmpty() ? pair.second() : firstPair.second());
            FrequencySlotDisplays.remove(level, section);
            data.setDirty();
        }
        if (!firstPair.first().isEmpty() || !firstPair.second().isEmpty()) {
            data.devices.put(first, firstPair);
            FrequencySlotDisplays.setSlot(level, first, 0, firstPair.first());
            FrequencySlotDisplays.setSlot(level, first, 1, firstPair.second());
        }
    }
    public static List<BlockPos> findConnected(ServerLevel level, BlockPos controller, Capability capability) {
        FrequencyNetwork data = get(level); Pair wanted = data.devices.get(controller);
        if (wanted == null || !wanted.complete()) return List.of();
        List<BlockPos> result = new ArrayList<>();
        data.devices.forEach((pos, pair) -> {
            if (pos.equals(controller) || !wanted.equals(pair) || !level.hasChunkAt(pos)) return;
            String id = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString();
            boolean match = switch (capability) {
                case MICROPHONE -> id.equals("wapiticraft_tools:microphone");
                case PIANO -> id.equals("wapiticraft_tools:piano") && level.getBlockState(pos).getValue(PianoBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER;
                case AMPLIFIER -> id.equals("wapiticraft_tools:guitar_amplifier");
                case DRUM -> id.equals("wapiticraft_tools:guitar_amplifier") && DrumMatBlock.findMatForAmplifier(level, pos) != null;
            };
            if (match) result.add(pos);
        });
        result.sort(Comparator.comparingDouble(controller::distSqr)); return List.copyOf(result);
    }

    /** Finds matching devices inside a moving studio; target positions remain contraption-local. */
    public static List<StudioTarget> findConnected(ServerLevel level, StudioTarget controller, Capability capability) {
        if (!controller.isContraption()) {
            return findConnected(level, controller.position(), capability).stream().map(StudioTarget::world).toList();
        }
        FrequencyNetwork data = get(level);
        UUID id = controller.contraptionId();
        Pair wanted = data.mobileDevices.get(new MobileKey(id, controller.position()));
        if (wanted == null || !wanted.complete()) return List.of();
        var entity = level.getEntity(id);
        if (!(entity instanceof com.simibubi.create.content.contraptions.AbstractContraptionEntity moving)
            || moving.getContraption() == null) return List.of();
        List<StudioTarget> result = new ArrayList<>();
        data.mobileDevices.forEach((key, pair) -> {
            if (!key.contraption().equals(id) || key.localPos().equals(controller.position()) || !wanted.equals(pair)) return;
            var info = moving.getContraption().getBlocks().get(key.localPos());
            if (info != null && matches(level, key.localPos(), info.state(), capability, moving.getContraption())) {
                result.add(StudioTarget.contraption(id, key.localPos()));
            }
        });
        Vec3 controllerWorld = moving.toGlobalVector(new Vec3(controller.position().getX() + .5,
            controller.position().getY() + .5, controller.position().getZ() + .5), 1.0F);
        result.sort(Comparator.comparingDouble(target -> {
            BlockPos p = target.position();
            Vec3 world = moving.toGlobalVector(new Vec3(p.getX() + .5, p.getY() + .5, p.getZ() + .5), 1.0F);
            return world.distanceToSqr(controllerWorld);
        }));
        return List.copyOf(result);
    }

    private static boolean matches(ServerLevel level, BlockPos pos, net.minecraft.world.level.block.state.BlockState state,
                                   Capability capability, com.simibubi.create.content.contraptions.Contraption contraption) {
        return switch (capability) {
            case MICROPHONE -> state.is(ModRegistry.MICROPHONE.get());
            case PIANO -> state.is(ModRegistry.PIANO.get())
                && state.getValue(PianoBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER;
            case AMPLIFIER -> state.is(ModRegistry.GUITAR_AMPLIFIER.get());
            case DRUM -> state.is(ModRegistry.GUITAR_AMPLIFIER.get())
                && Optional.ofNullable(contraption.getBlocks().get(pos.below()))
                    .map(info -> info.state().is(ModRegistry.DRUM_MAT.get())).orElse(false);
        };
    }
    public static List<BlockPos> connectedComputers(ServerLevel level, BlockPos device) {
        FrequencyNetwork data=get(level); Pair wanted=data.devices.get(device);
        if(wanted==null || !wanted.complete()) return List.of();
        List<BlockPos> result=new ArrayList<>();
        data.devices.forEach((pos,pair)->{
            if(!pos.equals(device) && wanted.equals(pair) && level.hasChunkAt(pos)
                && level.getBlockState(pos).is(ModRegistry.WAPITI_COMPUTER.get())) result.add(pos);
        });
        result.sort(Comparator.comparingDouble(device::distSqr));return List.copyOf(result);
    }
    public static List<StudioTarget> connectedComputers(ServerLevel level, StudioTarget device) {
        if (!device.isContraption()) {
            return connectedComputers(level, device.position()).stream().map(StudioTarget::world).toList();
        }
        FrequencyNetwork data = get(level);
        Pair wanted = data.mobileDevices.get(new MobileKey(device.contraptionId(), device.position()));
        if (wanted == null || !wanted.complete()) return List.of();
        var entity = level.getEntity(device.contraptionId());
        if (!(entity instanceof com.simibubi.create.content.contraptions.AbstractContraptionEntity moving)
            || moving.getContraption() == null) return List.of();
        List<StudioTarget> result = new ArrayList<>();
        data.mobileDevices.forEach((key, pair) -> {
            var info = key.contraption().equals(device.contraptionId())
                ? moving.getContraption().getBlocks().get(key.localPos()) : null;
            if (!key.localPos().equals(device.position()) && wanted.equals(pair) && info != null
                && info.state().is(ModRegistry.WAPITI_COMPUTER.get())) {
                result.add(StudioTarget.contraption(device.contraptionId(), key.localPos()));
            }
        });
        return List.copyOf(result);
    }
    public static boolean isDrivenByPlayingComputer(ServerLevel level, BlockPos amplifier) {
        return connectedComputers(level, amplifier).stream().anyMatch(pos ->
            level.getBlockState(pos).getValue(WapitiComputerBlock.POWERED));
    }

    /** Resolves the amplifier's visible role with the same priority used by audio routing. */
    public static GuitarAmplifierBlock.Mode amplifierMode(ServerLevel level, BlockPos amplifier) {
        boolean computer = !connectedComputers(level, amplifier).isEmpty();
        boolean drum = DrumMatBlock.findMatForAmplifier(level, amplifier) != null;
        boolean microphone = !findConnected(level, amplifier, Capability.MICROPHONE).isEmpty();
        boolean guitar = GuitarAmpRouting.isBound(level, amplifier);
        if (computer && drum) return GuitarAmplifierBlock.Mode.COMPUTER_DRUM;
        if (computer) return GuitarAmplifierBlock.Mode.COMPUTER;
        if (drum) return GuitarAmplifierBlock.Mode.DRUM;
        if (microphone) return GuitarAmplifierBlock.Mode.MICROPHONE;
        if (guitar) return GuitarAmplifierBlock.Mode.GUITAR;
        return GuitarAmplifierBlock.Mode.STANDBY;
    }

    public static GuitarAmplifierBlock.Mode amplifierMode(ServerLevel level, StudioTarget amplifier) {
        if (!amplifier.isContraption()) return amplifierMode(level, amplifier.position());
        var entity = level.getEntity(amplifier.contraptionId());
        if (!(entity instanceof com.simibubi.create.content.contraptions.AbstractContraptionEntity moving)
            || moving.getContraption() == null) return GuitarAmplifierBlock.Mode.STANDBY;
        var info = moving.getContraption().getBlocks().get(amplifier.position());
        if (info == null || !info.state().is(ModRegistry.GUITAR_AMPLIFIER.get())) return GuitarAmplifierBlock.Mode.STANDBY;
        boolean computer = !connectedComputers(level, amplifier).isEmpty();
        boolean drum = Optional.ofNullable(moving.getContraption().getBlocks().get(amplifier.position().below()))
            .map(mat -> mat.state().is(ModRegistry.DRUM_MAT.get())).orElse(false);
        boolean microphone = !findConnected(level, amplifier, Capability.MICROPHONE).isEmpty();
        boolean guitar = GuitarAmpRouting.isBound(level, amplifier);
        if (computer && drum) return GuitarAmplifierBlock.Mode.COMPUTER_DRUM;
        if (computer) return GuitarAmplifierBlock.Mode.COMPUTER;
        if (drum) return GuitarAmplifierBlock.Mode.DRUM;
        if (microphone) return GuitarAmplifierBlock.Mode.MICROPHONE;
        if (guitar) return GuitarAmplifierBlock.Mode.GUITAR;
        return GuitarAmplifierBlock.Mode.STANDBY;
    }

    static List<BlockPos> linkedAmplifiers(ServerLevel level) {
        FrequencyNetwork data = get(level);
        return data.devices.keySet().stream().filter(level::hasChunkAt)
            .filter(pos -> level.getBlockState(pos).is(ModRegistry.GUITAR_AMPLIFIER.get()))
            .map(BlockPos::immutable).toList();
    }
}
