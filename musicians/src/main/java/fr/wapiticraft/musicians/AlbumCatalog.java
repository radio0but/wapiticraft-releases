package fr.wapiticraft.musicians;

import fr.wapiticraft.musicians.production.TrackStore;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Published editions are frozen; a saved draft can publish a new revision of the same release. */
final class AlbumCatalog extends SavedData {
    static final int MAX_TRACKS = 32, MAX_EDITIONS = 64, MAX_RELEASES_PER_PRODUCER = 64;
    private static final Factory<AlbumCatalog> FACTORY = new Factory<>(AlbumCatalog::new, AlbumCatalog::load, null);
    private final Map<UUID, Draft> drafts = new LinkedHashMap<>();
    private final Map<UUID, List<Edition>> editions = new LinkedHashMap<>();

    enum Format { SINGLE, EP, ALBUM, LIVE, COMPILATION }
    record Track(String hash, String title, long duration) {
        Track {
            if (hash == null || !hash.matches("[0-9a-f]{64}") || title == null || title.isBlank() || title.length() > 96 ||
                duration < 1 || duration > 1_800_000) throw new IllegalArgumentException("track");
        }
        static Track of(TrackStore.Track track) { return new Track(track.id(), track.title(), track.milliseconds()); }
    }
    record Credit(UUID musician, String name, MusicalSkill role) {
        Credit { Objects.requireNonNull(musician); Objects.requireNonNull(role); checkText(name, 80); }
    }
    record Draft(UUID id, UUID owner, UUID band, String title, Format format, List<Track> tracks) {
        Draft {
            Objects.requireNonNull(id); Objects.requireNonNull(owner); Objects.requireNonNull(band);
            Objects.requireNonNull(format); checkText(title, 80); tracks = List.copyOf(tracks);
            if (tracks.size() > MAX_TRACKS || tracks.stream().map(Track::hash).distinct().count() != tracks.size())
                throw new IllegalArgumentException("track_count");
        }
    }
    record Edition(UUID id, int version, UUID owner, UUID band, String artist, String title, Format format,
                   List<Track> tracks, List<Credit> credits, long published) {
        Edition {
            Objects.requireNonNull(id); Objects.requireNonNull(owner); Objects.requireNonNull(band);
            Objects.requireNonNull(format); checkText(artist, 48); checkText(title, 80);
            tracks = List.copyOf(tracks); credits = List.copyOf(credits);
            if (version <= 0 || version > MAX_EDITIONS || tracks.isEmpty() || tracks.size() > MAX_TRACKS || credits.size() > 24)
                throw new IllegalArgumentException("edition");
        }
        long duration() { return tracks.stream().mapToLong(Track::duration).sum(); }
    }

