package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.composition.PhraseCompositionSolver;
import dev.relaylyrics.client.studio.composition.WordLayoutState;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.script.LyricaScriptRule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

final class LyricaCompositionTest {

    @AfterEach
    void cleanup() {
        LyricaStudioRuntime.resetScript();
    }

    private static StudioContext.PhraseContext samplePhrase(List<StudioContext.MeasuredWord> words) {
        var line = new StudioContext.LineContext(
                "cue-comp", "Sample phrase", 1000L, 6000L, 2500L,
                false, words.size(), 10.0, false, false);
        var song = new StudioContext.SongContext(
                "track-comp", "Test Song", "Tester", "Album", 2500L, 180_000L, true);
        return new StudioContext.PhraseContext(line, song, 0, words, 2500L);
    }

    private static StudioContext.MeasuredWord word(int index, String text, double baseWidth, double baseX) {
        return new StudioContext.MeasuredWord(
                index, index, index, 0, text,
                1000L + index * 500L, 1500L + index * 500L,
                baseWidth, 1.0, baseX, 0.0, index / 4.0, false);
    }

    @Test
    void executesFirstUserExampleWithBesideAndRotationInheritance() {
        String script = """
                if word.index == 0:
                    word.scale = 60
                    word.rotation = 15
                    word.position = center()
                if previous.exists:
                    if previous.scale >= 50 and word.length <= 3:
                        word.scale = previous.scale * 0.5
                        word.position = beside(previous, "right")
                        word.rotation = previous.rotation
                """;
        var compiled = LyricaScriptParser.compile(script);
        var phrase = samplePhrase(List.of(
                word(0, "SUPER", 3.0, -1.5),
                word(1, "on", 1.1, 1.5)));

        var result = PhraseCompositionSolver.solve(compiled, phrase);
        assertThat(result.overrides()).hasSize(2);
        assertThat(result.finalStates().get(1).scale).isCloseTo(30.0, within(0.001));
        assertThat(result.finalStates().get(1).rotZ).isCloseTo(15.0, within(0.001));
        assertThat(result.finalStates().get(1).x).isGreaterThan(result.finalStates().get(0).x);
        assertThat(result.finalStates().get(0).bounds().overlaps2D(result.finalStates().get(1).bounds(), 0.05)).isFalse();
    }

    @Test
    void executesLookaheadSizingBeforePositioningWithAboveNext() {
        String script = """
                if word.length >= 7:
                    word.scale = random(40, 60)
                    word.position = center()
                else:
                    word.scale = random(15, 25)
                    if next.exists and next.length >= 7:
                        word.position = above(next)
                """;
        var compiled = LyricaScriptParser.compile(script);
        var phrase = samplePhrase(List.of(
                word(0, "the", 1.2, -2.0),
                word(1, "wonderful", 4.2, 2.0)));

        var r1 = PhraseCompositionSolver.solve(compiled, phrase);
        var r2 = PhraseCompositionSolver.solve(compiled, phrase);

        WordLayoutState small = r1.finalStates().get(0);
        WordLayoutState big = r1.finalStates().get(1);
        assertThat(big.scale).isBetween(40.0, 60.0);
        assertThat(small.scale).isBetween(15.0, 25.0);
        // Placed above the scaled bounds of `next`
        assertThat(small.bounds().minY()).isGreaterThanOrEqualTo(big.bounds().maxY());
        // Stable across frames
        assertThat(r1.overrides()).isEqualTo(r2.overrides());
    }

