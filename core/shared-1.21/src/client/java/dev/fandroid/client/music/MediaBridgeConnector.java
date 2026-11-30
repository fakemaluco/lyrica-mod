package dev.fandroid.client.music;

import dev.fandroid.FanDroidMod;
import dev.fandroid.protocol.ProtocolCodec;
import dev.fandroid.protocol.music.MusicCapabilities;
import dev.fandroid.protocol.music.MusicCommand;
import dev.fandroid.protocol.music.MusicConnector;
import dev.fandroid.protocol.music.PlaybackSnapshot;
import dev.fandroid.protocol.music.MusicAudioLevels;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.security.MessageDigest;
import java.util.HexFormat;

public final class MediaBridgeConnector implements MusicConnector {
    private final Path executable;
    private final Object processLock = new Object();
    private volatile Process process;
    private BufferedWriter writer;
    private volatile boolean closed;
    private final CopyOnWriteArrayList<Consumer<PlaybackSnapshot>> listeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<MusicAudioLevels>> audioListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<MusicAudioLevels>> isolatedListeners = new CopyOnWriteArrayList<>();
    private volatile boolean audioLevelsEnabled;
    private volatile boolean isolatedEnabled, isolatedSupported;
    private volatile boolean systemAudioSupported = System.getProperty("os.name", "").startsWith("Windows");
    private volatile String rhythmCaptureStage;
    private volatile long rhythmLatencyNanos = -1;
    private volatile String activeMediaApp;
    private boolean duckingUsed;
    private volatile PlaybackSnapshot latest = PlaybackSnapshot.unavailable();
    private volatile String startupError;
    private volatile String source = "AUTOMATIC";
    private volatile String activeSource = "WINDOWS_MEDIA";

    private MediaBridgeConnector(Path executable, Process started) {
        this.executable = executable;
        bind(started);
        Thread.ofVirtual().name("fandroid-media-bridge-reader").start(() -> supervise(started));
    }

    public static MusicConnector start(Path configuredPath) {
        try {
            String override = System.getProperty("fandroid.mediaBridge");
            Path executable = override == null || override.isBlank() ? configuredPath : Path.of(override);
            if (!Files.isRegularFile(executable)) {
                return new UnavailableMusicConnector("No media bridge is available for this platform");
            }
            verifyChecksumIfPresent(executable);
            Process process = new ProcessBuilder(executable.toAbsolutePath().toString())
                    .start();
            FanDroidMod.LOGGER.info("Started FanDroid media bridge from {}", executable.toAbsolutePath());
            return new MediaBridgeConnector(executable, process);
        } catch (Exception e) {
            FanDroidMod.LOGGER.warn("Media bridge is unavailable", e);
            String detail = e instanceof SecurityException
                    ? "Media bridge update is incomplete - reinstall it and restart Minecraft"
                    : "Media bridge failed to start - restart Minecraft";
            return new UnavailableMusicConnector(detail);
        }
    }

    public static String startupError(MusicConnector connector) {
        if (connector instanceof MediaBridgeConnector bridge) return bridge.startupError();
        if (connector instanceof UnavailableMusicConnector unavailable) return unavailable.startupError();
        return null;
    }

