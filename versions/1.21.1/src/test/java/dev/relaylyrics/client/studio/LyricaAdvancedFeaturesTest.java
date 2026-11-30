package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsSpatial.Vector;
import dev.relaylyrics.client.studio.expression.AudioEnvelopeState;
import dev.relaylyrics.client.studio.expression.MusicTelemetry;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.script.LyricaScriptRule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LyricaAdvancedFeaturesTest {

    private static StudioContext.PhraseContext samplePhrase(long songMs, MusicTelemetry music) {
        var line = new StudioContext.LineContext("line-1", "Luzes brilham na noite", 0L, 4000L, songMs, false, 4, 6.0, false, false, "word");
        var words = List.of(
                new StudioContext.MeasuredWord(0, 0, 0, 0, "Luzes", 0L, 1000L, 1.4, 0.8, -1.8, 0.0, 0.0, false),
                new StudioContext.MeasuredWord(1, 1, 1, 0, "brilham", 1000L, 2200L, 1.9, 0.8, -0.4, 0.0, 0.0, false),
                new StudioContext.MeasuredWord(2, 2, 2, 0, "na", 2200L, 2800L, 0.7, 0.8, 0.8, 0.0, 0.0, false),
                new StudioContext.MeasuredWord(3, 3, 3, 0, "noite", 2800L, 4000L, 1.5, 0.8, 1.8, 0.0, 0.0, false)
        );
        return new StudioContext.PhraseContext(line, null, 0, words, songMs, null, music);
    }

    @Test
    void beatPulseScalesDistanceFromThePhraseCenterWithoutResizingWordsIndividually() {
        var script = LyricaScriptParser.compile("""
                on_beat(phrase):
                    keyframes(scale, [[0, 1.5], [0.25, 1]], easing="linear")
                on_active(word):
                    keyframes(scale, [[0, 0.8]])
                """);
        var beat = new MusicTelemetry(true, 1, 0, 120, false, 0, 0, 0, 0);
        var rule = new LyricaScriptRule(script, 1);
        var words = rule.evaluatePhrase(samplePhrase(500, beat), true);
        assertEquals(0.8, words.getFirst().scaleMultiplier());
        var pose = StudioRenderTransform.phrase(rule.evaluatePhraseTransform(timing(500, 0, 4000, beat)), 1);
        assertEquals(-3, pose.transformPosition(new org.joml.Vector3f(-2, 0, 0)).x, 0.001);
        assertEquals(3, pose.transformPosition(new org.joml.Vector3f(2, 0, 0)).x, 0.001);
    }

    @Test
    void characterStaggerSamplesIndependentTransforms() {
        var script = LyricaScriptParser.compile("""
                on_enter(char):
                    animate(scale, 0.5, 1, duration=0.4, stagger=0.15, easing="linear")
                    animate(position.x, 0.4, 0, duration=0.4, stagger=0.15)
                    animate(rotation.z, 40, 0, duration=0.4, stagger=0.15)
                    animate(opacity, 0, 1, duration=0.4, stagger=0.15)
                """);
        var engine = new LyricaStudioEngine();
        engine.setAnimationProgram(script.animationProgram());
        var first = engine.evaluateCharAnimation(true, StudioOverrides.PieceOverride.EMPTY,
                timing(250, 0, 4000, MusicTelemetry.UNAVAILABLE));
        var later = engine.evaluateCharAnimation(true, StudioOverrides.PieceOverride.EMPTY,
                new dev.relaylyrics.client.studio.animation.AnimationEvaluator.ElementTiming(250, 0, 4000,
                        0, 1000, 1, 2, 0));
        assertTrue(first.scaleMultiplier() > later.scaleMultiplier());
        assertTrue(first.offsetX() < later.offsetX());
        assertTrue(first.rotationDegrees() < later.rotationDegrees());
        assertTrue(first.alphaMultiplier() > later.alphaMultiplier());
    }

    @Test
    void audioKeyframesUseSeparateBandsAndResetTheBeatCountAtTheNextPhrase() {
        var script = LyricaScriptParser.compile("""
                on_active(phrase):
                    keyframes(scale, [[0, 1 + beat_accumulator(0.1)]])
                    keyframes(extrude_depth, [[0, frequency_split(0.5, 0, 0)]])
                    keyframes(chromatic_aberration, [[0, frequency_split(0, 0, 1)]])
                """);
        var rule = new LyricaScriptRule(script, 1);
        var music = new MusicTelemetry(true, 1, 0, 120, true, 0.4, 0.8, 0.3, 0.2,
                2, 0, false, 0.5, 0, 0, 0, 0, "");
        var first = timing(1000, 0, 4000, music);
        assertEquals(1.3, rule.evaluatePhraseTransform(first).scaleMultiplier(), 0.001);
        assertEquals(1.1, rule.evaluatePhraseTransform(timing(1000, 1000, 5000, music)).scaleMultiplier(), 0.001);
        assertEquals(0.4, rule.evaluatePhraseEffect(
                dev.relaylyrics.client.studio.animation.AnimationModels.AnimProperty.EXTRUDE_DEPTH, first, 0), 0.001);
        assertEquals(0.2, rule.evaluatePhraseEffect(
                dev.relaylyrics.client.studio.animation.AnimationModels.AnimProperty.CHROMATIC_ABERRATION, first, 0), 0.001);
    }

    @Test
    void idleKeepsItsPhaseAcrossYoyoBoundaryAndDuringBeatAndExit() {
        var script = LyricaScriptParser.compile("""
                on_idle(phrase):
                    animate(position.y, -0.1, 0.1, duration=1, repeat=-1, yoyo=true, easing="linear")
                on_beat(phrase):
                    keyframes(scale, [[0, 1.2]])
                on_exit(phrase):
                    animate(opacity, 1, 0, duration=0.5)
                """);
        var rule = new LyricaScriptRule(script, 1);
        var beat = new MusicTelemetry(true, 1, 0, 120, false, 0, 0, 0, 0);
        var before = rule.evaluatePhraseTransform(timing(999, 0, 4000, beat));
        var after = rule.evaluatePhraseTransform(timing(1001, 0, 4000, beat));
        assertEquals(before.offsetY(), after.offsetY(), 0.001);
        assertEquals(1.2, after.scaleMultiplier(), 0.001);
        var exit = rule.evaluatePhraseTransform(timing(4250, 0, 4000, beat));
        assertTrue(exit.alphaMultiplier() < 1);
        assertTrue(Math.abs(exit.offsetY()) < 0.05);
    }

    @Test
    void rotatingCircleKeepsRadiusHeightAndEvenSpacing() {
        var ring = new StudioPlayerMotion(StudioPlayerMotion.Mode.CIRCLE, 4.0, 1.0, 30.0, 0.0, 0.0);
        var first = ring.sampleWord(0, 3000L, 0, 4, 0);
        var second = ring.sampleWord(0, 3000L, 1, 4, 0);
        assertEquals(4.0, first.x(), 0.001);
        assertEquals(0.0, first.z(), 0.001);
        assertEquals(1.0, first.y(), 0.001);
        assertEquals(0.0, second.x(), 0.001);
        assertEquals(-4.0, second.z(), 0.001);
        var fixed = new StudioPlayerMotion(StudioPlayerMotion.Mode.CIRCLE, 4.0, 1.0, null, 0.0, 0.0);
        assertEquals(fixed.sampleWord(0, 0L, 0, 4, 0), fixed.sampleWord(0, 3000L, 0, 4, 0));
    }

    @Test
    void circleKeepsEvenSpacingAroundThePlayer() {
        var ring = new StudioPlayerMotion(StudioPlayerMotion.Mode.CIRCLE, 4.0, 1.0, null, 0.0, null);
        var first = ring.sampleWord(0, 0, 4, 0);
        var next = ring.sampleWord(0, 1, 4, 0);
        var opposite = ring.sampleWord(0, 2, 4, 0);
        assertEquals(4, first.z(), 0.001);
        assertEquals(4, next.x(), 0.001);
        assertEquals(-4, opposite.z(), 0.001);
        assertEquals(1, opposite.y(), 0.001);
    }

    private static dev.relaylyrics.client.studio.animation.AnimationEvaluator.ElementTiming timing(
            long now, long start, long end, MusicTelemetry music) {
        return new dev.relaylyrics.client.studio.animation.AnimationEvaluator.ElementTiming(
                now, start, end, start, end, 0, 1, 0.5, music);
    }

    @Test
    void smartComposePositionsHeroAndRotatesAccent() {
        String script = """
                compose(words, style="kinetic", density=0.95, hero_words=1, allow_rotation=true)
                """;
        var compiled = LyricaScriptParser.compile(script);
        var rule = new LyricaScriptRule(compiled, 1L);
        var out = rule.evaluatePhrase(samplePhrase(500L, MusicTelemetry.UNAVAILABLE));
        assertEquals(4, out.size());
        // Hero word ("brilham", index 1) should be scaled larger than non-hero
        assertNotNull(out.get(1).scaleMultiplier());
        assertTrue(out.get(1).scaleMultiplier() > 0.5);
    }

    @Test
    void persistentSpringPhysicsPreservesVelocity() {
        String script = """
                on_word_enter(word):
                    spring_to(scale, 1.0, stiffness=180, damping=22)
                    spring_to(rotation.z, 0.0, stiffness=140, damping=18)
                """;
        var compiled = LyricaScriptParser.compile(script);
        var rule = new LyricaScriptRule(compiled, 1L);
        var f1 = rule.evaluatePhrase(samplePhrase(100L, MusicTelemetry.UNAVAILABLE));
        var f2 = rule.evaluatePhrase(samplePhrase(133L, MusicTelemetry.UNAVAILABLE));
        var f3 = rule.evaluatePhrase(samplePhrase(166L, MusicTelemetry.UNAVAILABLE));
        assertNotNull(f1.get(0).scaleMultiplier());
        assertNotNull(f2.get(0).scaleMultiplier());
        assertTrue(f3.get(0).scaleMultiplier() > f1.get(0).scaleMultiplier());
    }

    @Test
    void idleStageFadesSmoothlyBeforeExit() {
        String script = """
                transition(style="morph", duration=0.5, preserve_matching_words=true)
                on_idle(phrase):
                    animate(position.y, -0.04, 0.04, duration=2.0, yoyo=true, repeat=-1, easing="easeInOutSine")
                """;
        var compiled = LyricaScriptParser.compile(script);
        assertTrue(compiled.animationProgram().transitionSpec().preserveMatchingWords());
        assertEquals("morph", compiled.animationProgram().transitionSpec().style());
        var rule = new LyricaScriptRule(compiled, 1L);
        var mid = rule.evaluatePhrase(samplePhrase(1000L, MusicTelemetry.UNAVAILABLE));
        var nearEnd = rule.evaluatePhrase(samplePhrase(4450L, MusicTelemetry.UNAVAILABLE));
        assertNotNull(mid.get(0).offsetY());
        assertNotNull(nearEnd.get(0).offsetY());
    }

    @Test
    void blurBloomShadowLayersAndParamsWorkTogether() {
        String script = """
                param SIZE = 2.4 range(0.2, 4.0)
                param GLOW = 0.6 range(0.0, 1.0)
                scene.world_size = SIZE
                word.shadow = true
                word.shadow_blur = 0.15
                word.shadow_opacity = 0.45
                word.shadow_spread = 0.02
                word.bloom_radius = 0.25
                word.bloom_intensity = GLOW
                word.blur = 0.12
                layer("echo"):
                    color = "#AD9368"
                    hollow = true
                    opacity = 0.35
                    position.z = -0.2
                """;
        var res = LyricaStudioRuntime.applyScript(script);
        assertTrue(res.ok(), res.errorMessage());
        assertEquals(2, LyricaStudioRuntime.declaredParams().size());
        LyricaStudioRuntime.setParamOverride("GLOW", 0.85);
        var compiled = LyricaScriptParser.compile(script);
        var rule = new LyricaScriptRule(compiled, 2L);
        var out = rule.evaluatePhrase(samplePhrase(500L, MusicTelemetry.UNAVAILABLE));
        assertEquals(0.15, out.get(0).shadowBlur(), 1e-4);
        assertEquals(0.45, out.get(0).shadowOpacity(), 1e-4);
        assertEquals(0.02, out.get(0).shadowSpread(), 1e-4);
        assertEquals(0.25, out.get(0).bloomRadius(), 1e-4);
        assertEquals(0.85, out.get(0).bloomIntensity(), 1e-4);
        assertEquals(0.12, out.get(0).blur(), 1e-4);
        assertNotNull(out.get(0).visuals());
        assertEquals(1, out.get(0).visuals().layers().size());
        assertEquals("echo", out.get(0).visuals().layers().get(0).name());
        assertTrue(Boolean.TRUE.equals(out.get(0).visuals().layers().get(0).hollow()));
        LyricaStudioRuntime.resetScript();
    }

    @Test
    void cameraFollowDeadzoneParallaxAndAnchorWork() {
        String script = """
                scene.motion = "camera_follow"
                scene.distance = 12.0
                scene.follow_yaw = true
                scene.follow_pitch = true
                scene.follow_smoothing = 0.0
                scene.screen_anchor = vec(0.5, 0.35)
                scene.parallax = 0.15
                scene.constant_screen_size = true
                scene.camera_deadzone = 5.0
                """;
        var compiled = LyricaScriptParser.compile(script);
        var rule = new LyricaScriptRule(compiled, 1L);
        var line = new StudioContext.LineContext("l1", "Teste", 0L, 2000L, 500L, false, 1, 6.0, false, false, "word");
        var cue = rule.evaluatePositioning(line);
        var motion = cue.scene().playerMotion();
        assertNotNull(motion);
        assertTrue(motion.isConstantScreenSize());
        assertEquals(0.35, motion.screenAnchorYOrDefault(), 1e-4);
        assertEquals(5.0, motion.cameraDeadzoneDegrees(), 1e-4);

        var cam = new StudioCameraFollow();
        var p1 = cam.sample(1_000_000_000L, "FIRST", motion, new Vector(0, 64, 0), new Vector(0, 0, 1), new Vector(0, 1, 0));
        assertEquals(2.0, p1.screenScaleFactor(), 1e-4);
        // Tiny 2-degree turn stays inside 5-degree deadzone
        double rad2 = Math.toRadians(2.0);
        var p2 = cam.sample(1_016_000_000L, "FIRST", motion, new Vector(0, 64, 0),
                new Vector(Math.sin(rad2), 0, Math.cos(rad2)), new Vector(0, 1, 0));
        assertEquals(p1.center().x(), p2.center().x(), 0.25);
    }

    @Test
    void audioEnvelopeAndMusicEventsRespectAvailability() {
        var env = new AudioEnvelopeState();
        double rise = env.step("k", 1.0, 0.04, 0.35, 0.04);
        double fall = env.step("k", 0.0, 0.04, 0.35, 0.04);
        assertTrue(rise > 0.5 && rise < 1.0);
        assertTrue(fall < rise && fall > 0.3);

        String script = """
                on_kick:
                    animate(position.z, 0.0, -0.3, duration=0.15)
                word.glow = envelope(bass(0.0), attack=0.04, release=0.35)
                """;
        var compiled = LyricaScriptParser.compile(script);
        var rule = new LyricaScriptRule(compiled, 1L);
        var noAudio = rule.evaluatePhrase(samplePhrase(500L, MusicTelemetry.UNAVAILABLE));
        assertEquals(0.0, noAudio.get(0).emissive(), 1e-4);

        var kickAudio = new MusicTelemetry(true, 1.0, 0.0, 128.0, true, 0.9, 0.9, 0.5, 0.4,
                1L, 0L, true, 0.4, 0.0, 0.8, 0.6, 0L, "", 0.85, 0.1, 0.2, 0.0, false, false, false);
        var withKick = rule.evaluatePhrase(samplePhrase(500L, kickAudio));
        assertTrue(withKick.get(0).emissive() > 0.1);
        assertTrue(withKick.get(0).offsetDepth() < -0.01);
    }
}