    @Test
    void usesRealMeasuredGlyphWidthRatherThanCharacterCount() {
        String script = """
                if previous.exists:
                    word.position = beside(previous, "right")
                else:
                    word.position = center()
                """;
        var compiled = LyricaScriptParser.compile(script);

        var narrow = PhraseCompositionSolver.solve(compiled, samplePhrase(List.of(
                word(0, "iiii", 1.0, 0.0),
                word(1, "end", 1.2, 2.0))));
        var wide = PhraseCompositionSolver.solve(compiled, samplePhrase(List.of(
                word(0, "WWWW", 4.0, 0.0),
                word(1, "end", 1.2, 2.0))));

        double narrowGap = narrow.finalStates().get(1).x - narrow.finalStates().get(0).x;
        double wideGap = wide.finalStates().get(1).x - wide.finalStates().get(0).x;
        assertThat(wideGap).isGreaterThan(narrowGap + 1.0);
        assertThat(narrow.finalStates().get(0).baseWidth).isEqualTo(1.0);
        assertThat(wide.finalStates().get(0).bounds().width()).isGreaterThan(narrow.finalStates().get(0).bounds().width());
    }

    @Test
    void detectsAndResolvesCircularDependenciesDeterministically() {
        String script = """
                if word.index == 0:
                    word.priority = 10
                    word.position = above(next)
                else:
                    word.priority = 1
                    word.position = below(previous)
                """;
        var compiled = LyricaScriptParser.compile(script);
        var phrase = samplePhrase(List.of(
                word(0, "Alpha", 2.0, -1.0),
                word(1, "Omega", 2.0, 1.0)));

        var result = PhraseCompositionSolver.solve(compiled, phrase);
        assertThat(result.cyclesResolved()).isGreaterThanOrEqualTo(1);
        assertThat(result.finalStates().get(0).bounds().overlaps2D(result.finalStates().get(1).bounds(), 0.05)).isFalse();
    }

    @Test
    void resolvesOverlapsRespectingPriorityAndMinimumSpacing() {
        String script = """
                word.spacing = 0.30
                if word.index == 0:
                    word.priority = 10
                    word.position = center()
                else:
                    word.priority = 1
                    word.position = center()
                """;
        var compiled = LyricaScriptParser.compile(script);
        var phrase = samplePhrase(List.of(
                word(0, "Anchor", 2.5, -1.0),
                word(1, "Follower", 2.5, 1.0)));

        var result = PhraseCompositionSolver.solve(compiled, phrase);
        assertThat(result.overlapsResolved()).isGreaterThanOrEqualTo(1);
        assertThat(result.finalStates().get(0).bounds().overlaps2D(result.finalStates().get(1).bounds(), 0.29)).isFalse();
    }

    @Test
    void supportsAllCompositionHelpers3DRotationAndExamples() {
        String script = """
                group("hero")
                word.avoid_overlap = true
                if word.index == 0:
                    word.priority = 10
                    word.position = center()
                    word.rotation = vec(5, -10, 8)
                elif word.index == 1:
                    word.position = align_edges(words[0], "left")
                elif word.index == 2:
                    word.position = stack(words[0], "down")
                elif word.index == 3:
                    word.position = small_block(words[0], 3.5)
                elif word.index == 4:
                    word.position = distribute_around(words[0])
                elif word.index == 5:
                    word.position = behind(words[0])
                else:
                    word.position = fill_space(words[0])
                """;
        var compiled = LyricaScriptParser.compile(script);
        var phrase = samplePhrase(List.of(
                word(0, "HERO", 2.8, 0),
                word(1, "one", 1.2, 0),
                word(2, "two", 1.2, 0),
                word(3, "a", 0.6, 0),
                word(4, "b", 0.6, 0),
                word(5, "shadow", 2.2, 0),
                word(6, "tail", 1.4, 0)));

        var result = PhraseCompositionSolver.solve(compiled, phrase);
        assertThat(result.overrides()).hasSize(7);
        assertThat(result.overrides().get(0).rotationX()).isEqualTo(5.0);
        assertThat(result.overrides().get(0).rotationY()).isEqualTo(-10.0);
        assertThat(result.overrides().get(0).rotationDegrees()).isEqualTo(8.0);
        assertThat(result.overrides().get(5).offsetDepth()).isLessThan(0.0);

        // Verify all shipped StudioScriptExamples compile, run, and cache cleanly
        for (var ex : StudioScriptExamples.all()) {
            assertThat(LyricaStudioRuntime.applyScript(ex.script()).ok()).isTrue();
            var rule = (LyricaScriptRule) LyricaStudioRuntime.engine().ruleSet().positioning().getFirst();
            var out = LyricaStudioRuntime.engine().evaluatePhrase(true, phrase);
            assertThat(out).hasSize(phrase.words().size());
            assertThat(rule.phraseCacheSize()).as(ex.name()).isEqualTo(rule.compiled().readsDynamicTime() ? 0 : 1);
        }
    }

