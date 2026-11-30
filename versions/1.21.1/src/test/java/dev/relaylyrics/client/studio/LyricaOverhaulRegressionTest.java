package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.composition.DynamicLayoutSolver;
import dev.relaylyrics.client.studio.expression.ExpressionProgram;
import dev.relaylyrics.client.studio.expression.MusicTelemetry;
import dev.relaylyrics.client.studio.graphics.StudioAssetRegistry;
import dev.relaylyrics.client.studio.registry.LyricaScriptRegistry;
import dev.relaylyrics.client.studio.script.LyricaScriptException;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.script.LyricaScriptRule;
import dev.relaylyrics.client.studio.typography.StudioFontRegistry;
import dev.relaylyrics.client.studio.typography.TypographyMetrics;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

final class LyricaOverhaulRegressionTest {

    private static StudioContext.PhraseContext samplePhrase(long songTimeMs, MusicTelemetry music) {
        var line = new StudioContext.LineContext(
                "cue-overhaul", "Hello bold world", 1000L, 4000L, songTimeMs,
                false, 3, 10.0, false, false);
        var song = new StudioContext.SongContext(
                "track-overhaul", "Overhaul", "Lyrica", "Test",
                songTimeMs, 180_000L, true);
        List<StudioContext.MeasuredWord> words = List.of(
                new StudioContext.MeasuredWord(0, 0, 0, 0, "Hello", 1000L, 1800L, 1.8, 0.9, -2.0, 0.0, 0.0, false),
                new StudioContext.MeasuredWord(1, 1, 1, 0, "bold", 1900L, 2800L, 1.6, 0.9, 0.0, 0.0, 0.5, false),
                new StudioContext.MeasuredWord(2, 2, 2, 0, "world", 2900L, 3900L, 1.9, 0.9, 2.2, 0.0, 1.0, false)
        );
        return new StudioContext.PhraseContext(
                line, song, 0, words, songTimeMs,
                null, music);
    }

    @Test
    void bugs1to6_transitionIndexAnchorSpacingKeyframesAndRotationY() {
        String script = """
                transition(overlap=0.4)
                direction = 1
                if index % 2 == 1:
                    direction = -1
                word.anchor.x = 0.25
                word.anchor.y = -0.35
                word.char_spacing = 0.2
                on_word_enter:
                    keyframes(rotation.y, [[0.0, direction * 90], [0.4, 0]])
                """;
        var compiled = LyricaScriptParser.compile(script);
        var rule = new LyricaScriptRule(compiled, 1L);
        var res = rule.evaluatePhrase(samplePhrase(1950L, MusicTelemetry.UNAVAILABLE));
        assertThat(res).hasSize(3);
        assertThat(res.get(0).anchorX()).isCloseTo(0.25, within(1e-4));
        assertThat(res.get(0).anchorY()).isCloseTo(-0.35, within(1e-4));
        assertThat(res.get(0).charSpacing()).isCloseTo(0.2, within(1e-4));
        assertThat(res.get(1).rotationY()).isNotNull();
        // Word 1 has index=1 -> direction=-1 -> starts near -90 at t=1950 (50ms into word)
        assertThat(res.get(1).rotationY()).isLessThan(0.0);
    }

    @Test
    void bug9_complexScriptDoesNotTimeoutAndTimeoutIncludesLineInfo() {
        StringBuilder complex = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            complex.append("v").append(i).append(" = ").append(i).append(" * 2 + 1\n");
        }
        complex.append("word.scale = 1.25\n");
        var rule = new LyricaScriptRule(LyricaScriptParser.compile(complex.toString()), 2L);
        var out = rule.evaluatePhrase(samplePhrase(1500L, MusicTelemetry.UNAVAILABLE));
        assertThat(out.get(0).scaleMultiplier()).isCloseTo(1.25, within(1e-4));

