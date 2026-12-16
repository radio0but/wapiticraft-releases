package fr.wapiticraft.musicians.production;

import fr.wapiticraft.musicians.Musicians;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.neoforged.neoforge.network.PacketDistributor;

public final class MusicPreviewClient {
    private static final String KEY = "commands.wapiticraft_musicians.library.";
    private static final long CACHE_LIMIT = 256_000_000L;
    private static final ExecutorService DISK = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "WapitiCraft music cache"); thread.setDaemon(true); return thread;
    });
    private static Download active;
    private static PreviewSound playing;

    private MusicPreviewClient() {}
    static void offer(MusicPreview.Offer p) {
        if (!p.hash().matches("[0-9a-f]{64}") || p.bytes() <= 0 || p.bytes() > MusicPreview.MAX_TRACK) return;
        cancel(new MusicPreview.Cancel(Util.NIL_UUID));
        Minecraft mc = Minecraft.getInstance();
        Path dir = mc.gameDirectory.toPath().resolve("wapiticraft-music-cache");
        Download d = new Download(p, dir, mc.getConnection());
        active = d;
        CompletableFuture.supplyAsync(() -> {
            try {
                Files.createDirectories(dir);
                if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return -1;
                if (matches(d.file, p)) return 1;
                prune(dir, p.bytes());
                Files.deleteIfExists(d.part);
                Files.createFile(d.part);
                return 0;
            } catch (IOException e) { return -1; }
        }, DISK).thenAccept(result -> mc.execute(() -> {
            if (!current(d)) return;
            if (result < 0) abort(d);
            else if (result == 1) play(d, true);
            else PacketDistributor.sendToServer(new MusicPreview.Request(p.ticket(), 0));
        }));
    }
    static void chunk(MusicPreview.Chunk p) {
        Download d = active;
        if (d == null || !current(d) || !d.offer.ticket().equals(p.ticket())) return;
        if (d.writing || p.offset() != d.offset || p.bytes().length <= 0 || p.bytes().length > d.offer.bytes() - d.offset) {
            abort(d); return;
        }
        d.writing = true;
        int next = d.offset + p.bytes().length;
        Minecraft mc = Minecraft.getInstance();
        CompletableFuture.supplyAsync(() -> {
            try {
                try (OutputStream out = Files.newOutputStream(d.part, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS)) {
                    out.write(p.bytes());
                }
                if (next == d.offer.bytes()) {
                    if (!matches(d.part, d.offer)) return false;
                    Files.move(d.part, d.file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                }
                return true;
            } catch (IOException e) { return false; }
        }, DISK).thenAccept(ok -> mc.execute(() -> {
            if (!current(d)) return;
            d.writing = false;
            if (!ok) abort(d);
            else {
                d.offset = next;
                if (next == d.offer.bytes()) play(d, false);
                else PacketDistributor.sendToServer(new MusicPreview.Request(d.offer.ticket(), next));
            }
        }));
    }
    static void cancel(MusicPreview.Cancel p) {
        boolean all = p.ticket().equals(Util.NIL_UUID);
        if (active != null && (all || active.offer.ticket().equals(p.ticket()))) {
            cleanup(active); active = null;
        }
        if (playing != null && (all || playing.ticket.equals(p.ticket()))) {
            Minecraft.getInstance().getSoundManager().stop(playing); playing = null;
        }
    }
    private static boolean current(Download d) {
        return active == d && d.connection != null && Minecraft.getInstance().getConnection() == d.connection;
    }
    private static void cleanup(Download d) {
        DISK.execute(() -> { try { Files.deleteIfExists(d.part); } catch (IOException ignored) {} });
    }
    private static void abort(Download d) {
        cleanup(d); active = null;
        var player = Minecraft.getInstance().player;
        if (player != null) player.displayClientMessage(Component.translatable(KEY + "preview_failed"), false);
    }
    private static boolean matches(Path file, MusicPreview.Offer offer) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) != offer.bytes()) return false;
        try (var in = Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] b = new byte[32 * 1024];
            long count = 0;
            for (int n; (n = in.read(b)) != -1;) {
                if ((count += n) > offer.bytes()) return false;
                digest.update(b, 0, n);
            }
            return count == offer.bytes() && HexFormat.of().formatHex(digest.digest()).equals(offer.hash());
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static void prune(Path dir, int incoming) throws IOException {
        record Cached(Path path, long size, long time) {}
        List<Cached> copies = new ArrayList<>();
        long total = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
                if (name.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.partial")) Files.delete(file);
                else if (name.matches("[0-9a-f]{64}\\.ogg")) {
                    long size = Files.size(file);
                    copies.add(new Cached(file, size, Files.getLastModifiedTime(file).toMillis()));
                    total += size;
                }
            }
        }
        copies.sort(Comparator.comparingLong(Cached::time));
        for (Cached cached : copies) {
            if (total + incoming <= CACHE_LIMIT) break;
            if (Files.deleteIfExists(cached.path())) total -= cached.size();
        }
        if (total + incoming > CACHE_LIMIT) throw new IOException("Cache limit");
    }
    private static void play(Download d, boolean cached) {
        active = null;
        var mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if(d.offer.program()!=null && d.elapsed()>=d.offer.program().durationMillis())return;
        playing = new PreviewSound(d);
        mc.getSoundManager().play(playing);
        if(d.offer.program()==null)mc.player.displayClientMessage(Component.translatable(KEY + (cached ? "preview_cached" : "preview_playing"), d.offer.title()), false);
        DISK.execute(() -> { try { Files.setLastModifiedTime(d.file, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis())); }
            catch (IOException ignored) {} });
    }
    private static final class Download {
        final MusicPreview.Offer offer;
        final Path file, part;
        final net.minecraft.client.multiplayer.ClientPacketListener connection;
        final long receivedNanos=System.nanoTime();
        int offset;
        boolean writing;
        long elapsed(){
            return offer.program()==null?0:offer.program().elapsedMillis()+(System.nanoTime()-receivedNanos)/1_000_000L;
        }
        Download(MusicPreview.Offer offer, Path dir, net.minecraft.client.multiplayer.ClientPacketListener connection) {
            this.offer = offer; this.connection = connection;
            file = dir.resolve(offer.hash() + ".ogg");
            part = dir.resolve(offer.ticket() + ".partial");
        }
    }
    private static final class PreviewSound extends AbstractSoundInstance {
        private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(Musicians.ID, "music_preview");
        final Path path;
        final UUID ticket;
        final Download download;
        PreviewSound(Download download) {
            super(ID,SoundSource.RECORDS,RandomSource.create());
            this.download=download;this.path=download.file;this.ticket=download.offer.ticket();
            relative=download.offer.program()==null;
            attenuation=relative?Attenuation.NONE:Attenuation.LINEAR;
            if(!relative){
                var source=download.offer.program().source();
                x=source.getX()+0.5;y=source.getY()+0.5;z=source.getZ()+0.5;
            }
        }
        @Override public WeighedSoundEvents resolve(SoundManager manager) {
            sound = new Sound(ID, ConstantFloat.of(1.0f), ConstantFloat.of(1.0f), 1, Sound.Type.FILE, true, false, relative?16:48);
            var event = new WeighedSoundEvents(ID, null);
            event.addSound(sound);
            return event;
        }
        @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary lib, Sound sound, boolean looping) {
            return CompletableFuture.supplyAsync(() -> {
                try {
                    InputStream in = Files.newInputStream(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
                    try {
                        var stream=new JOrbisAudioStream(in);
                        if(relative)return stream;
                        var format=stream.getFormat();
                        int frame=format.getFrameSize();
                        long bytes=Math.max(0,download.elapsed())*(long)format.getSampleRate()/1_000L*frame;
                        try{
                            while(bytes>0){
                                var buffer=stream.read((int)Math.min(32_768,bytes));
                                if(!buffer.hasRemaining())break;
                                bytes-=buffer.remaining();
                            }
                            return stream;
                        }catch(IOException|RuntimeException e){stream.close();throw e;}
                    }catch(IOException|RuntimeException e){in.close();throw e;}
                } catch (IOException e) { throw new UncheckedIOException(e); }
            }, Util.ioPool());
        }
    }
}
