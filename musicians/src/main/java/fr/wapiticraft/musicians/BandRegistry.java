package fr.wapiticraft.musicians;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Musical lineups are independent from the player's commune, bed claims and fridge. */
final class BandRegistry extends SavedData {
    private static final Factory<BandRegistry> FACTORY = new Factory<>(BandRegistry::new, BandRegistry::load, null);
    private static final int MAX_BANDS = 32, MAX_MEMBERS = 12, MAX_HISTORY = 512;
    private final Map<UUID, Band> bands = new LinkedHashMap<>();
    record Member(UUID id, String name, MusicalSkill role, long joined) {}
    record Former(Member member, long left) {}
    record Band(UUID id, UUID owner, String name, String genre, long formed, boolean archived,
                List<Member> members, List<Former> history) {
        Band {
            members = List.copyOf(members);
            history = List.copyOf(history);
        }
        Band update(List<Member> members, List<Former> history, boolean archived) {
            return new Band(id, owner, name, genre, formed, archived, members, history);
        }
    }

    static BandRegistry get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "wapiticraft_musicians_bands");
    }
    void claimDemoOwner(UUID owner) {
        boolean[] changed={false};
        bands.replaceAll((id,b) -> {
            if (!b.owner().equals(DemoWorldOwnership.UNCLAIMED)) return b;
            changed[0]=true;
            return new Band(b.id(),owner,b.name(),b.genre(),b.formed(),b.archived(),b.members(),b.history());
        });
        if (changed[0]) setDirty();
    }
    List<Band> owned(UUID owner) {
        return bands.values().stream().filter(b -> b.owner().equals(owner)).toList();
    }
    Optional<Band> find(UUID owner, UUID id) {
        return Optional.ofNullable(bands.get(id)).filter(b -> b.owner().equals(owner));
    }
    Band create(UUID owner, String name, String genre, long tick) {
        List<Band> list = owned(owner);
        if (list.size() >= MAX_BANDS) throw new IllegalArgumentException("limit");
        if (list.stream().anyMatch(b -> !b.archived() && b.name().equalsIgnoreCase(name)))
            throw new IllegalArgumentException("taken");
        Band band = new Band(UUID.randomUUID(), owner, text(name, 48), text(genre, 32), tick, false, List.of(), List.of());
        saveBand(band);
        return band;
    }
    Band assign(UUID owner, UUID bandId, UUID musician, String name, MusicalSkill role, long tick) {
        Band old = active(owner, bandId);
        var roster = new ArrayList<>(old.members());
        var history = new ArrayList<>(old.history());
        Member previous = roster.stream().filter(m -> m.id().equals(musician)).findFirst().orElse(null);
        if (previous != null && previous.role() == role) return old;
        if (previous != null) { roster.remove(previous); remember(history, previous, tick); }
        if (roster.size() >= MAX_MEMBERS) throw new IllegalArgumentException("lineup_full");
        roster.add(new Member(musician, text(name, 80), role, tick));
        Band updated = old.update(roster, history, false);
        saveBand(updated);
        return updated;
    }
    Band remove(UUID owner, UUID bandId, UUID musician, long tick) {
        Band old = active(owner, bandId);
        var roster = new ArrayList<>(old.members());
        var history = new ArrayList<>(old.history());
        Member past = roster.stream().filter(m -> m.id().equals(musician)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("missing_member"));
        roster.remove(past);
        remember(history, past, tick);
        Band updated = old.update(roster, history, false);
        saveBand(updated);
        return updated;
    }
    Band archive(UUID owner, UUID bandId, long tick) {
        Band old = active(owner, bandId);
        var history = new ArrayList<>(old.history());
        for (Member member : old.members()) remember(history, member, tick);
        Band archived = old.update(List.of(), history, true);
        saveBand(archived);
        return archived;
    }
    private static String text(String s, int max) {
        String value = s.strip();
        if (value.isEmpty() || value.length() > max || value.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("invalid_text");
        return value;
    }
    private static void remember(List<Former> history, Member member, long tick) {
        if (history.size() >= MAX_HISTORY) history.removeFirst();
        history.add(new Former(member, tick));
    }
    private Band active(UUID owner, UUID bandId) {
        return find(owner, bandId).filter(b -> !b.archived()).orElseThrow(() -> new IllegalArgumentException("missing"));
    }
    private void saveBand(Band band) { bands.put(band.id(), band); setDirty(); }
    private static CompoundTag memberTag(Member x) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", x.id());
        tag.putString("Name", x.name());
        tag.putString("Role", x.role().name());
        tag.putLong("Joined", x.joined());
        return tag;
    }
    private static Member readMember(CompoundTag tag) {
        return new Member(tag.getUUID("Id"), text(tag.getString("Name"), 80),
            MusicalSkill.valueOf(tag.getString("Role")), tag.getLong("Joined"));
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        tag.putInt("Schema", 1);
        ListTag entries = new ListTag();
        for (Band band : bands.values()) {
            CompoundTag row = new CompoundTag();
            row.putUUID("Id", band.id()); row.putUUID("Owner", band.owner());
            row.putString("Name", band.name()); row.putString("Genre", band.genre());
            row.putLong("Formed", band.formed()); row.putBoolean("Archived", band.archived());
            ListTag roster = new ListTag(), history = new ListTag();
            for (Member member : band.members()) roster.add(memberTag(member));
            for (Former past : band.history()) {
                CompoundTag previous = memberTag(past.member());
                previous.putLong("Left", past.left()); history.add(previous);
            }
            row.put("Members", roster); row.put("History", history); entries.add(row);
        }
        tag.put("Bands", entries);
        return tag;
    }
    static BandRegistry load(CompoundTag tag, HolderLookup.Provider provider) {
        if (tag.getInt("Schema") != 1) throw new IllegalArgumentException("Invalid band metadata schema");
        BandRegistry data = new BandRegistry();
        for (Tag raw : tag.getList("Bands", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) raw;
            List<Member> roster = new ArrayList<>();
            List<Former> history = new ArrayList<>();
            ListTag members = row.getList("Members", Tag.TAG_COMPOUND), past = row.getList("History", Tag.TAG_COMPOUND);
            if (members.size() > MAX_MEMBERS || past.size() > MAX_HISTORY) throw new IllegalArgumentException("Invalid band records");
            for (Tag m : members) roster.add(readMember((CompoundTag) m));
            for (Tag h : past) {
                var prior = (CompoundTag) h;
                history.add(new Former(readMember(prior), prior.getLong("Left")));
            }
            Band band = new Band(row.getUUID("Id"), row.getUUID("Owner"), text(row.getString("Name"), 48),
                text(row.getString("Genre"), 32), row.getLong("Formed"), row.getBoolean("Archived"), roster, history);
            if (data.bands.putIfAbsent(band.id(), band) != null) throw new IllegalArgumentException("Duplicate band identity");
        }
        return data;
    }
}
