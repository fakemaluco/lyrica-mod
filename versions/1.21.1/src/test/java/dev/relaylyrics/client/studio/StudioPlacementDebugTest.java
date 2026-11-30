package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsSpatial.Vector;
import dev.relaylyrics.client.music.WorldLyricsSpatial.Bounds;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StudioPlacementDebugTest {
    @Test void disabledAndBoundedAndExpires() {
        var debug=new StudioPlacementDebug();
        var a=new Vector(0,0,0);
        debug.segment(a,new Vector(0,1,0),StudioPlacementDebug.Reason.SUPPORT);
        assertTrue(debug.segments().isEmpty());
        debug.begin(true,1);
        for(int i=0;i<300;i++) debug.segment(a,new Vector(i,1,0),StudioPlacementDebug.Reason.SUPPORT);
        assertEquals(StudioPlacementDebug.MAX_SEGMENTS,debug.segments().size());
        for(int i=0;i<80;i++) debug.region(new Bounds(i,0,0,i+1,1,1),StudioPlacementDebug.Reason.OBSTRUCTED);
        assertEquals(StudioPlacementDebug.MAX_REGIONS,debug.regions().size());
        debug.active(new Bounds(0,0,0,1,1,1));
        assertEquals(StudioPlacementDebug.MAX_REGIONS+1,debug.regions().size());
        debug.begin(true,1_300_000_002L);
        assertTrue(debug.segments().isEmpty());
        assertTrue(debug.regions().isEmpty());
        debug.begin(false,1_400_000_000L);
        assertFalse(debug.enabled());
    }
}
