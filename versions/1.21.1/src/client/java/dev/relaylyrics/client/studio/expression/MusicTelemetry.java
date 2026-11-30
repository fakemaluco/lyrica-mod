package dev.relaylyrics.client.studio.expression;

/**
 * Snapshot of real-time musical telemetry from MusicRhythm.
 * Availability flags are strictly false unless real rhythm/audio data is present.
 */
public record MusicTelemetry(
        boolean beatAvailable,
        double beat,
        double beatPhase,
        double bpm,
        boolean audioAvailable,
        double audioIntensity,
        double bass,
        double mid,
        double treble,
        long beatIndex,
        long barIndex,
        boolean downbeat,
        double nextBeatSec,
        double prevBeatSec,
        double onset,
        double vocalIntensity,
        long latencyOffsetMs,
        String section,
        double kick,
        double snare,
        double vocalPeak,
        double vocalHoldSec,
        boolean silence,
        boolean drop,
        boolean sectionChanged) {

    public static final MusicTelemetry UNAVAILABLE = new MusicTelemetry(
            false, 0.0, 0.0, 0.0, false, 0.0, 0.0, 0.0, 0.0,
            0L, 0L, false, 0.0, 0.0, 0.0, 0.0, 0L, "",
            0.0, 0.0, 0.0, 0.0, false, false, false);

    public MusicTelemetry(
            boolean beatAvailable,
            double beat,
            double beatPhase,
            double bpm,
            boolean audioAvailable,
            double audioIntensity,
            double bass,
            double mid,
            double treble,
            long beatIndex,
            long barIndex,
            boolean downbeat,
            double nextBeatSec,
            double prevBeatSec,
            double onset,
            double vocalIntensity,
            long latencyOffsetMs,
            String section) {
        this(beatAvailable, beat, beatPhase, bpm, audioAvailable, audioIntensity, bass, mid, treble,
                beatIndex, barIndex, downbeat, nextBeatSec, prevBeatSec, onset, vocalIntensity,
                latencyOffsetMs, section, 0.0, 0.0, 0.0, 0.0, false, false, false);
    }

    public MusicTelemetry(
            boolean beatAvailable,
            double beat,
            double beatPhase,
            double bpm,
            boolean audioAvailable,
            double audioIntensity,
            double bass,
            double mid,
            double treble) {
        this(beatAvailable, beat, beatPhase, bpm, audioAvailable, audioIntensity, bass, mid, treble,
                0L, 0L, false, 0.0, 0.0, 0.0, 0.0, 0L, "");
    }

    public MusicTelemetry {
        beat = Double.isFinite(beat) ? Math.clamp(beat, 0.0, 1.0) : 0.0;
        beatPhase = Double.isFinite(beatPhase) ? Math.clamp(beatPhase, 0.0, 1.0) : 0.0;
        bpm = Double.isFinite(bpm) && bpm > 0.0 ? bpm : 0.0;
        audioIntensity = Double.isFinite(audioIntensity) ? Math.clamp(audioIntensity, 0.0, 1.0) : 0.0;
        bass = Double.isFinite(bass) ? Math.clamp(bass, 0.0, 1.0) : 0.0;
        mid = Double.isFinite(mid) ? Math.clamp(mid, 0.0, 1.0) : 0.0;
        treble = Double.isFinite(treble) ? Math.clamp(treble, 0.0, 1.0) : 0.0;
        nextBeatSec = Double.isFinite(nextBeatSec) ? Math.max(0.0, nextBeatSec) : 0.0;
        prevBeatSec = Double.isFinite(prevBeatSec) ? Math.max(0.0, prevBeatSec) : 0.0;
        onset = Double.isFinite(onset) ? Math.clamp(onset, 0.0, 1.0) : 0.0;
        vocalIntensity = Double.isFinite(vocalIntensity) ? Math.clamp(vocalIntensity, 0.0, 1.0) : 0.0;
        section = section == null ? "" : section;
        kick = Double.isFinite(kick) ? Math.clamp(kick, 0.0, 1.0) : 0.0;
        snare = Double.isFinite(snare) ? Math.clamp(snare, 0.0, 1.0) : 0.0;
        vocalPeak = Double.isFinite(vocalPeak) ? Math.clamp(vocalPeak, 0.0, 1.0) : 0.0;
        vocalHoldSec = Double.isFinite(vocalHoldSec) ? Math.max(0.0, vocalHoldSec) : 0.0;
    }

    public boolean hasSection() {
        return !section.isEmpty();
    }

    public boolean hasBeat() {
        return beatAvailable;
    }

    public boolean hasBpm() {
        return beatAvailable && bpm > 0.0;
    }

    public boolean hasAudio() {
        return audioAvailable;
    }
}
