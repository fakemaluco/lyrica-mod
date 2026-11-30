package dev.fandroid.client.music;

import dev.fandroid.protocol.music.PlaybackSnapshot;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Smooth monotonic playback clock that gently absorbs normal snapshot jitter. */
public final class MusicPlaybackClock {
    private static final double CORRECTION_SECONDS = .24;
    private static final long SNAP_THRESHOLD_MILLIS = 750;
    private static final long JITTER_TOLERANCE_MILLIS = 18;
    private static final long OPENING_CONFIRMATION_NANOS = 1_250_000_000L;
    private static final long OPENING_HOLD_NANOS = 750_000_000L;
    private static final long INTRO_MILLIS = 2_500;
    private static final long STALE_OPENING_MILLIS = 350;

    private final LongSupplier nanoTime;
    private final Supplier<Instant> wallTime;
    private long lastNanos;
    private double positionMillis;
    private double pendingCorrection;
    private long durationMillis;
    private boolean playing;
    private String trackKey = "";
    private long lastRawPosition = -1;
    private long openingUntil;
    private long openingHoldUntil;
    private long manualSkipUntil;
    private boolean spotify;
    private boolean windowsSpotifyClock;
    private Instant lastObservedAt;
    private boolean initialized;

    public MusicPlaybackClock() {
        this(System::nanoTime, Instant::now);
    }

    MusicPlaybackClock(LongSupplier nanoTime) {
        this(nanoTime, Instant::now);
    }

    MusicPlaybackClock(LongSupplier nanoTime, Supplier<Instant> wallTime) {
        this.nanoTime = nanoTime;
        this.wallTime = wallTime;
    }

    public synchronized void update(PlaybackSnapshot snapshot) {
        update(snapshot, false);
    }

    public synchronized void update(PlaybackSnapshot snapshot, boolean nativeSpotifyClock) {
        long now = nanoTime.getAsLong();
        advance(now);
        String nextKey = key(snapshot);
        long rawPosition = Math.max(0, snapshot.positionMillis());
        boolean sameTrack = initialized && Objects.equals(trackKey, nextKey);
        boolean nextSpotify = isSpotify(snapshot);
        boolean sourceChanged = windowsSpotifyClock != nativeSpotifyClock;
        boolean opening = !nativeSpotifyClock && initialized && !sameTrack && playing && durationMillis > 0
                && snapshot.playing() && snapshot.durationMillis() > 0 && rawPosition <= INTRO_MILLIS;
        if (!sourceChanged && sameTrack && playing == snapshot.playing() && snapshot.observedAt() != null
                && lastObservedAt != null && snapshot.observedAt().isBefore(lastObservedAt)) return;
        double observed = observedPosition(snapshot, opening ? STALE_OPENING_MILLIS : 2_000);
        boolean confirmsOpening = sameTrack && openingUntil != 0 && now - openingUntil < 0
                && rawPosition != lastRawPosition;
        if (!sameTrack || sourceChanged) {
            long remaining = Math.round(durationMillis - positionMillis);
            boolean nearEnd = remaining <= Math.min(12_000, durationMillis / 2);
            boolean skip = manualSkipUntil != 0 && now - manualSkipUntil < 0;
            openingUntil = opening ? now + OPENING_CONFIRMATION_NANOS : 0;
            openingHoldUntil = opening && nearEnd && spotify && nextSpotify && rawPosition <= 180 && !skip
                    ? now + OPENING_HOLD_NANOS : 0;
            manualSkipUntil = 0;
        } else if (confirmsOpening || !snapshot.playing()) {
            openingUntil = 0;
            openingHoldUntil = 0;
        }
        spotify = nextSpotify;
        windowsSpotifyClock = nativeSpotifyClock;
        boolean playbackStateChanged = initialized && playing != snapshot.playing();
        boolean repeatedPosition = sameTrack && rawPosition == lastRawPosition;
        double error = observed - positionMillis;
        boolean jump = !repeatedPosition && Math.abs(error) >= SNAP_THRESHOLD_MILLIS;
        // The native Spotify clock uses timestamped session reports. Accept a meaningful
        // correction immediately instead of smoothing the already-reconciled position.
        boolean measuredCorrection = nativeSpotifyClock && !repeatedPosition
                && Math.abs(error) >= JITTER_TOLERANCE_MILLIS;
        boolean discontinuity = !sameTrack || sourceChanged || jump || measuredCorrection;
        durationMillis = Math.max(0, snapshot.durationMillis());
        playing = snapshot.playing();
        trackKey = nextKey;
        if (discontinuity || confirmsOpening) {
            positionMillis = observed;
            pendingCorrection = 0;
        } else if (playbackStateChanged) {
            positionMillis = observed;
            pendingCorrection = 0;
        } else if (repeatedPosition) {
            // Windows can publish a fresh timestamp with an unchanged position for seconds.
            // That sample contains no new timing information. Keep the clock and any
            // correction from the last meaningful sample running until it converges.
        } else {
            pendingCorrection = Math.abs(error) <= JITTER_TOLERANCE_MILLIS ? 0 : error;
        }
        positionMillis = clamp(positionMillis);
        lastNanos = now;
        lastRawPosition = rawPosition;
        lastObservedAt = snapshot.observedAt();
        initialized = true;
    }

