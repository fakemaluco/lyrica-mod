package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsSpatial.Vector;
import dev.relaylyrics.client.studio.script.LyricaScriptInterpreter;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class StudioCameraFollowTest {
    private static final Vector ORIGIN = new Vector(0, 0, 0);
    private static final Vector FORWARD = new Vector(0, 0, 1);
    private static final Vector UP = new Vector(0, 1, 0);

    @Test void scriptAndAutocompleteExposeMotionModeAndAxisLocks() {
        var script = LyricaScriptParser.compile("""
                scene.distance = 9
                scene.motion = "camera_follow"
                scene.mode = "2d_fixed"
                scene.follow_yaw = false
                scene.follow_pitch = true
                scene.follow_smoothing = 0.125
                scene.see_through = true
                """);
        var cue = new StudioContext.LineContext("camera", "sky", 0, 5000, 0, false, 1, 5, true, false);
        var scene = LyricaScriptInterpreter.executeCue(script, cue).scene();
        var motion = scene.playerMotion();
        assertThat(motion.cameraFollowing()).isTrue();
        assertThat(motion.attached()).isTrue();
        assertThat(motion.cameraFollowDistance()).isEqualTo(9);
        assertThat(motion.cameraFollowHalfLife()).isEqualTo(.125);
        assertThat(motion.followYaw()).isFalse();
        assertThat(motion.followPitch()).isTrue();
        assertThat(scene.seeThrough()).isTrue();
        assertThat(scene.renderMode()).isEqualTo("2d_fixed");
        assertThat(complete("scene.motion = \"camera")).containsExactly("camera_follow");
        assertThat(complete("scene.follow_")).containsExactly("follow_yaw", "follow_pitch", "follow_smoothing");
        assertThat(complete("scene.follow_pitch = f")).containsExactly("false");
    }

    @Test void verticalViewsHaveAnUprightOrthonormalPanel() {
        var follow = new StudioCameraFollow();
        var motion = motion(null, null, 0);
        for (int sign : new int[]{1, -1}) {
            var camera = new Vector(3, 16, 5);
            var pose = follow.sample(sign + 2, "first", motion, camera,
                    new Vector(0, sign, 0), new Vector(0, 0, -sign));
            assertThat(pose.center().y()).isCloseTo(16 + sign * 6, within(1e-9));
            assertThat(pose.basis().right().x()).isCloseTo(-1, within(1e-9));
            assertThat(pose.basis().up().z()).isCloseTo(-sign, within(1e-9));
            assertThat(pose.basis().normal().y()).isCloseTo(-sign, within(1e-9));
        }
    }

    @Test void locksCaptureOnActivationAndRecaptureAfterPerspectiveOrTeleport() {
        var follow = new StudioCameraFollow();
        var motion = motion(false, false, .05);
        follow.sample(0, "first", motion, ORIGIN, FORWARD, UP);
        var east = new Vector(1, 0, 0);
        var moved = new Vector(0, 2, 0);
        var fixed = follow.sample(50_000_000L, "first", motion, moved, east, UP);
        assertThat(fixed.center().x()).isZero();
        assertThat(fixed.center().y()).isCloseTo(1, within(1e-9));
        assertThat(fixed.center().z()).isCloseTo(6, within(1e-9));
        var third = follow.sample(60_000_000L, "third", motion, moved, east, UP);
        assertThat(third.center().x()).isCloseTo(6, within(1e-9));
        var teleported = follow.sample(70_000_000L, "third", motion, new Vector(0, 80, 0), FORWARD, UP);
        assertThat(teleported.center()).isEqualTo(new Vector(0, 80, 6));
    }

    @Test void pitchToggleChangesVerticalPlacementAtAnUnchangedCameraPosition() {
        var direction = new Vector(0, .6, .8);
        for (boolean followPitch : new boolean[]{false, true}) {
            var follow = new StudioCameraFollow();
            var motion = motion(true, followPitch, 0);
            follow.sample(1, "first", motion, ORIGIN, FORWARD, UP);
            var tilted = follow.sample(2, "first", motion, ORIGIN, direction, UP);
            assertThat(tilted.center().y()).isCloseTo(followPitch ? 3.6 : 0, within(1e-9));
            assertThat(tilted.center().z()).isCloseTo(followPitch ? 4.8 : 6, within(1e-9));
        }
    }

    @Test void halfLifeIsIndependentOfFrameRateAndPoseIsSharedDuringTransitions() {
        double at30 = afterFlyingAt(30);
        double at120 = afterFlyingAt(120);
        assertThat(at30).isCloseTo(at120, within(1e-7));
        assertThat(at30).isBetween(0.9, 1.0);

        var follow = new StudioCameraFollow();
        var motion = motion(true, true, .05);
        follow.sample(0, "first", motion, ORIGIN, FORWARD, UP);
        var reversed = follow.sample(8_000_000L, "first", motion, ORIGIN, FORWARD.scale(-1), UP);
        assertThat(reversed.center().z()).isCloseTo(-6, within(1e-9));
        assertThat(follow.sample(8_000_000L, "first", motion, ORIGIN, FORWARD, UP)).isSameAs(reversed);
    }

    private static double afterFlyingAt(int fps) {
        var follow = new StudioCameraFollow();
        var motion = motion(true, true, .05);
        follow.sample(0, "first", motion, ORIGIN, FORWARD, UP);
        StudioCameraFollow.Pose pose = null;
        for (int frame = 1; frame <= fps / 5; frame++) {
            pose = follow.sample(Math.round(frame * 1_000_000_000.0 / fps),
                    "first", motion, new Vector(0, 1, 0), FORWARD, UP);
        }
        return pose.center().y();
    }

    @Test void walkingAndTurningWithSmoothingKeepsPanelUprightWithoutTwist() {
        var follow = new StudioCameraFollow();
        var motion = new StudioPlayerMotion(StudioPlayerMotion.Mode.CAMERA_FOLLOW, null, null, null, null, null,
                6.0, true, true, 0.12, 0.5, 0.35, 0.15, false, 5.0);
        for (int i = 0; i < 60; i++) {
            double t = i / 60.0;
            double yaw = t * 1.4;
            var cam = new Vector(Math.sin(t) * 3.0, 64.0 + Math.sin(t * 2.0) * 0.2, Math.cos(t) * 3.0);
            var fwd = new Vector(Math.sin(yaw), 0.15 * Math.sin(t * 3.0), Math.cos(yaw)).normalized();
            var pose = follow.sample(i * 16_666_667L, "first", motion, cam, fwd, UP);
            assertThat(pose.basis().up().y()).isGreaterThan(0.95);
            assertThat(pose.basis().right().cross(pose.basis().up()).dot(pose.basis().normal())).isCloseTo(1.0, within(1e-9));
        }
    }

    private static StudioPlayerMotion motion(Boolean yaw, Boolean pitch, double smoothing) {
        return new StudioPlayerMotion(StudioPlayerMotion.Mode.CAMERA_FOLLOW, null, null, null, null, null,
                6.0, yaw, pitch, smoothing);
    }

    private static java.util.List<String> complete(String prefix) {
        return StudioCodeModel.suggestions(prefix, prefix.length(), false).stream()
                .map(StudioCodeModel.Suggestion::label).toList();
    }
}
