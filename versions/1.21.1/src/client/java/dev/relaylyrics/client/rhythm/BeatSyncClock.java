package dev.relaylyrics.client.rhythm;

/** Extrapolates the already smoothed player clock between ticks in the JVM monotonic domain. */
final class BeatSyncClock {
    private double position;
    private long anchor, duration, revision;
    private boolean playing;

    boolean update(long positionMillis, long durationMillis, long revision, boolean playing, long now) {
        boolean discontinuity = this.playing != playing || this.revision != revision
                || (playing && Math.abs(positionMillis - positionAt(now)) > 400);
        this.playing = playing;
        this.revision = revision;
        position = positionMillis;
        anchor = now;
        duration = durationMillis;
        return discontinuity;
    }

    double positionAt(long now) {
        double projected = position + (playing ? (now - anchor) / 1_000_000.0 : 0);
        return Math.clamp(projected, 0, duration > 0 ? duration : Double.MAX_VALUE);
    }
}
