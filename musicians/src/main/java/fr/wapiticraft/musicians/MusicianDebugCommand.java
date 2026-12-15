package fr.wapiticraft.musicians;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;

/** Read-only, owner-scoped view of one loaded musician's persistent and live state. */
final class MusicianDebugCommand {
    private static final double NEAREST_RANGE = 64.0;

    private MusicianDebugCommand() {}

    static int execute(CommandSourceStack source, Entity requested) {
        Entity caller = source.getEntity();
        if (!(caller instanceof ServerPlayer player)
                || !player.getServer().getPlayerList().isOp(player.getGameProfile())) {
            source.sendFailure(Component.translatable("command.wapiticraft_musicians.debug.not_operator"));
            return 0;
        }

        Set<UUID> members = GroupRegistry.membersForOwnerReadOnly(player.serverLevel(), player.getUUID());
        if (members.isEmpty()) {
            source.sendFailure(Component.translatable("command.wapiticraft_musicians.debug.no_group"));
            return 0;
        }

        MusicianEntity musician;
        if (requested != null) {
            if (!(requested instanceof MusicianEntity candidate) || candidate.isRemoved()
                    || !(candidate.level() instanceof ServerLevel)) {
                source.sendFailure(Component.translatable("command.wapiticraft_musicians.debug.invalid_target"));
                return 0;
            }
            if (!candidate.isRecruited() || !members.contains(candidate.getUUID())) {
                source.sendFailure(Component.translatable("command.wapiticraft_musicians.debug.out_of_scope"));
                return 0;
            }
            musician = candidate;
        } else {
            AABB area = player.getBoundingBox().inflate(NEAREST_RANGE);
            musician = player.serverLevel().getEntitiesOfClass(MusicianEntity.class, area,
                            candidate -> !candidate.isRemoved() && candidate.isRecruited()
                                    && members.contains(candidate.getUUID())
                                    && candidate.distanceToSqr(player) <= NEAREST_RANGE * NEAREST_RANGE)
                    .stream().min(Comparator.comparingDouble(player::distanceToSqr)).orElse(null);
            if (musician == null) {
                source.sendFailure(Component.translatable("command.wapiticraft_musicians.debug.none_nearby", (int) NEAREST_RANGE));
                return 0;
            }
        }

        List<Component> report = reportReadOnly(musician, (ServerLevel) musician.level());
        for (Component line : report) source.sendSuccess(() -> line, false);
        return 1;
    }

