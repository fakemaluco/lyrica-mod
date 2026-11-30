package dev.relaylyrics.client.rhythm;

import dev.relaylyrics.client.music.RhythmBeatDetector.Beat;

/** A grid addressed in the playback timeline, in milliseconds from the start of the recording. */
public interface BeatGrid {
    Beat sample(double positionMillis);
    Meter meter(double positionMillis, int beatsPerBar);

    record Meter(long beat, long bar) { }
}