    private static void verifyChecksumIfPresent(Path executable) throws Exception {
        Path checksum = executable.resolveSibling(executable.getFileName() + ".sha256");
        if (!Files.exists(checksum)) return;
        String expected = Files.readString(checksum).strip().split("\\s+", 2)[0]
                .toLowerCase(Locale.ROOT);
        if (expected.length() != 64 || !expected.chars().allMatch(value ->
                value >= '0' && value <= '9' || value >= 'a' && value <= 'f')) {
            throw new SecurityException("invalid media bridge checksum file");
        }
        String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(Files.readAllBytes(executable)));
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                actual.getBytes(StandardCharsets.US_ASCII))) {
            throw new SecurityException("media bridge checksum mismatch");
        }
    }

    private void bind(Process started) {
        writer = new BufferedWriter(new OutputStreamWriter(started.getOutputStream(), StandardCharsets.UTF_8));
        process = started;
        Thread.ofVirtual().name("fandroid-media-bridge-errors").start(() -> readErrors(started));
    }

    private void supervise(Process current) {
        long retryMillis = 1_000;
        while (!closed) {
            if (current != null) {
                long startedAt = System.nanoTime();
                read(current);
                synchronized (processLock) {
                    if (closed) return;
                    current.destroyForcibly();
                    process = null;
                    writer = null;
                    activeMediaApp = null;
                    isolatedSupported = false;
                    rhythmLatencyNanos = -1;
                    latest = PlaybackSnapshot.unavailable();
                }
                publish(listeners, latest);
                publish(audioListeners, MusicAudioLevels.SILENT);
                publish(isolatedListeners, MusicAudioLevels.SILENT);
                dev.lyrica.engine.StatusMetrics.error("bridge_restart");
                if (System.nanoTime() - startedAt > TimeUnit.SECONDS.toNanos(30)) retryMillis = 1_000;
            }
            try {
                Thread.sleep(retryMillis);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
            current = null;
            synchronized (processLock) {
                if (closed) return;
                try {
                    verifyChecksumIfPresent(executable);
                    current = new ProcessBuilder(executable.toAbsolutePath().toString()).start();
                    startupError = null;
                    bind(current);
                    if (!source.equals("AUTOMATIC")) send(java.util.Map.of("type", "source", "source", source));
                    if (audioLevelsEnabled) send(java.util.Map.of("type", "audio_levels_enabled", "enabled", true));
                } catch (Exception error) {
                    startupError = "Media bridge disconnected — reconnecting";
                    if (current != null) current.destroyForcibly();
                    FanDroidMod.LOGGER.debug("Media bridge restart failed", error);
                }
            }
            retryMillis = Math.min(30_000, retryMillis * 2);
        }
    }

    private static <T> void publish(CopyOnWriteArrayList<Consumer<T>> targets, T value) {
        for (var listener : targets) {
            try { listener.accept(value); }
            catch (RuntimeException error) { FanDroidMod.LOGGER.debug("Media bridge listener failed", error); }
        }
    }

    private void read(Process process) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.length() > 10 * 1024 * 1024) continue;
                com.fasterxml.jackson.databind.JsonNode node;
                try { node = ProtocolCodec.mapper().readTree(line); }
                catch (com.fasterxml.jackson.core.JsonProcessingException invalid) { continue; }
                if (node == null) continue;
                String type = node.path("type").asText();
                if (type.equals("rhythm_protocol")) {
                    synchronized (processLock) {
                        isolatedSupported = node.path("version").asInt() == 1 && node.path("isolated").asBoolean();
                        if (node.path("systemAudio").isBoolean()) systemAudioSupported = node.path("systemAudio").asBoolean();
                        if (isolatedSupported && isolatedEnabled) sendIsolated(true);
                    }
                    continue;
                }
                if (type.equals("rhythm_capture_status")) {
                    String stage = node.path("stage").asText();
                    rhythmCaptureStage = switch (stage) {
                        case "idle", "unsupported", "tools_missing", "waiting_player", "compiling", "build_error",
                                "opening", "permission", "player_missing", "waiting_buffers", "no_buffers", "format",
                                "silence", "receiving", "stream_error" -> stage;
                        default -> null;
                    };
                    continue;
                }
                boolean isolated = type.equals("rhythm_audio_levels");
                if (isolated || type.equals("audio_levels")) {
                    var levels=node.path("levels");
                    if (levels.isArray() && levels.size() == 5
                            && (isolated ? isolatedSupported && isolatedEnabled : audioLevelsEnabled)) {
                        long age = node.path("capturedAgeNanos").asLong(-1);
                        if (isolated && age < 0) continue;
                        if (age > 500_000_000L) continue;
                        rhythmLatencyNanos = age;
                        MusicAudioLevels sample=MusicAudioLevels.fromMeter(levels.get(0).asInt(),levels.get(1).asInt(),levels.get(2).asInt(),
                                levels.get(3).asInt(),levels.get(4).asInt(),System.nanoTime() - Math.max(0, age));
                        var stereo = node.path("stereo");
                        if (!isolated && stereo.isObject()) {
                            var bands = new java.util.ArrayList<java.util.List<MusicAudioLevels.Point>>(3);
                            for (var band : stereo.path("bandPoints")) {
                                if (bands.size() >= 3) break;
                                bands.add(stereoPoints(band));
                            }
                            sample = sample.withStereo(new MusicAudioLevels.Stereo(stereoPoints(stereo.path("points")),
                                    Math.abs(stereoValue(stereo.path("leftPeak").asDouble())),
                                    Math.abs(stereoValue(stereo.path("rightPeak").asDouble())),
                                    stereoValue(stereo.path("correlation").asDouble()), bands));
                        }
                        var wave = node.path("waveform");
                        int rate = wave.path("rate").asInt();
                        String encoded = wave.path("bins").asText();
                        if (!isolated && rate >= 1000 && rate <= 16000 && !encoded.isEmpty() && encoded.length() <= 55000) {
                            try {
                                byte[] bins = java.util.Base64.getDecoder().decode(encoded);
                                if (bins.length % MusicAudioLevels.Waveform.BIN_BYTES == 0)
                                    sample = sample.withWaveform(new MusicAudioLevels.Waveform(rate, bins));
                            } catch (IllegalArgumentException ignored) {
                                // Older bridges and malformed waveform packets do not affect stereo meters.
                            }
                        }
                        publish(isolated ? isolatedListeners : audioListeners, sample);
                    }
                    continue;
                }
                if (!node.path("type").asText().equals("snapshot")) continue;
                activeSource = node.path("activeSource").asText("WINDOWS_MEDIA");
                activeMediaApp = node.path("activeMediaApp").asText(null);
                if (!node.path("snapshot").isObject()) continue;
                try { latest = ProtocolCodec.mapper().treeToValue(node.path("snapshot"), PlaybackSnapshot.class); }
                catch (com.fasterxml.jackson.core.JsonProcessingException invalid) { continue; }
                publish(listeners, latest);
            }
        } catch (Exception e) {
            if (process.isAlive()) FanDroidMod.LOGGER.warn("Media bridge stopped producing snapshots", e);
        }
    }

    private void readErrors(Process process) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || this.process != process || closed) continue;
                startupError = line.length() > 180 ? line.substring(0, 180) : line;
                FanDroidMod.LOGGER.warn("Media bridge: {}", startupError);
            }
        } catch (Exception ignored) { }
    }

    @Override
    public String id() { return "system-media"; }

    public String activeSource() { return activeSource; }
    public boolean bridgeAlive() {
        Process current = process;
        return !closed && current != null && current.isAlive();
    }
    public String startupError() { return startupError; }

    private static java.util.List<MusicAudioLevels.Point> stereoPoints(com.fasterxml.jackson.databind.JsonNode array) {
        var points = new java.util.ArrayList<MusicAudioLevels.Point>();
        for (var pair : array) {
            if (points.size() >= 192) break;
            if (pair.isArray() && pair.size() == 2)
                points.add(new MusicAudioLevels.Point(stereoValue(pair.get(0).asInt() / 32767.0),
                        stereoValue(pair.get(1).asInt() / 32767.0)));
        }
        return points;
    }

    private static double stereoValue(double value) {
        return Double.isFinite(value) ? Math.clamp(value, -1, 1) : 0;
    }

    public AutoCloseable subscribeAudio(Consumer<MusicAudioLevels> listener) {
        audioListeners.add(listener);
        return () -> audioListeners.remove(listener);
    }

    public void subscribeIsolatedAudio(Consumer<MusicAudioLevels> listener) { isolatedListeners.add(listener); }
    public boolean isolatedAudioSupported() { return isolatedSupported && bridgeAlive(); }
    public boolean systemAudioSupported() { return systemAudioSupported && bridgeAlive(); }
    public long rhythmLatencyNanos() { return rhythmLatencyNanos; }
    public String rhythmCaptureStage() { return rhythmCaptureStage; }

    public void setIsolatedAudioEnabled(boolean enabled) {
        if (isolatedEnabled == enabled) return;
        synchronized (processLock) {
            isolatedEnabled = enabled;
            if (isolatedSupported) sendIsolated(enabled);
        }
    }

    private void sendIsolated(boolean enabled) {
        if (bridgeAlive()) try {
            send(java.util.Map.of("type", "rhythm_audio_enabled", "version", 1, "enabled", enabled));
        } catch (IllegalStateException stopped) { /* The new process announces its capabilities. */ }
    }

    public PlaybackSnapshot rhythmSnapshot(PlaybackSnapshot selected) {
        var captured = latest;
        return matchingRhythmPlayback(selected, captured) ? captured : selected;
    }
    public boolean hasMatchingRhythmPlayback(PlaybackSnapshot selected) {
        return matchingRhythmPlayback(selected, latest);
    }
    private static boolean matchingRhythmPlayback(PlaybackSnapshot selected, PlaybackSnapshot captured) {
        if (selected == null || !selected.playing() || !captured.playing()) return false;
        String uri = selected.spotifyUri();
        if (uri != null && uri.startsWith("spotify:track:") && uri.equals(captured.spotifyUri())) return true;
        return selected.title() != null && captured.title() != null && selected.title().strip().equalsIgnoreCase(captured.title().strip())
                && selected.artist() != null && captured.artist() != null && selected.artist().strip().equalsIgnoreCase(captured.artist().strip())
                && Math.abs(selected.durationMillis() - captured.durationMillis()) <= 2_000;
    }
    /** Enables meter samples for the island or rhythm mode. */
    public void setAudioLevelsEnabled(boolean enabled) {
        synchronized (processLock) {
            if (enabled == audioLevelsEnabled) return;
            audioLevelsEnabled = enabled;
            if (bridgeAlive()) try { send(java.util.Map.of("type", "audio_levels_enabled", "enabled", enabled)); }
            catch (IllegalStateException stopped) { /* Supervisor reapplies the current preference. */ }
        }
        if (!enabled) publish(audioListeners, MusicAudioLevels.SILENT);
    }

    public void setSource(String source) {
        String next = source == null || source.isBlank() ? "AUTOMATIC" : source;
        synchronized (processLock) {
            if (next.equals(this.source)) return;
            this.source = next;
            if (bridgeAlive()) try { send(java.util.Map.of("type", "source", "source", next)); }
            catch (IllegalStateException stopped) { /* Supervisor reapplies the current preference. */ }
        }
    }

    public String activeMediaApp() { return activeMediaApp; }

    public void updateDucking(AudioDucking.Request request) {
        if (!bridgeAlive()) return;
        try {
            send(java.util.Map.of("type", "ducking", "request", ProtocolCodec.mapper().valueToTree(request)));
            duckingUsed |= request != null;
        } catch (IllegalStateException ignored) { }
    }

    /** Reopens WASAPI loopback against the current Windows default output. */
    public void reloadAudioOutput() {
        send(java.util.Map.of("type", "reload_audio_output"));
    }

    @Override
    public MusicCapabilities capabilities() { return latest.capabilities(); }

    @Override
    public CompletableFuture<PlaybackSnapshot> snapshot() { return CompletableFuture.completedFuture(latest); }

    @Override
    public CompletableFuture<Void> command(MusicCommand command) {
        return CompletableFuture.runAsync(() -> send(java.util.Map.of(
                "type", "command", "command", command, "source", source)));
    }

    private void send(java.util.Map<String, ?> value) {
        synchronized (processLock) {
            if (!bridgeAlive() || writer == null) throw new IllegalStateException("media bridge disconnected");
            try {
                writer.write(ProtocolCodec.mapper().writeValueAsString(value));
                writer.newLine();
                writer.flush();
            } catch (Exception e) {
                throw new IllegalStateException("media bridge command failed", e);
            }
        }
    }

    @Override
    public AutoCloseable subscribe(Consumer<PlaybackSnapshot> listener) {
        listeners.add(listener);
        listener.accept(latest);
        return () -> listeners.remove(listener);
    }

    @Override
    public void close() {
        Process current;
        synchronized (processLock) {
            closed = true;
            current = process;
            if (writer != null) try { writer.close(); } catch (Exception ignored) { }
            writer = null;
        }
        if (current == null) return;
        if (duckingUsed) {
            try {
                if (current.waitFor(2, TimeUnit.SECONDS)) return;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        current.destroy();
        if (current.isAlive()) current.destroyForcibly();
    }

    private static final class UnavailableMusicConnector implements MusicConnector {
        private final String startupError;

        private UnavailableMusicConnector(String startupError) {
            this.startupError = startupError;
        }

        private String startupError() { return startupError; }
        @Override public String id() { return "unavailable"; }
        @Override public MusicCapabilities capabilities() { return MusicCapabilities.unavailable(); }
        @Override public CompletableFuture<PlaybackSnapshot> snapshot() { return CompletableFuture.completedFuture(PlaybackSnapshot.unavailable()); }
        @Override public CompletableFuture<Void> command(MusicCommand command) { return CompletableFuture.failedFuture(new IllegalStateException("music connector unavailable")); }
        @Override public AutoCloseable subscribe(Consumer<PlaybackSnapshot> listener) { listener.accept(PlaybackSnapshot.unavailable()); return () -> { }; }
        @Override public void close() { }
    }
}
