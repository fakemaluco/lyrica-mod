package dev.relaylyrics.client.studio.reactive;

import dev.relaylyrics.client.studio.expression.MusicTelemetry;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Locale;

/**
 * Low-allocation rising-edge event detector over {@link MusicTelemetry}.
 * Applies a minimum per-event cooldown to prevent jitter from spamming bursts.
 */
public final class ReactiveEventBus {
    public enum Event {
        BEAT,
        DOWNBEAT,
        KICK,
        SNARE,
        VOCAL_PEAK,
        DROP,
        SILENCE,
        SECTION_CHANGE,
        BASS_HIGH,
        MID_HIGH,
        TREBLE_HIGH
    }

    private static final long DEFAULT_COOLDOWN_NANOS = 60_000_000L;

    private final EnumMap<Event, Long> lastFiredAt = new EnumMap<>(Event.class);
    private long lastBeatIndex = -1L;
    private long lastBarIndex = -1L;
    private String lastSection = "";
    private boolean prevKick;
    private boolean prevSnare;
    private boolean prevVocalPeak;
    private boolean prevDrop;
    private boolean prevSilence;
    private boolean prevBassHigh;
    private boolean prevMidHigh;
    private boolean prevTrebleHigh;
    private boolean initialized;

    public EnumSet<Event> sample(MusicTelemetry telemetry, long nowNanos) {
        return sample(telemetry, nowNanos, 0.65);
    }

    public EnumSet<Event> sample(MusicTelemetry telemetry, long nowNanos, double bandThreshold) {
        EnumSet<Event> fired = EnumSet.noneOf(Event.class);
        if (telemetry == null) return fired;

        if (!initialized) {
            initialized = true;
            lastBeatIndex = telemetry.beatIndex();
            lastBarIndex = telemetry.barIndex();
            lastSection = telemetry.section();
            prevKick = telemetry.kick() >= 0.5;
            prevSnare = telemetry.snare() >= 0.5;
            prevVocalPeak = telemetry.vocalPeak() >= 0.55;
            prevDrop = telemetry.drop();
            prevSilence = telemetry.silence();
            prevBassHigh = telemetry.bass() >= bandThreshold;
            prevMidHigh = telemetry.mid() >= bandThreshold;
            prevTrebleHigh = telemetry.treble() >= bandThreshold;
            return fired;
        }

        if (telemetry.hasBeat() && telemetry.beatIndex() != lastBeatIndex) {
            lastBeatIndex = telemetry.beatIndex();
            tryFire(fired, Event.BEAT, nowNanos);
            if (telemetry.downbeat() || telemetry.barIndex() != lastBarIndex) {
                lastBarIndex = telemetry.barIndex();
                tryFire(fired, Event.DOWNBEAT, nowNanos);
            }
        }

        boolean kickNow = telemetry.kick() >= 0.5;
        if (kickNow && !prevKick) tryFire(fired, Event.KICK, nowNanos);
        prevKick = kickNow;

        boolean snareNow = telemetry.snare() >= 0.5;
        if (snareNow && !prevSnare) tryFire(fired, Event.SNARE, nowNanos);
        prevSnare = snareNow;

        boolean vocalNow = telemetry.vocalPeak() >= 0.55;
        if (vocalNow && !prevVocalPeak) tryFire(fired, Event.VOCAL_PEAK, nowNanos);
        prevVocalPeak = vocalNow;

        if (telemetry.drop() && !prevDrop) tryFire(fired, Event.DROP, nowNanos);
        prevDrop = telemetry.drop();

        if (telemetry.silence() && !prevSilence) tryFire(fired, Event.SILENCE, nowNanos);
        prevSilence = telemetry.silence();

        String section = telemetry.section();
        if ((telemetry.sectionChanged() || (!section.isEmpty() && !section.equals(lastSection)))
                && !section.equals(lastSection)) {
            lastSection = section;
            tryFire(fired, Event.SECTION_CHANGE, nowNanos);
        }

        boolean bassHigh = telemetry.hasAudio() && telemetry.bass() >= bandThreshold;
        if (bassHigh && !prevBassHigh) tryFire(fired, Event.BASS_HIGH, nowNanos);
        prevBassHigh = bassHigh;

        boolean midHigh = telemetry.hasAudio() && telemetry.mid() >= bandThreshold;
        if (midHigh && !prevMidHigh) tryFire(fired, Event.MID_HIGH, nowNanos);
        prevMidHigh = midHigh;

        boolean trebleHigh = telemetry.hasAudio() && telemetry.treble() >= bandThreshold;
        if (trebleHigh && !prevTrebleHigh) tryFire(fired, Event.TREBLE_HIGH, nowNanos);
        prevTrebleHigh = trebleHigh;

        return fired;
    }

    private void tryFire(EnumSet<Event> target, Event event, long nowNanos) {
        Long prev = lastFiredAt.get(event);
        if (prev != null && nowNanos - prev < DEFAULT_COOLDOWN_NANOS && nowNanos >= prev) return;
        lastFiredAt.put(event, nowNanos);
        target.add(event);
    }

    public static Event parseBandEvent(String band) {
        if (band == null) return Event.BASS_HIGH;
        return switch (band.strip().toLowerCase(Locale.ROOT)) {
            case "mid", "mids" -> Event.MID_HIGH;
            case "treble", "high", "highs" -> Event.TREBLE_HIGH;
            case "vocal", "vocals" -> Event.VOCAL_PEAK;
            default -> Event.BASS_HIGH;
        };
    }

    public void reset() {
        lastFiredAt.clear();
        lastBeatIndex = -1L;
        lastBarIndex = -1L;
        lastSection = "";
        prevKick = prevSnare = prevVocalPeak = prevDrop = prevSilence = false;
        prevBassHigh = prevMidHigh = prevTrebleHigh = false;
        initialized = false;
    }
}
