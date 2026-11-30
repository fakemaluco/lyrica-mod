package dev.relaylyrics.client;

import com.fasterxml.jackson.databind.JsonNode;
import dev.lyrica.engine.StatusMetrics;
import dev.relaylyrics.FanDroidMod;
import dev.relaylyrics.client.studio.StudioCommunity;
import dev.relaylyrics.protocol.ProtocolCodec;
import dev.relaylyrics.protocol.music.PlaybackSnapshot;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public final class ProfileReporter {
    private static final String ORIGIN = "https://lyrica.fakiz.dev";
    private static final long SECOND = 1_000_000_000L;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static final Deque<Map<String, Object>> EVENTS = new ArrayDeque<>();
    private static final boolean PROBE = System.getProperties().stringPropertyNames().stream()
            .anyMatch(key -> key.startsWith("lyrica.") && key.endsWith("SelfTest") && Boolean.getBoolean(key));

    public record Account(UUID uuid, String name) { }
    public record ProfileCard(
            UUID uuid,
            String username,
            String displayName,
            String avatarUrl,
            boolean exists,
            String pronouns,
            String accent,
            double hours,
            int songs,
            int requests,
            String topTrack,
            String topArtist,
            String topServer,
            String favoriteTitle,
            String favoriteArtist,
            String lastFm,
            boolean historyPublic,
            List<String> ranks) {
        public ProfileCard(UUID uuid, String username, String displayName, String avatarUrl, boolean exists) {
            this(uuid, username, displayName, avatarUrl, exists, "", "", 0, 0, 0, "", "", "", "", "", "", false, List.of());
        }
        public String primaryName() {
            return displayName != null && !displayName.isBlank() ? displayName : username;
        }
        public String handle() {
            return username != null && !username.isBlank() ? "@" + username : "";
        }
        public String profileUrl() {
            return username != null && !username.isBlank()
                    ? ORIGIN + "/" + username
                    : ORIGIN + "/#profile";
        }
    }
    private record CachedProfile(UUID uuid, ProfileCard card, long expiresAt) { }
    private record Session(String token, long expires) { }
    private static CompletableFuture<ApiReply> presetPoll;
    private static long nextPresetPoll;
    private record Track(String id, String title, String artist, String cover, int threshold) { }
    private record ApiReply(int status, JsonNode data) { }
    private static Account account;
    private static CachedProfile cachedProfile;
    private static CompletableFuture<ProfileCard> loadingProfile;
    private static UUID loadingProfileUuid;
    private static Session session;
    private static CompletableFuture<Session> authenticating;
    private static CompletableFuture<ApiReply> sending;
    private static long nextAuth, nextSend, previousSample, listening, gameTime, gameMusicTime, previousPosition;
    private static Track track;
    private static UUID play;
    private static boolean wasPlaying, collecting, opening;
    private static String network = "";
    private static String lastDiagnosticKey = "";
    private static List<Map<String, Object>> pending = List.of();

    private ProfileReporter() { }

    public static synchronized int open(Account current) {
        if (current == null || PROBE) {
            PresencePlatform.message("music.lyrica.profile.signin_required");
            return 0;
        }
        if (opening) return 1;
        selectAccount(current);
        opening = true;
        PresencePlatform.message("music.lyrica.profile.connecting");
        authenticate(current).thenApplyAsync(active -> {
            var reply = post("invite", Map.of(), active).join();
            if (reply.status != 200) throw new IllegalStateException("Profile invite failed");
            String url = reply.data.path("url").asText();
            if (!url.matches("https://lyrica\\.fakiz\\.dev/#invite=[a-f0-9]{64}"))
                throw new IllegalStateException("Invalid profile invite");
            return URI.create(url);
        }).whenComplete((uri, failure) -> {
            synchronized (ProfileReporter.class) {
                opening = false;
                if (!current.equals(account)) return;
            }
            if (failure == null) {
                if (!openBrowser(uri)) PresencePlatform.copyProfileLink(uri);
                return;
            }
            PresencePlatform.message("music.lyrica.profile.unavailable");
        });
        return 1;
    }

    public static synchronized int openCode(Account current) {
        if (current == null || PROBE) {
            PresencePlatform.message("music.lyrica.profile.signin_required");
            return 0;
        }
        if (opening) return 1;
        selectAccount(current);
        opening = true;
        PresencePlatform.message("music.lyrica.profile.connecting");
        authenticate(current).thenCompose(active -> post("code", Map.of(), active)).whenComplete((reply, failure) -> {
            synchronized (ProfileReporter.class) {
                opening = false;
                if (!current.equals(account)) return;
            }
            String code = failure == null && reply.status == 200 ? reply.data.path("code").asText() : "";
            if (code.matches("[0-9A-F]{4}(?:-[0-9A-F]{4}){2}")) PresencePlatform.showProfileCode(code);
            else PresencePlatform.message("music.lyrica.profile.unavailable");
        });
        return 1;
    }

    public static synchronized ProfileCard cachedProfile(Account current) {
        if (current == null || cachedProfile == null || !current.uuid.equals(cachedProfile.uuid)) return null;
        return cachedProfile.card;
    }

    public static CompletableFuture<ProfileCard> loadProfile(Account current) {
        if (current == null || PROBE) return CompletableFuture.completedFuture(null);
        long now = System.nanoTime();
        synchronized (ProfileReporter.class) {
            if (cachedProfile != null && current.uuid.equals(cachedProfile.uuid) && now - cachedProfile.expiresAt < 0) {
                return CompletableFuture.completedFuture(cachedProfile.card);
            }
            if (loadingProfile != null && current.uuid.equals(loadingProfileUuid)) {
                return loadingProfile;
            }
        }
        CompletableFuture<ProfileCard> task = fetchProfile(current.uuid.toString())
                .thenCompose(reply -> {
                    if (reply.status == 200) return CompletableFuture.completedFuture(reply);
                    if (reply.status == 404 && current.name != null && current.name.matches("[a-zA-Z0-9_]{1,16}")) {
                        return fetchProfile(current.name);
                    }
                    return CompletableFuture.completedFuture(reply);
                })
                .thenApply(reply -> parseProfileCard(current, reply.status, reply.data))
                .exceptionally(ignored -> parseProfileCard(current, 0, null));
        synchronized (ProfileReporter.class) {
            loadingProfile = task;
            loadingProfileUuid = current.uuid;
        }
        task.whenComplete((card, failure) -> {
            synchronized (ProfileReporter.class) {
                if (loadingProfile == task) {
                    loadingProfile = null;
                    loadingProfileUuid = null;
                }
                if (card != null) {
                    cachedProfile = new CachedProfile(current.uuid, card, System.nanoTime() + 60 * SECOND);
                }
            }
        });
        return task;
    }

    public static CompletableFuture<ProfileCard> refreshProfile(Account current) {
        if (current != null) {
            synchronized (ProfileReporter.class) {
                if (cachedProfile != null && current.uuid.equals(cachedProfile.uuid)) {
                    cachedProfile = null;
                }
            }
        }
        return loadProfile(current);
    }

    static ProfileCard parseProfileCard(Account current, int status, JsonNode data) {
        if (current == null) return null;
        String fallbackName = current.name == null ? "" : current.name.strip();
        String fallbackAvatar = "https://mc-heads.net/avatar/" + current.uuid.toString().replace("-", "") + "/160";
        if (status != 200 || data == null || !data.isObject()) {
            return new ProfileCard(current.uuid, fallbackName, fallbackName, fallbackAvatar, false);
        }
        String username = data.path("username").asText("").strip();
        if (username.isEmpty()) username = fallbackName;
        String displayName = data.path("displayName").asText("").strip();
        if (displayName.isEmpty()) displayName = username;
        String avatarUrl = data.path("avatarUrl").asText("").strip();
        if (!avatarUrl.startsWith("https://")) avatarUrl = fallbackAvatar;
        String pronouns = data.path("pronouns").asText("").strip();
        String accent = data.path("accent").asText("").strip();
        JsonNode stats = data.path("stats");
        double hours = stats.path("hours").asDouble(0);
        int songs = stats.path("songs").asInt(0);
        int requests = stats.path("requests").asInt(0);
        String topTrack = stats.path("track").asText("").strip();
        String topArtist = stats.path("artist").asText("").strip();
        String topServer = stats.path("server").asText("").strip();
        JsonNode fav = data.path("favorite");
        String favTitle = fav.path("title").asText("").strip();
        String favArtist = fav.path("artist").asText("").strip();
        String lastFm = data.path("lastFm").asText("").strip();
        boolean historyPublic = data.path("historyPublic").asBoolean(false);
        var ranks = new ArrayList<String>();
        JsonNode ranksNode = data.path("ranks");
        if (ranksNode.isArray()) {
            for (JsonNode r : ranksNode) {
                String mode = r.path("mode").asText("").strip();
                String rank = r.path("rank").asText("").strip();
                if (!mode.isEmpty() && !rank.isEmpty()) ranks.add(mode + " · " + rank);
                else if (!rank.isEmpty()) ranks.add(rank);
            }
        }
        return new ProfileCard(current.uuid, username, displayName, avatarUrl, true,
                pronouns, accent, hours, songs, requests, topTrack, topArtist, topServer,
                favTitle, favArtist, lastFm, historyPublic, List.copyOf(ranks));
    }

    private static CompletableFuture<ApiReply> fetchProfile(String id) {
        try {
            var request = HttpRequest.newBuilder(URI.create(ORIGIN + "/api/profiles/" + id))
                    .timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/json")
                    .GET().build();
            return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(reply -> {
                try { return new ApiReply(reply.statusCode(), ProtocolCodec.mapper().readTree(reply.body())); }
                catch (Exception error) { return new ApiReply(reply.statusCode(), ProtocolCodec.mapper().createObjectNode()); }
            });
        } catch (Exception error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    public static boolean openBrowser(URI uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("https") && !scheme.equalsIgnoreCase("http"))) return false;
        try {
            String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
            if (os.contains("win")) {
                String root = System.getenv("SystemRoot");
                if (root != null) {
                    var launcher = java.nio.file.Path.of(root, "System32", "rundll32.exe");
                    var process = new ProcessBuilder(launcher.toString(), "url.dll,FileProtocolHandler", uri.toString())
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .redirectError(ProcessBuilder.Redirect.DISCARD)
                            .start();
                    return !process.waitFor(2, TimeUnit.SECONDS) || process.exitValue() == 0;
                }
            } else if (os.contains("mac")) {
                var process = new ProcessBuilder("open", uri.toString())
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start();
                return !process.waitFor(2, TimeUnit.SECONDS) || process.exitValue() == 0;
            } else if (os.contains("nix") || os.contains("nux")) {
                var process = new ProcessBuilder("xdg-open", uri.toString())
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start();
                return !process.waitFor(2, TimeUnit.SECONDS) || process.exitValue() == 0;
            }
            if (java.awt.Desktop.isDesktopSupported()) {
                var desktop = java.awt.Desktop.getDesktop();
                if (desktop.isSupported(java.awt.Desktop.Action.BROWSE)) {
                    desktop.browse(uri);
                    return true;
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (java.io.IOException | RuntimeException ignored) {
            // The invite itself must never be written to a log.
        }
        return false;
    }

    public static synchronized int stats(boolean enabled) {
        Account current = PresencePlatform.profileAccount();
        if (current == null) {
            PresencePlatform.message("music.lyrica.profile.signin_required");
            return 0;
        }
        var prefs = RelayLyricsClient.preferences();
        prefs.setProfileStatsFor(current.uuid, enabled);
        prefs.save();
        if (!enabled) {
            boolean wasCollecting = collecting;
            var inFlight = sending;
            var active = session;
            resetCollection();
            if (wasCollecting && inFlight == null) send(System.nanoTime(), true);
            if (wasCollecting && inFlight != null) inFlight.whenComplete((reply, failure) -> {
                synchronized (ProfileReporter.class) {
                    if (session == active && !collecting) send(System.nanoTime(), true);
                }
            });
        }
        PresencePlatform.message(enabled ? "music.lyrica.profile.stats_on" : "music.lyrica.profile.stats_off");
        return 1;
    }

    public static synchronized void tick(boolean inGame, String address) {
        if (PROBE) return;
        long now = System.nanoTime();
        Account current = PresencePlatform.profileAccount();
        selectAccount(current);
        if (current == null) return;
        if (session != null && now - session.expires >= 0) {
            session = null;
            resetCollection();
        }
        if (session == null) {
            if (inGame && (nextAuth == 0 || now - nextAuth >= 0)) authenticate(current);
            return;
        }
        pollWebPreset(current, now, inGame);
        if (!RelayLyricsClient.preferences().isProfileStatsFor(current.uuid)) return;
        if (!inGame) {
            if (collecting) {
                flushMeasurements();
                StatusMetrics.setProfileRequestsEnabled(false);
                collecting = false;
                previousSample = 0;
                send(now, true);
            } else if ((!EVENTS.isEmpty() || !pending.isEmpty()) && now - nextSend >= 0) send(now, false);
            return;
        }
        if (!collecting) {
            collecting = true;
            StatusMetrics.setProfileRequestsEnabled(true);
            nextSend = now;
        }
        var music = RelayLyricsClient.music();
        var snapshot = music == null ? null : music.snapshot();
        observe(now, snapshot, snapshot == null ? 0 : music.positionMillis(), profileNetwork(address));
        if (now - nextSend >= 0) {
            flushMeasurements();
            send(now, true);
        }
    }

    public static CompletableFuture<StudioCommunity.Page> loadCommunity(int offset) {
        return communityRequest("list&offset=" + Math.clamp(offset, 0, 10_000))
                .thenApply(data -> StudioCommunity.parsePage(data, offset));
    }

    public static CompletableFuture<StudioCommunity.Preset> downloadCommunity(UUID code) {
        return communityRequest(code.toString()).thenApply(data -> StudioCommunity.parsePreset(data, code));
    }

    private static synchronized CompletableFuture<JsonNode> communityRequest(String selection) {
        Account current = PresencePlatform.profileAccount();
        if (current == null || PROBE) return CompletableFuture.failedFuture(new StudioCommunity.RequestError(401));
        selectAccount(current);
        return communityRequest(current, selection, true);
    }

    private static CompletableFuture<JsonNode> communityRequest(Account current, String selection, boolean retry) {
        return authenticate(current).thenCompose(active -> {
            var request = HttpRequest.newBuilder(URI.create(ORIGIN + "/studio/api/minecraft?community=" + selection))
                    .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + active.token).GET();
            return requestJson(request.build()).thenCompose(reply -> {
                synchronized (ProfileReporter.class) {
                    if (!current.equals(account)) return CompletableFuture.failedFuture(new StudioCommunity.RequestError(401));
                    if (reply.status == 401 && retry) {
                        if (session == active) session = null;
                        return communityRequest(current, selection, false);
                    }
                }
                return reply.status == 200 ? CompletableFuture.completedFuture(reply.data)
                        : CompletableFuture.failedFuture(new StudioCommunity.RequestError(reply.status));
            });
        });
    }

    public static boolean applyCommunity(StudioCommunity.Preset preset, UUID owner) {
        var current = PresencePlatform.profileAccount();
        if (owner == null || current == null || !owner.equals(current.uuid)) return false;
        if (!dev.relaylyrics.client.studio.LyricaStudioRuntime.installWebPreset(owner, preset.script())) return false;
        synchronized (ProfileReporter.class) {
            presetPoll = null;
            nextPresetPoll = System.nanoTime() + 15 * SECOND;
        }
        var prefs = RelayLyricsClient.preferences();
        prefs.setWebPreset(owner, preset.name(), preset.script(), preset.code());
        prefs.setWorldLyrics(true);
        prefs.save();
        dev.relaylyrics.client.ui.PresetReceipt.show();
        return true;
    }

    public static void discardPendingWebPreset() {
        Session active;
        synchronized (ProfileReporter.class) {
            presetPoll = null;
            nextPresetPoll = System.nanoTime() + 15 * SECOND;
            active = session;
        }
        if (active == null || PROBE) return;
        try {
            var request = HttpRequest.newBuilder(URI.create(ORIGIN + "/studio/api/minecraft?discard=1"))
                    .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + active.token).GET();
            requestJson(request.build());
        } catch (Exception ignored) {
        }
    }

    private static void pollWebPreset(Account current, long now, boolean inGame) {
        var prefs = RelayLyricsClient.preferences();
        if (presetPoll != null && presetPoll.isDone()) {
            var completed = presetPoll;
            presetPoll = null;
            if (!completed.isCompletedExceptionally()) {
                var reply = completed.getNow(null);
                if (reply.status == 401) {
                    session = null;
                    resetCollection();
                    return;
                }
                if (reply.status == 200) {
                    var preset = reply.data.path("preset");
                    String id = preset.path("id").asText();
                    String script = preset.path("script_text").asText();
                    String name = preset.path("name").asText();
                    if (id.matches("[a-fA-F0-9-]{36}") && !id.equals(prefs.seenWebPreset(current.uuid))) {
                        prefs.markWebPresetSeen(current.uuid, id);
                        if (dev.relaylyrics.client.studio.LyricaStudioRuntime.installWebPreset(current.uuid, script)) {
                            prefs.setWebPreset(current.uuid, name, script);
                            prefs.setWorldLyrics(true);
                            dev.relaylyrics.client.ui.PresetReceipt.show();
                        } else {
                            PresencePlatform.message("music.lyrica.preset.invalid");
                        }
                        prefs.save();
                    }
                }
            }
        }
        if (presetPoll == null && inGame && (nextPresetPoll == 0 || now - nextPresetPoll >= 0)) {
            nextPresetPoll = now + 15 * SECOND;
            String seen = prefs.seenWebPreset(current.uuid);
            String query = seen.matches("[a-fA-F0-9-]{36}") ? "?seen=" + seen : "";
            var request = HttpRequest.newBuilder(URI.create(ORIGIN + "/studio/api/minecraft" + query))
                    .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + session.token).GET();
            presetPoll = requestJson(request.build());
        }
    }

    public static int nameServer(String address, String name) {
        if (address == null || address.isBlank()) {
            PresencePlatform.message("music.lyrica.profile.server_required");
            return 0;
        }
        if (name != null && !name.matches("[\\p{L}\\p{N}](?:[\\p{L}\\p{N} _-]{0,39})") ) {
            PresencePlatform.message("music.lyrica.profile.server_invalid");
            return 0;
        }
        var prefs = RelayLyricsClient.preferences();
        prefs.setProfileServerName(address, name);
        prefs.save();
        PresencePlatform.message(name == null ? "music.lyrica.profile.server_reset" : "music.lyrica.profile.server_named");
        return 1;
    }

    private static String profileNetwork(String address) {
        if (address == null || address.isBlank()) return "";
        String known = knownProfileNetwork(address);
        String custom = RelayLyricsClient.preferences().profileServerName(address);
        if (custom != null) return "label:" + custom;
        return known.isEmpty() ? "multiplayer" : known;
    }

    static String knownProfileNetwork(String address) {
        String host = address.strip().toLowerCase(java.util.Locale.ROOT)
                .replaceFirst(":[0-9]+$", "").replaceFirst("\\.$", "");
        if (host.equals("bawmc.net") || host.endsWith(".bawmc.net")) return "bawmc";
        return StatusReporter.publicNetwork(address);
    }

    private static void observe(long now, PlaybackSnapshot snapshot, long position, String currentNetwork) {
        long elapsed = previousSample == 0 ? 0 : Math.min(now - previousSample, SECOND / 4);
        previousSample = now;
        if (wasPlaying) listening += elapsed;
        if (!network.isEmpty()) {
            gameTime += elapsed;
            if (wasPlaying) gameMusicTime += elapsed;
        }
        Track current = track(snapshot);
        String rejection = current == null ? trackRejectionReason(snapshot) : null;
        boolean sameTrack = current != null && track != null && current.id.equals(track.id);
        boolean repeated = snapshot != null && sameTrack && wasPlaying &&
                snapshot.playing() && snapshot.durationMillis() >= 4_000 && position < 1_500 &&
                previousPosition > snapshot.durationMillis() - 1_500;
        boolean playing = current != null && snapshot.playing();
        logObservedTrack(snapshot, current, rejection, playing);
        if ((!sameTrack && (current != null || track != null)) || repeated) {
            flushListen();
            listening = 0;
            track = current;
            play = track == null ? null : UUID.randomUUID();
        } else if (sameTrack) track = current;
        if (!currentNetwork.equals(network)) {
            flushGame();
            gameTime = 0;
            gameMusicTime = 0;
            network = currentNetwork;
            if (!network.isEmpty()) nextSend = Math.min(nextSend, now + 5 * SECOND);
        }
        previousPosition = position;
        if (playing != wasPlaying || !sameTrack && current != null)
            nextSend = Math.min(nextSend, now + 5 * SECOND);
        wasPlaying = playing;
    }

    private static void logObservedTrack(PlaybackSnapshot snapshot, Track current, String rejection, boolean playing) {
        String source = snapshot == null ? "" : Objects.toString(snapshot.deviceName(), "");
        String diagKey = current != null
                ? "ok|" + current.id + "|" + playing + "|" + source + "|" + (!current.cover.isEmpty())
                : "rej|" + rejection + "|" + source + "|" + (snapshot != null && snapshot.playing());
        if (diagKey.equals(lastDiagnosticKey)) return;
        lastDiagnosticKey = diagKey;
        if (current != null) {
            FanDroidMod.LOGGER.info(
                    "ProfileStats observed track: title='{}', artist='{}', source='{}', playing={}, musicId={}, coverUrl={}",
                    current.title, current.artist, source.isBlank() ? "unknown" : source, playing, current.id, !current.cover.isEmpty());
        } else if (snapshot != null && snapshot.title() != null && !snapshot.title().isBlank()
                && !"nothing_playing".equals(rejection)) {
            FanDroidMod.LOGGER.info(
                    "ProfileStats rejected track: reason={}, title='{}', artist='{}', source='{}', playing={}",
                    rejection, clipped(snapshot.title(), 80), clipped(snapshot.artist(), 80),
                    source.isBlank() ? "unknown" : source, snapshot.playing());
        }
    }

    static String trackRejectionReason(PlaybackSnapshot snapshot) {
        if (snapshot == null) return "null_snapshot";
        String name = profileIdentityPart(snapshot.title());
        if (name.isEmpty()) return "blank_title";
        if (name.equals("nothing playing")) return "nothing_playing";
        String uri = snapshot.spotifyUri();
        if (uri != null && uri.matches("spotify:track:[a-zA-Z0-9]{22}|youtube:music:[a-zA-Z0-9_-]{11}"))
            return null;
        String performer = profileIdentityPart(snapshot.artist());
        if (performer.isEmpty()) return "missing_artist";
        String source = Objects.toString(snapshot.deviceName(), "").replace('\\', '/');
        source = source.substring(source.lastIndexOf('/') + 1).strip().toLowerCase(java.util.Locale.ROOT);
        boolean spotify = source.equals("spotify") || source.equals("spotify.exe")
                || source.equals("spotify music") || source.startsWith("spotifyab.spotifymusic_");
        if (spotify && (performer.equals("spotify") || performer.equals("spotify dj") || performer.equals("dj x")))
            return "spotify_ad_or_dj";
        return null;
    }

    static String profileCover(String artworkUrl) {
        if (artworkUrl == null) return "";
        String trimmed = artworkUrl.strip();
        if (!trimmed.startsWith("https://")) return "";
        return clipped(trimmed, 512);
    }

    private static Track track(PlaybackSnapshot snapshot) {
        if (snapshot == null || snapshot.title() == null || snapshot.title().isBlank()) return null;
        String title = clipped(snapshot.title(), 160);
        String artist = clipped(snapshot.artist(), 160);
        String id = profileTrackId(snapshot.spotifyUri(), snapshot.deviceName(), title, artist, snapshot.album());
        if (id == null) return null;
        int threshold = snapshot.durationMillis() > 0 ? (int)Math.clamp(snapshot.durationMillis() / 1_000L, 1, 30) : 30;
        return new Track(id, title, artist, profileCover(snapshot.artworkUrl()), threshold);
    }

    // Media sessions can expose title and artist without a platform-specific URI.
    // Prefer official musical IDs; otherwise identify the recording by metadata.
    static String profileTrackId(String uri, String app, String title, String artist, String album) {
        String name = profileIdentityPart(title);
        String performer = profileIdentityPart(artist);
        if (name.isEmpty() || name.equals("nothing playing")) return null;
        if (uri != null && uri.matches("spotify:track:[a-zA-Z0-9]{22}|youtube:music:[a-zA-Z0-9_-]{11}"))
            return uri;
        if (performer.isEmpty()) return null;

        // Retain the known Spotify advertisement / DJ exclusions.
        String source = Objects.toString(app, "").replace('\\', '/');
        source = source.substring(source.lastIndexOf('/') + 1).strip().toLowerCase(java.util.Locale.ROOT);
        boolean spotify = source.equals("spotify") || source.equals("spotify.exe")
                || source.equals("spotify music") || source.startsWith("spotifyab.spotifymusic_");
        if (spotify && (performer.equals("spotify") || performer.equals("spotify dj")
                || performer.equals("dj x"))) return null;

        // Do not include the app or duration: both can change for the same track.
        String key = name + "\n" + performer + "\n" + profileIdentityPart(album);
        return "local:media:" + UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static String profileIdentityPart(String value) {
        return Objects.toString(value, "").strip().toLowerCase(java.util.Locale.ROOT)
                .replaceAll("\\s+", " ");
    }

    private static String clipped(String value, int limit) {
        if (value == null) return "";
        value = value.strip();
        int count = value.codePointCount(0, value.length());
        return count <= limit ? value : value.substring(0, value.offsetByCodePoints(0, limit));
    }

    private static void flushMeasurements() {
        flushListen();
        flushGame();
        int requests = StatusMetrics.drainProfileRequests();
        if (requests > 0) enqueue("lrc", requests, Map.of());
    }

    private static void flushListen() {
        if (track == null) return;
        while (listening >= SECOND) {
            int seconds = (int)Math.min(300, listening / SECOND);
            listening -= seconds * SECOND;
            enqueue("listen", seconds, Map.of("playId", play.toString(), "title", track.title,
                    "artist", track.artist, "cover", track.cover, "threshold", track.threshold, "musicId", track.id));
            FanDroidMod.LOGGER.info("ProfileStats queued listen: musicId={}, title='{}', artist='{}', seconds={}, threshold={}",
                    track.id, track.title, track.artist, seconds, track.threshold);
        }
    }

    private static void flushGame() {
        if (network.isEmpty()) return;
        while (gameTime >= SECOND) {
            int seconds = (int)Math.min(300, gameTime / SECOND);
            int musicSeconds = (int)Math.min(seconds, gameMusicTime / SECOND);
            gameTime -= seconds * SECOND;
            gameMusicTime -= musicSeconds * SECOND;
            enqueue("game", seconds, network.startsWith("label:")
                    ? Map.of("network", "multiplayer", "serverLabel", network.substring(6), "musicSeconds", musicSeconds)
                    : Map.of("network", network, "musicSeconds", musicSeconds));
        }
    }

    private static void enqueue(String kind, int amount, Map<String, Object> fields) {
        var event = new LinkedHashMap<String, Object>(fields);
        event.put("kind", kind);
        event.put("id", UUID.randomUUID().toString());
        event.put("amount", amount);
        if (EVENTS.size() == 256) EVENTS.removeFirst();
        EVENTS.addLast(event);
    }

    private static void send(long now, boolean publishPresence) {
        if (sending != null || session == null) return;
        nextSend = now + 60 * SECOND;
        if (pending.isEmpty() && !EVENTS.isEmpty()) {
            var batch = new ArrayList<Map<String, Object>>();
            while (!EVENTS.isEmpty() && batch.size() < 24) batch.add(EVENTS.removeFirst());
            pending = List.copyOf(batch);
        }
        if (pending.isEmpty() && !publishPresence) return;
        Session active = session;
        var batch = pending;
        boolean inGame = collecting;
        var payload = new LinkedHashMap<String, Object>();
        payload.put("events", batch);
        if (publishPresence) {
            if (inGame && wasPlaying && track != null) {
                payload.put("presence", Map.of("playing", true, "track",
                        Map.of("title", track.title, "artist", track.artist, "musicId", track.id)));
            } else {
                payload.put("presence", Map.of("playing", inGame));
            }
        }
        sending = post("events", payload, active);
        sending.whenComplete((reply, failure) -> {
            synchronized (ProfileReporter.class) {
                if (session != active || pending != batch) return;
                sending = null;
                if (failure != null) {
                    FanDroidMod.LOGGER.warn("ProfileStats send failed ({}): events={}",
                            failure.getClass().getSimpleName(), batch.size());
                    if (collecting != inGame) send(System.nanoTime(), true);
                    return;
                }
                if (reply.status == 401 || reply.status == 409) {
                    FanDroidMod.LOGGER.warn("ProfileStats auth reset (HTTP {}): dropped {} events", reply.status, batch.size());
                    session = null;
                    resetCollection();
                } else if (reply.status == 200 || reply.status == 400 || reply.status == 413) {
                    if (reply.status == 200) {
                        if (!batch.isEmpty()) {
                            FanDroidMod.LOGGER.info("ProfileStats accepted batch: count={}, kinds={}",
                                    batch.size(), batchKindsSummary(batch));
                        }
                    } else {
                        String errorMsg = clipped(reply.data == null ? "" : reply.data.path("error").asText(""), 160);
                        FanDroidMod.LOGGER.warn("ProfileStats discarded batch (HTTP {}): count={}, kinds={}, error='{}'",
                                reply.status, batch.size(), batchKindsSummary(batch), errorMsg);
                    }
                    pending = List.of();
                    if (collecting != inGame) send(System.nanoTime(), true);
                    else if (!EVENTS.isEmpty()) nextSend = System.nanoTime() + 5 * SECOND;
                } else {
                    FanDroidMod.LOGGER.warn("ProfileStats unexpected HTTP {}: keeping {} events for retry",
                            reply.status, batch.size());
                }
            }
        });
    }

    private static void selectAccount(Account current) {
        if (Objects.equals(current, account)) return;
        account = current;
        presetPoll = null;
        nextPresetPoll = 0;
        dev.relaylyrics.client.studio.LyricaStudioRuntime.selectWebPresetAccount(
                RelayLyricsClient.preferences(), current == null ? null : current.uuid);
        session = null;
        authenticating = null;
        nextAuth = 0;
        resetCollection();
    }

    private static String batchKindsSummary(List<Map<String, Object>> batch) {
        int listen = 0, game = 0, lrc = 0, other = 0;
        for (var event : batch) {
            Object kind = event.get("kind");
            if ("listen".equals(kind)) listen++;
            else if ("game".equals(kind)) game++;
            else if ("lrc".equals(kind)) lrc++;
            else other++;
        }
        return "listen=" + listen + ",game=" + game + ",lrc=" + lrc + (other > 0 ? ",other=" + other : "");
    }

    static synchronized void resetForTest() {
        resetCollection();
        lastDiagnosticKey = "";
    }

    static synchronized void observeForTest(long now, PlaybackSnapshot snapshot, long position, String currentNetwork) {
        observe(now, snapshot, position, currentNetwork);
    }

    static synchronized List<Map<String, Object>> drainEventsForTest() {
        flushMeasurements();
        var drained = new ArrayList<>(EVENTS);
        EVENTS.clear();
        return drained;
    }

    private static void resetCollection() {
        collecting = wasPlaying = false;
        previousSample = previousPosition = listening = gameTime = gameMusicTime = nextSend = 0;
        track = null;
        play = null;
        network = "";
        lastDiagnosticKey = "";
        EVENTS.clear();
        pending = List.of();
        sending = null;
        StatusMetrics.setProfileRequestsEnabled(false);
    }

    private static CompletableFuture<Session> authenticate(Account current) {
        if (session != null && System.nanoTime() - session.expires < 0) return CompletableFuture.completedFuture(session);
        if (authenticating != null) return authenticating;
        nextAuth = System.nanoTime() + 60 * SECOND;
        var task = post("challenge", Map.of("uuid", current.uuid.toString(), "username", current.name), null)
                .thenComposeAsync(reply -> {
                    String challenge = reply.data.path("challenge").asText();
                    if (reply.status != 200 || !challenge.matches("[a-f0-9]{40}")) throw new IllegalStateException("Profile challenge failed");
                    try { PresencePlatform.prove(challenge); }
                    catch (Exception e) { throw new IllegalStateException("Minecraft account verification failed", e); }
                    return post("authenticate", Map.of("challenge", challenge), null);
                }).thenApply(reply -> {
                    String token = reply.data.path("token").asText();
                    int ttl = reply.data.path("expiresIn").asInt();
                    if (reply.status != 200 || !token.matches("[a-f0-9]{64}") || ttl <= 0)
                        throw new IllegalStateException("Profile authentication failed");
                    return new Session(token, System.nanoTime() + ttl * SECOND);
                });
        authenticating = task;
        task.whenComplete((active, failure) -> {
            synchronized (ProfileReporter.class) {
                if (authenticating != task) return;
                authenticating = null;
                if (failure == null) session = active;
            }
        });
        return task;
    }

    private static CompletableFuture<ApiReply> post(String action, Map<String, ?> data, Session active) {
        try {
            var json = ProtocolCodec.mapper().writeValueAsString(data);
            var request = HttpRequest.newBuilder(URI.create(ORIGIN + "/api/mod/" + action))
                    .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json));
            if (active != null) request.header("Authorization", "Bearer " + active.token);
            return requestJson(request.build());
        } catch (Exception error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    private static CompletableFuture<ApiReply> requestJson(HttpRequest request) {
        return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(reply -> {
            try {
                var body = ProtocolCodec.mapper().readTree(reply.body());
                return new ApiReply(reply.statusCode(), body == null ? ProtocolCodec.mapper().createObjectNode() : body);
            } catch (Exception error) {
                return new ApiReply(reply.statusCode(), ProtocolCodec.mapper().createObjectNode());
            }
        });
    }

    public static void close() {
        CompletableFuture<ApiReply> last;
        synchronized (ProfileReporter.class) {
            if (collecting) flushMeasurements();
            collecting = false;
            StatusMetrics.setProfileRequestsEnabled(false);
            send(System.nanoTime(), true);
            last = sending;
        }
        if (last != null) {
            try { last.get(2, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) { }
        }
    }
}
