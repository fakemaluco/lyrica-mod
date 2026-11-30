package dev.relaylyrics.client.rhythm;

import dev.relaylyrics.protocol.ProtocolCodec;
import dev.relaylyrics.protocol.music.PlaybackSnapshot;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/** Resolves public map metadata and caches only the timing grid for each recording. */
public final class OsuBeatmaps {
    private static final int MAX_BYTES = 2_000_000;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();
    private static final Pattern MAP_LINK = Pattern.compile(
            "https://osu\\.ppy\\.sh/(?:beatmaps/|osu/|b/|beatmapsets/[0-9]+#(?:osu|taiko|fruits|mania)/)([0-9]{1,10})/?");
    private static final Pattern FEATURE_CREDIT = Pattern.compile(
            "(?iu)\\s+(?:\\(\\s*(?:feat\\.?|ft\\.?|featuring)\\s+[^()]+\\)"
                    + "|\\[\\s*(?:feat\\.?|ft\\.?|featuring)\\s+[^\\[\\]]+\\]"
                    + "|(?:feat\\.?|ft\\.?|featuring)\\s+[^()\\[\\]]+)$");
    private static String trackKey = "";
    private static CompletableFuture<OsuBeatmap> pending;
    private static Thread worker;
    private static OsuBeatmap map;

    private OsuBeatmaps() { }

    public static OsuBeatmap update(PlaybackSnapshot track) {
        String key = key(track);
        if (!key.equals(trackKey)) {
            stop();
            map = null;
            trackKey = key;
        }
        if (pending != null && pending.isDone()) {
            var imported = pending.join();
            pending = null;
            if (imported != null) {
                map = imported;
                try { save(trackKey, map); } catch (IOException ignored) { }
            }
        }
        return map;
    }

    public static boolean loading() { return pending != null; }

    public static String importLink(PlaybackSnapshot track, String input) {
        String key = key(track);
        if (key.isEmpty()) return "lyrica.osu.no_track";
        String value = input.strip();
        var match = MAP_LINK.matcher(value);
        if (match.matches()) value = match.group(1);
        if (!value.matches("[0-9]{1,10}") || Long.parseLong(value) == 0) return "lyrica.osu.invalid_link";
        update(track);
        start(track, Long.parseLong(value));
        return "lyrica.osu.importing";
    }

    public static String adjust(PlaybackSnapshot track, int millis) {
        OsuBeatmap active = update(track);
        if (active == null) return "lyrica.osu.no_map";
        var adjusted = new OsuBeatmap(active.title(), active.artist(), active.points(), millis);
        try {
            save(trackKey, adjusted);
            map = adjusted;
            return "lyrica.osu.offset";
        } catch (IOException failure) {
            return "lyrica.osu.failed";
        }
    }

    private static void start(PlaybackSnapshot track, long id) {
        if (worker != null) worker.interrupt();
        pending = new CompletableFuture<>();
        var request = pending;
        worker = Thread.ofVirtual().name("lyrica-osu-beatmap").start(() -> {
            try {
                request.complete(fetchMap(id, track));
            } catch (Exception failure) {
                request.complete(null);
            }
        });
    }

    public static void stop() {
        if (worker != null) worker.interrupt();
        worker = null;
        pending = null;
        trackKey = "";
        map = null;
    }

    public static void clearCurrent(PlaybackSnapshot track) {
        stop();
        String key = key(track);
        if (!key.isEmpty()) {
            try { Files.deleteIfExists(cacheFile(key)); } catch (IOException ignored) { }
            trackKey = key;
        }
    }

    private static OsuBeatmap fetchMap(long id, PlaybackSnapshot track) throws IOException, InterruptedException {
        OsuBeatmap chart = OsuBeatmap.parse(get("https://osu.ppy.sh/osu/" + id));
        if (!matches(track, chart.title(), chart.artist())) throw new IOException("Track metadata does not match");
        return chart;
    }

    private static boolean matches(PlaybackSnapshot track, String title, String artist) {
        return sameRecordingLabels(track.title(), track.artist(), title, artist);
    }

    static boolean sameRecordingLabels(String playingTitle, String playingArtist, String mapTitle, String mapArtist) {
        String artist = normalized(mapArtist);
        if (artist.isEmpty() || !artist.equals(normalized(playingArtist))) return false;
        String title = normalized(mapTitle);
        if (title.isEmpty()) return false;
        String playing = normalized(playingTitle);
        if (title.equals(playing)) return true;
        String baseMap = normalized(baseTitle(mapTitle));
        String basePlaying = normalized(baseTitle(playingTitle));
        return !baseMap.isEmpty() && baseMap.equals(basePlaying) && (baseMap.equals(title) || basePlaying.equals(playing));
    }

    private static String baseTitle(String title) {
        return title == null ? "" : FEATURE_CREDIT.matcher(title.strip()).replaceFirst("");
    }

    private static String normalized(String text) {
        return text == null ? "" : Normalizer.normalize(text, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    static String key(PlaybackSnapshot track) {
        if (track == null || track.durationMillis() < 5000 || normalized(track.title()).isEmpty()
                || normalized(track.artist()).isEmpty()) return "";
        return (track.spotifyUri() == null || track.spotifyUri().isBlank()
                ? normalized(track.artist()) + "|" + normalized(track.title()) + "|" + normalized(track.album())
                : track.spotifyUri()) + "|" + Math.round(track.durationMillis() / 1000.0);
    }

    private static String get(String url) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                .header("User-Agent", "Lyrica/0.9 (https://github.com/fakemaluco/lyrica-mod)").GET().build();
        var reply = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (var body = reply.body()) {
            if (reply.statusCode() != 200) throw new IOException("HTTP " + reply.statusCode());
            byte[] data = body.readNBytes(MAX_BYTES + 1);
            if (data.length > MAX_BYTES) throw new IOException("Response exceeds size limit");
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    private static Path cacheFile(String key) {
        return FabricLoader.getInstance().getConfigDir().resolve("relaylyrics/rhythm/osu").resolve(cacheId(key) + ".json");
    }

    static String cacheId(String key) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static void save(String key, OsuBeatmap chart) throws IOException {
        Path file = cacheFile(key);
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), ".osu-", ".tmp");
        try {
            ProtocolCodec.mapper().writeValue(temporary.toFile(), chart);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temporary); }
    }

}
