package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.composition.PhraseCompositionSolver;
import dev.relaylyrics.client.studio.composition.WordLayoutState;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class StudioPhraseLayoutTest {
    @Test void autoLayoutFitsShortAndLongPhrasesWithoutOverlaps() {
        for (int count : List.of(1, 3, 6, 11, 24)) {
            var words = solve("auto_layout(words, width=7, height=5, gap=0.16, align='left')", count);
            double width = words.stream().mapToDouble(w -> w.bounds().maxX()).max().orElseThrow()
                    - words.stream().mapToDouble(w -> w.bounds().minX()).min().orElseThrow();
            double height = words.stream().mapToDouble(w -> w.bounds().maxY()).max().orElseThrow()
                    - words.stream().mapToDouble(w -> w.bounds().minY()).min().orElseThrow();
            assertThat(width).isLessThanOrEqualTo(7.001);
            assertThat(height).isLessThanOrEqualTo(5.001);
            for (int i = 0; i < words.size(); i++) {
                for (int j = i + 1; j < words.size(); j++) {
                    assertThat(words.get(i).bounds().overlaps2D(words.get(j).bounds(), 0.01))
                            .as("phrase of %s words, pair %s/%s", count, i, j).isFalse();
                }
            }
        }
    }

    @Test void balancesTheRequestedRowsWithoutReorderingTheWords() {
        var words = solve("auto_layout(words, width=7, height=5, rows=3)", 6);
        assertThat(words.stream().map(w -> Math.round(w.bounds().minY() * 1000)).distinct().count()).isEqualTo(3);
        for (int i = 1; i < words.size(); i++) {
            var before = words.get(i - 1).bounds();
            var after = words.get(i).bounds();
            assertThat(after.minY() <= before.minY() + 1e-8).isTrue();
            if (Math.abs(after.minY() - before.minY()) < 1e-8)
                assertThat(after.minX()).isGreaterThan(before.maxX());
        }
    }

    @Test void gridUsesColumnsAndJustifyUsesItsAvailableWidth() {
        var grid = solve("grid(words, 3, width=8, gap=0.2)", 7);
        assertThat(grid.get(0).bounds().centerX()).isCloseTo(grid.get(3).bounds().centerX(), within(1e-8));
        assertThat(grid.get(3).y).isLessThan(grid.get(0).y);
        var row = solve("justify(words, width=8, gap=0.2)", 3);
        assertThat(row.get(2).bounds().maxX() - row.get(0).bounds().minX()).isCloseTo(8.0, within(1e-8));
        assertThat(row.get(0).bounds().minY()).isCloseTo(row.get(2).bounds().minY(), within(1e-8));
    }

    @Test void matchesDimensionsAndTranslatesWholeGroupOnce() {
        var matched = solve("if previous.exists:\n    fit_width(previous)", 2);
        assertThat(matched.get(1).bounds().width()).isCloseTo(matched.get(0).bounds().width(), within(1e-8));
        var packed = solve("pack(words, width=5)", 3);
        var moved = solve("pack(words, width=5)\ngroup_transform(group(words), vec(2, 0, 0))", 3);
        for (int i = 0; i < packed.size(); i++)
            assertThat(moved.get(i).x - packed.get(i).x).isCloseTo(2.0, within(1e-8));
    }

    @Test void measuresAndFitsAgainstLineBoxes() {
        var words = solve("""
                if index == 0:
                    word.scale = 1.5
                else:
                    fit_height(previous)
                    fit_box(2.6, 1.5)
                word.position = vec(index * 5, 0, 0)
                """, 2);
        assertThat(words.get(1).bounds().height()).isCloseTo(words.get(0).bounds().height(), within(1e-8));
        assertThat(words.get(1).bounds().width()).isLessThanOrEqualTo(2.6);
        var spaced = solve("""
                word.position = vec(0, 0, 0)
                avoid_overlap(0.4)
                """, 2);
        assertThat(spaced.get(0).bounds().overlaps2D(spaced.get(1).bounds(), 0.39)).isFalse();
    }

    @Test void measuresFontAdvancesAndAlignsTheActualBoxEdges() {
        var words = solve("""
                if previous.exists:
                    word.position = above(previous, 0.5)
                    align_edges()
                    if measure_text().x > measure_text(previous).x:
                        word.color = "#00FF99"
                """, 2);
        assertThat(words.get(1).bounds().minX()).isCloseTo(words.get(0).bounds().minX(), within(1e-8));
        assertThat(words.get(1).faceColor).isEqualTo(0x00FF99);
        assertThat(words.get(1).bounds().minY() - words.get(0).bounds().maxY()).isCloseTo(.5, within(1e-8));
    }

    @Test void compactComposeSupportsExactContactAndAlignsExtremeSizedWords() {
        for (double gap : List.of(0.0, 0.005, 0.015, 0.14)) {
            var words = solve("""
                    word.scale = 2.2
                    if index %% 2 == 1:
                        word.scale = 0.16
                    compose(words, style="compact", width=5, height=5, rows=3, align="left", hero_words=0, negative_space=0, density=1, gap=%s)
                    """.formatted(gap), 5);
            var a = words.get(0).bounds();
            var b = words.get(1).bounds();
            var c = words.get(2).bounds();
            assertThat(a.minX()).isCloseTo(c.minX(), within(1e-8));
            assertThat(a.minY()).isCloseTo(b.minY(), within(1e-8));
            assertThat(b.minX() - a.maxX()).isCloseTo(gap, within(1e-7));
            assertThat(a.minY() - c.maxY()).isCloseTo(gap, within(1e-7));
            assertThat(a.height()).isGreaterThan(b.height() * 5);
        }
    }

    @Test void composeFitsOneLongWordAndKeepsSpacingAtTheMinimumScale() {
        var single = solve("word.scale=4\ncompose(words, width=1, height=1, gap=0)", 1);
        assertThat(single.getFirst().bounds().width()).isLessThanOrEqualTo(1.000001);
        var cramped = solve("word.scale=4\ncompose(words, width=1, height=0.5, gap=0)", 12);
        for (int i = 0; i < cramped.size(); i++) {
            for (int j = i + 1; j < cramped.size(); j++) {
                var a = cramped.get(i).bounds();
                var b = cramped.get(j).bounds();
                double overlapX = Math.min(a.maxX(), b.maxX()) - Math.max(a.minX(), b.minX());
                double overlapY = Math.min(a.maxY(), b.maxY()) - Math.max(a.minY(), b.minY());
                assertThat(overlapX <= 1e-8 || overlapY <= 1e-8).isTrue();
            }
        }
    }

    private static List<WordLayoutState> solve(String script, int count) {
        var line = new StudioContext.LineContext("poster", "poster", 0, 5000, 100,
                false, count, 8, true, false);
        var words = IntStream.range(0, count).mapToObj(i -> new StudioContext.MeasuredWord(
                i, i, i, 0, "word-" + i, i * 200L, (i + 1) * 200L,
                .8 + (i % 4) * .6, 1, i * 3.0, 0, (double) i / count, false)).toList();
        var phrase = new StudioContext.PhraseContext(line, StudioContext.SongContext.EMPTY, 0, words, 100);
        return PhraseCompositionSolver.solve(LyricaScriptParser.compile(script), phrase).finalStates();
    }
}
