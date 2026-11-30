package dev.relaylyrics.client.studio;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StudioGroundPhysicsTest {
    private static final StudioGroundPhysics.Settings SETTINGS =
            new StudioGroundPhysics.Settings(true, StudioGroundPhysics.Unit.CHARACTER, 3.0, .2, .15, 1.0, .6, false);

    @Test void landingFinishesInsideEvenShortMusicalIntervals() {
        for (long duration : new long[]{20, 80, 150, 400, 1000, 3000}) {
            assertEquals(3, StudioGroundPhysics.sample(SETTINGS, 100, 100, 100+duration).lift(), .00001);
            assertEquals(StudioGroundPhysics.Sample.REST, StudioGroundPhysics.sample(SETTINGS, 100+duration, 100, 100+duration));
            for (long t=100;t<100+duration;t+=5) {
                var sample=StudioGroundPhysics.sample(SETTINGS,t,100,100+duration);
                assertTrue(sample.lift() >= 0 && sample.lift() <= 3);
                assertTrue(sample.scaleY() >= .85 && sample.scaleY() <= 1);
                assertEquals(sample, StudioGroundPhysics.sample(SETTINGS,t,100,100+duration));
            }
        }
    }
    @Test void terrainAndHandoff() {
        double[] columns={63,64,63.5};
        assertEquals(63,StudioGroundPhysics.supportHeight(columns,-.95,-.7),.0001);
        assertEquals(64,StudioGroundPhysics.supportHeight(columns,-.5,.5),.0001);
        assertEquals(63.5,StudioGroundPhysics.supportHeight(columns,.7,.95),.0001);
        assertEquals(0,StudioGroundPhysics.handoff(-1),.0001);
        assertEquals(.5,StudioGroundPhysics.handoff(210),.0001);
        assertEquals(1,StudioGroundPhysics.handoff(420),.0001);
    }
    @Test void impactAndSettings() {
        var impact = StudioGroundPhysics.sample(SETTINGS, 396, 0, 1000);
        assertEquals(.15, 1-impact.scaleY(), .0001);
        assertEquals(1, impact.impact(), .0001);
        assertEquals(StudioGroundPhysics.Sample.REST, StudioGroundPhysics.sample(StudioGroundPhysics.Settings.EMPTY,0,0,100));
        assertEquals(StudioGroundPhysics.Unit.CHARACTER, StudioGroundPhysics.Unit.parse("letter"));
        assertEquals(8.0, new StudioGroundPhysics.Settings(true,null,100.0,null,null,null,null,null).sanitize().height(), .0001);
    }

    @Test void sameFallingUnitSharesSample() {
        assertEquals(StudioGroundPhysics.sampleKey(StudioGroundPhysics.Unit.WORD,2,3),
                StudioGroundPhysics.sampleKey(StudioGroundPhysics.Unit.WORD,2,4));
        assertNotEquals(StudioGroundPhysics.sampleKey(StudioGroundPhysics.Unit.CHARACTER,2,3),
                StudioGroundPhysics.sampleKey(StudioGroundPhysics.Unit.CHARACTER,2,4));
        assertEquals(0,StudioGroundPhysics.sampleKey(StudioGroundPhysics.Unit.PHRASE,2,4));
    }
}