    public synchronized long positionMillis() {
        advance(nanoTime.getAsLong());
        return Math.round(clamp(positionMillis));
    }

    /** Hide lyrics briefly while the opening position is unconfirmed. The clock keeps advancing. */
    public synchronized boolean awaitingOpening() {
        return openingHoldUntil != 0 && nanoTime.getAsLong() - openingHoldUntil < 0;
    }

    public synchronized void manualSkip() {
        manualSkipUntil = nanoTime.getAsLong() + 5_000_000_000L;
    }

    public synchronized void seekTo(long positionMillis) {
        this.positionMillis = clamp(positionMillis);
        pendingCorrection = 0;
        openingUntil = 0;
        openingHoldUntil = 0;
        lastNanos = nanoTime.getAsLong();
        initialized = true;
    }

    private void advance(long now) {
        if (!initialized) {
            lastNanos = now;
            return;
        }
        // Resource reloads and a stalled render thread must not discard elapsed music time.
        // The duration clamp below already prevents running beyond the end of the track.
        double delta = Math.max(0, (now - lastNanos) / 1_000_000_000.0);
        lastNanos = now;
        if (playing) positionMillis += delta * 1_000;
        if (Math.abs(pendingCorrection) > .05) {
            double amount = 1 - Math.exp(-delta / CORRECTION_SECONDS);
            double correction = pendingCorrection * amount;
            positionMillis += correction;
            pendingCorrection -= correction;
        }
        positionMillis = clamp(positionMillis);
    }

    private double clamp(double value) {
        return Math.clamp(value, 0, durationMillis <= 0 ? Math.max(0, value) : durationMillis);
    }

    private double observedPosition(PlaybackSnapshot snapshot, long maxAge) {
        long value = Math.max(0, snapshot.positionMillis());
        Instant observed = snapshot.observedAt();
        if (snapshot.playing() && observed != null) {
            long age = Math.max(0, Duration.between(observed, wallTime.get()).toMillis());
            if (maxAge == STALE_OPENING_MILLIS && age > maxAge) age = 0;
            value += Math.min(maxAge, age);
        }
        return snapshot.durationMillis() <= 0 ? value : Math.min(value, snapshot.durationMillis());
    }

    private static boolean isSpotify(PlaybackSnapshot snapshot) {
        if (snapshot.spotifyUri() != null && snapshot.spotifyUri().startsWith("spotify:")) return true;
        String device = Objects.toString(snapshot.deviceName(), "").replace('\\', '/');
        String app = device.substring(device.lastIndexOf('/') + 1).strip().toLowerCase(Locale.ROOT);
        return app.equals("spotify") || app.equals("spotify.exe") || app.equals("spotify music")
                || app.startsWith("spotifyab.spotify");
    }

    private static String key(PlaybackSnapshot snapshot) {
        if (snapshot.spotifyUri() != null && !snapshot.spotifyUri().isBlank()) return snapshot.spotifyUri();
        return String.valueOf(snapshot.title()) + '\n' + snapshot.artist() + '\n' + snapshot.album();
    }
}
