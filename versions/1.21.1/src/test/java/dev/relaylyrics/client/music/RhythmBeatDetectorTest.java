package dev.relaylyrics.client.music;

import dev.relaylyrics.protocol.music.MusicAudioLevels;
import dev.relaylyrics.protocol.music.MusicCapabilities;
import dev.relaylyrics.protocol.music.PlaybackSnapshot;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RhythmBeatDetectorTest {
    private static final long MS = 1_000_000L;
    private static final long START = 5_000 * MS;
    private static final Instant NOW = Instant.parse("2026-10-01T00:00:00Z");

    @Test void measuresPeriodicOnsetsWithoutTempoMetadata() {
        var detector = new RhythmBeatDetector();
        detector.update(track("One", 500, true, 0, 0, 0, NOW), START, NOW);
        for (int elapsed = 0; elapsed <= 1_200; elapsed += 50) {
            boolean drum = elapsed == 100 || elapsed == 650 || elapsed == 1_200;
            detector.acceptAudio(meter(elapsed, drum ? 0.8 : 0.04));
            if (elapsed < 1_200) assertFalse(detector.sample(at(elapsed)).ready());
        }

        var early = detector.sample(at(1_725));
        assertTrue(early.ready());
        assertEquals(60_000.0 / 550, early.bpm(), 0.01);
        assertEquals(-25 * MS, early.offsetNanos());
        assertEquals(525 * MS, early.sinceBeatNanos());
        assertEquals(at(1_750), at(1_725) - early.offsetNanos());
        assertEquals(30 * MS, detector.sample(at(1_780)).offsetNanos());
    }

    @Test void projectsObservedMetadataPhaseAcrossTransportDelay() {
        var detector = new RhythmBeatDetector();
        detector.update(track("One", 500, true, 120, 0.20, 0.3, NOW.minusMillis(150)), START, NOW);

        var beat = detector.sample(at(225));
        assertTrue(beat.ready());
        assertEquals(120.0, beat.bpm());
        assertEquals(-25 * MS, beat.offsetNanos());
        assertEquals(475 * MS, beat.sinceBeatNanos());
        assertEquals(0, detector.sample(at(250)).offsetNanos());
    }


    @Test void followsTheBeatThroughLoudOffbeatUpperBandAccents() {
        var detector = new RhythmBeatDetector();
        detector.update(track("One", 500, true, 0, 0, 0, NOW), START, NOW);
        for (int elapsed = 0; elapsed <= 2_150; elapsed += 50) {
            int subdivision = elapsed % 500;
            boolean kick = subdivision == 100;
            boolean accent = subdivision == 400;
            detector.acceptAudio(new MusicAudioLevels(kick ? 0.76 : 0.34, kick ? 0.56 : 0.32,
                    accent ? 0.7 : 0.25, accent ? 0.88 : 0.18, accent ? 0.92 : 0.11, at(elapsed)));
        }
        var beat = detector.sample(at(2_150));
        assertTrue(beat.ready());
        assertEquals(120.0, beat.bpm());
        assertEquals(50 * MS, beat.offsetNanos());
    }

    @Test void accommodatesFastTempoQuantizedByTheMeter() {
        var detector = new RhythmBeatDetector();
        detector.update(track("One", 500, true, 0, 0, 0, NOW), START, NOW);
        for (int elapsed = 0; elapsed <= 650; elapsed += 50) {
            boolean kick = elapsed == 100 || elapsed == 350 || elapsed == 650;
            detector.acceptAudio(meter(elapsed, kick ? 0.75 : 0.05));
        }
        var beat = detector.sample(at(650));
        assertTrue(beat.ready());
        assertEquals(60_000.0 / 275, beat.bpm(), 1.0);
        assertEquals(0, beat.offsetNanos() / (double) MS, 12);
    }

    @Test void followsCaptureTimestampsAcrossDelayAndDropsConfidenceWhenCaptureStops() {
        var detector = new RhythmBeatDetector();
        detector.update(track("One", 0, true, 0, 0, 0, NOW), START, false);
        for (int captured = 0; captured <= 2_150; captured += 50) {
            detector.acceptAudio(meter(captured, captured % 500 == 100 ? .8 : .03));
        }
        long delayedReceipt = at(2_150 + 125);
        assertEquals(175 * MS, detector.sample(delayedReceipt).offsetNanos());
        assertTrue(detector.confidence(delayedReceipt) >= .55);
        assertTrue(detector.confidence(delayedReceipt + 2_000 * MS) < .45);
        assertFalse(detector.sample(delayedReceipt + 3_000 * MS).ready());
    }

    @Test void playbackTempoAloneCannotLockIsolatedMode() {
        var detector = new RhythmBeatDetector();
        detector.update(track("One", 500, true, 120, .4, .8, Instant.now()), START, false);
        assertFalse(detector.sample(START).ready());
        assertEquals(0.0, detector.confidence(START));
    }

    @Test void positiveCalibrationKeepsRecentlyMeasuredBeatVisible() {
        var detector = new RhythmBeatDetector();
        detector.update(track("One", 0, true, 0, 0, 0, NOW), START, false);
        for (int captured = 0; captured <= 1_100; captured += 50) {
            detector.acceptAudio(meter(captured, captured % 500 == 100 ? .8 : .03));
        }
        var shifted = detector.sample(at(1_125), 100 * MS);
        assertTrue(shifted.ready());
        assertEquals(-75 * MS, shifted.offsetNanos());
    }

    @Test void retainsACoherentBeatWhenSyncopatedKicksEnter() {
        var detector = new RhythmBeatDetector();
        detector.update(track("One", 500, true, 0, 0, 0, NOW), START, NOW);
        for (int elapsed = 0; elapsed <= 5_150; elapsed += 50) {
            int subdivision = elapsed % 500;
            boolean kick = subdivision == 100;
            boolean ghostKick = elapsed >= 1_300 && subdivision == 400;
            detector.acceptAudio(meter(elapsed, kick ? 0.8 : ghostKick ? 0.6 : 0.15));
        }
        var beat = detector.sample(at(5_150));
        assertTrue(beat.ready());
        assertEquals(120.0, beat.bpm(), .5);
        assertEquals(50, beat.offsetNanos() / (double) MS, 12);
    }

    @Test void weakPeriodicEnergyCanLockEvenWithoutSharpAttacks() {
        var detector = new RhythmBeatDetector();
        detector.update(track("One", 0, true, 0, 0, 0, NOW), START, false);
        for (int time = 0; time < 12000; time += 49) {
            double wave = .5 + .5 * Math.sin(time * Math.PI * 2 / 588.0);
            detector.acceptAudio(new MusicAudioLevels(.52, .4 + .05 * wave, .36 + .06 * wave,
                    .32 + .07 * wave, .3 + .05 * wave, at(time)));
        }
        var beat = detector.sample(at(12000));
        assertTrue(beat.ready());
        assertEquals(60_000.0 / 588, beat.bpm(), 3);
        assertTrue(detector.confidence(at(12000)) >= .55);
    }

    @Test void doesNotKeepAStableGridThroughSilence() {
        var detector = new RhythmBeatDetector();
        detector.update(track("One", 0, true, 0, 0, 0, NOW), START, false);
        for (int time = 0; time <= 12000; time += 50) {
            detector.acceptAudio(time < 8000 ? meter(time, time % 500 == 100 ? .8 : .03)
                    : new MusicAudioLevels(0, 0, 0, 0, 0, at(time)));
        }
        assertFalse(detector.sample(at(12000)).ready());
    }

    @Test void rejectsSilenceClampedPhaseAndStaleMetadata() {
        var detector = new RhythmBeatDetector();
        detector.update(track("One", 500, true, 120, 0, 0, NOW), START, NOW);
        assertFalse(detector.sample(START).ready());
        detector.update(track("One", 550, true, 120, 1, 0.4, NOW), at(50), NOW.plusMillis(50));
        assertFalse(detector.sample(at(50)).ready());
        detector.update(track("One", 600, true, 120, 0.25, 0.4, NOW.minusSeconds(3)),
                at(100), NOW.plusMillis(100));
        for (int elapsed = 100; elapsed <= 3_000; elapsed += 50) detector.acceptAudio(meter(elapsed, 0.3));
        assertFalse(detector.sample(at(3_000)).ready());
    }

    @Test void expiresPredictionsAfterRepeatedSnapshotOrMissingAudio() {
        var detector = new RhythmBeatDetector();
        var playback = track("One", 500, true, 120, 0.25, 0.4, NOW);
        assertTrue(detector.update(playback, START, NOW));
        assertFalse(detector.update(playback, at(2_500), NOW.plusMillis(2_500)));
        assertFalse(detector.sample(at(2_500)).ready());

        for (int elapsed = 2_500; elapsed <= 3_600; elapsed += 50) {
            boolean drum = elapsed == 2_600 || elapsed == 3_100 || elapsed == 3_600;
            detector.acceptAudio(meter(elapsed, drum ? 0.8 : 0.02));
        }
        assertTrue(detector.sample(at(4_000)).ready());
        detector.acceptAudio(meter(3_100, 0.8));
        assertFalse(detector.sample(at(6_050)).ready());
        detector.acceptAudio(meter(6_100, 0.8));
        assertFalse(detector.sample(at(6_100)).ready());
    }

    @Test void discardsOldPhaseOnSeekPauseAndTrackChange() {
        var detector = new RhythmBeatDetector();
        detector.update(track("One", 500, true, 120, 0.25, 0.4, NOW), START, NOW);
        assertTrue(detector.sample(START).ready());
        assertTrue(detector.update(track("One", 8_000, true, 120, 0.25, 0.4, NOW.plusMillis(500)),
                at(500), NOW.plusMillis(500)));
        assertFalse(detector.sample(at(500)).ready());

        assertFalse(detector.update(track("One", 8_500, true, 120, 0.25, 0.4, NOW.plusSeconds(1)),
                at(1_000), NOW.plusSeconds(1)));
        assertTrue(detector.sample(at(1_000)).ready());
        detector.update(track("One", 8_500, false, 120, 0.25, 0.4, NOW.plusMillis(1_100)),
                at(1_100), NOW.plusMillis(1_100));
        assertFalse(detector.sample(at(1_100)).ready());

        detector.update(track("One", 8_500, true, 120, 0.25, 0.4, NOW.plusMillis(1_200)),
                at(1_200), NOW.plusMillis(1_200));
        assertTrue(detector.update(track("Two", 0, true, 0, 0, 0, NOW.plusMillis(1_300)),
                at(1_300), NOW.plusMillis(1_300)));
        detector.acceptAudio(meter(1_250, 0.8));
        assertFalse(detector.sample(at(1_300)).ready());
    }

    private static PlaybackSnapshot track(String title, long position, boolean playing, double bpm,
                                          double phase, double intensity, Instant observedAt) {
        return new PlaybackSnapshot(title, "Artist", "Album", null, null, null, position, 60_000,
                playing, 0.6, false, "off", false, intensity, phase, bpm, 0, new double[0],
                observedAt, MusicCapabilities.unavailable());
    }

    private static MusicAudioLevels meter(long millis, double bass) {
        return new MusicAudioLevels(bass, 0.06, 0.06, 0.04, 0.04, at(millis));
    }

    private static long at(long millis) {
        return START + millis * MS;
    }
}
