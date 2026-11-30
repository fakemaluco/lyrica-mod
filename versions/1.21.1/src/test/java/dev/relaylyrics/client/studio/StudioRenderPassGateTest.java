package dev.relaylyrics.client.studio;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class StudioRenderPassGateTest {
    @Test void shadowAndDuplicateCallbacksNeverConsumeMainFrame() {
        var g=new StudioRenderPassGate();
        assertFalse(g.claim(false));
        g.begin(false);
        g.begin(true);
        assertFalse(g.claim(true));
        assertFalse(g.finish(true));
        assertTrue(g.claim(false));
        assertFalse(g.claim(false));
        g.begin(true);
        assertFalse(g.finish(true));
        assertFalse(g.claim(false));
        assertTrue(g.finish(false));
        assertFalse(g.finish(false));
        g.begin(false);
        assertTrue(g.claim(false));
    }
}
