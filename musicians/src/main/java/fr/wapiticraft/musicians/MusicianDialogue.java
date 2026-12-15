package fr.wapiticraft.musicians;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Localized dialogue hooks for recruited musicians. */
public final class MusicianDialogue {
    private static final String PERSONALITY = "WapiticraftPersonality";
    private static final String LAST_HUNGER_TIME = "WapiticraftLastHungerLine";
    private static final String LAST_LINE = "WapiticraftLastDialogueLine";
    private static final int HUNGRY_AT = 8;
    private static final long HUNGER_COOLDOWN = 2400L;
    private static final double PLAYER_RADIUS = 6.0;
    private static final String SPEAKER_KEY = "dialogue.wapiticraft_musicians.speaker";
    private static final List<String> PERSONALITIES = List.of(
        "dry_wit", "dramatic_diva", "chaotic_optimist", "sleepy_beat", "snack_scholar"
    );
    private static final Map<String, List<String>> TALK = Map.of(
        "dry_wit", List.of("dialogue.wapiticraft_musicians.legacy.dry_wit.talk.0", "dialogue.wapiticraft_musicians.legacy.dry_wit.talk.1", "dialogue.wapiticraft_musicians.legacy.dry_wit.talk.2"),
        "dramatic_diva", List.of("dialogue.wapiticraft_musicians.legacy.dramatic_diva.talk.0", "dialogue.wapiticraft_musicians.legacy.dramatic_diva.talk.1", "dialogue.wapiticraft_musicians.legacy.dramatic_diva.talk.2"),
        "chaotic_optimist", List.of("dialogue.wapiticraft_musicians.legacy.chaotic_optimist.talk.0", "dialogue.wapiticraft_musicians.legacy.chaotic_optimist.talk.1", "dialogue.wapiticraft_musicians.legacy.chaotic_optimist.talk.2"),
        "sleepy_beat", List.of("dialogue.wapiticraft_musicians.legacy.sleepy_beat.talk.0", "dialogue.wapiticraft_musicians.legacy.sleepy_beat.talk.1", "dialogue.wapiticraft_musicians.legacy.sleepy_beat.talk.2"),
        "snack_scholar", List.of("dialogue.wapiticraft_musicians.legacy.snack_scholar.talk.0", "dialogue.wapiticraft_musicians.legacy.snack_scholar.talk.1", "dialogue.wapiticraft_musicians.legacy.snack_scholar.talk.2")
    );

    private MusicianDialogue() {}

    /** Kept for callers of the legacy chat interaction; dialogue text is supplied by language resources. */
    public static void assignPersonality(MusicianEntity musician) {
        if (musician.getPersistentData().contains(PERSONALITY)) return;
        musician.getPersistentData().putString(PERSONALITY,
            PERSONALITIES.get(musician.getRandom().nextInt(PERSONALITIES.size())));
    }

    public static void onPlayerTalk(MusicianEntity musician, Player player) {
        if (!(musician.level() instanceof ServerLevel) || !(player instanceof ServerPlayer serverPlayer)) return;
        assignPersonality(musician);
        String id = validPersonality(musician.getPersistentData().getString(PERSONALITY));
        String lineKey = choose(musician, TALK.get(id), "talk");
        Component response = Component.translatable(lineKey);
        serverPlayer.sendSystemMessage(Component.translatable(SPEAKER_KEY, musician.getName(), response));
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof MusicianEntity musician) || !musician.isRecruited() || musician.isSleeping()
                || !(musician.level() instanceof ServerLevel level) || level.isClientSide
                || level.getGameTime() % 20 != Math.floorMod(musician.getId(), 20)) return;
        if (MusicianNeeds.foodLevel(musician) > HUNGRY_AT || !musician.hasRestriction()) return;
        long now = level.getGameTime();
        long last = musician.getPersistentData().getLong(LAST_HUNGER_TIME);
        if (now - last < HUNGER_COOLDOWN || !hasNearbyPlayer(musician, level)) return;
        if (hasFoodInFridges(musician, level)) return;

        MusicianProfile profile = MusicianProfiles.profile(musician);
        String lineKey = "dialogue.wapiticraft_musicians.profile." + profile.dialogueSetId() + ".hungry_empty_fridge";
        Component message = Component.translatable(SPEAKER_KEY, musician.getName(), Component.translatable(lineKey));
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(musician) <= PLAYER_RADIUS * PLAYER_RADIUS) player.sendSystemMessage(message);
        }
        musician.getPersistentData().putLong(LAST_HUNGER_TIME, now);
    }

    private static boolean hasNearbyPlayer(MusicianEntity musician, ServerLevel level) {
        for (ServerPlayer player : level.players())
            if (player.distanceToSqr(musician) <= PLAYER_RADIUS * PLAYER_RADIUS) return true;
        return false;
    }

    private static boolean hasFoodInFridges(MusicianEntity musician, ServerLevel level) {
        BlockPos center = musician.getRestrictCenter();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-8, -3, -8), center.offset(8, 3, 8))) {
            if (!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof FridgeBlockEntity fridge)) continue;
            for (int slot = 0; slot < fridge.getContainerSize(); slot++) {
                ItemStack stack = fridge.getItem(slot);
                if (!stack.isEmpty() && stack.has(DataComponents.FOOD)) return true;
            }
        }
        return false;
    }

    private static String validPersonality(String id) {
        return PERSONALITIES.contains(id) ? id : "dry_wit";
    }

    private static String choose(MusicianEntity musician, List<String> lines, String context) {
        int index = musician.getRandom().nextInt(lines.size());
        String key = context + "." + index;
        String previous = musician.getPersistentData().getString(LAST_LINE);
        if (lines.size() > 1 && key.equals(previous)) index = (index + 1) % lines.size();
        musician.getPersistentData().putString(LAST_LINE, context + "." + index);
        return lines.get(index);
    }
}
