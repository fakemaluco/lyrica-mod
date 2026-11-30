package dev.relaylyrics.client.music;

import dev.relaylyrics.client.ClientPreferences.*;
import dev.relaylyrics.protocol.music.MusicAudioLevels.Waveform;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class IslandWaveformTest {
    private static final long NOW = 1_000_000_000L;
    private static final int WIDTH = IslandWaveform.Raster.WIDTH;

    @Test void speedUsesMeasuredAudioTime() {
        int rate = 8000;
        assertEquals(4 * rate, IslandWaveform.windowBins(rate, 1));
        assertEquals(2 * rate, IslandWaveform.windowBins(rate, 2));
        assertEquals(16 * rate, IslandWaveform.windowBins(rate, .25));
        assertEquals(rate / 2, IslandWaveform.windowBins(rate, 8));
    }

    @Test void keepsShortPeaksAndReadsBothSelectedChannels() {
        var source = new IslandWaveform();
        source.accept(signal(640, 640), NOW);
        var raster = new IslandWaveform.Raster();
        var options = new IslandWaveform.Options(WaveChannel.LEFT, WaveChannel.RIGHT, WaveColor.STATIC, WaveHistory.OFF, 8, false, 0xFFFFFF);
        assertTrue(raster.update(source, options, NOW));
        assertTrue(hasInk(raster, 12, 24));
        assertFalse(hasInk(raster, 53, 64));
        assertTrue(hasInk(raster, 73, 82));
        assertFalse(raster.update(source, options, NOW));
    }

    @Test void loopUsesAFixedSweepAndHistoryAddsATail() {
        var source = new IslandWaveform();
        source.accept(signal(640, 311), NOW);
        var raster = new IslandWaveform.Raster();
        var scroll = new IslandWaveform.Options(WaveChannel.LEFT, WaveChannel.OFF, WaveColor.COLOR_MAP, WaveHistory.OFF, 8, false, 0);
        assertTrue(raster.update(source, scroll, NOW));
        var before = raster.pixels().clone();
        var loop = new IslandWaveform.Options(WaveChannel.LEFT, WaveChannel.OFF, WaveColor.COLOR_MAP, WaveHistory.FAST, 8, true, 0);
        assertTrue(raster.update(source, loop, NOW));
        assertFalse(Arrays.equals(before, raster.pixels()));
        assertTrue(Arrays.stream(raster.pixels()).anyMatch(pixel -> pixel == 0x385CA5DE));
        assertFalse(raster.update(source, loop, NOW + 250_000_000L));
    }

    private static boolean hasInk(IslandWaveform.Raster raster, int start, int end) {
        for (int i = start * WIDTH; i < end * WIDTH; i++) if (raster.pixels()[i] == 0xF2FFFFFF) return true;
        return false;
    }

    private static Waveform signal(int size, int peak) {
        var data = ByteBuffer.allocate(size * Waveform.BIN_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < size; i++) {
            short amplitude = (short) ((i == peak - 1) ? 32000 : 0);
            data.putShort((short) -amplitude).putShort(amplitude);
            data.putShort((short) (-amplitude / 2)).putShort((short) 0);
            data.putInt(0).putInt(0).put((byte) 20).put((byte) 40).put((byte) 75);
        }
        return new Waveform(2000, data.array());
    }
}
