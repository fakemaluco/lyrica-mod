package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsPlan;
import dev.relaylyrics.client.music.WorldLyricsPresentation;
import dev.relaylyrics.client.studio.script.LyricaScriptInterpreter;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.protocol.lyrics.LyricAlignment;
import dev.relaylyrics.protocol.lyrics.LyricLine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class StudioRevealTest {
    private static final long START = 1_000L;
    private static final List<WorldLyricsPlan.Token> VOCALS = List.of(
            new WorldLyricsPlan.Token("Luz", 1100, 1300, true),
            new WorldLyricsPlan.Token("bri", 1400, 1550, true),
            new WorldLyricsPlan.Token("lha", 1550, 1700, false),
            new WorldLyricsPlan.Token("aqui", 1800, 2000, true),
            new WorldLyricsPlan.Token("de", 2100, 2200, true),
            new WorldLyricsPlan.Token("novo", 2250, 2600, true));

    @Test void fullWordsHalvesAndSyllablesUseDistinctOnsets() {
        assertThat(onsets(StudioReveal.FULL)).containsExactly(1000, 1000, 1000, 1000, 1000, 1000);
        assertThat(onsets(StudioReveal.WORDS)).containsExactly(1100, 1400, 1400, 1800, 2100, 2250);
        assertThat(onsets(StudioReveal.HALF)).containsExactly(1000, 1000, 1000, 1000, 2100, 2100);
        assertThat(onsets(StudioReveal.HALF_THEN_WORDS)).containsExactly(1000, 1000, 1000, 1000, 2100, 2250);
        assertThat(onsets(StudioReveal.SYLLABLES)).containsExactly(1100, 1400, 1550, 1800, 2100, 2250);
    }

    @Test void autoUsesWordCountAndHandlesSingleWordAndEmptyLines() {
        assertThat(StudioReveal.AUTO.schedule(VOCALS, START).mode()).isEqualTo(StudioReveal.HALF);
        assertThat(StudioReveal.AUTO.schedule(VOCALS.subList(0, 3), START).mode()).isEqualTo(StudioReveal.FULL);
        assertThat(StudioReveal.HALF.schedule(VOCALS.subList(1, 3), START).startsAt(1)).isEqualTo(START);
        var longLine = java.util.Collections.nCopies(9, VOCALS.getFirst());
        assertThat(StudioReveal.AUTO.schedule(longLine, START).mode()).isEqualTo(StudioReveal.WORDS);
        assertThat(StudioReveal.AUTO.schedule(List.of(), START).mode()).isEqualTo(StudioReveal.FULL);
    }

    @Test void resolvesScriptModesAndKeepsTheLegacyWordAlias() {
        var ctx = new StudioContext.LineContext("reveal", "Luz brilha aqui", START, 2600,
                START, false, 3, 8, false, false);
        var full = LyricaScriptInterpreter.executeCue(LyricaScriptParser.compile("""
                scene.sung_only = true
                scene.reveal = "full"
                """), ctx).scene();
        assertThat(full.studioReveal()).isEqualTo(StudioReveal.FULL);
        var legacy = LyricaScriptInterpreter.executeCue(
                LyricaScriptParser.compile("scene.reveal = 'word_by_word'"), ctx).scene();
        assertThat(legacy.studioReveal()).isNull();
        assertThat(legacy.reveal()).isEqualTo(WorldLyricsPresentation.Reveal.WORD_BY_WORD);
    }

    @Test void rendererSamplesKeepPreviousWordsAndHideFutureWords() {
        var line = new LyricLine(START, 2600, "Luz brilha aqui de novo", List.of(), "v1", false, null, null);
        var cue = WorldLyricsPresentation.demonstration(new WorldLyricsPlan.WorldLine(line, LyricAlignment.NORMAL, false),
                WorldLyricsPresentation.Composition.COEXIST);
        var window = WorldLyricsPresentation.fullPhraseWindow(VOCALS);
        var reveal = StudioReveal.WORDS.schedule(VOCALS, START);
        assertThat(WorldLyricsPresentation.sampleScriptReveal(cue, window, 0, 1600, reveal.startsAt(0), false).alpha()).isPositive();
        assertThat(WorldLyricsPresentation.sampleScriptReveal(cue, window, 2, 1600, reveal.startsAt(2), false).alpha()).isPositive();
        assertThat(WorldLyricsPresentation.sampleScriptReveal(cue, window, 3, 1600, reveal.startsAt(3), false).alpha()).isZero();
        var full = StudioReveal.FULL.schedule(VOCALS, START);
        assertThat(WorldLyricsPresentation.sampleScriptReveal(cue, window, 5, 1100, full.startsAt(5), false).alpha()).isPositive();
    }

    @Test void lineOnlyLyricsUseEstimatedWordBoundaries() {
        var line = new LyricLine(1000, 3000, "Um dois três quatro", List.of(), "v1", false, null, null);
        var tokens = WorldLyricsPlan.wordTokens(line, false);
        var words = StudioReveal.WORDS.schedule(tokens, 1000);
        assertThat(IntStream.range(0, tokens.size()).mapToLong(words::startsAt).toArray())
                .containsExactly(1000, 1500, 2000, 2500);
    }

    private static long[] onsets(StudioReveal mode) {
        var timeline = mode.schedule(VOCALS, START);
        return IntStream.range(0, VOCALS.size()).mapToLong(timeline::startsAt).toArray();
    }
}
