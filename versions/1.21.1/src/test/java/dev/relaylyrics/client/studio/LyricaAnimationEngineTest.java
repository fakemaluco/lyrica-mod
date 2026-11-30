package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.animation.AnimationEvaluator;
import dev.relaylyrics.client.studio.animation.AnimationModels;
import dev.relaylyrics.client.studio.animation.EasingCurves;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.script.LyricaScriptRule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class LyricaAnimationEngineTest {

    @Test
    void customExitTailIncludesStaggerAndIsBounded() {
        var program = LyricaScriptParser.compile("""
                on_word_end(word):
                    animate(opacity, 1, 0, duration=0.6, stagger=0.1, easing="linear")
                """).animationProgram();
        assertTrue(program.hasExitStage());
        assertTrue(program.exitTailMillis(5, 20, 2000) >= 1000);
        assertTrue(program.exitTailMillis(1000, 5000, 2000) <= 5750);
        assertEquals(0, AnimationModels.AnimationProgram.EMPTY.exitTailMillis(5, 20, 2000));
    }

    @Test
    void absoluteEntranceDoesNotHideLastCharacterForTheEntireLine() {
        var program = LyricaScriptParser.compile("""
                on_enter:
                    animate(opacity, 0, 1, target="char", duration=0.7, stagger=0.08, easing="linear")
                """).animationProgram();
        var timing = new AnimationEvaluator.ElementTiming(999, 0, 1000, 0, 1000, 79, 80, .4);
        var result = AnimationEvaluator.applyToOverride(StudioOverrides.PieceOverride.EMPTY, program,
                AnimationModels.Scope.CHAR, timing);
        assertTrue(result.alphaMultiplier() > .95);
    }

    @Test
    void reversedStaggerUsesCharacterCountAndElementTimeUsesActualDuration() {
        var program = LyricaScriptParser.compile("""
                on_enter:
                    animate(opacity, 0, 1, target="char", duration=0.5, stagger=0.1, stagger_order="reverse", time_base="element", easing="linear")
                """).animationProgram();
        for (long span : new long[]{400, 1000}) {
            for (int index = 0; index < 3; index++) {
                var timing = new AnimationEvaluator.ElementTiming(1000 + span / 4, 0, 4000,
                        1000, 1000 + span, index, 3, .4);
                var sample = AnimationEvaluator.applyToOverride(StudioOverrides.PieceOverride.EMPTY, program,
                        AnimationModels.Scope.CHAR, timing);
                assertEquals(.1 + .2 * index, sample.alphaMultiplier(), 1e-6);
            }
        }
    }

    @Test
    void idleWeightIsAppliedOnceAndAxisScaleFadesWithTheOtherTransforms() {
        var program = LyricaScriptParser.compile("""
                on_idle:
                    animate(position.x, 4, 4, blend="additive")
                    animate(scale.x, 3, 3, blend="multiply")
                """).animationProgram();
        var timing = new AnimationEvaluator.ElementTiming(1200, 0, 1000, 0, 1000, 0, 1, .4);
        var sample = AnimationEvaluator.applyToOverride(StudioOverrides.PieceOverride.EMPTY, program,
                AnimationModels.Scope.WORD, timing);
        assertEquals(2, sample.offsetX(), 1e-6);
        assertEquals(2, sample.scaleX(), 1e-6);
    }

    private static StudioContext.PhraseContext phraseAt(long songMs, long lineStart, long lineEnd, String... words) {
        var line = new StudioContext.LineContext("cue-anim", String.join(" ", words), lineStart, lineEnd, songMs, false, words.length, 6.0, false, false);
        var song = new StudioContext.SongContext("track-anim", "Track", "Artist", "Album", songMs, 180_000L, true);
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
        return new StudioContext.PhraseContext(line, song, 0, measured, songMs);
    }

    @Test
    void allEasingCurvesCubicBezierAndCustomCurveWork() {
        for (String preset : EasingCurves.PRESET_NAMES) {
            var spec = EasingCurves.EasingSpec.named(preset, 1.70158);
            assertEquals(0.0, spec.sample(0.0), 1e-4, "Start should be 0 for " + preset);
            assertEquals(1.0, spec.sample(1.0), 1e-4, "End should be 1 for " + preset);
            double mid = spec.sample(0.5);
            assertTrue(Double.isFinite(mid));
        }

        // Back curve overshoots > 1.0 before settling
        var back = EasingCurves.EasingSpec.named("easeOutBack", 2.5);
        assertTrue(back.sample(0.6) > 1.0, "easeOutBack should overshoot past 1.0");

        // Cubic bezier
        var bz = EasingCurves.EasingSpec.cubicBezier(0.25, 0.1, 0.25, 1.0);
        assertEquals(0.0, bz.sample(0.0), 1e-6);
        assertEquals(1.0, bz.sample(1.0), 1e-6);
        assertTrue(bz.sample(0.5) > 0.7);

        // Custom curve
        var custom = EasingCurves.EasingSpec.customPoints(List.of(
                new double[]{0.0, 0.0}, new double[]{0.5, 0.8}, new double[]{1.0, 1.0}));
        assertEquals(0.8, custom.sample(0.5), 1e-6);
    }

    @Test
    void enterActiveExitStagesAndAllAnimatableProperties() {
        String script = """
                transition(overlap=0.4)

                on_enter:
                    animate(scale, 0.2, 1.0, duration=0.4, easing="easeOutBack")
                    animate(scale.x, 0.5, 1.0, duration=0.4)
                    animate(scale.y, 1.5, 1.0, duration=0.4)
                    animate(scale.z, 0.8, 1.0, duration=0.4)
                    animate(opacity, 0.0, 1.0, duration=0.2)
                    animate(rotation.x, -30, 0, duration=0.4)
                    animate(rotation.y, 30, 0, duration=0.4)
                    animate(rotation.z, -20, 0, duration=0.4)
                    animate(color, "#FF0000", "#00FF00", duration=0.4)
                    animate(glow, 1.0, 0.2, duration=0.4)
                    animate(char_spacing, 1.0, 0.0, duration=0.4)
                    animate(anchor.x, -0.5, 0.0, duration=0.4)
                    animate(anchor.y, 0.5, 0.0, duration=0.4)

                on_exit:
                    animate(position.y, 0, 2, duration=0.3, relative=true)
                    animate(opacity, 1, 0, duration=0.3)
                """;
        var compiled = LyricaScriptParser.compile(script);
        assertFalse(compiled.animationProgram().isEmpty());
        assertTrue(compiled.animationProgram().hasExitStage());
        assertEquals(0.4, compiled.animationProgram().transitionOverlapSec(), 1e-6);

        var rule = new LyricaScriptRule(compiled, 1L);

        // At enter start (1000ms)
        var startOv = rule.evaluatePhrase(phraseAt(1000L, 1000L, 3000L, "hello")).get(0);
        assertEquals(0.2, startOv.scaleMultiplier(), 1e-4);
        assertEquals(0.0, startOv.alphaMultiplier(), 1e-4);
        assertEquals(-20.0, startOv.rotationDegrees(), 1e-4);
        assertEquals(0xFF0000, startOv.faceColor());
        assertEquals(1.0, startOv.emissive(), 1e-4);
        assertEquals(1.0, startOv.charSpacing(), 1e-4);
        assertEquals(-0.5, startOv.anchorX(), 1e-4);

        // At exit midpoint (3150ms = 0.15s after lineEnd 3000ms)
        var exitOv = rule.evaluatePhrase(phraseAt(3150L, 1000L, 3000L, "hello")).get(0);
        assertTrue(exitOv.offsetY() > 0.1, "Exit should move position.y upward");
        assertTrue(exitOv.alphaMultiplier() < 0.8, "Exit should fade opacity");
    }

    @Test
    void sequentialKeyframesDelayStaggerRepeatYoyoAndMusicRelative() {
        String script = """
                on_enter:
                    sequence:
                        animate(position.x, 0, 1, duration=0.2, stagger=0.1)
                        animate(position.y, 0, 2, duration=0.2, stagger=0.1)
                    keyframes(opacity, [[0.0, 0.0], [0.5, 1.0, "linear"], [1.0, 0.5]], music_relative=true)

                on_active:
                    animate(scale, 1.0, 1.5, duration=0.5, repeat=2, yoyo=true, easing="linear")
                """;
        var compiled = LyricaScriptParser.compile(script);
        var rule = new LyricaScriptRule(compiled, 1L);

        // Word 1 has stagger 0.1s -> at t=1150ms (0.15s), word 0 is at 0.15s, word 1 is at 0.05s
        var ovs = rule.evaluatePhrase(phraseAt(1150L, 1000L, 3000L, "one", "two"));
        assertTrue(ovs.get(0).offsetX() > ovs.get(1).offsetX(), "Stagger should delay second word");
        // Sequence second track hasn't started yet at 0.15s (starts at 0.2s)
        assertEquals(0.0, ovs.get(0).offsetY(), 1e-4);

        // At 0.3s (1300ms), second track in sequence is halfway (0.1s of 0.2s)
        var ovSeq = rule.evaluatePhrase(phraseAt(1300L, 1000L, 3000L, "one", "two"));
        assertTrue(ovSeq.get(0).offsetY() > 0.5);

        // Music relative opacity at 50% of line (2000ms) should be 1.0
        var ovMid = rule.evaluatePhrase(phraseAt(2000L, 1000L, 3000L, "one", "two"));
        assertEquals(1.0, ovMid.get(0).alphaMultiplier(), 1e-4);

        // Active yoyo: at 1750ms (0.75s elapsed = 0.25s into reverse cycle), scale should be ~1.25
        assertEquals(1.25, ovs.get(0).scaleMultiplier() > 0 ? rule.evaluatePhrase(phraseAt(1750L, 1000L, 3000L, "one")).get(0).scaleMultiplier() : 0.0, 0.05);
    }

    @Test
    void charScopeAndPlaybackDeterminismOnPauseSeekAndTrackSwitch() {
        String script = """
                on_enter(char):
                    animate(position.y, -1.0, 0.0, duration=0.4, easing="easeOutCubic", stagger=0.05)
                    animate(opacity, 0.0, 1.0, duration=0.4, stagger=0.05)
                """;
        var compiled = LyricaScriptParser.compile(script);
        assertTrue(compiled.animationProgram().hasCharScope());

        var timing0 = new AnimationEvaluator.ElementTiming(1100L, 1000L, 3000L, 1000L, 2000L, 0, 3, 0.0);
        var timing2 = new AnimationEvaluator.ElementTiming(1100L, 1000L, 3000L, 1000L, 2000L, 2, 3, 0.0);

        var c0 = AnimationEvaluator.applyToOverride(StudioOverrides.PieceOverride.EMPTY, compiled.animationProgram(), AnimationModels.Scope.CHAR, timing0);
        var c2 = AnimationEvaluator.applyToOverride(StudioOverrides.PieceOverride.EMPTY, compiled.animationProgram(), AnimationModels.Scope.CHAR, timing2);
        assertTrue(c0.offsetY() > c2.offsetY(), "Char 0 should be further along than staggered Char 2");

        // Determinism on pause / seek backward / seek forward: identical songTimeMillis gives identical result
        var c0Repeat = AnimationEvaluator.applyToOverride(StudioOverrides.PieceOverride.EMPTY, compiled.animationProgram(), AnimationModels.Scope.CHAR, timing0);
        assertEquals(c0, c0Repeat);
    }

    @Test
    void allExamplesIncludingAnimationsCompileAndEvaluate() {
        var ctx = phraseAt(1500L, 1000L, 3000L, "Lyrica", "Studio", "Rocks");
        for (var ex : StudioScriptExamples.all()) {
            var compiled = LyricaScriptParser.compile(ex.script());
            var rule = new LyricaScriptRule(compiled, 1L);
            var res = rule.evaluatePhrase(ctx);
            assertNotNull(res);
            assertEquals(3, res.size(), "Example " + ex.name() + " should return 3 word overrides");
        }
    }
}
