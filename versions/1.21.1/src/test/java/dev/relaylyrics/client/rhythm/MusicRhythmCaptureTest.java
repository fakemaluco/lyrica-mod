package dev.relaylyrics.client.rhythm;

import dev.relaylyrics.client.ClientPreferences.RhythmSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MusicRhythmCaptureTest {
    @Test void configuredAudioRemainsAvailableWithoutCinematicOrLyricsDependencies() {
        assertEquals(RhythmSource.ISOLATED, MusicRhythm.captureSource(true, RhythmSource.ISOLATED, true, true, true));
        assertEquals(RhythmSource.SYSTEM, MusicRhythm.captureSource(true, RhythmSource.SYSTEM, true, true, true));
        assertEquals(RhythmSource.MAPS, MusicRhythm.captureSource(true, RhythmSource.MAPS, true, true, true));
    }
    @Test void pauseMissingProviderMismatchAndCaptureOptOutStopLiveAudio() {
        assertEquals(RhythmSource.MAPS, MusicRhythm.captureSource(false, RhythmSource.ISOLATED, true, true, true));
        assertEquals(RhythmSource.MAPS, MusicRhythm.captureSource(true, RhythmSource.ISOLATED, false, true, true));
        assertEquals(RhythmSource.MAPS, MusicRhythm.captureSource(true, RhythmSource.ISOLATED, true, false, true));
        assertEquals(RhythmSource.MAPS, MusicRhythm.captureSource(true, RhythmSource.ISOLATED, true, true, false));
    }
}
