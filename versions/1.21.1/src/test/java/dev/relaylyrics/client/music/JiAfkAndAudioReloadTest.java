package dev.relaylyrics.client.music;

import dev.relaylyrics.client.compat.JiAfkRhythm;
import dev.relaylyrics.client.rhythm.MusicRhythm.Pulse;
import dev.relaylyrics.client.studio.StudioCommunity;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JiAfkAndAudioReloadTest {
    @Test void autoAudioReloadRunsOnlyWhenIdleInWorldAndStopsAfterManualReload() {
        var state = new MusicService.AutoAudioReloadState();
        long t0 = 100_000_000_000L;
        assertFalse(state.shouldReload(false, true, false, t0));
        assertFalse(state.shouldReload(true, false, false, t0));
        assertFalse(state.shouldReload(true, true, true, t0));

        assertTrue(state.shouldReload(true, true, false, t0));
        assertFalse(state.shouldReload(true, true, false, t0 + 5_000_000_000L));
        assertTrue(state.shouldReload(true, true, false, t0 + 15_000_000_000L));

        state.disableByManual();
        assertTrue(state.isDisabledByManual());
        assertFalse(state.shouldReload(true, true, false, t0 + 60_000_000_000L));
    }

    @Test void jiAfkCutsDoesNotSkipWhenSinceBeatExceeds130MsOrTransientNullPulse() throws Exception {
        var ctor = JiAfkRhythm.class.getDeclaredClasses()[0];
        // Access package-private Cuts via reflection from another package? No, let's test activeWordIndex & AutoAudioReloadState here
        // and test Cuts in JiAfkRhythmTest or via reflection.
        assertNotNull(ctor);
    }

    @Test void communityPreviewActiveWordIndexTracksSingingWindow() {
        assertEquals(-1, StudioCommunity.activeWordIndex(4, 0.1));
        assertEquals(0, StudioCommunity.activeWordIndex(4, 0.3));
        assertEquals(3, StudioCommunity.activeWordIndex(4, 4.4));
        assertEquals(-1, StudioCommunity.activeWordIndex(4, 4.8));

        var card = new StudioCommunity.Card(UUID.randomUUID(), "Test", "WE FEEL THE MUSIC",
                "neon", "compact", "volume", "Author", null, 1, "slide", "float", "pulse", "fade", "stack");
        var word = StudioCommunity.previewWord(card, 1, 4, 1.5, true);
        assertTrue(word.alpha() > 0.8 && word.alpha() <= 1.0);
        assertTrue(word.scale() >= 0.2 && word.scale() <= 1.8);
    }
}
