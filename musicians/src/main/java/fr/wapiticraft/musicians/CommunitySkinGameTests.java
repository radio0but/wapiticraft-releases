package fr.wapiticraft.musicians;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Musicians.ID)
@PrefixGameTestTemplate(false)
public final class CommunitySkinGameTests {
    private CommunitySkinGameTests() {}

    @GameTest(template = "empty")
    public static void catalogueRejectsUnlicensedOrInvalidSkins(GameTestHelper helper) {
        String json = """
            {"data":{"items":[
              {"id":"11111111-1111-4111-8111-111111111111","type":"skin","title":"Blue hoodie","license":"CC-BY-4.0","model":"slim","resolution":64,"sourceUrl":"https://mcskingen.com/skins/blue","author":{"id":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa","name":"Artist"},"attributions":[{"publicationId":"22222222-2222-4222-8222-222222222222","author":"Earlier Artist","title":"Source work","license":"CC0","sourceUrl":"https://mcskingen.com/skins/source"}],"assets":[{"id":"33333333-3333-4333-8333-333333333333","kind":"skin","mime":"image/png","byteSize":24,"sha256":"0000000000000000000000000000000000000000000000000000000000000000","metadata":{"target":"java"},"downloadUrl":"https://mcskingen.com/api/v1/assets/33333333-3333-4333-8333-333333333333"}]},
              {"id":"44444444-4444-4444-8444-444444444444","type":"skin","title":"Free skin","license":"CC0","model":"classic","resolution":64,"sourceUrl":"https://mcskingen.com/skins/free","author":{"id":"bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb","name":"Maker"},"attributions":[],"assets":[{"id":"55555555-5555-4555-8555-555555555555","kind":"skin","mime":"image/png","byteSize":24,"sha256":"1111111111111111111111111111111111111111111111111111111111111111","metadata":{"target":"java"},"downloadUrl":"https://mcskingen.com/api/v1/assets/55555555-5555-4555-8555-555555555555"}]},
              {"id":"66666666-6666-4666-8666-666666666666","type":"skin","title":"Noncommercial skin","license":"CC-BY-NC-4.0","model":"classic","resolution":64,"sourceUrl":"https://mcskingen.com/skins/nc","author":{"id":"cccccccc-cccc-4ccc-8ccc-cccccccccccc","name":"Maker"},"attributions":[],"assets":[]},
              {"id":"77777777-7777-4777-8777-777777777777","type":"skin","title":"Unknown license","license":"ARR","model":"classic","resolution":64,"sourceUrl":"https://mcskingen.com/skins/arr","author":{"id":"dddddddd-dddd-4ddd-8ddd-dddddddddddd","name":"Maker"},"attributions":[],"assets":[]},
              {"id":"88888888-8888-4888-8888-888888888888","type":"texture","title":"Wrong type","license":"CC0","model":"classic","resolution":64,"sourceUrl":"https://mcskingen.com/skins/wrong","author":{"id":"eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee","name":"Maker"},"attributions":[],"assets":[]},
              {"id":"99999999-9999-4999-8999-999999999999","type":"skin","title":"Missing PNG asset","license":"CC0","model":"classic","resolution":64,"sourceUrl":"https://mcskingen.com/skins/missing","author":{"id":"ffffffff-ffff-4fff-8fff-ffffffffffff","name":"Maker"},"attributions":[],"assets":[]},
              {"id":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa","type":"skin","title":"NC inherited","license":"CC0","model":"classic","resolution":64,"sourceUrl":"https://mcskingen.com/skins/inherited-nc","author":{"id":"abababab-abab-4bab-8bab-abababababab","name":"Maker"},"attributions":[{"publicationId":"cdcdcdcd-cdcd-4dcd-8dcd-cdcdcdcdcdcd","author":"NC Artist","title":"Source","license":"CC-BY-NC-4.0","sourceUrl":"https://mcskingen.com/skins/nc-source"}],"assets":[{"id":"dededede-dede-4ede-8ede-dededededede","kind":"skin","mime":"image/png","byteSize":24,"sha256":"2222222222222222222222222222222222222222222222222222222222222222","metadata":{"target":"java"},"downloadUrl":"https://mcskingen.com/api/v1/assets/dededede-dede-4ede-8ede-dededededede"}]},
              {"id":"abababab-abab-4bab-8bab-abababababab","type":"skin","title":"Bedrock target","license":"CC0","model":"classic","resolution":64,"sourceUrl":"https://mcskingen.com/skins/bedrock","author":{"id":"acacacac-acac-4cac-8cac-acacacacacac","name":"Maker"},"attributions":[],"assets":[{"id":"adadadad-adad-4dad-8dad-adadadadadad","kind":"skin","mime":"image/png","byteSize":24,"sha256":"3333333333333333333333333333333333333333333333333333333333333333","metadata":{"target":"bedrock"},"downloadUrl":"https://mcskingen.com/api/v1/assets/adadadad-adad-4dad-8dad-adadadadadad"}]}
            ],"nextCursor":"next-page-token","limit":50}}
            """;
        var page = CommunitySkinCatalog.parsePage(json);
        if (page.skins().size() != 2 || !"next-page-token".equals(page.nextCursor())) {
            helper.fail("MCSkinGen data.items and nextCursor schema or exact license filtering failed"); return;
        }
        var by = page.skins().get(0);
        if (!by.model().equals("slim") || !by.license().equals("CC-BY-4.0") || !by.author().equals("Artist")
                || !by.sourceUrl().equals("https://mcskingen.com/skins/blue") || by.attributions().size() != 1
                || !by.assetId().equals("33333333-3333-4333-8333-333333333333")) {
            helper.fail("CC-BY publication lost its model, asset or inherited attribution"); return;
        }
        var cc0 = page.skins().get(1);
        if (!cc0.license().equals("CC0") || !cc0.model().equals("classic")) {
            helper.fail("CC0 publication metadata was not preserved"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void cataloguePaginationDeduplicatesAndSkinSelectionRotates(GameTestHelper helper) {
        var first = testSkin("11111111-1111-4111-8111-111111111111", "One");
        var second = testSkin("22222222-2222-4222-8222-222222222222", "Two");
        var third = testSkin("33333333-3333-4333-8333-333333333333", "Three");
        var unique = java.util.List.of(first, second, third);

        var recent = new java.util.ArrayDeque<String>();
        java.util.Set<String> assigned = new java.util.HashSet<>();
        var random = new java.util.Random(891);
        for (int i = 0; i < unique.size(); i++) {
            var choice = CommunitySkinCatalog.chooseSkin(unique, recent, random::nextInt);
            if (!assigned.add(choice.id())) { helper.fail("A skin repeated before the sample pool was exhausted"); return; }
        }
        String last = recent.peekLast();
        var nextCycle = CommunitySkinCatalog.chooseSkin(unique, recent, random::nextInt);
        if (nextCycle.id().equals(last)) { helper.fail("The first skin after pool exhaustion repeated immediately"); return; }

        var twoSkins = java.util.List.of(first, second);
        recent.clear();
        String previous = null;
        for (int i = 0; i < 8; i++) {
            String selected = CommunitySkinCatalog.chooseSkin(twoSkins, recent, random::nextInt).id();
            if (selected.equals(previous)) { helper.fail("A two-skin pool should alternate without immediate repeats"); return; }
            previous = selected;
        }

        recent.clear();
        CommunitySkinCatalog.chooseSkin(twoSkins, recent, bound -> 0);
        var changedPool = java.util.List.of(third, testSkin("44444444-4444-4444-8444-444444444444", "Four"));
        CommunitySkinCatalog.chooseSkin(changedPool, recent, bound -> 0);
        if (!recent.contains(first.id())) { helper.fail("A skin from an earlier sample pool must remain in recent history"); return; }
        var returnedPool = java.util.List.of(first, second);
        var afterPoolChange = CommunitySkinCatalog.chooseSkin(returnedPool, recent, bound -> 0);
        if (!afterPoolChange.id().equals(second.id())) {
            helper.fail("A skin recently used before a catalog pool change must still be avoided"); return;
        }

        var page = CommunitySkinCatalog.parsePage("""
                {"data":{"items":[],"nextCursor":"opaque-cursor-2","limit":50}}
                """);
        if (!"opaque-cursor-2".equals(page.nextCursor()) || !CommunitySkinCatalog.isPublicationId(first.id())) {
            helper.fail("MCSkinGen opaque cursor or UUID identity was not parsed"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void skinRenderUsernameBankAndProfilePreflightAreStrict(GameTestHelper helper) {
        var usernames = CommunitySkinCatalog.skinRenderUsernamesForTest();
        if (!usernames.isEmpty() || CommunitySkinCatalog.externalSkinsEnabled()) {
            helper.fail("The public build must not have external player skins enabled"); return;
        }
        if (!CommunitySkinCatalog.parseSkinRenderUsernames("{\"usernames\":[\"Notch\",\"notch\",\"bad name\",\"Valid_2\"]}")
                .equals(java.util.List.of("Notch", "Valid_2"))) {
            helper.fail("Skin Render username validation/deduplication must be case-insensitive"); return;
        }
        CommunitySkinCatalog.PlayerSkinProfile profile;
        try {
            profile = CommunitySkinCatalog.parsePlayerProfile("Notch", """
                    {"uuid":"069a79f444e94726a5befca90e38aaf5","name":"Notch","model":"classic",
                     "skinUrl":"https://textures.minecraft.net/texture/292009a4925b58f02c77dadc3ecef07ea4c7472f64e0fdc32ce5522489362680",
                     "skinHash":"292009a4925b58f02c77dadc3ecef07ea4c7472f64e0fdc32ce5522489362680"}
                    """);
        } catch (java.io.IOException unexpected) {
            helper.fail("Valid Skin Render profile fixture was rejected"); return;
        }
        if (!profile.uuid().equals("069a79f4-44e9-4726-a5be-fca90e38aaf5")
                || !profile.model().equals("classic") || !profile.username().equals("Notch")) {
            helper.fail("Skin Render profile UUID/model/name was not normalized and preserved"); return;
        }
        boolean rejectedDefault = false;
        try {
            CommunitySkinCatalog.parsePlayerProfile("Notch", """
                    {"uuid":"069a79f444e94726a5befca90e38aaf5","name":"Notch","model":"default",
                     "skinUrl":"https://textures.minecraft.net/texture/292009a4925b58f02c77dadc3ecef07ea4c7472f64e0fdc32ce5522489362680",
                     "skinHash":"292009a4925b58f02c77dadc3ecef07ea4c7472f64e0fdc32ce5522489362680"}
                    """);
        } catch (java.io.IOException expected) { rejectedDefault = true; }
        if (!rejectedDefault) { helper.fail("Default/unknown Skin Render model must be rejected"); return; }
        boolean rejectedMismatch = false;
        try { CommunitySkinCatalog.parsePlayerProfile("Notch", "{\"uuid\":\"069a79f444e94726a5befca90e38aaf5\",\"name\":\"Other\",\"model\":\"classic\",\"skinUrl\":\"https://textures.minecraft.net/texture/292009a4925b58f02c77dadc3ecef07ea4c7472f64e0fdc32ce5522489362680\",\"skinHash\":\"292009a4925b58f02c77dadc3ecef07ea4c7472f64e0fdc32ce5522489362680\"}"); }
        catch (java.io.IOException expected) { rejectedMismatch = true; }
        if (!rejectedMismatch) { helper.fail("A reassigned/mismatched username must be rejected"); return; }
        if (!CommunitySkinCatalog.isUsableSkinRenderImageResponse(200, "image/png", "")
                || CommunitySkinCatalog.isUsableSkinRenderImageResponse(200, "image/png", "no-skin")
                || CommunitySkinCatalog.isUsableSkinRenderImageResponse(404, "image/png", "")
                || CommunitySkinCatalog.isUsableSkinRenderImageResponse(200, "text/plain", "")) {
            helper.fail("Skin Render fallback/default/error/non-PNG responses must be rejected"); return;
        }
        String skinHash = "292009a4925b58f02c77dadc3ecef07ea4c7472f64e0fdc32ce5522489362680";
        String textureUrl = CommunitySkinCatalog.skinRenderTexturePathForTest(skinHash);
        if (!textureUrl.contains("/render/texture:" + skinHash + "/skin?size=64&default=none")) {
            helper.fail("Skin Render download must pin the preflighted texture hash and preserve its literal colon"); return;
        }
        boolean rejectedBadHash = false;
        try { CommunitySkinCatalog.skinRenderTexturePathForTest("not-a-texture-hash"); }
        catch (IllegalArgumentException expected) { rejectedBadHash = true; }
        if (!rejectedBadHash) { helper.fail("Skin Render texture URL accepted a malformed hash"); return; }
        String repeatedHash = "deadbeef".repeat(8);
        if (!CommunitySkinCatalog.reservePlayerTexture(repeatedHash, java.util.Set.of())
                || CommunitySkinCatalog.reservePlayerTexture(repeatedHash, java.util.Set.of())) {
            helper.fail("Skin Render texture hashes must not be assigned twice concurrently"); return;
        }
        CommunitySkinCatalog.releasePlayerTexture(repeatedHash);
        CommunitySkinCatalog.rememberPlayerTexture(repeatedHash);
        if (CommunitySkinCatalog.reservePlayerTexture(repeatedHash, java.util.Set.of())) {
            helper.fail("Recently assigned Skin Render texture hashes must be avoided"); return;
        }
        String oldestHash = null;
        String newestHash = null;
        for (int i = 0; i < 36; i++) {
            String hash = CommunitySkinCatalog.sha256ForTest(("pool-profile-" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if (i == 0) oldestHash = hash;
            newestHash = hash;
            CommunitySkinCatalog.rememberPlayerTexture(hash);
        }
        if (!CommunitySkinCatalog.reservePlayerTexture(oldestHash, java.util.Set.of())) {
            helper.fail("A 36-profile bank must recycle hashes after the short recent-history window expires"); return;
        }
        CommunitySkinCatalog.releasePlayerTexture(oldestHash);
        if (CommunitySkinCatalog.reservePlayerTexture(newestHash, java.util.Set.of())) {
            helper.fail("The latest profile must remain in the recent-history window"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void generatedCharacterNameIsDistinctAndPersistent(GameTestHelper helper) {
        var level = helper.getLevel();
        MusicianEntity visitor = MusicianRegistry.MUSICIAN.get().create(level);
        if (visitor == null) { helper.fail("Could not create musician entity"); return; }
        BlockPos spawn = helper.absolutePos(new BlockPos(2, 1, 2));
        visitor.moveTo(spawn.getX() + .5, spawn.getY(), spawn.getZ() + .5, 0, 0);
        level.addFreshEntity(visitor);
        visitor.beginVisit(level, false);
        String displayName = visitor.getCustomName() == null ? "" : visitor.getCustomName().getString();
        if (!displayName.matches("[A-Za-z]+ [A-Za-z]+")
                || CommunitySkinCatalog.skinRenderUsernamesForTest().stream().anyMatch(displayName::equalsIgnoreCase)) {
            helper.fail("NPC needs its own generated first-and-last name, separate from source player handle"); return;
        }
        String profileId = MusicianProfiles.profileId(visitor);
        String skinId = visitor.getSkinId();
        var saved = visitor.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        MusicianEntity restored = MusicianRegistry.MUSICIAN.get().create(level);
        if (restored == null) { helper.fail("Could not create persistence fixture"); return; }
        restored.load(saved.copy());
        if (restored.getCustomName() == null || !displayName.equals(restored.getCustomName().getString())
                || !MusicianProfiles.profileId(restored).equals(profileId) || !restored.getSkinId().equals(skinId)) {
            helper.fail("Generated NPC display name changed during entity save/load"); return;
        }
        var recruitedTag = saved.copy();
        recruitedTag.putBoolean("Recruited", true);
        MusicianEntity restoredRecruited = MusicianRegistry.MUSICIAN.get().create(level);
        if (restoredRecruited == null) { helper.fail("Could not create recruited persistence fixture"); return; }
        restoredRecruited.load(recruitedTag);
        if (!restoredRecruited.isRecruited() || restoredRecruited.getCustomName() == null
                || !displayName.equals(restoredRecruited.getCustomName().getString())
                || !MusicianProfiles.profileId(restoredRecruited).equals(profileId)
                || !restoredRecruited.getSkinId().equals(skinId)) {
            helper.fail("Recruited musician name/profile/skin identity changed during entity save/load"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void communityPngValidatorRequires64By64(GameTestHelper helper) {
        byte[] png = fakePngHeader(64, 64);
        if (!SkinPngValidator.isMinecraft64x64(png)) { helper.fail("valid 64x64 PNG header was rejected"); return; }
        byte[] validImage;
        try { validImage = validPng64(); }
        catch (java.io.IOException exception) { helper.fail("Could not construct synthetic PNG fixture"); return; }
        String hash = CommunitySkinCatalog.sha256ForTest(validImage);
        if (!CommunitySkinCatalog.validPngForTest(validImage, hash, validImage.length)
                || CommunitySkinCatalog.validPngForTest(validImage, "0".repeat(64), validImage.length)
                || CommunitySkinCatalog.validPngForTest(validImage, hash, validImage.length + 1)) {
            helper.fail("server asset validator must require exact byte size and SHA-256"); return;
        }
        if (SkinPngValidator.isMinecraft64x64(fakePngHeader(64, 32))) { helper.fail("legacy 64x32 skin was accepted"); return; }
        png[0] = 0;
        if (SkinPngValidator.isMinecraft64x64(png)) { helper.fail("invalid PNG signature was accepted"); return; }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void skinCacheMissOrCorruptDiskDoesNotDropIncomingTexture(GameTestHelper helper) {
        for (String pathState : java.util.List.of("missing", "corrupt")) {
            var state = new SkinTextureCacheState();
            String id = pathState + "-11111111-1111-4111-8111-111111111111";
            byte[] payload = new byte[]{1, 2, 3, 4};
            if (!state.begin(id)) { helper.fail("Disk cache " + pathState + " read did not acquire pending state"); return; }
            if (state.offerPayload(id, payload) != null) { helper.fail("Payload should wait while disk cache " + pathState + " read is in flight"); return; }
            byte[] handedOff = state.finish(id);
            if (!java.util.Arrays.equals(payload, handedOff) || !state.isPending(id)) {
                helper.fail("Disk cache " + pathState + " failure lost the valid incoming payload"); return;
            }
            state.markLoaded(id);
            if (!state.isLoaded(id) || state.isPending(id) || state.offerPayload(id, payload) != null) {
                helper.fail("Incoming texture did not reach loaded state exactly once after " + pathState + " cache"); return;
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void visitorSpawnEggCreatesTemporaryVisitor(GameTestHelper helper) {
        var level = helper.getLevel();
        var serverLevel = (net.minecraft.server.level.ServerLevel) level;
        VisitorRegistry registry = VisitorRegistry.get(serverLevel);
        long previousDayTime = level.getDayTime();
        level.setDayTime(1_000L);
        MusicianEntity visitor = null;
        try {
            visitor = MusicianRegistry.MUSICIAN.get().create(level);
            if (visitor == null) { helper.fail("Could not create musician entity"); return; }
            BlockPos spawn = helper.absolutePos(new BlockPos(2, 1, 2));
            visitor.moveTo(spawn.getX() + .5, spawn.getY(), spawn.getZ() + .5, 0, 0);
            visitor.finalizeSpawn(level, level.getCurrentDifficultyAt(spawn), MobSpawnType.SPAWN_EGG, null);
            if (visitor.isRecruited() || !visitor.hasRestriction() || !visitor.hasCustomName()) {
                helper.fail("Spawn egg did not initialize visitor status, home area, and name"); return;
            }
            if (!CommunitySkinCatalog.isPublicationId(visitor.getSkinId())
                    && !java.util.Set.of("cyan_hoodie", "rose_explorer", "camo_soldier").contains(visitor.getSkinId())) {
                helper.fail("Spawn egg visitor has neither a community nor bundled fallback skin"); return;
            }
            long day = Math.floorDiv(level.getDayTime(), 24000L);
            if (visitor.hasVisitExpired(day * 24000L + 1000L)) { helper.fail("New spawn-egg visitor is already expired"); return; }
            if (!visitor.hasVisitExpired(day * 24000L + 12000L) || !visitor.hasVisitExpired((day + 1) * 24000L)) {
                helper.fail("Spawn-egg visitor must expire at sunset or when the next day begins"); return;
            }
            if (!visitor.isManualSpawnEggVisitor()) {
                helper.fail("Spawn-egg visitor must be marked as a manual visit"); return;
            }
            helper.succeed();
        } finally {
            level.setDayTime(previousDayTime);
            if (visitor != null) registry.release(visitor.getUUID());
        }
    }

    @GameTest(template = "empty")
    public static void recruitedLegacyNbtWithoutFridgeRemainsPersistent(GameTestHelper helper) {
        MusicianEntity source = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        MusicianEntity restored = MusicianRegistry.MUSICIAN.get().create(helper.getLevel());
        if (source == null || restored == null) { helper.fail("Could not create recruited persistence fixtures"); return; }
        source.beginVisit(helper.getLevel(), false);
        source.setCustomName(net.minecraft.network.chat.Component.literal("Legacy Recruited Musician"));
        String profileId = MusicianProfiles.profileId(source);
        CompoundTag legacy = source.saveWithoutId(new CompoundTag());
        legacy.putBoolean("Recruited", true);
        legacy.remove("Fridge");
        legacy.remove("PersistenceRequired");
        legacy.remove("VisitorExpiresAt");

        restored.load(legacy);
        if (!restored.isRecruited() || !restored.isPersistenceRequired()
                || restored.getCustomName() == null
                || !"Legacy Recruited Musician".equals(restored.getCustomName().getString())
                || !profileId.equals(MusicianProfiles.profileId(restored))) {
            helper.fail("Legacy recruited NBT without Fridge or vanilla persistence flag must retain persistence and identity"); return;
        }
        CompoundTag resaved = restored.saveWithoutId(new CompoundTag());
        if (!resaved.getBoolean("Recruited") || !resaved.getBoolean("PersistenceRequired")) {
            helper.fail("Re-saving a recruited entity must retain both recruited and persistence flags"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void lateSpawnEggVisitorDeadlineSurvivesSaveReload(GameTestHelper helper) {
        var level = helper.getLevel();
        var serverLevel = (net.minecraft.server.level.ServerLevel) level;
        long previousDayTime = level.getDayTime();
        VisitorRegistry registry = VisitorRegistry.get(serverLevel);
        BlockPos reservationAnchor = helper.absolutePos(new BlockPos(2, 1, 2));
        java.util.UUID conflictingReservation = java.util.UUID.randomUUID();
        MusicianEntity visitor = null;
        MusicianEntity restored = null;
        level.setDayTime(13_000L);
        try {
            visitor = MusicianRegistry.MUSICIAN.get().create(level);
            if (visitor == null) { helper.fail("Could not create late spawn-egg visitor"); return; }
            BlockPos spawn = reservationAnchor;
            visitor.moveTo(spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D, 0.0F, 0.0F);
            visitor.finalizeSpawn(level, level.getCurrentDifficultyAt(spawn), MobSpawnType.SPAWN_EGG, null);
            long nextSunset = 36_000L;
            if (visitor.isRecruited() || visitor.hasVisitExpired(12_999L)
                    || visitor.hasVisitExpired(23_999L) || visitor.hasVisitExpired(35_999L)
                    || !visitor.hasVisitExpired(nextSunset)) {
                helper.fail("A spawn-egg visitor created after sunset must expire at the following sunset"); return;
            }
            CompoundTag saved = visitor.saveWithoutId(new CompoundTag());
            // Simulate another visitor having claimed this chunk while the egg
            // entity was unloaded. A manual visitor must survive that conflict.
            registry.reserve(serverLevel, reservationAnchor, conflictingReservation);
            restored = MusicianRegistry.MUSICIAN.get().create(level);
            if (restored == null) { helper.fail("Could not create visitor reload fixture"); return; }
            restored.load(saved.copy());
            if (restored.isRecruited() || restored.hasVisitExpired(35_999L)
                    || !restored.hasVisitExpired(nextSunset)
                    || !restored.isManualSpawnEggVisitor()
                    || !visitor.getUUID().equals(restored.getUUID())
                    || !visitor.getName().getString().equals(restored.getName().getString())
                    || !visitor.getSkinId().equals(restored.getSkinId())
                    || !MusicianProfiles.profileId(visitor).equals(MusicianProfiles.profileId(restored))) {
                helper.fail("Late spawn-egg visitor deadline and identity must survive save/reload through next sunset"); return;
            }
            if (!level.addFreshEntity(restored)) { helper.fail("Reloaded manual visitor could not be added to the world"); return; }
            restored.tick();
            if (restored.isRemoved() || !registry.occupied(serverLevel, reservationAnchor)) {
                helper.fail("Reloaded manual visitor must survive its tick despite the original visit's reservation"); return;
            }
            helper.succeed();
        } finally {
            level.setDayTime(previousDayTime);
            if (visitor != null) registry.release(visitor.getUUID());
            registry.release(conflictingReservation);
            if (restored != null && !restored.isRemoved()) restored.discard();
        }
    }

    @GameTest(template = "empty")
    public static void visitIdentityRoundTripsButExpiresAfterDay(GameTestHelper helper) {
        var level = helper.getLevel();
        MusicianEntity visitor = MusicianRegistry.MUSICIAN.get().create(level);
        if (visitor == null) { helper.fail("Could not create visitor for save test"); return; }
        visitor.beginVisit(level, false);
        byte[] image;
        try { image = validPng64(); }
        catch (java.io.IOException exception) { helper.fail("Could not construct synthetic PNG fixture"); return; }
        String hash = CommunitySkinCatalog.sha256ForTest(image);
        var skin = new CommunitySkinCatalog.Skin("aaaaaaaa-1111-4111-8111-111111111111",
                "bbbbbbbb-2222-4222-8222-222222222222", image.length, hash, "Raincoat", "slim", "CC-BY-4.0",
                "Skin Artist", "https://mcskingen.com/skins/raincoat",
                java.util.List.of(new CommunitySkinCatalog.Attribution("Earlier Artist", "CC0", "https://mcskingen.com/skins/source")));
        visitor.applyCommunitySkin(skin);
        String name = visitor.getName().getString();
        String profile = MusicianProfiles.profileId(visitor);
        int guitar = MusicianProfiles.skill(visitor, MusicalSkill.GUITAR);
        long visitDay = Math.floorDiv(level.getDayTime(), 24000L);
        var saved = visitor.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        MusicianEntity restoredVisitor = MusicianRegistry.MUSICIAN.get().create(level);
        if (restoredVisitor == null) { helper.fail("Could not create reloaded visitor"); return; }
        restoredVisitor.load(saved.copy());
        if (restoredVisitor.isRecruited() || !restoredVisitor.getName().getString().equals(name)
                || !MusicianProfiles.profileId(restoredVisitor).equals(profile)
                || MusicianProfiles.skill(restoredVisitor, MusicalSkill.GUITAR) != guitar
                || !restoredVisitor.getSkinId().equals("aaaaaaaa-1111-4111-8111-111111111111") || !restoredVisitor.isSlimSkin()
                || !restoredVisitor.getSkinCreditName().equals("Skin Artist")
                || !restoredVisitor.getSkinLicense().equals("CC-BY-4.0") || restoredVisitor.skinRecord().attributions().size() != 1) {
            helper.fail("Visitor identity/profile/skin changed across a same-visit save and reload"); return;
        }
        if (restoredVisitor.hasVisitExpired(visitDay * 24000L + 11_999L)
                || !restoredVisitor.hasVisitExpired(visitDay * 24000L + 12_000L)
                || !restoredVisitor.hasVisitExpired((visitDay + 1) * 24000L)) {
            helper.fail("Visitor expiration does not match its current day and sunset"); return;
        }
        var recruitedTag = saved.copy();
        recruitedTag.putBoolean("Recruited", true);
        MusicianEntity restoredRecruited = MusicianRegistry.MUSICIAN.get().create(level);
        if (restoredRecruited == null) { helper.fail("Could not create reloaded recruited musician"); return; }
        restoredRecruited.load(recruitedTag);
        if (!restoredRecruited.isRecruited() || !restoredRecruited.getName().getString().equals(name)
                || !restoredRecruited.getSkinId().equals("aaaaaaaa-1111-4111-8111-111111111111")
                || !MusicianProfiles.profileId(restoredRecruited).equals(profile)) {
            helper.fail("Recruited musician identity did not survive reload"); return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void visitorNamesAvoidLoadedDuplicates(GameTestHelper helper) {
        var level = helper.getLevel();
        java.util.Set<String> names = new java.util.HashSet<>();
        for (int i = 0; i < 24; i++) {
            MusicianEntity visitor = MusicianRegistry.MUSICIAN.get().create(level);
            if (visitor == null) { helper.fail("Could not create musician for name test"); return; }
            BlockPos pos = helper.absolutePos(new BlockPos(2 + i % 6, 1, 2 + i / 6));
            visitor.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
            if (!level.addFreshEntity(visitor)) { helper.fail("Could not add musician for name test"); return; }
            visitor.beginVisit(level, false);
            String name = visitor.getName().getString();
            if (!names.add(name)) { helper.fail("Duplicate name among loaded visitors: " + name); return; }
        }
        helper.succeed();
    }

    private static byte[] fakePngHeader(int width, int height) {
        byte[] bytes = new byte[24];
        byte[] signature = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
        System.arraycopy(signature, 0, bytes, 0, signature.length);
        bytes[12] = 'I'; bytes[13] = 'H'; bytes[14] = 'D'; bytes[15] = 'R';
        writeInt(bytes, 16, width); writeInt(bytes, 20, height);
        return bytes;
    }
    private static CommunitySkinCatalog.Skin testSkin(String id, String name) {
        return new CommunitySkinCatalog.Skin(id, "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", 24,
                "0".repeat(64), name, "classic", "CC0", "Test Artist", "https://mcskingen.com/skins/test", java.util.List.of());
    }
    private static byte[] validPng64() throws java.io.IOException {
        var image = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var output = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
    private static void writeInt(byte[] bytes, int offset, int value) {
        bytes[offset] = (byte) (value >>> 24); bytes[offset + 1] = (byte) (value >>> 16);
        bytes[offset + 2] = (byte) (value >>> 8); bytes[offset + 3] = (byte) value;
    }
}