    static AlbumCatalog get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "wapiticraft_musicians_albums");
    }
    void claimDemoOwner(UUID owner) {
        boolean[] changed={false};
        drafts.replaceAll((id,d)->{
            if(!d.owner().equals(DemoWorldOwnership.UNCLAIMED))return d;
            changed[0]=true;return new Draft(d.id(),owner,d.band(),d.title(),d.format(),d.tracks());
        });
        editions.replaceAll((id,history)->history.stream().map(e->{
            if(!e.owner().equals(DemoWorldOwnership.UNCLAIMED))return e;
            changed[0]=true;
            return new Edition(e.id(),e.version(),owner,e.band(),e.artist(),e.title(),e.format(),e.tracks(),e.credits(),e.published());
        }).toList());
        if(changed[0])setDirty();
    }
    Draft create(UUID owner, BandRegistry.Band band, String title, Format format) {
        if (!band.owner().equals(owner) || band.archived()) throw new IllegalArgumentException("band");
        if (drafts.values().stream().filter(d -> d.owner().equals(owner)).count() >= MAX_RELEASES_PER_PRODUCER)
            throw new IllegalArgumentException("release_count");
        Draft draft = new Draft(UUID.randomUUID(), owner, band.id(), title.strip(), format, List.of());
        drafts.put(draft.id(), draft); setDirty();
        return draft;
    }
    List<Draft> ownedDrafts(UUID owner) {
        return drafts.values().stream().filter(d -> d.owner().equals(owner)).toList();
    }
    String editionLabel(UUID id) {
        var versions = editions.get(id);
        return versions == null ? "" : " • v" + versions.size();
    }
    Optional<Draft> draft(UUID owner, UUID id) {
        return Optional.ofNullable(drafts.get(id)).filter(d -> d.owner().equals(owner));
    }
    Draft update(UUID owner, UUID id, String title, Format format, List<Track> tracks) {
        Draft old = draft(owner, id).orElseThrow(() -> new IllegalArgumentException("draft"));
        Draft draft = new Draft(id, owner, old.band(), title.strip(), format, tracks);
        drafts.put(id, draft); setDirty();
        return draft;
    }
    Optional<Edition> edition(UUID id, int version) {
        List<Edition> found = editions.get(id);
        return found == null || version < 1 || version > found.size() ? Optional.empty() : Optional.of(found.get(version - 1));
    }
    List<Edition> publishedCopies(){
        return editions.values().stream().filter(v->!v.isEmpty()).map(List::getLast)
            .sorted(Comparator.comparing(Edition::title,String.CASE_INSENSITIVE_ORDER).thenComparing(Edition::id)).toList();
    }
    Edition publish(UUID owner, UUID id, BandRegistry.Band band, Set<String> available, long tick) {
        Draft draft = draft(owner, id).orElseThrow(() -> new IllegalArgumentException("draft"));
        if (!draft.band().equals(band.id()) || !band.owner().equals(owner) || band.archived())
            throw new IllegalArgumentException("band");
        if (draft.tracks().isEmpty() || draft.tracks().stream().anyMatch(t -> !available.contains(t.hash())))
            throw new IllegalArgumentException("unavailable_track");
        List<Edition> history = editions.getOrDefault(id, List.of());
        if (history.size() >= MAX_EDITIONS) throw new IllegalArgumentException("edition_count");
        var credits = band.members().stream().map(m -> new Credit(m.id(), m.name(), m.role())).toList();
        Edition edition = new Edition(id, history.size() + 1, owner, band.id(), band.name(), draft.title(), draft.format(),
            draft.tracks(), credits, tick);
        List<Edition> next = new ArrayList<>(history);
        next.add(edition);
        editions.put(id, List.copyOf(next)); setDirty();
        return edition;
    }
    private static void checkText(String s, int max) {
        if (s == null || s.isBlank() || s.length() > max || s.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("text");
    }
    private static CompoundTag encode(UUID id, UUID owner, UUID band, String title, Format format, List<Track> tracks) {
        var tag = new CompoundTag();
        tag.putUUID("Id", id); tag.putUUID("Owner", owner); tag.putUUID("Band", band);
        tag.putString("Title", title); tag.putString("Format", format.name());
        var songs = new ListTag();
        for (var track : tracks) {
            var row = new CompoundTag(); row.putString("Hash", track.hash()); row.putString("Title", track.title());
            row.putLong("Duration", track.duration()); songs.add(row);
        }
        tag.put("Tracks", songs); return tag;
    }
    private static List<Track> readTracks(CompoundTag tag) {
        var tracks = new ArrayList<Track>();
        for (Tag raw : tag.getList("Tracks", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) raw;
            tracks.add(new Track(t.getString("Hash"), t.getString("Title"), t.getLong("Duration")));
        }
        return tracks;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        tag.putInt("Schema", 1);
        var draftsToSave = new ListTag(); var releasesToSave = new ListTag();
        for (var d : drafts.values()) draftsToSave.add(encode(d.id(), d.owner(), d.band(), d.title(), d.format(), d.tracks()));
        for (var release : editions.values()) for (var e : release) {
            var t = encode(e.id(), e.owner(), e.band(), e.title(), e.format(), e.tracks());
            t.putString("Artist", e.artist()); t.putLong("Published", e.published()); t.putInt("Version", e.version());
            var credits = new ListTag();
            for (var c : e.credits()) {
                var row = new CompoundTag(); row.putUUID("Musician", c.musician()); row.putString("Name", c.name());
                row.putString("Role", c.role().name()); credits.add(row);
            }
            t.put("Credits", credits); releasesToSave.add(t);
        }
        tag.put("Drafts", draftsToSave); tag.put("Editions", releasesToSave); return tag;
    }
    static AlbumCatalog load(CompoundTag tag, HolderLookup.Provider provider) {
        if (tag.getInt("Schema") != 1) throw new IllegalArgumentException("Invalid album metadata schema");
        var data = new AlbumCatalog();
        for (Tag raw : tag.getList("Drafts", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) raw;
            var d = new Draft(t.getUUID("Id"), t.getUUID("Owner"), t.getUUID("Band"), t.getString("Title"),
                Format.valueOf(t.getString("Format")), readTracks(t));
            if (data.drafts.putIfAbsent(d.id(), d) != null) throw new IllegalArgumentException("duplicate draft");
        }
        for (Tag raw : tag.getList("Editions", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) raw; var credits = new ArrayList<Credit>();
            for (Tag entry : t.getList("Credits", Tag.TAG_COMPOUND)) {
                var row = (CompoundTag) entry;
                credits.add(new Credit(row.getUUID("Musician"), row.getString("Name"), MusicalSkill.valueOf(row.getString("Role"))));
            }
            var e = new Edition(t.getUUID("Id"), t.getInt("Version"), t.getUUID("Owner"), t.getUUID("Band"),
                t.getString("Artist"), t.getString("Title"), Format.valueOf(t.getString("Format")), readTracks(t),
                credits, t.getLong("Published"));
            var list = data.editions.computeIfAbsent(e.id(), ignored -> new ArrayList<>());
            if (list.size() + 1 != e.version()) throw new IllegalArgumentException("edition sequence");
            list.add(e);
        }
        data.editions.replaceAll((id, value) -> List.copyOf(value));
        return data;
    }
}
