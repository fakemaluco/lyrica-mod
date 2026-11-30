package dev.relaylyrics.client.music;

import dev.relaylyrics.client.ClientPreferences.StereoColor;
import dev.relaylyrics.client.ClientPreferences.StereoPlot;
import dev.relaylyrics.protocol.music.MusicAudioLevels;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class IslandStereoMeterTest {
    private static final long NOW = 1_000_000_000L;
    private static final int INK = 0x65F1CE;

    @Test void tinyDotsCoverPixelsAboveAndBelowTheirCenter() {
        var raster = new IslandStereoMeter.Raster();
        var point = new MusicAudioLevels.Point(.22, .2 / 75);
        var stereo = new MusicAudioLevels.Stereo(List.of(point), .32, .2 / 75, 0);
        var sample = new MusicAudioLevels(0, 0, 0, 0, 0, NOW).withStereo(stereo);
        var tiny = new IslandStereoMeter.Options(StereoPlot.LISSAJOUS, StereoColor.STATIC, INK, 0, false);
        raster.update(tiny, sample, NOW);
        assertEquals(INK, pixel(raster, 112, 95) & 0xFFFFFF);
        assertEquals(INK, pixel(raster, 112, 96) & 0xFFFFFF);
        assertTrue((pixel(raster, 112, 96) >>> 24) < (pixel(raster, 112, 95) >>> 24));
    }

    @Test void normalizesQuietPointsWithoutMovingTheGuides() {
        var quiet = sample(.05);
        var raster = new IslandStereoMeter.Raster();
        raster.update(options(false), quiet, NOW);
        int rawSpread = spread(raster.pixels());
        assertTrue(rawSpread > 0);
        raster.update(options(true), quiet, NOW);
        assertTrue(spread(raster.pixels()) > rawSpread * 2);
        int inset = IslandStereoMeter.Raster.SIZE / 9;
        assertEquals(0xFF56616D, raster.pixels()[inset * IslandStereoMeter.Raster.SIZE + inset]);
    }

    @Test void cachesStableFramesAndClearsExpiredPoints() {
        var raster = new IslandStereoMeter.Raster();
        var sample = sample(.2);
        var options = options(true);
        assertTrue(raster.update(options, sample, NOW));
        assertFalse(raster.update(options, sample, NOW + 10_000_000L));
        assertTrue(raster.update(options, sample, NOW + 161_000_000L));
        assertEquals(0, spread(raster.pixels()));
        assertFalse(raster.update(options, sample, NOW + 162_000_000L));
    }

    @Test void aLoudTransientLowersGainImmediatelyThenRecoversGradually() {
        double loud = IslandStereoMeter.normalizedGain(12, sample(1).stereo(), 16_000_000L);
        assertEquals(.92, loud, .0001);
        double recovering = IslandStereoMeter.normalizedGain(loud, sample(.05).stereo(), 16_000_000L);
        assertTrue(recovering > loud && recovering < 3);
    }

    @Test void linearUsesDiamondBoundariesAndScaledUsesRoundBoundaries() {
        var raster = new IslandStereoMeter.Raster();
        raster.update(options(StereoPlot.LINEAR_BIPOLAR), MusicAudioLevels.SILENT, NOW);
        assertEquals(0xFF56616D, pixel(raster, 121, 46));
        assertEquals(0, pixel(raster, 149, 43));

        raster.update(options(StereoPlot.SCALED_BIPOLAR), MusicAudioLevels.SILENT, NOW);
        assertEquals(0xFF56616D, pixel(raster, 149, 43));
        assertNotEquals(0xFF56616D, pixel(raster, 121, 46));
    }

    @Test void bothUnipolarGridsAnchorAtTheBottom() {
        var raster = new IslandStereoMeter.Raster();
        for (var plot : List.of(StereoPlot.LINEAR_UNIPOLAR, StereoPlot.SCALED_UNIPOLAR)) {
            raster.update(options(plot), MusicAudioLevels.SILENT, NOW);
            assertEquals(0, pixel(raster, 96, 65));
            assertEquals(0xFF56616D, pixel(raster, 96, 95));
            assertNotEquals(0, pixel(raster, 96, 170));
            assertEquals(0, pixel(raster, 96, 173));
        }
    }

    @Test void peakContourAttacksSmoothlyThenHoldsAndReleases() {
        var raster = new IslandStereoMeter.Raster();
        var lissajous = options(false);
        var quiet = sample(.2);
        var loud = new MusicAudioLevels(0, 0, 0, 0, 0, NOW + 16_000_000L).withStereo(sample(.8).stereo());
        raster.update(lissajous, quiet, NOW);
        int first = peakRadius(raster);
        raster.update(lissajous, loud, NOW + 16_000_000L);
        int attack = peakRadius(raster);
        assertTrue(attack > first && attack < 50);
        raster.update(lissajous, MusicAudioLevels.SILENT, NOW + 200_000_000L);
        int held = peakRadius(raster);
        assertTrue(held > 55);
        raster.update(lissajous, MusicAudioLevels.SILENT, NOW + 390_000_000L);
        assertTrue(peakRadius(raster) < held);
        assertEquals(0xFF56616D, pixel(raster, 21, 21));
    }

    private static int peakRadius(IslandStereoMeter.Raster raster) {
        for (int row = 21; row < 96; row++) {
            if ((pixel(raster, 96, row) & 0xFFFFFF) == 0x95A4B4) return 96 - row;
        }
        return 0;
    }

    private static int pixel(IslandStereoMeter.Raster raster, int x, int y) {
        return raster.pixels()[y * IslandStereoMeter.Raster.SIZE + x];
    }

    private static IslandStereoMeter.Options options(StereoPlot plot) {
        return new IslandStereoMeter.Options(plot, StereoColor.STATIC, INK, 3, false);
    }

    private static IslandStereoMeter.Options options(boolean normalize) {
        return new IslandStereoMeter.Options(StereoPlot.LISSAJOUS, StereoColor.STATIC, INK, 3, normalize);
    }

    private static MusicAudioLevels sample(double level) {
        var points = List.of(new MusicAudioLevels.Point(level, -level), new MusicAudioLevels.Point(-level, level));
        return new MusicAudioLevels(0, 0, 0, 0, 0, NOW).withStereo(new MusicAudioLevels.Stereo(points, level, level, -1));
    }

    private static int spread(int[] pixels) {
        int first = IslandStereoMeter.Raster.SIZE;
        int last = 0;
        for (int i = 0; i < pixels.length; i++) {
            if ((pixels[i] & 0xFFFFFF) != INK) continue;
            int column = i % IslandStereoMeter.Raster.SIZE;
            first = Math.min(first, column);
            last = Math.max(last, column);
        }
        return Math.max(0, last - first);
    }
}
