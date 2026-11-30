package dev.relaylyrics.client.ui;

import dev.relaylyrics.client.music.WorldLyricsSpatial.Vector;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class WorldAnchorMotionTest {
    private static WorldLyricsRenderer.Anchor anchor(double x, double y, double z, float yaw) {
        return new WorldLyricsRenderer.Anchor(x, y, z, Math.sin(yaw), 0, Math.cos(yaw),
                Math.cos(yaw), -Math.sin(yaw), yaw, false, 8, 3, 1, 6);
    }

    @Test void phraseMovesContinuouslyAndKeepsItsFloorClearanceArc() {
        var start = anchor(0, 4, 0, 0);
        var end = anchor(20, 6, 30, .5f);
        assertThat(WorldLyricsRenderer.interpolateAnchor(start, end, 0, 4)).isSameAs(start);
        assertThat(WorldLyricsRenderer.interpolateAnchor(start, end, 1, 4)).isSameAs(end);
        var middle = WorldLyricsRenderer.interpolateAnchor(start, end, .5, 4);
        assertThat(middle.x()).isCloseTo(10, within(.0001));
        assertThat(middle.y()).isCloseTo(9, within(.0001));
        assertThat(middle.z()).isCloseTo(15, within(.0001));
    }

    @Test void orientationTakesTheShortRouteAcrossTheAngleBoundary() {
        var start = anchor(0, 0, 0, (float) Math.toRadians(179));
        var end = anchor(1, 0, 0, (float) Math.toRadians(-179));
        var middle = WorldLyricsRenderer.interpolateAnchor(start, end, .5, 0);
        assertThat(middle.normalZ()).isLessThan(-.99);
    }

    @Test void billboardFacesAboveAndBelowWithoutChangingItsWorldPosition() {
        var panel = anchor(1, 2, 3, 0);
        var above = WorldLyricsRenderer.billboardFacingCamera(panel, 4, 6, 3, new Vector(0, 1, 0));
        var below = WorldLyricsRenderer.billboardFacingCamera(panel, 4, -2, 3, new Vector(0, 1, 0));
        for (var tilted : new WorldLyricsRenderer.Anchor[]{above, below}) {
            assertThat(tilted.x()).isEqualTo(panel.x());
            assertThat(tilted.y()).isEqualTo(panel.y());
            assertThat(tilted.z()).isEqualTo(panel.z());
            assertThat(tilted.normalX()).isCloseTo(.6, within(1e-8));
            assertThat(tilted.rightZ()).isCloseTo(-1, within(1e-8));
        }
        assertThat(above.normalY()).isCloseTo(.8, within(1e-8));
        assertThat(below.normalY()).isCloseTo(-.8, within(1e-8));
    }

    @Test void directlyOverheadUsesScreenUpToKeepTheBillboardReadable() {
        var panel = anchor(1, 2, 3, 0);
        var overhead = WorldLyricsRenderer.billboardFacingCamera(panel, 1, 10, 3, new Vector(0, 0, 1));
        assertThat(overhead.normalY()).isEqualTo(1);
        assertThat(overhead.rightX()).isEqualTo(-1);
        assertThat(overhead.rightY()).isZero();
        assertThat(WorldLyricsRenderer.billboardFacingCamera(panel, 1, 2, 3, new Vector(0, 0, 1)))
                .isSameAs(panel);
    }

    @Test void pausedMusicHoldsThePositionAndDisablingAnimationsFinishesTheMove() {
        var start = anchor(0, 0, 0, 0);
        var end = anchor(10, 0, 0, 0);
        var scene = new WorldLyricsRenderer.SceneLine(end, 0, null, 1000);
        scene.from = start;
        scene.moveStartedAt = 1000;
        scene.moveDuration = 800;
        var paused = scene.display(1400, true);
        assertThat(scene.display(1400, true)).isEqualTo(paused);
        assertThat(paused.x()).isCloseTo(5, within(.0001));
        assertThat(scene.display(1400, false)).isSameAs(end);
    }
}
