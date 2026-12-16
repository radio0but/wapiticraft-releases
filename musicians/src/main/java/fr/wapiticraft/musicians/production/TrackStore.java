package fr.wapiticraft.musicians.production;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.stream.Stream;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.READ;

/** World-local immutable copies of the audio used by releases. Never stores the WAV master. */
public final class TrackStore {
    private static final long MAX_TRACK = 32_000_000L;
    private static final int MAX_TRACKS = 5000;
    private static final long MAX_SECONDS = 1800;
    private static final int[] CRC = makeCrcTable();
    private final Path root;

    public TrackStore(Path root) { this.root = root; }

    public record Track(String id, String title, long bytes, long milliseconds) {}
    public record Snapshot(long bytes, List<Track> tracks) {}
    public record Import(Track track, boolean alreadyPresent) {}
    public static final class Rejected extends IOException {
        private final String reason;
        Rejected(String reason) { super(reason); this.reason = reason; }
        public String reason() { return reason; }
    }

    private Path directory(String name) throws IOException {
        Files.createDirectories(root);
        if (!Files.isDirectory(root, NOFOLLOW_LINKS)) throw new Rejected("directory");
        Path dir = root.resolve(name);
        if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) {
            try { Files.createDirectory(dir); } catch (FileAlreadyExistsException ignored) {}
        }
        if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) throw new Rejected("directory");
        return dir;
    }
    public Path audio(Track track) throws IOException {
        if (!track.id().matches("[0-9a-f]{64}")) throw new Rejected("directory");
        Path dir = directory("tracks").resolve(track.id());
        if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) throw new Rejected("directory");
        return dir.resolve("audio.ogg");
    }
    public void prepare() throws IOException { directory("inbox"); directory("tracks"); }

    public Snapshot snapshot() throws IOException {
        List<Track> tracks = new ArrayList<>();
        long bytes = 0;
        Path storage = directory("tracks");
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(storage)) {
            for (Path entry : entries) {
                if (!entry.getFileName().toString().matches("[0-9a-f]{64}")) continue;
                if (tracks.size() >= MAX_TRACKS || !Files.isDirectory(entry, NOFOLLOW_LINKS))
                    throw new Rejected("directory");
                Track t = read(entry);
                bytes += t.bytes();
                tracks.add(t);
            }
        }
        tracks.sort(Comparator.comparing(Track::title, String.CASE_INSENSITIVE_ORDER).thenComparing(Track::id));
        return new Snapshot(bytes, List.copyOf(tracks));
    }

    /** Run on a single background worker per process; atomically publishes a complete directory. */
    public Import importOgg(String filename, long quota) throws IOException {
        if (!filename.matches("[\\p{L}\\p{N}][\\p{L}\\p{N} _().'-]{0,91}\\.(?i:ogg)"))
            throw new Rejected("name");
        Path input = directory("inbox").resolve(filename);
        if (!Files.isRegularFile(input, NOFOLLOW_LINKS)) throw new Rejected("missing");
        Path storage = directory("tracks");
        long size = Files.size(input);
        if (size < 64 || size > MAX_TRACK) throw new Rejected("size");
        if (Files.getFileStore(storage).getUsableSpace() < 1_000_000_000L + size)
            throw new Rejected("disk");
        Path pending = Files.createTempDirectory(storage, ".pending-");
        try {
            Path audio = pending.resolve("audio.ogg");
            MessageDigest digest;
            try { digest = MessageDigest.getInstance("SHA-256"); }
            catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
            long copied = 0;
            try (InputStream in = Files.newInputStream(input, READ, NOFOLLOW_LINKS);
                 OutputStream out = Files.newOutputStream(audio, StandardOpenOption.CREATE_NEW)) {
                byte[] buffer = new byte[64 * 1024];
                for (int n; (n = in.read(buffer)) != -1;) {
                    copied += n;
                    if (copied > size) throw new Rejected("changed");
                    digest.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                }
            }
            if (copied != size) throw new Rejected("changed");
            String id = HexFormat.of().formatHex(digest.digest());
            Path destination = storage.resolve(id);
            if (Files.exists(destination, NOFOLLOW_LINKS)) {
                if (!Files.isDirectory(destination, NOFOLLOW_LINKS)) throw new Rejected("directory");
                return new Import(read(destination), true);
            }
            Snapshot current = snapshot();
            if (current.tracks().size() >= MAX_TRACKS) throw new Rejected("track_count");
            if (size > quota || current.bytes() > quota - size) throw new Rejected("quota");
            long milliseconds = validateVorbis(audio);
            String title = filename.substring(0, filename.length() - 4);
            Files.writeString(pending.resolve("metadata"), milliseconds + "\n" + title, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW);
            Files.move(pending, destination, StandardCopyOption.ATOMIC_MOVE);
            return new Import(new Track(id, title, size, milliseconds), false);
        } finally {
            if (Files.exists(pending, NOFOLLOW_LINKS)) {
                Files.deleteIfExists(pending.resolve("audio.ogg"));
                Files.deleteIfExists(pending.resolve("metadata"));
                Files.deleteIfExists(pending);
            }
        }
    }

    private static Track read(Path dir) throws IOException {
        Path audio = dir.resolve("audio.ogg");
        Path metadata = dir.resolve("metadata");
        if (!Files.isRegularFile(audio, NOFOLLOW_LINKS) || !Files.isRegularFile(metadata, NOFOLLOW_LINKS))
            throw new Rejected("directory");
        String[] data;
        try (InputStream in = Files.newInputStream(metadata, READ, NOFOLLOW_LINKS)) {
            byte[] bytes = in.readNBytes(513);
            if (bytes.length > 512) throw new Rejected("directory");
            data = new String(bytes, StandardCharsets.UTF_8).split("\n", -1);
        }
        if (data.length != 2 || data[1].isBlank()) throw new Rejected("directory");
        long duration;
        try { duration = Long.parseLong(data[0]); } catch (NumberFormatException ex) { throw new Rejected("directory"); }
        if (duration <= 0 || duration > MAX_SECONDS * 1000) throw new Rejected("directory");
        return new Track(dir.getFileName().toString(), data[1], Files.size(audio), duration);
    }

    /** Checks bounded pages, CRC, a single logical Vorbis stream, mono PCM rate and EOS duration. */
    private static long validateVorbis(Path file) throws IOException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file, READ, NOFOLLOW_LINKS))) {
            byte[] header = new byte[27], lacing = new byte[255], payload = new byte[255 * 255];
            int serial = 0, pages = 0, rate = 0, packets = 0;
            int prefixLength = 0, packetBytes = 0;
            byte[] prefix = new byte[30];
            boolean continuation = false;
            long granule = 0;
            for (;;) {
                if (in.readNBytes(header, 0, header.length) != header.length ||
                    header[0] != 'O' || header[1] != 'g' || header[2] != 'g' || header[3] != 'S' || header[4] != 0)
                    throw new Rejected("vorbis");
                int flags = header[5] & 255, count = header[26] & 255;
                if ((flags & ~7) != 0 || ((flags & 1) != 0) != continuation ||
                    ((flags & 2) != 0) != (pages == 0) || (pages != 0 && le32(header, 14) != serial) ||
                    le32(header, 18) != pages || pages >= 100_000 || count == 0)
                    throw new Rejected("vorbis");
                if (pages++ == 0) serial = le32(header, 14);
                if (in.readNBytes(lacing, 0, count) != count) throw new Rejected("vorbis");
                int size = 0;
                for (int i = 0; i < count; i++) size += lacing[i] & 255;
                if (in.readNBytes(payload, 0, size) != size) throw new Rejected("vorbis");
                int expected = le32(header, 22);
                Arrays.fill(header, 22, 26, (byte) 0);
                if (crc(crc(crc(0, header, 27), lacing, count), payload, size) != expected)
                    throw new Rejected("vorbis");
                int offset = 0;
                for (int i = 0; i < count; i++) {
                    int n = lacing[i] & 255;
                    if (packets < 3) {
                        int take = Math.min(n, prefix.length - prefixLength);
                        System.arraycopy(payload, offset, prefix, prefixLength, take);
                        prefixLength += take;
                    }
                    packetBytes += n;
                    offset += n;
                    continuation = n == 255;
                    if (continuation) continue;
                    if (packets < 3) {
                        int type = packets == 0 ? 1 : packets == 1 ? 3 : 5;
                        if (prefixLength < 7 || prefix[0] != type ||
                            !new String(prefix, 1, 6, StandardCharsets.US_ASCII).equals("vorbis"))
                            throw new Rejected("vorbis");
                    }
                    if (packets == 0) {
                        if (packetBytes != 30 || le32(prefix, 7) != 0 || (prefix[29] & 1) == 0)
                            throw new Rejected("vorbis");
                        if (prefix[11] != 1) throw new Rejected("mono");
                        rate = le32(prefix, 12);
                        if (rate != 44100 && rate != 48000) throw new Rejected("sample_rate");
                    }
                    packets++;
                    prefixLength = 0;
                    packetBytes = 0;
                }
                long samples = Integer.toUnsignedLong(le32(header, 6)) | ((long) le32(header, 10) << 32);
                if (samples >= 0) {
                    if (samples < granule || rate <= 0 || samples > rate * MAX_SECONDS)
                        throw new Rejected("duration");
                    granule = samples;
                } else if (samples != -1) throw new Rejected("duration");
                if ((flags & 4) != 0) {
                    if (samples <= 0 || continuation || packets < 4 || in.read() != -1)
                        throw new Rejected("vorbis");
                    return Math.max(1, samples * 1000 / rate);
                }
            }
        }
    }
    private static int le32(byte[] b, int i) {
        return (b[i] & 255) | (b[i + 1] & 255) << 8 | (b[i + 2] & 255) << 16 | b[i + 3] << 24;
    }
    private static int[] makeCrcTable() {
        int[] table = new int[256];
        for (int i = 0; i < table.length; i++) {
            int value = i << 24;
            for (int bit = 0; bit < 8; bit++) value = (value << 1) ^ (value < 0 ? 0x04c11db7 : 0);
            table[i] = value;
        }
        return table;
    }
    private static int crc(int initial, byte[] data, int length) {
        int value = initial;
        for (int i = 0; i < length; i++) value = (value << 8) ^ CRC[((value >>> 24) ^ data[i]) & 255];
        return value;
    }
}
