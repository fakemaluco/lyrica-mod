package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsSpatial.Basis;
import dev.relaylyrics.client.music.WorldLyricsSpatial.Vector;
import dev.relaylyrics.client.studio.script.LyricaScriptInterpreter;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.world.StudioWorldSession;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class StudioBillboardTest {
    private static final Vector CENTER = new Vector(2, 81, 6);
    private static final Vector UP = new Vector(0, 1, 0);
    private static final Vector FRONT = new Vector(0, 0, 1);
    private static final Basis ORIGINAL = Basis.facing(FRONT, new Vector(1, 0, 0));

    @Test void faceCommandsRefreshOnSubBlockMotion() {
        assertThat(LyricaScriptParser.compile("world.face_player()").readsDynamicTime()).isTrue();
        assertThat(LyricaScriptParser.compile("face_camera()").readsDynamicTime()).isTrue();
    }

    @Test void flagsAreIndependentAndExplicitFalseOverridesTrue() {
        var cue = new StudioContext.LineContext("volume", "words", 0, 2000, 0, false, 1, 5, true, false);
        var active = LyricaScriptInterpreter.executeCue(LyricaScriptParser.compile("""
                scene.mode = "3d"
                scene.motion = "orbit"
                scene.billboard = true
                scene.bevel = false
                """), cue).scene();
        var disabled = LyricaScriptInterpreter.executeCue(
                LyricaScriptParser.compile("scene.billboard = false"), cue).scene();
        assertThat(active.billboard()).isTrue();
        assertThat(active.bevel()).isFalse();
        assertThat(active.renderMode()).isEqualTo("3d");
        assertThat(active.playerMotion().attached()).isTrue();
        assertThat(active.merge(disabled).billboard()).isFalse();
        assertThat(StudioEditorHelp.completions("scene.bill", 10)).containsExactly("board");
    }

    @Test void orbitAndPoleCrossingsPreserveHandednessAndTheCompositionPivot() {
        var billboard = new StudioBillboard();
        Basis last = null;
        var left = CENTER.add(new Vector(-4, 2, 1));
        var right = CENTER.add(new Vector(4, -2, -1));
        for (int sample = 0; sample <= 360; sample++) {
            double angle = Math.toRadians(sample);
            Vector camera = CENTER.add(new Vector(8 * Math.sin(angle), 8 * Math.cos(angle), 0));
            Basis basis = billboard.facing(sample * 16_666_667L, CENTER, camera, UP, ORIGINAL);
            assertThat(basis.normal().dot(camera.subtract(CENTER).normalized())).isCloseTo(1, within(1e-9));
            assertThat(basis.right().cross(basis.up()).dot(basis.normal())).isCloseTo(1, within(1e-9));
            if (last != null) assertThat(last.right().dot(basis.right())).isGreaterThan(.98);
            last = basis;
            var rotation = new StudioBillboard.Rotation(CENTER, ORIGINAL, basis);
            var movedLeft = rotation.rotatePoint(left);
            var movedRight = rotation.rotatePoint(right);
            assertThat(rotation.rotatePoint(CENTER)).isEqualTo(CENTER);
            assertThat(movedLeft.subtract(movedRight).length()).isCloseTo(left.subtract(right).length(), within(1e-9));
            assertThat(rotation.rotateDirection(FRONT).dot(basis.normal())).isCloseTo(1, within(1e-9));
        }
    }

    @Test void facePointEulerAnglesPointThePositiveZFaceTowardTheTarget() {
        var session = new StudioWorldSession(null);
        var frame = session.frame();
        for (var local : new Vector[]{new Vector(3, 2, 2), new Vector(-2, -3, 2), new Vector(0, 5, 0), new Vector(1, 0, -6)}) {
            double[] target = frame.localToWorld(local.x(), local.y(), local.z());
            double[] rotation = session.facePointRotation(0, 0, 0, target[0], target[1], target[2]);
            double pitch = Math.toRadians(rotation[0]);
            double yaw = Math.toRadians(rotation[1]);
            var front = new Vector(Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
            assertThat(front.dot(local.normalized())).isCloseTo(1, within(1e-9));
        }
    }

    @Test void rollJitterNear180AndCameraCrossingDoNotOscillateOrSpin() {
        var billboard = new StudioBillboard();
        var inverted = Basis.facing(FRONT, new Vector(-1, 0, 0));
        billboard.facing(0L, CENTER, CENTER.add(new Vector(0, 0, 6)), UP, inverted);
        // Crossing straight through the panel flips normal 180° in one frame: snaps cleanly upright.
        Basis crossed = billboard.facing(16_666_667L, CENTER, CENTER.add(new Vector(0, 0, -6)), UP, inverted);
        assertThat(crossed.up().y()).isGreaterThan(0.99);

        // Near-180° roll with lateral jitter must commit to one sign and settle upright.
        var jitterBoard = new StudioBillboard();
        Basis b0 = jitterBoard.facing(0L, CENTER, CENTER.add(new Vector(0, 6, 0.2)), new Vector(0, 0, -1), ORIGINAL);
        // Walk past/under with small +/- x jitter near the 180-degree roll boundary
        double[] xOffsets = { 0.05, -0.05, 0.04, -0.04, 0.03, -0.03 };
        Basis settled = b0;
        for (int i = 1; i <= 40; i++) {
            double x = xOffsets[i % xOffsets.length];
            settled = jitterBoard.facing(i * 25_000_000L, CENTER, CENTER.add(new Vector(x, 0, -6)), UP, ORIGINAL);
        }
        assertThat(settled.up().y()).isGreaterThan(0.99);
    }
}
