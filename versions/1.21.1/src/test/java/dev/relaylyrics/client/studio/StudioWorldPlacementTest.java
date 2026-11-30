package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsLayout.ReadingFit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StudioWorldPlacementTest {
    @Test void groupingUsesRoomDistanceAndTiming() {
        var g = StudioWorldPlacement.Grouping.ADAPTIVE;
        assertEquals(ReadingFit.WORD, g.fit(3, null, ReadingFit.FULL, 8, 2000));
        assertEquals(ReadingFit.SHORT, g.fit(12, null, ReadingFit.SHORT, 4, 1000));
        assertEquals(ReadingFit.FULL, g.fit(12, null, ReadingFit.FULL, 4, 1000));
        assertEquals(ReadingFit.SHORT, g.fit(12, null, ReadingFit.FULL, 12, 10000));
        assertEquals(ReadingFit.FULL, StudioWorldPlacement.Grouping.FULL.fit(2, null, ReadingFit.WORD, 10, 5000));
    }
    @Test void flightDebouncesTakeoffAndLanding() {
        var f = new StudioWorldPlacement.FlightLatch();
        assertFalse(f.update(false, 0));
        assertFalse(f.update(true, 100_000_000));
        assertFalse(f.update(false, 150_000_000));
        assertFalse(f.update(true, 200_000_000));
        assertTrue(f.update(true, 400_000_000));
        assertTrue(f.update(false, 500_000_000));
        assertFalse(f.update(false, 900_000_000));
        f.reset();
        assertFalse(f.update(false, 0));
    }
    @Test void groundGeometryAndRelief() {
        var standing = StudioWorldPlacement.geometry(0, 2, .2, .1, .08);
        var flat = StudioWorldPlacement.geometry(90, 2, .2, .1, .08);
        assertEquals(1.1, standing.verticalHalf(), .0001);
        assertEquals(.1, flat.verticalHalf(), .0001);
        assertEquals(1.1, flat.footprintHalf(), .0001);
        assertEquals(90, StudioWorldPlacement.groundTilt(StudioWorldPlacement.Ground.FLAT, null));
        assertEquals(45, StudioWorldPlacement.groundTilt(StudioWorldPlacement.Ground.STANDING, 45.0));
        assertTrue(StudioWorldPlacement.validRelief(63, 64, 0));
        assertTrue(StudioWorldPlacement.validRelief(63, 63.5, 90));
        assertFalse(StudioWorldPlacement.validRelief(63, 64, 90));
        assertFalse(StudioWorldPlacement.validRelief(63, Double.NaN, 0));
    }
    @Test void modesAndFov() {
        assertTrue(StudioWorldPlacement.Ground.parse("ground_flat_sky").flat());
        assertTrue(StudioWorldPlacement.Ground.parse("ground_sky").switchesToSky());
        assertFalse(StudioWorldPlacement.Ground.parse("ground").switchesToSky());
        assertEquals(1, StudioWorldPlacement.fovScale(70), .0001);
        assertTrue(StudioWorldPlacement.fovScale(100) > 1);
    }
}