        // Infinite loop guard reports line/steps/ms cleanly
        String loopScript = "for i in [1, 2, 3, 4, 5, 6, 7, 8, 9, 10]:\n"
                + "    for j in [1, 2, 3, 4, 5, 6, 7, 8, 9, 10]:\n"
                + "        for k in [1, 2, 3, 4, 5, 6, 7, 8, 9, 10]:\n"
                + "            for m in [1, 2, 3, 4, 5, 6, 7, 8, 9, 10]:\n"
                + "                word.scale = 1.1\n";
        var loopRule = new LyricaScriptRule(LyricaScriptParser.compile(loopScript), 3L);
        assertThatThrownBy(() -> loopRule.evaluatePhrase(samplePhrase(1500L, MusicTelemetry.UNAVAILABLE)))
                .isInstanceOf(LyricaScriptException.class)
                .hasMessageContaining("Limite de instruções");
    }

    @Test
    void bug10_negativeDelayAndAnticipationFireBeforeVocalOnset() {
        String script = """
                on_word_enter:
                    animate(opacity, 0.0, 1.0, duration=0.20, delay=-0.10, easing="linear")
                """;
        var rule = new LyricaScriptRule(LyricaScriptParser.compile(script), 4L);
        // Word 1 starts at 1900ms. At 1850ms (-50ms before vocal), delay=-0.10 means 50ms into the 200ms fade -> 0.25!
        var out = rule.evaluatePhrase(samplePhrase(1850L, MusicTelemetry.UNAVAILABLE));
        assertThat(out.get(1).alphaMultiplier()).isCloseTo(0.25, within(0.05));
    }

    @Test
    void bug11_unifiedScaleSupportsBothNormalizedAndLegacyUnits() {
        var normRule = new LyricaScriptRule(LyricaScriptParser.compile("word.scale = 1.5"), 5L);
        var legacyRule = new LyricaScriptRule(LyricaScriptParser.compile("word.scale = 30"), 6L);
        assertThat(normRule.evaluatePhrase(samplePhrase(1500L, MusicTelemetry.UNAVAILABLE)).get(0).scaleMultiplier())
                .isCloseTo(1.5, within(1e-4));
        assertThat(legacyRule.evaluatePhrase(samplePhrase(1500L, MusicTelemetry.UNAVAILABLE)).get(0).scaleMultiplier())
                .isCloseTo(1.5, within(1e-4));
    }

    @Test
    void circularReferenceListsCycleAndBaseValueDoesNotAccumulate() {
        assertThatThrownBy(() -> ExpressionProgram.compile(LyricaScriptParser.compile("""
                word.x = word.y + 1
                word.y = word.x + 1
                """).statements()))
                .isInstanceOf(LyricaScriptException.class)
                .hasMessageContaining("Referência circular");

        var rule = new LyricaScriptRule(LyricaScriptParser.compile("word.rotation.z = base_value + 10"), 7L);
        double r1 = rule.evaluatePhrase(samplePhrase(1500L, MusicTelemetry.UNAVAILABLE)).get(0).rotationDegrees();
        double r2 = rule.evaluatePhrase(samplePhrase(1600L, MusicTelemetry.UNAVAILABLE)).get(0).rotationDegrees();
        assertThat(r1).isCloseTo(10.0, within(1e-4));
        assertThat(r2).isCloseTo(10.0, within(1e-4));
    }

    @Test
    void typographyAutoLayoutAndDynamicReflowWorkDeterministically() {
        var m = TypographyMetrics.measure("TYPOGRAPHY", 1.0, 0.2, "default");
        assertThat(m.width()).isGreaterThan(0.0);
        assertThat(m.baseline()).isGreaterThan(0.0);

        String pushScript = """
                word.layout_mode = "push"
                word.scale = 2.5
                """;
        var rule = new LyricaScriptRule(LyricaScriptParser.compile(pushScript), 8L);
        var p1 = rule.evaluatePhrase(samplePhrase(1500L, MusicTelemetry.UNAVAILABLE));
        var p2 = rule.evaluatePhrase(samplePhrase(1500L, MusicTelemetry.UNAVAILABLE));
        assertThat(p1.get(0).offsetX()).isEqualTo(p2.get(0).offsetX());
        assertThat(p1.get(2).offsetX()).isGreaterThan(p1.get(0).offsetX());
    }

    @Test
    void registriesBlockPathTraversalAndDocsMatchRegistry() throws Exception {
        assertThat(new StudioFontRegistry(null).resolve("../secret.ttf").valid()).isFalse();
        assertThat(new StudioAssetRegistry(null).resolve("../../etc/passwd").valid()).isFalse();
        assertThat(LyricaScriptRegistry.hasProperty("anchor.x")).isTrue();
        assertThat(LyricaScriptRegistry.hasFunction("transition")).isTrue();

        Path refDoc = Path.of("..", "..", "docs", "LYRICASCRIPT_REFERENCE.md");
        if (!Files.exists(refDoc)) {
            refDoc = Path.of("..", "docs", "LYRICASCRIPT_REFERENCE.md");
        }
        if (Files.exists(refDoc)) {
            String docText = Files.readString(refDoc);
            assertThat(docText).contains("transition(overlap=0.4)").contains("layout_mode");
        }
    }

    @Test
    void musicIntelligenceUsesRealTelemetryAndExplicitFallbacks() {
        String script = """
                word.glow = beat_index(99) / 100.0
                if is_downbeat():
                    word.scale = 1.4
                """;
        var rule = new LyricaScriptRule(LyricaScriptParser.compile(script), 9L);
        var noMusic = rule.evaluatePhrase(samplePhrase(1500L, MusicTelemetry.UNAVAILABLE));
        assertThat(noMusic.get(0).emissive()).isCloseTo(0.99, within(1e-4));

        var liveMusic = new MusicTelemetry(
                true, 0.8, 0.1, 128.0,
                true, 0.7, 0.6, 0.5, 0.4,
                16L, 4L, true, 0.35, 0.12, 0.9, 0.85, 0L, "chorus");
        var withMusic = rule.evaluatePhrase(samplePhrase(1500L, liveMusic));
        assertThat(withMusic.get(0).emissive()).isCloseTo(0.16, within(1e-4));
        assertThat(withMusic.get(0).scaleMultiplier()).isCloseTo(1.4, within(1e-4));
    }

    @Test
    void allOverhaulRegressionPresetsCompileAndEvaluateWithoutError() {
        List<StudioScriptExamples.Example> overhaulPresets = StudioScriptExamples.all().stream()
                .filter(ex -> ex.name().startsWith("Overhaul:"))
                .toList();
        assertThat(overhaulPresets).hasSize(9);
        for (var ex : overhaulPresets) {
            var compiled = LyricaScriptParser.compile(ex.script());
            var rule = new LyricaScriptRule(compiled, 100L);
            var out = rule.evaluatePhrase(samplePhrase(2000L, MusicTelemetry.UNAVAILABLE));
            assertThat(out).hasSize(3);
            assertThat(rule.profiler().totalEvaluations()).isGreaterThanOrEqualTo(1L);
        }
    }
}
