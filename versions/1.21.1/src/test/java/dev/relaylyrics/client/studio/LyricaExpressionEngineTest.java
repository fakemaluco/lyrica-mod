package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.expression.MusicTelemetry;
import dev.relaylyrics.client.studio.expression.ProceduralMath;
import dev.relaylyrics.client.studio.script.LyricaScriptException;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.script.LyricaScriptRule;
import dev.relaylyrics.client.studio.world.StudioWorldView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class LyricaExpressionEngineTest {

    private static StudioContext.PhraseContext phrase(long songMs, long lineStart, long lineEnd, MusicTelemetry music, String... words) {
        var line = new StudioContext.LineContext("cue-expr", String.join(" ", words), lineStart, lineEnd, songMs, false, words.length, 6.0, false, false);
        var song = new StudioContext.SongContext("track-expr", "Track", "Artist", "Album", songMs, 180_000L, true);
        var measured = new java.util.ArrayList<StudioContext.MeasuredWord>(words.length);
        double x = 0;
        long span = Math.max(100L, (lineEnd - lineStart) / Math.max(1, words.length));
        for (int i = 0; i < words.length; i++) {
            double w = words[i].length() * 6.0;
            measured.add(new StudioContext.MeasuredWord(
                    i, i, i, 0, words[i],
                    lineStart + i * span, lineStart + (i + 1) * span,
                    w, 9.0, x, 0.0, 0.0, false));
            x += w + 4.0;
        }
        return new StudioContext.PhraseContext(line, song, 0, measured, songMs, StudioWorldView.EMPTY, music);
    }

    @Test
    void wiggleAndNoiseAreContinuousAndDeterministic() {
        double prev = ProceduralMath.wiggle(2.0, 5.0, 1.000, 42L, 2);
        for (int i = 1; i <= 20; i++) {
            double t = 1.0 + i * 0.01;
            double curr = ProceduralMath.wiggle(2.0, 5.0, t, 42L, 2);
            assertTrue(Math.abs(curr - prev) < 1.0, "wiggle should be continuous without random jumps");
            prev = curr;
        }
        assertEquals(ProceduralMath.wiggle(2.0, 5.0, 1.25, 42L, 2),
                ProceduralMath.wiggle(2.0, 5.0, 1.25, 42L, 2), 1e-9);
        assertTrue(Math.abs(ProceduralMath.noise1D(0.5)) <= 1.0);
        assertTrue(Math.abs(ProceduralMath.noise2D(0.5, 1.5)) <= 1.0);
        assertTrue(Math.abs(ProceduralMath.noise3D(0.5, 1.5, 2.5)) <= 1.0);
    }

    @Test
    void userExamplesAndAdditiveBaseValueWorkTogether() {
        String script = """
                on_enter:
                    animate(rotation.z, -20, 0, duration=0.4, easing="linear")

                word.rotation.z = base_value + wiggle(2, 5)
                word.scale = 1 + sin(time * 3) * 0.1
                word.opacity = lerp(0, 1, word.progress)
                """;
        var compiled = LyricaScriptParser.compile(script);
        var rule = new LyricaScriptRule(compiled, 1L);

        var ctx = phrase(1200L, 1000L, 3000L, MusicTelemetry.UNAVAILABLE, "echo", "wave");
        var ovs = rule.evaluatePhrase(ctx);
        assertEquals(2, ovs.size());

        // At t=1200ms (0.2s into 0.4s enter), base rotation is -10 deg, plus wiggle(2, 5) in [-5, +5]
        double rot = ovs.get(0).rotationDegrees();
        assertTrue(rot >= -15.1 && rot <= -4.9, "Expected additive base_value (-10) + wiggle([-5,5]), got " + rot);
        assertTrue(ovs.get(0).scaleMultiplier() >= 0.89 && ovs.get(0).scaleMultiplier() <= 1.11);
        assertEquals(0.2, ovs.get(0).alphaMultiplier(), 0.05);
    }

    @Test
    void allProceduralFunctionsAndTemporalVariablesEvaluate() {
        String script = """
                word.position.x = loop(time, 2) + pingpong(time, 1) + pulse(time, 2, 0.3)
                word.position.y = bounce(word.age, 1, 3, 4) + spring(word.age, 120, 10, 1) + overshoot(line.progress, 1.7)
                word.position.z = smoothstep(0, 1, word.progress) + ease(word.progress, 0, 1, "easeOutQuad")
                word.rotation.x = map(index, 0, max(1, total - 1), -10, 10) + clamp(delta_time * 10, 0, 1)
                word.rotation.y = cos(song.time) + stagger(0.05, word.age) + seed_random(7, -1, 1) + random(-1, 1)
                """;
        var compiled = LyricaScriptParser.compile(script);
        var rule = new LyricaScriptRule(compiled, 1L);
        var ovs = rule.evaluatePhrase(phrase(1500L, 1000L, 3000L, MusicTelemetry.UNAVAILABLE, "alpha", "beta"));
        assertNotNull(ovs.get(0).offsetX());
        assertNotNull(ovs.get(0).offsetY());
        assertNotNull(ovs.get(0).offsetDepth());
        assertNotNull(ovs.get(0).rotationX());
        assertNotNull(ovs.get(0).rotationY());
    }

    @Test
    void musicTelemetryUsesRealDataAndHonorsFallbacksWhenUnavailable() {
        String script = """
                if has_beat():
                    word.scale = 1.0 + beat(0.0) * 0.5
                    word.rotation.z = beat_phase(0.0) * 10 + bpm(0) * 0.01
                else:
                    word.scale = 1.05 + audio_intensity(0.2) * 0.1
                """;
        var compiled = LyricaScriptParser.compile(script);
        var rule = new LyricaScriptRule(compiled, 1L);

        // Unavailable: must use fallback branch and audio_intensity(0.2) -> 1.05 + 0.02 = 1.07
        var ovUnavailable = rule.evaluatePhrase(phrase(1500L, 1000L, 3000L, MusicTelemetry.UNAVAILABLE, "mute")).get(0);
        assertEquals(1.07, ovUnavailable.scaleMultiplier(), 1e-4);

        // Available real beat: 1.0 + 0.8 * 0.5 = 1.4
        var realMusic = new MusicTelemetry(true, 0.8, 0.2, 128.0, true, 0.6, 0.7, 0.5, 0.3);
        var ovReal = rule.evaluatePhrase(phrase(1500L, 1000L, 3000L, realMusic, "drop")).get(0);
        assertEquals(1.4, ovReal.scaleMultiplier(), 1e-4);
        assertEquals(0.2 * 10 + 128.0 * 0.01, ovReal.rotationDegrees(), 1e-4);
    }

    @Test
    void detectsCircularReferencesBetweenProperties() {
        String cyclic = """
                word.position.x = word.position.y + sin(time)
                word.position.y = word.position.x * 2
                """;
        LyricaScriptException ex = assertThrows(LyricaScriptException.class, () -> LyricaScriptParser.compile(cyclic));
        assertTrue(ex.getMessage().toLowerCase().contains("circular"));
    }

    @Test
    void allBuiltInExamplesIncludingExpressionPresetsCompileAndRun() {
        var ctx = phrase(1500L, 1000L, 3000L, MusicTelemetry.UNAVAILABLE, "Lyrica", "Studio", "Live");
        for (var ex : StudioScriptExamples.all()) {
            var compiled = LyricaScriptParser.compile(ex.script());
            var rule = new LyricaScriptRule(compiled, 1L);
            var res = rule.evaluatePhrase(ctx);
            assertNotNull(res);
            assertEquals(3, res.size(), "Example " + ex.name() + " failed");
        }
    }
}
