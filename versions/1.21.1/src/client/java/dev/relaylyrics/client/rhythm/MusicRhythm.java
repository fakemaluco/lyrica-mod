package dev.relaylyrics.client.rhythm;

import dev.relaylyrics.client.ClientPreferences;
import dev.relaylyrics.client.ClientPreferences.RhythmSource;
import dev.relaylyrics.client.music.MusicService;
import dev.relaylyrics.client.music.RhythmBeatDetector;
import dev.relaylyrics.client.ui.LyricsOverlay;
import dev.relaylyrics.protocol.music.MusicAudioLevels;

import java.util.Locale;

/** The render and attack paths sample the same musical timeline using their own input times. */
public final class MusicRhythm {
    private static final double NANOS_PER_MINUTE = 60_000_000_000.0;
    private static final RhythmBeatDetector DETECTOR = new RhythmBeatDetector();
    private static final BeatSyncClock CLOCK = new BeatSyncClock();
    private static final RhythmBeatDetector.Beat INACTIVE = new RhythmBeatDetector.Beat(0, false, 0, 0);
    private static final long MILLIS = 1_000_000L;
    private static volatile RhythmSource liveSource = RhythmSource.MAPS;
    private static Object world;
    private static BeatGrid beatmap;
    private static ClientPreferences settings;
    private static String recording = "";
    private static boolean playing;
    private static boolean hasTrack;
    private static boolean providerAvailable;
    private static boolean matchingMedia;
    private static String captureStage;
    private static long captureAge = -1;
    private static long generation;
    private static long liveBeatTime = Long.MIN_VALUE;
    private static long liveBeatIndex;
    private static final long[] CALIBRATION = new long[8];
    private static int taps = -1;
    private static long lastTap;
    private static volatile MusicAudioLevels lastAudio = MusicAudioLevels.SILENT;
    private static volatile double prevAudioEnergy;
    private static volatile double prevBassLevel;
    private static volatile double prevSnareLevel;
    private static volatile double prevVocalLevel;
    private static volatile double vocalHoldSeconds;
    private static volatile long lastTelemetryNanos;
    private static dev.relaylyrics.client.studio.expression.MusicTelemetry lastTelemetry;

    private MusicRhythm() { }

    public static void tick(Object currentWorld, MusicService music, LyricsOverlay overlay,
                            ClientPreferences preferences, long now) {
        settings = preferences;
        boolean enabled = music != null && currentWorld != null;
        var track = enabled ? music.snapshot() : null;
        String key = OsuBeatmaps.key(track);
        var file = RhythmFiles.update(track);
        BeatGrid grid = file;
        hasTrack = track != null && (track.playing() || !key.isEmpty());
        boolean active = track != null && track.playing();
        RhythmSource requested = preferences.getRhythmSource();
        providerAvailable = enabled && switch (requested) {
            case MAPS -> true;
            case ISOLATED -> music.isolatedRhythmSupported();
            case SYSTEM -> music.systemRhythmSupported();
        };
        matchingMedia = enabled && (requested != RhythmSource.ISOLATED || music.hasMatchingRhythmPlayback(track));
        captureStage = enabled && requested == RhythmSource.ISOLATED ? music.rhythmCaptureStage() : null;
        RhythmSource source = captureSource(active, requested, providerAvailable, matchingMedia,
                preferences.isRhythmCaptureAllowed());
        boolean jumped = CLOCK.update(enabled ? music.positionMillis() : 0, track == null ? 0 : track.durationMillis(),
                overlay.playbackRevision(), active, now);
        Object activeWorld = enabled ? currentWorld : null;
        boolean resetLive = world != activeWorld || grid != beatmap || !key.equals(recording)
                || source != liveSource || (jumped && grid != null);
        if (resetLive) {
            liveSource = RhythmSource.MAPS;
            DETECTOR.reset();
            cancelCalibration();
            resetBeatSequence();
        }
        world = activeWorld;
        playing = active;
        recording = key;
        beatmap = grid;
        if (source != RhythmSource.MAPS && DETECTOR.update(
                track, now, false)) {
            resetBeatSequence();
        }
        liveSource = source;
        overlay.setRhythmAudioRequested(source == RhythmSource.SYSTEM);
        if (music != null) music.setIsolatedRhythmAudio(source == RhythmSource.ISOLATED);
        captureAge = source == RhythmSource.MAPS || music == null ? -1 : music.rhythmCaptureAge();
    }

