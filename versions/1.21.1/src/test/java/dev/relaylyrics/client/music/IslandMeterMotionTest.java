package dev.relaylyrics.client.music;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IslandMeterMotionTest {
    private static final PopupDockLayout.Rect ISLAND = new PopupDockLayout.Rect(310, 8, 344, 116);
    private static final IslandMeterMotion.Placement EMPTY = new IslandMeterMotion.Placement(false, false, false, false, false, 180);

    @Test void eitherPlusOpensASelectorAndThePointerCanCrossTheGap() {
        for (boolean left : new boolean[]{true, false}) {
            var motion = new IslandMeterMotion();
            var add = hover(motion, left ? 320 : 640, 60, EMPTY);
            assertEquals(left, add.menuLeft());
            assertNotNull(add.add());
            double x = add.add().centerX(), y = add.add().centerY();
            assertTrue(motion.keepsIslandExpanded(x, y));
            motion.toggleMenu();
            var menu = hover(motion, x, y, EMPTY);
            assertNotNull(menu.pickWave());
            assertNotNull(menu.pickStereo());
            assertEquals(left, menu.menuLeft());
            assertNull(menu.add());
        }
    }

    @Test void modulesCanSitTogetherInEitherOrderOrOnOppositeSides() {
        var motion = new IslandMeterMotion();
        var waveOuter = hover(motion, 635, 60, new IslandMeterMotion.Placement(true, false, true, false, true, 190));
        assertTrue(waveOuter.wave().bounds().x() > waveOuter.stereo().bounds().right());
        assertTrue(waveOuter.wave().bounds().right() <= 960);
        assertNotNull(waveOuter.add());
        var waveInner = hover(motion, 635, 60, new IslandMeterMotion.Placement(true, false, true, false, false, 190));
        assertTrue(waveInner.stereo().bounds().x() > waveInner.wave().bounds().right());
        var split = hover(motion, 635, 60, new IslandMeterMotion.Placement(true, true, true, false, false, 190));
        assertTrue(split.stereo().bounds().right() < ISLAND.x());
        assertTrue(split.wave().bounds().x() > ISLAND.right());
        assertEquals(ISLAND.height(), split.wave().bounds().height(), .001);
        assertNotNull(hover(motion, split.wave().bounds().right(), 60,
                new IslandMeterMotion.Placement(true, true, true, false, false, 190)).waveGrip());
    }

    @Test void bothSpringsShowTheFluidConnectionAndBounce() {
        var motion = new IslandMeterMotion();
        boolean wetStereo = false, wetWave = false, bounced = false;
        var arrangement = new IslandMeterMotion.Placement(true, true, true, false, false, 190);
        for (int i = 0; i < 90; i++) {
            var frame = motion.update(ISLAND, 960, 1, 635, 60, true, null, arrangement, .008, true);
            var s = frame.stereo();
            var w = frame.wave();
            wetStereo |= s != null && s.bounds().right() < ISLAND.x() && s.neck() > .1;
            wetWave |= w != null && w.bounds().x() > ISLAND.right() && w.neck() > .1;
            bounced |= s != null && w != null && s.emergence() > 1.01 && w.emergence() > 1.01;
        }
        assertTrue(wetStereo && wetWave && bounced);
    }

    @Test void thePickerMovesStereoDownAndPullsWaveformUpWithOvershoot() {
        var motion = new IslandMeterMotion();
        var button = hover(motion, 635, 60, EMPTY).add();
        motion.toggleMenu();
        boolean sawBounce = false;
        IslandMeterMotion.Frame state = null;
        for (int i = 0; i < 75; i++) {
            state = motion.update(ISLAND, 960, 1, button.centerX(), button.centerY(), true, null, EMPTY, .008, true);
            sawBounce |= state.menuProgress() > 1.015;
        }
        assertNotNull(state);
        assertTrue(sawBounce);
        assertTrue(state.pickStereo().centerY() > button.centerY());
        assertTrue(state.pickWave().centerY() < button.centerY());
        assertTrue(state.pickScope().centerY() > state.pickStereo().centerY());
    }

    @Test void aVisualizerCanExpandAnIdleIslandDirectly() {
        var motion = new IslandMeterMotion();
        var layout = new IslandMeterMotion.Placement(true, true, true, false, false, 185, true, true, 116);
        var unarmed = motion.update(ISLAND, 960, 1, Double.NaN, Double.NaN, false, null, layout, .016, false);
        for (var module : java.util.List.of(unarmed.stereo(), unarmed.wave(), unarmed.scope()))
            assertTrue(motion.keepsIslandExpanded(module.bounds().centerX(), module.bounds().centerY()));
    }

    @Test void waveformWidthAndGripAnimateTowardTheirTargets() {
        var motion = new IslandMeterMotion();
        var small = new IslandMeterMotion.Placement(false, false, true, false, false, 180);
        var large = new IslandMeterMotion.Placement(false, false, true, false, false, 230);
        var start = hover(motion, 635, 60, small);
        double outer = start.wave().bounds().right();
        var mid = motion.update(ISLAND, 960, 1, outer, 60, true, IslandMeterMotion.Module.WAVEFORM, large, .016, true);
        assertTrue(mid.wave().bounds().width() > 180 && mid.wave().bounds().width() < 230);
        assertTrue(mid.waveGrip().progress() > 0 && mid.waveGrip().progress() < 1);
        var end = mid;
        for (int i = 0; i < 70; i++)
            end = motion.update(ISLAND, 960, 1, outer, 60, true, IslandMeterMotion.Module.WAVEFORM, large, .016, true);
        assertEquals(230, end.wave().bounds().width(), .01);
        assertEquals(1, end.waveGrip().progress(), .01);
    }

    @Test void theScopeHasAnIndependentAnimatedResizeGripAndStaysWithinTheScreen() {
        var motion = new IslandMeterMotion();
        var compact = new IslandMeterMotion.Placement(false, false, true, false, false, 140, true, true, 116);
        var expanded = new IslandMeterMotion.Placement(false, false, true, false, false, 140, true, true, 200);
        var start = hover(motion, 320, 60, compact);
        double edge = start.scope().bounds().x();
        var growing = motion.update(ISLAND, 960, 1, edge, 60, true, IslandMeterMotion.Module.SCOPE, expanded, .016, true);
        assertNotNull(growing.scopeGrip());
        assertTrue(growing.scopeGrip().progress() > 0 && growing.scopeGrip().progress() < 1);
        assertTrue(growing.scope().bounds().width() > 116 && growing.scope().bounds().width() < 200);
        assertEquals(140, growing.wave().bounds().width(), .001);
        var packed = hover(motion, 635, 60, new IslandMeterMotion.Placement(true, false, true, false, true, 500, true, false, 500));
        assertTrue(packed.wave().bounds().right() < packed.scope().bounds().x());
        assertTrue(packed.scope().bounds().right() <= 960);
    }

    private static IslandMeterMotion.Frame hover(IslandMeterMotion motion, double x, double y, IslandMeterMotion.Placement placement) {
        return motion.update(ISLAND, 960, 1, x, y, true, null, placement, .016, false);
    }
}
