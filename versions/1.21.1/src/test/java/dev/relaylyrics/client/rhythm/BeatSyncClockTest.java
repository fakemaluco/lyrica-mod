package dev.relaylyrics.client.rhythm;

import dev.relaylyrics.protocol.ProtocolCodec;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BeatSyncClockTest {
    @Test void projectsBetweenTicksAndResetsOnPauseSeekAndTrackChange() {
        var clock = new BeatSyncClock();
        long time = 10_000_000_000L;
        assertTrue(clock.update(800, 10_000, 5, true, time));
        assertEquals(813.5, clock.positionAt(time + 13_500_000), .01);
        assertEquals(849, clock.positionAt(time + 49_000_000), .01);
        assertFalse(clock.update(850, 10_000, 5, true, time + 50_000_000));
        assertTrue(clock.update(875, 10_000, 5, false, time + 75_000_000));
        assertEquals(875, clock.positionAt(time + 5_000_000_000L), .01);
        assertTrue(clock.update(875, 10_000, 5, true, time + 5_000_000_000L));
        assertTrue(clock.update(6_000, 10_000, 5, true, time + 5_050_000_000L));
        assertEquals(6_023, clock.positionAt(time + 5_073_000_000L), .01);
        assertTrue(clock.update(0, 20_000, 6, true, time + 5_100_000_000L));
    }

    @Test void readsCachedTimingAndRejectsInvalidGrid() throws Exception {
        var mapper = ProtocolCodec.mapper();
        var grid = new AnalyzedBeatGrid(1, 9_000, 120, .88, List.of(310L, 810L, 1_310L, 1_710L, 2_110L));
        var restored = mapper.readValue(mapper.writeValueAsBytes(grid), AnalyzedBeatGrid.class);
        assertEquals(grid, restored);
        assertEquals(-10_000_000, restored.sample(800).offsetNanos());
        assertEquals(150, restored.sample(1_490).bpm(), .01);
        assertFalse(restored.sample(2_600).ready());
        assertThrows(IllegalArgumentException.class,
                () -> new AnalyzedBeatGrid(0, 9_000, 120, .8, grid.beatsMillis()));
        assertThrows(IllegalArgumentException.class,
                () -> new AnalyzedBeatGrid(1, 9_000, 120, .8, List.of(0L, 600L, 601L, 2_000L)));
        assertFalse(RhythmFiles.matchingDuration(9_000, 7_000));
        assertTrue(RhythmFiles.matchingDuration(9_000, 9_025));
    }
}