    public static void acceptAudio(MusicAudioLevels levels) {
        if (liveSource == RhythmSource.SYSTEM) acceptLive(levels);
    }

    /** Capture is a music service, independent of JiAFK's settings, camera and lyric visibility. */
    static RhythmSource captureSource(boolean playing, RhythmSource requested, boolean available,
                                      boolean matching, boolean allowed) {
        return playing && available && matching && allowed ? requested : RhythmSource.MAPS;
    }

    public static void acceptIsolatedAudio(MusicAudioLevels levels) {
        if (liveSource == RhythmSource.ISOLATED) acceptLive(levels);
    }

    private static void acceptLive(MusicAudioLevels levels) {
        if (levels != null) lastAudio = levels;
        DETECTOR.acceptAudio(levels);
    }

    /** Real-time client-side musical telemetry for Lyrica Studio; never invents missing data. */
    public static dev.relaylyrics.client.studio.expression.MusicTelemetry studioTelemetry(long nowNanos) {
        if (lastTelemetry != null && lastTelemetryNanos == nowNanos) return lastTelemetry;
        var beat = sample(nowNanos);
        boolean beatReady = beat.ready() && confidence(nowNanos) >= 0.45 && beat.bpm() > 0.0;
        double bpmVal = beatReady ? beat.bpm() : 0.0;
        double beatPhase = 0.0;
        double beatImpulse = 0.0;
        double prevBeatSec = 0.0;
        double nextBeatSec = 0.0;
        long beatIndex = 0L;
        long barIndex = 0L;
        boolean downbeat = false;
        if (beatReady) {
            double periodNanos = NANOS_PER_MINUTE / beat.bpm();
            beatPhase = periodNanos > 1.0 ? Math.clamp(beat.sinceBeatNanos() / periodNanos, 0.0, 1.0) : 0.0;
            beatImpulse = Math.max(0.0, 1.0 - beatPhase * 2.5);
            prevBeatSec = Math.max(0.0, beat.sinceBeatNanos() / 1_000_000_000.0);
            nextBeatSec = Math.max(0.0, (periodNanos - beat.sinceBeatNanos()) / 1_000_000_000.0);
            Pulse p = pulse(nowNanos, 4);
            if (p != null) {
                beatIndex = p.beat();
                barIndex = p.bar();
                downbeat = (p.beat() % 4L) == 0L && beatPhase < 0.25;
            }
        }
        MusicAudioLevels audio = lastAudio;
        boolean audioReady = playing && audio != null && audio.fresh(nowNanos);
        double bass = audioReady ? audio.bass() : 0.0;
        double mid = audioReady ? audio.mid() : 0.0;
        double treble = audioReady ? audio.treble() : 0.0;
        double intensity = audioReady ? Math.clamp((bass * 0.45 + audio.lowMid() * 0.25 + mid * 0.2 + treble * 0.1), 0.0, 1.0) : 0.0;
        double vocal = audioReady ? Math.clamp(mid * 0.55 + audio.highMid() * 0.45, 0.0, 1.0) : 0.0;
        double onset = 0.0;
        double kick = 0.0;
        double snare = 0.0;
        double vocalPeak = 0.0;
        boolean silence = false;
        boolean drop = false;
        long prevNanos = lastTelemetryNanos;
        lastTelemetryNanos = nowNanos;
        double dtSec = prevNanos > 0L && nowNanos > prevNanos
                ? Math.clamp((nowNanos - prevNanos) / 1_000_000_000.0, 0.0, 0.25)
                : 0.016;
        if (audioReady) {
            onset = Math.clamp((intensity - prevAudioEnergy) * 3.0, 0.0, 1.0);
            kick = Math.clamp((bass - prevBassLevel) * 4.5, 0.0, 1.0);
            double snareBand = mid * 0.55 + treble * 0.45;
            snare = Math.clamp((snareBand - prevSnareLevel) * 4.2, 0.0, 1.0);
            vocalPeak = Math.clamp((vocal - prevVocalLevel) * 4.0 + (vocal > 0.72 ? 0.3 : 0.0), 0.0, 1.0);
            if (vocal > 0.35) {
                vocalHoldSeconds = Math.min(30.0, vocalHoldSeconds + dtSec);
            } else {
                vocalHoldSeconds = 0.0;
            }
            silence = intensity < 0.04;
            drop = prevAudioEnergy < 0.22 && intensity > 0.58 && bass > 0.55;
            prevAudioEnergy = prevAudioEnergy * 0.75 + intensity * 0.25;
            prevBassLevel = prevBassLevel * 0.7 + bass * 0.3;
            prevSnareLevel = prevSnareLevel * 0.7 + snareBand * 0.3;
            prevVocalLevel = prevVocalLevel * 0.75 + vocal * 0.25;
        } else {
            prevAudioEnergy = 0.0;
            prevBassLevel = 0.0;
            prevSnareLevel = 0.0;
            prevVocalLevel = 0.0;
            vocalHoldSeconds = 0.0;
        }
        long latencyMs = settings != null ? settings.getRhythmOffset() : 0L;
        lastTelemetry = new dev.relaylyrics.client.studio.expression.MusicTelemetry(
                beatReady, beatImpulse, beatPhase, bpmVal,
                audioReady, intensity, bass, mid, treble,
                beatIndex, barIndex, downbeat, nextBeatSec, prevBeatSec,
                onset, vocal, latencyMs, "",
                kick, snare, vocalPeak, audioReady ? vocalHoldSeconds : 0.0, silence, drop, false);
        return lastTelemetry;
    }