    /** Pure formatter. Reads only existing NBT compounds and loaded world state. */
    static List<Component> reportReadOnly(MusicianEntity musician, ServerLevel level) {
        CompoundTag root = musician.getPersistentData();
        CompoundTag needs = existingCompound(root, "WapiticraftNeeds");
        CompoundTag practice = existingCompound(root, "WapiticraftPractice");
        CompoundTag instrument = existingCompound(root, "WapiticraftInstrumentPractice");
        CompoundTag skills = existingCompound(root, "WapiticraftMusicianSkills");

        String profileId = bounded(root.getString("WapiticraftProfileId"), "unassigned", 64);
        MusicianProfile profile = MusicianProfiles.all().get(profileId);
        Component personality = profile == null
                ? (root.contains("WapiticraftPersonality", Tag.TAG_STRING)
                    ? Component.literal(bounded(root.getString("WapiticraftPersonality"), "unknown", 64))
                    : Component.translatable("command.wapiticraft_musicians.debug.unknown"))
                : Component.literal(bounded(profile.dialogueSetId(), "unknown", 64));
        int food = storedInt(needs, "Food", 20);
        int rest = storedInt(needs, "Rest", 20);
        int profileInterval = profile == null ? -1 : profile.hungerIntervalTicks();
        MusicianDifficulty difficulty = CommunitySkinUsernameConfig.difficultyReadOnly();
        Component difficultyName = Component.translatable("command.wapiticraft_musicians.debug.difficulty."
                + difficulty.name().toLowerCase(java.util.Locale.ROOT));
        int hungerInterval = profileInterval < 0 ? -1 : difficulty.hungerIntervalTicks(profileInterval);
        int fatigue = clamp(storedInt(practice, "Fatigue", 0), 0, MusicianPractice.MAX_FATIGUE);
        long currentDay = Math.floorDiv(level.getDayTime(), 24_000L);
        boolean hasQuotaDay = practice.contains("DailyPracticeDay", Tag.TAG_ANY_NUMERIC);
        long savedQuotaDay = hasQuotaDay ? practice.getLong("DailyPracticeDay") : Long.MIN_VALUE;
        int savedQuotaTicks = clamp(storedInt(practice, "DailyPracticeTicks", 0), 0,
                MusicianPractice.MAX_DAILY_PRACTICE_TICKS);
        int effectiveQuotaTicks = effectiveQuotaQuotaTicks(practice, currentDay, savedQuotaTicks);
        Component quotaState = Component.translatable(!hasQuotaDay ? "command.wapiticraft_musicians.debug.quota_uninitialized"
                : currentDay > savedQuotaDay ? "command.wapiticraft_musicians.debug.quota_reset_pending"
                : currentDay < savedQuotaDay ? "command.wapiticraft_musicians.debug.quota_time_rollback"
                : "command.wapiticraft_musicians.debug.quota_current");

        Component name = musician.hasCustomName() ? Component.literal(bounded(musician.getCustomName().getString(), "unnamed", 96))
                : Component.translatable("command.wapiticraft_musicians.debug.unnamed");
        Component performance = musician.performanceInstrument() == null ? Component.translatable("command.wapiticraft_musicians.debug.none")
                : Component.literal(musician.performanceInstrument().toString());
        Entity vehicle = musician.getVehicle();
        List<Component> blockers = new java.util.ArrayList<>();
        if (!musician.isRecruited()) blockers.add(Component.translatable("command.wapiticraft_musicians.debug.block.visitor"));
        if (musician.isSleeping()) blockers.add(Component.translatable("command.wapiticraft_musicians.debug.block.sleeping"));
        if (needs.getBoolean("SleepReturnRequested")) blockers.add(Component.translatable("command.wapiticraft_musicians.debug.block.bedtime"));
        if (food < MusicianPractice.MIN_START_FOOD) blockers.add(Component.translatable("command.wapiticraft_musicians.debug.block.food", MusicianPractice.MIN_START_FOOD));
        if (rest < MusicianPractice.MIN_START_REST) blockers.add(Component.translatable("command.wapiticraft_musicians.debug.block.rest", MusicianPractice.MIN_START_REST));
        if (fatigue > MusicianPractice.PRACTICE_RESUME_FATIGUE) blockers.add(Component.translatable("command.wapiticraft_musicians.debug.block.fatigue", MusicianPractice.PRACTICE_RESUME_FATIGUE));
        if (effectiveQuotaTicks >= MusicianPractice.MAX_DAILY_PRACTICE_TICKS)
            blockers.add(Component.translatable("command.wapiticraft_musicians.debug.block.quota"));
        if (musician.isPassenger()) blockers.add(Component.translatable("command.wapiticraft_musicians.debug.block.passenger"));
        if (musician.isPerforming()) blockers.add(Component.translatable("command.wapiticraft_musicians.debug.block.performing"));
        if (blockers.isEmpty()) blockers.add(Component.translatable("command.wapiticraft_musicians.debug.block.none"));

        int starvationTicks = clamp(storedInt(needs, "StarvationTicks", 0), 0, MusicianNeeds.STARVATION_INTERVAL_TICKS - 1);
        Object lastStarvationTick = needs.contains("StarvationLastGameTick", Tag.TAG_ANY_NUMERIC)
                ? Long.toString(needs.getLong("StarvationLastGameTick")) : Component.translatable("command.wapiticraft_musicians.debug.unset");
        Component vehicleName = vehicle == null ? Component.translatable("command.wapiticraft_musicians.debug.none")
                : Component.literal(vehicle.getClass().getSimpleName() + "@" + vehicle.blockPosition());
        long guitarXp = nonnegative(practice.getLong("GuitarXp"));
        long guitarPartial = clampLong(practice.getLong("GuitarPracticeTicks"), 0, MusicianPractice.PRACTICE_XP_INTERVAL_TICKS - 1);
        long pianoXp = nonnegative(instrument.getLong("PianoXp"));
        long pianoPartial = clampLong(instrument.getLong("PianoPracticeTicks"), 0, MusicianInstrumentPractice.XP_INTERVAL_TICKS - 1);
        long drumXp = nonnegative(instrument.getLong("DrumXp"));
        long drumPartial = clampLong(instrument.getLong("DrumPracticeTicks"), 0, MusicianInstrumentPractice.XP_INTERVAL_TICKS - 1);

        List<Component> report = new java.util.ArrayList<>(List.of(
                Component.translatable("command.wapiticraft_musicians.debug.title"),
                Component.translatable("command.wapiticraft_musicians.debug.identity", name, musician.getUUID().toString(), musician.isRecruited(), profileId, personality),
                Component.translatable("command.wapiticraft_musicians.debug.needs", food, MusicianPractice.MIN_START_FOOD,
                        MusicianPractice.MIN_CONTINUE_FOOD, rest, MusicianPractice.MIN_START_REST, MusicianPractice.MIN_CONTINUE_REST,
                        MusicianPractice.MIN_REST_FOR_AWAKE_RECOVERY),
                Component.translatable("command.wapiticraft_musicians.debug.hunger", difficultyName, profileInterval, hungerInterval,
                        starvationTicks, MusicianNeeds.STARVATION_INTERVAL_TICKS, lastStarvationTick),
                Component.translatable("command.wapiticraft_musicians.debug.skills",
                        skillValue(skills, profile, MusicalSkill.GUITAR), skillValue(skills, profile, MusicalSkill.SINGING),
                        skillValue(skills, profile, MusicalSkill.PIANO), skillValue(skills, profile, MusicalSkill.DRUMS)),
                Component.translatable("command.wapiticraft_musicians.debug.skill_caps",
                        skillNumber(skills, profile, MusicalSkill.GUITAR) >= 100,
                        skillNumber(skills, profile, MusicalSkill.SINGING) >= 100,
                        skillNumber(skills, profile, MusicalSkill.PIANO) >= 100,
                        skillNumber(skills, profile, MusicalSkill.DRUMS) >= 100),
                Component.translatable("command.wapiticraft_musicians.debug.practice", fatigue, MusicianPractice.PRACTICE_RESUME_FATIGUE,
                        MusicianPractice.PRACTICE_STOP_FATIGUE, MusicianPractice.PRACTICE_STOP_FATIGUE,
                        MusicianPractice.FATIGUE_PER_XP, MusicianPractice.SLEEP_RECOVERY_INTERVAL_TICKS,
                        MusicianPractice.RESTED_AWAKE_RECOVERY_INTERVAL_TICKS,
                        MusicianPractice.MIN_REST_FOR_AWAKE_RECOVERY),
                Component.translatable("command.wapiticraft_musicians.debug.xp", guitarXp, guitarPartial,
                        MusicianPractice.PRACTICE_XP_INTERVAL_TICKS, pianoXp, pianoPartial,
                        MusicianInstrumentPractice.XP_INTERVAL_TICKS, drumXp, drumPartial,
                        MusicianInstrumentPractice.XP_INTERVAL_TICKS, MusicianPractice.XP_PER_GUITAR_SKILL_POINT),
                Component.translatable("command.wapiticraft_musicians.debug.gates", MusicianPractice.MIN_START_FOOD,
                        MusicianPractice.MIN_START_REST, MusicianPractice.PRACTICE_RESUME_FATIGUE,
                        MusicianPractice.MIN_CONTINUE_FOOD, MusicianPractice.MIN_CONTINUE_REST,
                        MusicianPractice.PRACTICE_STOP_FATIGUE, MusicianPractice.MIN_REST_FOR_AWAKE_RECOVERY),
                Component.translatable("command.wapiticraft_musicians.debug.quota", effectiveQuotaTicks,
                        MusicianPractice.MAX_DAILY_PRACTICE_TICKS, currentDay, quotaState,
                        hasQuotaDay ? Long.toString(savedQuotaDay) : Component.translatable("command.wapiticraft_musicians.debug.unset"),
                        practice.contains("LastDailyPracticeGameTick") ? Long.toString(practice.getLong("LastDailyPracticeGameTick")) : Component.translatable("command.wapiticraft_musicians.debug.unset")),
                Component.translatable("command.wapiticraft_musicians.debug.live", musician.isPerforming(), performance,
                        musician.isGuitarPracticing(), musician.isPracticeSeatConfirmedForRender(), musician.isPassenger(), vehicleName,
                        musician.isSleeping(), needs.getBoolean("SleepReturnRequested")),
                Component.translatable("command.wapiticraft_musicians.debug.singing_note"),
                Component.translatable("command.wapiticraft_musicians.debug.xp_limit", MusicianPractice.MAX_GUITAR_XP),
                Component.translatable("command.wapiticraft_musicians.debug.singing_skill", skillValue(skills, profile, MusicalSkill.SINGING))));
        report.add(Component.translatable("command.wapiticraft_musicians.debug.bed").append(formatBed(musician, level, needs)));
        Component blockerLine = Component.translatable("command.wapiticraft_musicians.debug.blockers", blockers.size())
                .append(joinComponents(blockers));
        report.add(blockerLine);
        report.add(Component.translatable("command.wapiticraft_musicians.debug.availability"));
        return List.copyOf(report);
    }

