package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.script.LyricaScriptInterpreter;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class StudioPlayerMotionTest {
    @Test void scriptTurnsOneQuarterOfACircleWithoutChangingRadius() {
        var compiled = LyricaScriptParser.compile("""
                scene.motion = "orbit"
                scene.motion_radius = 5
                scene.motion_speed = 90
                scene.motion_height = 0.5
                """);
        var cue = new StudioContext.LineContext("orbit", "sky", 0, 5000, 0,
                false, 1, 5, true, false);
        var motion = LyricaScriptInterpreter.executeCue(compiled, cue).scene().playerMotion();
        assertThat(motion.attached()).isTrue();
        var front = motion.sample(0, 0, 0, 0);
        var right = motion.sample(0, 1000, 0, 0);
        assertThat(front.z()).isCloseTo(5.0, within(1e-9));
        assertThat(right.x()).isCloseTo(5.0, within(1e-9));
        assertThat(right.z()).isCloseTo(0.0, within(1e-9));
        assertThat(right.y()).isEqualTo(0.5);
    }

    @Test void followIgnoresTheSongClockAndWorldCancelsAttachment() {
        var follow = new StudioPlayerMotion(StudioPlayerMotion.Mode.FOLLOW, 4.5, null, 90.0, 22.0, null);
        assertThat(follow.sample(0, 0, 0, 0)).isEqualTo(follow.sample(0, 6000, 0, 0));
        assertThat(follow.merge(new StudioPlayerMotion(StudioPlayerMotion.Mode.WORLD,
                null, null, null, null, null)).attached()).isFalse();
    }
}
