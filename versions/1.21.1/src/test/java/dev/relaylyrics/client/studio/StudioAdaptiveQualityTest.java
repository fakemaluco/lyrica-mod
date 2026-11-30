package dev.relaylyrics.client.studio;
import org.junit.jupiter.api.Test;
import dev.relaylyrics.client.music.WorldLyricsDirector;
import static org.junit.jupiter.api.Assertions.*;
class StudioAdaptiveQualityTest {
    @Test void sustainedCostDropsThenRecoversWithHysteresis() {
        var q=new StudioAdaptiveQuality();
        long now=1_000_000;
        for(int i=0;i<240;i++) {
            q.update(StudioAdaptiveQuality.Mode.AUTO,WorldLyricsDirector.Quality.HIGH,now);
            q.recordCpu(8_000_000); now+=16_666_667;
        }
        assertEquals(StudioAdaptiveQuality.Tier.LOW,q.tier());
        for(int i=0;i<60;i++) {
            q.update(StudioAdaptiveQuality.Mode.AUTO,WorldLyricsDirector.Quality.HIGH,now);
            q.recordCpu(200_000); now+=16_666_667;
        }
        assertEquals(StudioAdaptiveQuality.Tier.LOW,q.tier());
        for(int i=0;i<1200;i++) {
            q.update(StudioAdaptiveQuality.Mode.AUTO,WorldLyricsDirector.Quality.HIGH,now);
            q.recordCpu(200_000); now+=16_666_667;
        }
        assertEquals(StudioAdaptiveQuality.Tier.ULTRA,q.tier());
    }
    @Test void fixedModesAndDistance() {
        var q=new StudioAdaptiveQuality();
        assertEquals(StudioAdaptiveQuality.Tier.ULTRA,q.update(StudioAdaptiveQuality.Mode.QUALITY,WorldLyricsDirector.Quality.MEDIUM,1));
        assertEquals(StudioAdaptiveQuality.Tier.ULTRA,q.effects(100,true));
        assertEquals(StudioAdaptiveQuality.Tier.MEDIUM,q.update(StudioAdaptiveQuality.Mode.PERFORMANCE,WorldLyricsDirector.Quality.HIGH,2));
        assertEquals(StudioAdaptiveQuality.Tier.LOW,q.effects(100,false));
        assertEquals(StudioAdaptiveQuality.Tier.HIGH,q.update(StudioAdaptiveQuality.Mode.MANUAL,WorldLyricsDirector.Quality.MEDIUM,3));
        assertEquals(StudioAdaptiveQuality.Tier.HIGH,q.effects(100,true));
    }
    @Test void stableCappedFramesDoNotTriggerDowngrade() {
        var q=new StudioAdaptiveQuality();
        for(int i=1;i<300;i++) {
            q.update(StudioAdaptiveQuality.Mode.AUTO,WorldLyricsDirector.Quality.MEDIUM,i*33_333_333L);
            q.recordCpu(500_000);
        }
        assertEquals(StudioAdaptiveQuality.Tier.ULTRA,q.tier());
    }
}
