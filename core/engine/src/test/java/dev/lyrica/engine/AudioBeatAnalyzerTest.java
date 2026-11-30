package dev.lyrica.engine;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class AudioBeatAnalyzerTest {
    @Test public void decodesWavAndFollowsAnOffsetBeat() throws Exception {
        int rate = 44_100, seconds = 10, size = rate * seconds * 2;
        ByteBuffer wav = ByteBuffer.allocate(size + 44).order(ByteOrder.LITTLE_ENDIAN);
        wav.put("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(size + 36);
        wav.put("WAVEfmt ".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(16);
        wav.putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        wav.put("data".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(size);
        for (int i = 0; i < rate * seconds; i++) {
            double elapsed = i / (double) rate - .173;
            double phase = elapsed % .5;
            double click = elapsed < 0 || phase > .047 ? 0 : Math.exp(-phase * 90) *
                    (.65 * Math.sin(2 * Math.PI * 119 * phase) + .15 * Math.sin(2 * Math.PI * 1300 * phase));
            wav.putShort((short) Math.round(click * 20_000));
        }
        var file = Files.createTempFile("lyrica-beat", ".wav");
        try {
            Files.write(file, wav.array());
            var result = AudioBeatAnalyzer.analyze(file);
            assertEquals(10_000L, result.durationMillis(), 20);
            assertEquals(120, result.bpm(), 2);
            assertTrue(result.confidence() > .7);
            for (long beat : result.beatsMillis()) {
                long phase = Math.floorMod(beat - 173, 500);
                assertTrue("Beat " + beat, Math.min(phase, 500 - phase) <= 25);
            }
        } finally { Files.deleteIfExists(file); }
    }

    @Test public void refusesQuietAudio() throws Exception {
        assertThrows(java.io.IOException.class, () -> AudioBeatAnalyzer.fit(new double[1000], 1000, 10_000));
    }

    @Test public void revisitsTempoAcrossTheRecording() throws Exception {
        var onsets = new double[2300];
        for (int i = 32; i < 832; i += 50) onsets[i] = 1;
        for (int i = 832; i < onsets.length; i += 40) onsets[i] = 1;
        var grid = AudioBeatAnalyzer.fit(onsets, onsets.length, 22_940);
        var beats = grid.beatsMillis();
        assertEquals(120, grid.bpm(), 2);
        assertEquals(399, beats.getLast() - beats.get(beats.size() - 2), 12);
    }
}