    private static Component formatBed(MusicianEntity musician, ServerLevel currentLevel, CompoundTag needs) {
        if (!needs.contains("Bed", Tag.TAG_ANY_NUMERIC) || !needs.contains("BedDimension", Tag.TAG_STRING))
            return Component.translatable("command.wapiticraft_musicians.debug.bed_unassigned");
        String dimension = bounded(needs.getString("BedDimension"), "invalid", 128);
        BlockPos pos = BlockPos.of(needs.getLong("Bed"));
        ResourceLocation location = ResourceLocation.tryParse(dimension);
        if (location == null) return Component.translatable("command.wapiticraft_musicians.debug.bed_invalid_dimension", pos, dimension);
        ServerLevel bedLevel = currentLevel.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, location));
        if (bedLevel == null) return Component.translatable("command.wapiticraft_musicians.debug.bed_dimension_unloaded", pos, dimension);
        if (!bedLevel.hasChunkAt(pos)) return Component.translatable("command.wapiticraft_musicians.debug.bed_chunk_unloaded", pos, dimension);
        boolean bedBlock = MusicianNeeds.isSupportedBed(bedLevel.getBlockState(pos));
        UUID owner = BedClaimReadOnly.owner(bedLevel, MusicianNeeds.bedKey(bedLevel, pos));
        Component claim = owner == null ? Component.translatable("command.wapiticraft_musicians.debug.bed_claim_absent")
                : owner.equals(musician.getUUID()) ? Component.translatable("command.wapiticraft_musicians.debug.bed_claim_self")
                : Component.translatable("command.wapiticraft_musicians.debug.bed_claim_other");
        return Component.translatable("command.wapiticraft_musicians.debug.bed_loaded", pos, dimension, bedBlock, claim);
    }

    private static Component joinComponents(List<Component> components) {
        MutableComponent result = Component.empty();
        for (int i = 0; i < components.size(); i++) {
            if (i > 0) result.append(Component.translatable("command.wapiticraft_musicians.debug.list_separator"));
            result.append(components.get(i));
        }
        return result;
    }

    private static String skillValue(CompoundTag skills, MusicianProfile profile, MusicalSkill skill) {
        return Integer.toString(skillNumber(skills, profile, skill));
    }

    private static int skillNumber(CompoundTag skills, MusicianProfile profile, MusicalSkill skill) {
        int value = skills.contains(skill.id(), Tag.TAG_ANY_NUMERIC) ? skills.getInt(skill.id())
                : profile == null ? 0 : profile.initialSkill(skill);
        return clamp(value, 0, 100);
    }

    static int effectiveQuotaQuotaTicks(CompoundTag practice, long currentDay, int clampedStoredTicks) {
        if (!practice.contains("DailyPracticeDay", Tag.TAG_ANY_NUMERIC)) return 0;
        return currentDay > practice.getLong("DailyPracticeDay") ? 0 : clampedStoredTicks;
    }

    private static CompoundTag existingCompound(CompoundTag parent, String key) {
        return parent.contains(key, Tag.TAG_COMPOUND) ? parent.getCompound(key) : new CompoundTag();
    }

    private static int storedInt(CompoundTag tag, String key, int fallback) {
        return tag.contains(key, Tag.TAG_ANY_NUMERIC) ? tag.getInt(key) : fallback;
    }

    private static int clamp(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }
    private static long clampLong(long value, long min, long max) { return Math.max(min, Math.min(max, value)); }
    private static long nonnegative(long value) { return Math.max(0L, value); }
    private static String bounded(String value, String fallback, int max) {
        if (value == null || value.isBlank()) return fallback;
        String normalized = value.replace('\n', ' ').replace('\r', ' ');
        return normalized.length() <= max ? normalized : normalized.substring(0, max);
    }

    private static final class BedClaimReadOnly {
        static UUID owner(ServerLevel level, String key) { return MusicianNeeds.BedClaims.readOnlyOwner(level, key); }
    }
}
