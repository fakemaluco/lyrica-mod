package dev.relaylyrics.client.rhythm;

import dev.lyrica.engine.AudioBeatAnalyzer;
import dev.relaylyrics.protocol.ProtocolCodec;
import dev.relaylyrics.protocol.music.PlaybackSnapshot;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** A single cancellable worker for local analysis and cache I/O. Only extracted beat times are saved. */
public final class RhythmFiles {
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), Thread.ofVirtual().name("lyrica-audio-analysis-", 0).factory());
    private static Future<AnalyzedBeatGrid> pending;
    private static String recording = "", notice;
    private static boolean importing;
    private static boolean deleting;
    private static AnalyzedBeatGrid grid;

    private RhythmFiles() { }

    public static AnalyzedBeatGrid update(PlaybackSnapshot track) {
        if (deleting) {
            if (!pending.isDone()) return null;
            deleting = false;
            pending = null;
        }
        String next = OsuBeatmaps.key(track);
        if (!next.equals(recording)) {
            stop();
            recording = next;
            if (!next.isEmpty()) pending = WORKER.submit(() -> load(next, track.durationMillis()));
        }
        if (pending != null && pending.isDone()) {
            try {
                var result = pending.get();
                if (result != null) grid = result;
                if (importing) notice = result == null ? "lyrica.rhythm.file_failed" : "lyrica.rhythm.file_ready";
            } catch (ExecutionException failed) {
                if (importing) notice = "lyrica.rhythm.file_failed";
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            pending = null;
            importing = false;
        }
        return grid;
    }

    public static String importFile(PlaybackSnapshot track, String input) {
        String key = OsuBeatmaps.key(track);
        if (key.isEmpty()) return "lyrica.osu.no_track";
        if (deleting && !pending.isDone()) return "lyrica.rhythm.file_analyzing";
        final Path file;
        try { file = Path.of(input.strip().replaceFirst("^\"(.*)\"$", "$1")).toAbsolutePath().normalize(); }
        catch (java.nio.file.InvalidPathException error) { return "lyrica.rhythm.file_failed"; }
        update(track);
        cancel();
        importing = true;
        pending = WORKER.submit(() -> {
            var analysis = AudioBeatAnalyzer.analyze(file);
            if (!matchingDuration(track.durationMillis(), analysis.durationMillis())) {
                throw new IOException("Audio duration does not match the selected track");
            }
            var result = new AnalyzedBeatGrid(AudioBeatAnalyzer.VERSION, analysis.durationMillis(),
                    analysis.bpm(), analysis.confidence(), analysis.beatsMillis());
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            Path destination = cache(key);
            Files.createDirectories(destination.getParent());
            Path temporary = Files.createTempFile(destination.getParent(), ".rhythm-", ".tmp");
            try {
                ProtocolCodec.mapper().writeValue(temporary.toFile(), result);
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(temporary); }
            return result;
        });
        return "lyrica.rhythm.file_analyzing";
    }

    public static boolean loading() { return pending != null; }

    static boolean matchingDuration(long expected, long actual) {
        return expected > 0 && Math.abs(expected - actual) <= Math.clamp(expected / 100, 650, 2000);
    }

    public static String takeNotice() {
        String result = notice;
        notice = null;
        return result;
    }

    public static void stop() {
        cancel();
        recording = "";
        grid = null;
        importing = false;
        deleting = false;
        notice = null;
    }

    public static void clearCurrent(PlaybackSnapshot track) {
        String key = OsuBeatmaps.key(track);
        stop();
        if (!key.isEmpty()) {
            deleting = true;
            pending = WORKER.submit(() -> {
                Files.deleteIfExists(cache(key));
                return null;
            });
        }
    }

    public static void close() {
        stop();
        WORKER.shutdownNow();
    }

    private static void cancel() {
        if (pending != null) {
            pending.cancel(true);
            pending = null;
        }
        WORKER.purge();
    }

    private static AnalyzedBeatGrid load(String key, long duration) {
        Path file = cache(key);
        try {
            if (Files.size(file) > 1_000_000) return null;
            var cached = ProtocolCodec.mapper().readValue(file.toFile(), AnalyzedBeatGrid.class);
            return matchingDuration(duration, cached.durationMillis()) ? cached : null;
        } catch (IOException | IllegalArgumentException invalid) { return null; }
    }

    private static Path cache(String key) {
        return FabricLoader.getInstance().getConfigDir().resolve("relaylyrics/rhythm/audio-v" + AudioBeatAnalyzer.VERSION)
                .resolve(OsuBeatmaps.cacheId(key) + ".json");
    }
}
