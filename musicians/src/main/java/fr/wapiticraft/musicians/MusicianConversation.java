package fr.wapiticraft.musicians;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ComponentSerialization;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Server-authoritative conversation sessions and dialogue choices for musicians. */
public final class MusicianConversation {
    private static final long SESSION_TICKS = 20L * 120L;
    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();

    private MusicianConversation() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2")
            .playToServer(Choice.TYPE, Choice.CODEC, (payload, context) -> context.enqueueWork(() -> handle(context, payload)))
            .playToClient(View.TYPE, View.CODEC, (payload, context) -> context.enqueueWork(() -> {
                if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
                    fr.wapiticraft.musicians.client.MusicianConversationScreen.open(payload);
            }));
    }

    public static void open(MusicianEntity musician, ServerPlayer player) {
        if (!(musician.level() instanceof ServerLevel level) || player.level() != level || musician.isRemoved()) return;
        if (player.distanceToSqr(musician) > 64.0D) return;
        MusicianProfiles.assignIfMissing(musician);
        MusicianProfile profile = MusicianProfiles.profile(musician);
        SESSIONS.put(player.getUUID(), new Session(musician.getUUID(), level.dimension().location(), level.getGameTime() + SESSION_TICKS, heldContract(player)));
        PacketDistributor.sendToPlayer(player, view(musician, profile, "dialogue.wapiticraft_musicians.greeting", heldContract(player) != null, List.of()));
    }

    private static View view(MusicianEntity musician, MusicianProfile profile, String responseKey,
                             boolean contractHeld, List<StageOption> options) {
        return new View(musician.getId(), musician.getUUID(), musician.getName().getString(), musician.getSkinId(),
            musician.getSkinName(), musician.getSkinCreditName(), musician.getSkinLicense(), musician.getSkinPage(), musician.getSkinAttributions(),
            musician.getSkinProvider(),
            profile.id(), profile.dialogueSetId(), profile.biographyKey(),
            MusicianProfiles.skill(musician, MusicalSkill.GUITAR), MusicianProfiles.skill(musician, MusicalSkill.SINGING),
            MusicianProfiles.skill(musician, MusicalSkill.PIANO), MusicianProfiles.skill(musician, MusicalSkill.DRUMS),
            MusicianNeeds.foodLevel(musician), musician.isRecruited(), responseKey, contractHeld, options);
    }

    private static void handle(net.neoforged.neoforge.network.handling.IPayloadContext context, Choice choice) {
        if (!(context.player() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) return;
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || !session.musician.equals(choice.musician()) || !session.dimension.equals(level.dimension().location())
                || level.getGameTime() > session.expiresAt) { SESSIONS.remove(player.getUUID()); return; }
        var entity = level.getEntity(session.musician);
        if (!(entity instanceof MusicianEntity musician) || musician.isRemoved() || player.distanceToSqr(musician) > 64.0D) {
            SESSIONS.remove(player.getUUID()); return;
        }
        MusicianProfile profile = MusicianProfiles.profile(musician);
        UUID held = heldContract(player);
        boolean contractHeld = held != null && held.equals(session.contract());
        if (choice.action().equals("assign_show") || choice.action().startsWith("place_")) {
            if (!contractHeld) {
                PacketDistributor.sendToPlayer(player, view(musician, profile,
                        "show.wapiticraft_musicians.copy_required", false, List.of()));
                return;
            }
            if (choice.action().equals("assign_show")) {
                var options = ShowTravelGoal.options(musician, player, held);
                if (!options.isEmpty()) PacketDistributor.sendToPlayer(player, view(musician, profile,
                        "screen.wapiticraft_musicians.conversation.choose_position", true, options));
                return;
            }
            try {
                BlockPos position = BlockPos.of(Long.parseUnsignedLong(choice.action().substring(6), 36));
                if (ShowTravelGoal.offer(musician, player, held, position))
                    PacketDistributor.sendToPlayer(player, view(musician, profile,
                            "screen.wapiticraft_musicians.conversation.assignment_saved", true, List.of()));
            } catch (NumberFormatException invalid) {
                return;
            }
            return;
        }
        String response;
        switch (choice.action()) {
            case "back" -> response = "dialogue.wapiticraft_musicians.greeting";
            case "about" -> response = key(profile, "about");
            case "guitar" -> response = skillKey(profile, "guitar", MusicianProfiles.skill(musician, MusicalSkill.GUITAR));
            case "singing" -> response = skillKey(profile, "singing", MusicianProfiles.skill(musician, MusicalSkill.SINGING));
            case "piano" -> response = skillKey(profile, "piano", MusicianProfiles.skill(musician, MusicalSkill.PIANO));
            case "drums" -> response = skillKey(profile, "drums", MusicianProfiles.skill(musician, MusicalSkill.DRUMS));
            case "invite" -> response = key(profile, "invite");
            case "recruit" -> {
                if (musician.isRecruited()) response = "dialogue.wapiticraft_musicians.already_recruited";
                else if (musician.tryRecruit(player)) response = "dialogue.wapiticraft_musicians.recruited";
                else response = "dialogue.wapiticraft_musicians.recruit_failed";
            }
            case "leave" -> { SESSIONS.remove(player.getUUID()); return; }
            default -> { return; }
        }
        PacketDistributor.sendToPlayer(player, view(musician, profile, response, contractHeld, List.of()));
    }

    private static String skillKey(MusicianProfile profile, String instrument, int level) {
        String tier = level >= 75 ? "expert" : level >= 40 ? "experienced" : "beginner";
        if (instrument.equals("singing")) return "dialogue.wapiticraft_musicians.singing." + tier;
        return key(profile, "skill." + instrument + "." + tier);
    }

    private static String key(MusicianProfile profile, String branch) {
        return "dialogue.wapiticraft_musicians.profile." + profile.dialogueSetId() + "." + branch;
    }

    private static UUID heldContract(ServerPlayer player) {
        var stack = player.getMainHandItem();
        return ContractIdentity.isCopy(stack) ? ContractIdentity.canonicalId(stack).orElse(null) : null;
    }

    public record Session(UUID musician, ResourceLocation dimension, long expiresAt, UUID contract) {}

    public record StageOption(BlockPos position, Component label) {}

    public record Choice(UUID musician, String action) implements CustomPacketPayload {
        public static final Type<Choice> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID, "musician_dialogue_choice"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Choice> CODEC = StreamCodec.of(
            (buf, value) -> { buf.writeUUID(value.musician); buf.writeUtf(value.action, 24); },
            buf -> new Choice(buf.readUUID(), buf.readUtf(24)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record View(int entityId, UUID musician, String name, String skin, String skinName, String skinCreditName,
                       String skinLicense, String skinPage, String skinAttributions, String skinProvider, String profileId, String dialogueSet,
                       String biographyKey, int guitar, int singing, int piano, int drums, int food, boolean recruited,
                       String responseKey, boolean contractHeld, List<StageOption> stageOptions) implements CustomPacketPayload {
        public static final Type<View> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Musicians.ID, "musician_dialogue_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf, View> CODEC = StreamCodec.of((buf, v) -> {
            buf.writeVarInt(v.entityId); buf.writeUUID(v.musician); buf.writeUtf(v.name, 64); buf.writeUtf(v.skin, 64);
            buf.writeUtf(v.skinName, 128); buf.writeUtf(v.skinCreditName, 128); buf.writeUtf(v.skinLicense, 32); buf.writeUtf(v.skinPage, 1024);
            buf.writeUtf(v.skinAttributions, 4096); buf.writeUtf(v.skinProvider, 32);
            buf.writeUtf(v.profileId, 64); buf.writeUtf(v.dialogueSet, 64); buf.writeUtf(v.biographyKey, 160);
            buf.writeVarInt(v.guitar); buf.writeVarInt(v.singing); buf.writeVarInt(v.piano); buf.writeVarInt(v.drums);
            buf.writeVarInt(v.food); buf.writeBoolean(v.recruited); buf.writeUtf(v.responseKey, 160);
            buf.writeBoolean(v.contractHeld);
            buf.writeVarInt(v.stageOptions.size());
            for (StageOption option : v.stageOptions) {
                buf.writeBlockPos(option.position());
                ComponentSerialization.STREAM_CODEC.encode(buf, option.label());
            }
        }, buf -> new View(buf.readVarInt(), buf.readUUID(), buf.readUtf(64), buf.readUtf(64),
            buf.readUtf(128), buf.readUtf(128), buf.readUtf(32), buf.readUtf(1024), buf.readUtf(4096), buf.readUtf(32), buf.readUtf(64), buf.readUtf(64),
            buf.readUtf(160), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readUtf(160), buf.readBoolean(), readOptions(buf)));
        private static List<StageOption> readOptions(RegistryFriendlyByteBuf buf) {
            int count = buf.readVarInt();
            if (count < 0 || count > 256) throw new IllegalArgumentException("Invalid stage option count");
            var options = new java.util.ArrayList<StageOption>(count);
            for (int i = 0; i < count; i++) {
                options.add(new StageOption(buf.readBlockPos(), ComponentSerialization.STREAM_CODEC.decode(buf)));
            }
            return List.copyOf(options);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