    private static RhythmBeatDetector.Beat sample(long now) {
        if (world == null || !playing || settings == null) return INACTIVE;
        long offset = settings.getRhythmOffset() * MILLIS;
        return beatmap == null ? DETECTOR.sample(now, offset) : beatmap.sample(CLOCK.positionAt(now) - settings.getRhythmOffset());
    }

    private static double confidence(long now) {
        if (beatmap instanceof AnalyzedBeatGrid file) return file.confidence();
        return beatmap != null ? 1 : DETECTOR.confidence(now);
    }

    public static Pulse pulse(long now, int beatsPerBar) {
        var beat = sample(now);
        if (!beat.ready() || confidence(now) < .45) return null;
        long period = Math.round(NANOS_PER_MINUTE / beat.bpm());
        double position = CLOCK.positionAt(now);
        BeatGrid.Meter meter;
        if (beatmap != null) {
            meter = beatmap.meter(position - settings.getRhythmOffset(), beatsPerBar);
            if (meter == null) return null;
        } else {
            long down = now - beat.sinceBeatNanos();
            if (liveBeatTime == Long.MIN_VALUE) liveBeatTime = down;
            long steps = Math.round((down - liveBeatTime) / (double) period);
            if (steps > 0) {
                liveBeatTime = down;
                liveBeatIndex += steps;
            }
            meter = new BeatGrid.Meter(liveBeatIndex, liveBeatIndex / (beatsPerBar == 0 ? 4 : beatsPerBar));
        }
        return new Pulse(generation, meter.beat(), meter.bar(), beat.sinceBeatNanos(), period);
    }

    public record Pulse(long generation, long beat, long bar, long sinceBeat, long period) { }

