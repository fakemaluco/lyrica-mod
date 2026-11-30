package dev.relaylyrics.client.music;

import dev.relaylyrics.client.ClientPreferences.ScopeMode;
import dev.relaylyrics.client.ClientPreferences.ScopeCycle;
import dev.relaylyrics.protocol.music.MusicAudioLevels.Waveform;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IslandOscilloscopeTest {
    @Test void pitchDetectsTheFirstPeriodAndSilenceHasNoPitch() {
        float[] samples = new float[1800];
        for (int period : new int[]{20, 80, 160}) {
            for (int i = 0; i < samples.length; i++) samples[i] = (float) Math.sin(i * Math.TAU / period);
            assertEquals(period, IslandOscilloscope.estimatePeriod(samples, 8000));
        }
        assertEquals(0, IslandOscilloscope.estimatePeriod(new float[1800], 8000));
    }

    @Test void rendersPitchAndFreeAtBothCycleSettings() {
        long now = 1_000_000_000L;
        var data = ByteBuffer.allocate(1800 * Waveform.BIN_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 1800; i++) {
            short mid = (short) (10000 * Math.sin(i * Math.TAU / 69.5));
            data.putLong(0).putShort(mid).putShort(mid).putInt(0).put((byte) 0).put((byte) 0).put((byte) 0);
        }
        var history = new IslandWaveform();
        history.accept(new Waveform(8000, data.array()), now);
        var scope = new IslandOscilloscope();
        var outputs = new java.util.HashSet<Integer>();
        for (var mode : ScopeMode.values()) for (var cycle : ScopeCycle.values()) {
            assertTrue(scope.update(history, mode, cycle, now));
            assertTrue(outputs.add(Arrays.hashCode(scope.pixels())));
            assertFalse(scope.update(history, mode, cycle, now));
        }
    }

    @Test void drawsOnlyTheCenterGuideOnLargeWavesAndFillsWithALowerAlpha() {
        long now = 1_000_000_000L;
        var scope = new IslandOscilloscope();
        var source = new IslandWaveform();
        scope.update(source, ScopeMode.PITCH, ScopeCycle.MULTI, now);
        assertTrue(Arrays.stream(scope.pixels()).allMatch(pixel -> pixel == 0));

        source.accept(signal(1700), now);
        scope.update(source, ScopeMode.PITCH, ScopeCycle.MULTI, now, 96, 56);
        assertTrue(inkInRow(scope, IslandOscilloscope.HEIGHT / 2) < IslandOscilloscope.WIDTH / 2);

        source.accept(signal(22000), now + 30_000_000L);
        scope.update(source, ScopeMode.PITCH, ScopeCycle.MULTI, now + 30_000_000L, 96, 56);
        assertTrue(inkInRow(scope, IslandOscilloscope.HEIGHT / 2) > IslandOscilloscope.WIDTH * .9);
        assertTrue(inkInRow(scope, IslandOscilloscope.HEIGHT / 4) < IslandOscilloscope.WIDTH / 2);
        assertTrue(inkInRow(scope, IslandOscilloscope.HEIGHT * 3 / 4) < IslandOscilloscope.WIDTH / 2);
        assertTrue(Arrays.stream(scope.pixels()).anyMatch(pixel -> (pixel & 0xFFFFFF) == 0xA84560 && (pixel >>> 24) < 63));
        assertTrue(Arrays.stream(scope.pixels()).anyMatch(pixel -> pixel == 0xFFE72B57));
    }

    @Test void freeModeKeepsDetailAboveThePitchDetectorBand() {
        long now = 1_000_000_000L;
        var scope = new IslandOscilloscope();
        var source = new IslandWaveform();
        source.accept(signal(6500, 5), now);
        scope.update(source, ScopeMode.FREE, ScopeCycle.SINGLE, now);
        assertTrue(inkInRow(scope, IslandOscilloscope.HEIGHT / 2 - 20) > 0);
        assertTrue(inkInRow(scope, IslandOscilloscope.HEIGHT / 2 + 20) > 0);
    }

    private static int inkInRow(IslandOscilloscope scope, int row) {
        int start = row * IslandOscilloscope.WIDTH;
        return (int) Arrays.stream(scope.pixels(), start, start + IslandOscilloscope.WIDTH).filter(pixel -> pixel != 0).count();
    }

    private static Waveform signal(int amplitude) {
        return signal(amplitude, 80);
    }

    private static Waveform signal(int amplitude, int period) {
        var data = ByteBuffer.allocate(1800 * Waveform.BIN_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 1800; i++) {
            short mid = (short) (amplitude * Math.sin(i * Math.TAU / period));
            data.putLong(0).putShort(mid).putShort(mid).putInt(0).put((byte) 0).put((byte) 0).put((byte) 0);
        }
        return new Waveform(8000, data.array());
    }

}
