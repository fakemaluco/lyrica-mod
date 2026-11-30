package dev.relaylyrics.client.compat;

import dev.relaylyrics.client.compat.JiAfkCaptionLayout.Caption;
import dev.relaylyrics.client.compat.JiAfkCaptionLayout.Timeline;
import dev.relaylyrics.client.compat.JiAfkCaptionLayout.Word;
import dev.relaylyrics.protocol.lyrics.LyricLine;
import dev.relaylyrics.protocol.lyrics.LyricsDocument;
import dev.relaylyrics.protocol.lyrics.TimedWord;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JiAfkPosterTest {
    @Test void aBeatChangesOnlyTheBackdropAndAlsoWorksDuringAnInstrumental() {
        var poster = new JiAfkPoster();
        var timeline = new Timeline(List.of(caption(0, "vira")), List.of());
        var dark = draw(poster, timeline, 500, 0, true);
        var light = draw(poster, timeline, 500, 0x30FFFFFF, true);
        assertNotEquals(dark.background, light.background);
        assertEquals(dark.glyphs.stream().map(Glyph::value).toList(), light.glyphs.stream().map(Glyph::value).toList());
        assertEquals(dark.glyphs.getFirst().x(), light.glyphs.getFirst().x());
        assertEquals(dark.glyphs.getFirst().y(), light.glyphs.getFirst().y());
        var empty = draw(poster, new Timeline(List.of(), List.of()), 500, 0x30FFFFFF, true);
        assertEquals(List.of(0x30FFFFFF), empty.background);
        assertTrue(empty.glyphs.isEmpty());
    }

    @Test void aHeldSyllableIsolatesItsPhraseAndOnlyTheWholeWordEchoes() {
        var held = new LyricLine(2000, 4500, "vou sofrer agora", List.of(
                new TimedWord(2000, 2210, "vou"), new TimedWord(2300, 2750, "so"),
                new TimedWord(2750, 4000, "frer", true), new TimedWord(4010, 4490, "agora")),
                "lead", false, null, null);
        var focus = JiAfkCaptionLayout.timeline(new LyricsDocument(List.of(held)), false).leads().getFirst();
        var timeline = new Timeline(List.of(caption(0, "primeira"), caption(1000, "segunda"), focus,
                caption(4500, "próxima")), List.of());
        var pages = JiAfkPosterGrid.plan(timeline).pages();
        assertEquals(List.of(2, 1, 1), pages.stream().map(p -> p.items().size()).toList());
        assertEquals(2, pages.getFirst().cells().size());
        assertEquals(1, pages.get(1).cells().size());
        assertEquals(1, pages.get(1).focusWord());
        var poster = new JiAfkPoster();
        var firstPart = draw(poster, timeline, 2650, 0, true);
        assertTrue(firstPart.glyphs.stream().anyMatch(g -> g.value().equals("so")));
        assertTrue(firstPart.glyphs.stream().noneMatch(Glyph::outline));
        var start = draw(poster, timeline, 2900, 0, true);
        assertTrue(start.glyphs.stream().noneMatch(Glyph::outline));
        var middle = draw(poster, timeline, 3100, 0, true);
        var end = draw(poster, timeline, 3950, 0, true);
        assertEquals(1, middle.glyphs.stream().filter(Glyph::outline).count());
        assertTrue(end.glyphs.stream().filter(Glyph::outline).allMatch(g -> g.value().equals("sofrer")));
        assertTrue(end.glyphs.stream().filter(Glyph::outline).count() > middle.glyphs.stream().filter(Glyph::outline).count());
        var later = draw(poster, timeline, 3170, 0, true);
        float cameraShift = filledY(later, "sofrer") - filledY(middle, "sofrer");
        assertTrue(cameraShift < 0);
        assertEquals(cameraShift, filledY(later, "vou") - filledY(middle, "vou"), .001);
        var echo = middle.glyphs.stream().filter(Glyph::outline).findFirst().orElseThrow();
        var sameEcho = later.glyphs.stream().filter(Glyph::outline).findFirst().orElseThrow();
        assertEquals(cameraShift, sameEcho.y() - echo.y(), .001);
        assertEquals(echo.x(), middle.glyphs.stream().filter(g -> g.value().equals("vou")).findFirst().orElseThrow().x());
        assertEquals(end.glyphs, draw(poster, timeline, 3950, 0, true).glyphs);
        assertEquals(filledY(draw(poster, timeline, 3200, 0, false), "sofrer"),
                filledY(draw(poster, timeline, 3950, 0, false), "sofrer"));
    }

    @Test void estimatedTimingNeverTreatsALineAsAHeldGlyph() {
        var lead = new LyricLine(0, 6000, "isto é aproximado", List.of(), "lead", false, null, null);
        var timeline = JiAfkCaptionLayout.timeline(new LyricsDocument(List.of(lead)), false);
        assertEquals(-1, JiAfkPosterGrid.plan(timeline).pages().getFirst().focusWord());
        var parenthetical = new LyricLine(0, 12000, "um texto (eco)", List.of(), "lead", false, null, null);
        var source = new LyricsDocument(List.of(parenthetical));
        var display = dev.relaylyrics.protocol.lyrics.ParentheticalBackingVocals.infer(source);
        var inferred = JiAfkCaptionLayout.timeline(display, source, false);
        assertTrue(JiAfkPosterGrid.plan(inferred).pages().stream().allMatch(page -> page.focusWord() < 0));
    }

    private static float filledY(Recording recording, String value) {
        return recording.glyphs.stream().filter(g -> !g.outline() && g.value().equals(value)).findFirst().orElseThrow().y();
    }

    @Test void introUsesTrackMetadataAndClearsForAnInstrumentalBreak() {
        var timeline = new Timeline(List.of(caption(3000, "first"), caption(12000, "last")), List.of());
        var poster = new JiAfkPoster();
        var intro = draw(poster, timeline, 1500, 0, true);
        assertEquals(List.of("Song title", "Artist"), intro.glyphs.stream().map(Glyph::value).toList());
        assertTrue(intro.glyphs.getLast().outline());
        assertEquals(List.of("first"), draw(poster, timeline, 3400, 0, true).glyphs.stream().map(Glyph::value).toList());
        assertTrue(draw(poster, timeline, 8000, 0, true).glyphs.isEmpty());
        assertEquals(List.of("last"), draw(poster, timeline, 12400, 0, true).glyphs.stream().map(Glyph::value).toList());
    }

    @Test void returningPhrasesSwitchCompositionInDifferentSongsAndSeekReplaysTheSameGeometry() {
        for (var hook : List.of("vem", "踊ろう", "حبيبي")) {
            var timeline = new Timeline(List.of(caption(0, hook), caption(1000, "another"), caption(2000, hook)), List.of());
            var poster = new JiAfkPoster();
            var verse = draw(poster, timeline, 600, 0, true);
            var chorus = draw(poster, timeline, 2650, 0, true);
            assertTrue(verse.rectangles.isEmpty());
            assertFalse(chorus.rectangles.isEmpty());
            assertTrue(chorus.glyphs.getFirst().outline());
            assertNotEquals(verse.background, chorus.background);
            assertNotEquals(chorus.rectangles, draw(poster, timeline, 2250, 0, true).rectangles);
            assertEquals(chorus.rectangles, draw(poster, timeline, 2650, 0, true).rectangles);
            assertEquals(draw(poster, timeline, 2200, 0, false).rectangles, draw(poster, timeline, 2650, 0, false).rectangles);
        }
    }

    private static Caption caption(long start, String word) {
        return new Caption(List.of(new Word(word, start)), start, start + 900);
    }

    private static Recording draw(JiAfkPoster poster, Timeline timeline, long time, int tint, boolean animated) {
        var recording = new Recording();
        poster.draw(640, 360, timeline, time, tint, animated, "Song title", "Artist",
                "test-font", value -> value.length() * 7, recording);
        return recording;
    }

    private record Glyph(String value, float x, float y, float scale, boolean outline) { }
    private static final class Recording implements JiAfkPoster.Canvas {
        final List<Integer> background = new ArrayList<>();
        final List<Glyph> glyphs = new ArrayList<>();
        final List<List<Integer>> rectangles = new ArrayList<>();
        public void rect(int left, int top, int right, int bottom, int color) {
            assertTrue(right > left && bottom > top);
            rectangles.add(List.of(left, top, right, bottom));
        }
        public void background(int color) { background.add(color); }
        public void text(String value, float x, float y, float scale, int ink, int backdrop, boolean outline) {
            glyphs.add(new Glyph(value, x, y, scale, outline));
        }
    }
}