    public static String status(long now) {
        if (settings == null) return "@lyrica.rhythm.disabled";
        if (!hasTrack) return "@lyrica.osu.no_track";
        if (!playing) return "@lyrica.rhythm.paused";
        var beat = sample(now);
        if (beat.ready() && confidence(now) >= .45) {
            double period = 60_000 / beat.bpm(), phase = beat.sinceBeatNanos() / 1_000_000.0 / period;
            String source = beatmap instanceof AnalyzedBeatGrid ? "FILE" : beatmap != null ? "OSU" : liveSource.name();
            String age = captureAge >= 0 ? Math.round(captureAge / 1_000_000.0) + " ms" : "—";
            return String.format(Locale.ROOT, "%s · %.1f BPM · φ %.2f · → %.0f ms · %.0f%% · %+d ms · Δ %s",
                    source, beat.bpm(), phase, period * (1 - phase), confidence(now) * 100, settings.getRhythmOffset(), age);
        }
        if (RhythmFiles.loading()) return "@lyrica.rhythm.file_analyzing";
        if (settings.getRhythmSource() == RhythmSource.MAPS) {
            return OsuBeatmaps.loading() ? "@lyrica.rhythm.osu_searching" : "@lyrica.rhythm.no_grid";
        }
        if (!settings.isRhythmCaptureAllowed()) return "@lyrica.rhythm.consent_needed";
        if (!providerAvailable) {
            if (captureStage != null) return "@lyrica.rhythm.mac." + captureStage;
            return settings.getRhythmSource() == RhythmSource.ISOLATED
                    ? "@lyrica.rhythm.capture_unavailable" : "@lyrica.rhythm.system_unavailable";
        }
        if (!matchingMedia) return "@lyrica.rhythm.capture_no_match";
        if (captureStage != null && liveSource == RhythmSource.ISOLATED) {
            return "@lyrica.rhythm.mac." + captureStage;
        }
        return "@lyrica.rhythm.listening";
    }

    public static void resetTiming() {
        DETECTOR.reset();
        cancelCalibration();
        resetBeatSequence();
    }

    public static String startCalibration(long now) {
        var beat = calibrationBeat(now);
        if (!beat.ready()) return "lyrica.rhythm.calibrate_unavailable";
        taps = 0;
        lastTap = Long.MIN_VALUE;
        return "lyrica.rhythm.calibrate_prompt";
    }

    public static boolean calibrating() { return taps >= 0; }

    public static int calibrationTaps() { return taps; }

    public static void cancelCalibration() { taps = -1; }

    public static String tapCalibration(long now) {
        if (!calibrating()) return "";
        var beat = calibrationBeat(now);
        if (!beat.ready()) {
            cancelCalibration();
            return "lyrica.rhythm.calibrate_unavailable";
        }
        if (lastTap != Long.MIN_VALUE && now - lastTap < NANOS_PER_MINUTE / beat.bpm() * .65) return "";
        lastTap = now;
        CALIBRATION[taps++] = beat.offsetNanos();
        if (taps < CALIBRATION.length) return "";
        java.util.Arrays.sort(CALIBRATION);
        // Require the middle half of the taps to agree within 70 ms before applying the median.
        cancelCalibration();
        if (CALIBRATION[5] - CALIBRATION[2] > 70 * MILLIS) return "lyrica.rhythm.calibrate_unstable";
        settings.setRhythmOffset((int) Math.round((CALIBRATION[3] + CALIBRATION[4]) / (2.0 * MILLIS)));
        settings.save();
        return "lyrica.rhythm.calibrate_saved";
    }

    private static RhythmBeatDetector.Beat calibrationBeat(long now) {
        return playing && beatmap != null && confidence(now) >= .55 ? beatmap.sample(CLOCK.positionAt(now)) : INACTIVE;
    }

    public static void close() {
        liveSource = RhythmSource.MAPS;
        RhythmFiles.close();
        OsuBeatmaps.stop();
        cancelCalibration();
        resetBeatSequence();
    }

    private static void resetBeatSequence() {
        generation++;
        liveBeatTime = Long.MIN_VALUE;
        liveBeatIndex = 0;
    }
}
