package dev.relaylyrics.client.rhythm;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OsuBeatmapTest {
    @Test void scoresTimingChangesAndIgnoresSliderVelocity() {
        var map = OsuBeatmap.parse("""
                osu file format v14
                [Metadata]
                Title:Example
                Artist:Artist
                [TimingPoints]
                27,468.75,4,2,0,100,1,0
                110,-100,4,2,0,100,0,0
                1027,600,4,2,0,100,1,0
                [HitObjects]
                10,10,100,1,0
                """);
        assertEquals("Example", map.title());
        assertEquals(2, map.points().size());
        assertEquals(0, map.sample(495.75).offsetNanos());
        assertEquals(-10_000_000L, map.sample(1017).offsetNanos());
        assertEquals(600_000_000L, map.sample(1027 + 590).sinceBeatNanos() + 10_000_000L);
        assertEquals(100, map.sample(1027).bpm());
    }
}