    @Test
    void wordStateReevaluatesAtTheNextWordInTheSamePhrase() {
        var speech = samplePhrase(List.of(word(0, "first", 1.2, -1), word(1, "second", 1.2, 1)));
        var compiled = LyricaScriptParser.compile("""
                word.color = "#808080"
                if word.state == "active":
                    word.color = "#00FF00"
                """);
        var rule = new LyricaScriptRule(compiled, 1L);
        var first = new StudioContext.PhraseContext(speech.line(), speech.song(), 0, speech.words(), 1250L);
        var second = new StudioContext.PhraseContext(speech.line(), speech.song(), 0, speech.words(), 1750L);
        assertThat(rule.evaluatePhrase(first)).extracting(StudioOverrides.PieceOverride::faceColor)
                .containsExactly(0x00FF00, 0x808080);
        assertThat(rule.evaluatePhrase(second)).extracting(StudioOverrides.PieceOverride::faceColor)
                .containsExactly(0x808080, 0x00FF00);
    }

    @Test
    void phraseRuntimeErrorTripsFallbackPreservingOriginalLayout() {
        assertThat(LyricaStudioRuntime.applyScript("word.x = 1 / 0\n").ok()).isTrue();
        var phrase = samplePhrase(List.of(word(0, "boom", 1.5, 0.0)));
        var out = LyricaStudioRuntime.engine().evaluatePhrase(true, phrase);
        assertThat(out).isEmpty();
        assertThat(LyricaStudioRuntime.engine().isFallbackActive()).isTrue();
        assertThat(LyricaStudioRuntime.engine().status(true).lastError()).contains("phrase");
    }

    @Test
    void reflowsScaleWithoutPositionAndSupportsLookaheadScaleAndExtraBuiltins() {
        String scaleOnly = """
                if word.length >= 8:
                    word.scale = 50
                else:
                    word.scale = 20
                """;
        var compiledScale = LyricaScriptParser.compile(scaleOnly);
        var phrase = samplePhrase(List.of(
                word(0, "This", 1.5, -3.0),
                word(1, "extraordinary", 4.5, 0.0),
                word(2, "day", 1.3, 3.0)));
        var resScale = PhraseCompositionSolver.solve(compiledScale, phrase);
        assertThat(resScale.finalStates().get(0).bounds().overlaps2D(resScale.finalStates().get(1).bounds(), 0.15)).isFalse();
        assertThat(resScale.finalStates().get(1).bounds().overlaps2D(resScale.finalStates().get(2).bounds(), 0.15)).isFalse();

        String lookaheadScale = """
                if word.length >= 8:
                    word.scale = 60
                elif next.exists and next.scale >= 50:
                    word.scale = next.scale * 0.5
                """;
        var resLookahead = PhraseCompositionSolver.solve(LyricaScriptParser.compile(lookaheadScale), phrase);
        assertThat(resLookahead.finalStates().get(0).scale).isCloseTo(30.0, within(0.001));

        String helpers = """
                if contains(lower(word.text), "extra") and starts_with(upper(word.text), "EX"):
                    word.scale = floor(35.8) + ceil(0.2) + round(sqrt(4)) + round(sin(0) + cos(0))

                elif ends_with(word.text, "ay"):
                    word.bold = true
                """;
        var resHelpers = PhraseCompositionSolver.solve(LyricaScriptParser.compile(helpers), phrase);
        assertThat(resHelpers.finalStates().get(1).scale).isCloseTo(39.0, within(0.001));
        assertThat(resHelpers.finalStates().get(2).bold).isTrue();
    }
}
