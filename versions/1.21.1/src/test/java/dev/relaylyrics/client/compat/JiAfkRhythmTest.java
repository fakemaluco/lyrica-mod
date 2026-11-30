package dev.relaylyrics.client.compat;

import dev.relaylyrics.client.rhythm.MusicRhythm.Pulse;
import dev.relaylyrics.client.rhythm.OsuBeatmap;
import dev.relaylyrics.protocol.lyrics.LyricLine;
import dev.relaylyrics.protocol.lyrics.LyricsDocument;
import dev.relaylyrics.protocol.lyrics.ParentheticalBackingVocals;
import dev.relaylyrics.protocol.lyrics.TimedWord;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JiAfkRhythmTest {
    @Test void cutsOnceAtTheRequestedBarAndRelocksAfterASeek() {
        var cuts = new JiAfkRhythm.Cuts();
        assertFalse(cuts.crossed(new Pulse(1, 15, 3, 480_000_000, 500_000_000), 4));
        var boundary = new Pulse(1, 16, 4, 220_000_000, 500_000_000);
        assertTrue(cuts.crossed(boundary, 4));
        assertFalse(cuts.crossed(boundary, 4));
        // Transient null pulse does not wipe group tracking; next bar group still triggers cleanly.
        assertFalse(cuts.crossed(null, 4));
        assertTrue(cuts.crossed(new Pulse(1, 32, 8, 200_000_000, 500_000_000), 4));
        assertFalse(cuts.crossed(new Pulse(2, 32, 8, 30_000_000, 500_000_000), 4));
    }

    @Test void mapPreservesMeterAndBarBoundariesAcrossTempoChanges() {
        var map = OsuBeatmap.parse("""
                [Metadata]
                Title: Test
                Artist: Test
                [TimingPoints]
                0,500,3,0,0,100,1,0
                3000,400,4,0,0,100,1,0
                """);
        assertEquals(1, map.meter(2999, 0).bar());
        assertEquals(2, map.meter(3000, 0).bar());
        assertEquals(3, map.meter(4600, 0).bar());
        assertEquals(10, map.meter(4600, 0).beat());
        assertEquals(5, map.meter(4600, 2).bar());
    }

    @Test void alternatesMutedColorsOnTheBeat() {
        var light = JiAfkRhythm.look(new Pulse(1, 8, 2, 80_000_000, 500_000_000), 18);
        var dark = JiAfkRhythm.look(new Pulse(1, 9, 2, 80_000_000, 500_000_000), 18);
        assertEquals(0xFFFFFF, light.tint() & 0xFFFFFF);
        assertEquals(0, dark.tint() & 0xFFFFFF);
        assertTrue(light.tint() >>> 24 < 47);
        assertEquals(0xFFFFFFFF, dark.text());
    }

    @Test void aNewWordStartsItsOwnEntranceWithoutMovingThePreviousWord() {
        var line = new LyricLine(1000, 2200, "hello world", List.of(
                new TimedWord(1040, 1080, "hel"), new TimedWord(1080, 1160, "lo", true),
                new TimedWord(1160, 1650, "world")), "lead", false, null, null);
        var words = JiAfkCaptionLayout.words(line, false);
        assertEquals(List.of(new JiAfkCaptionLayout.Word("hello", 1040, List.of(
                        new JiAfkCaptionLayout.Syllable(3, 1040), new JiAfkCaptionLayout.Syllable(5, 1080)), 1160),
                new JiAfkCaptionLayout.Word("world", 1160, List.of(), 1650)), words);
        assertEquals(0, words.getFirst().visibleAt(1039));
        assertEquals(3, words.getFirst().visibleAt(1040));
        assertEquals(3, words.getFirst().visibleAt(1079));
        assertEquals(5, words.getFirst().visibleAt(1080));
        assertEquals(0f, JiAfkCaptionLayout.entrance(words, 0, 1160));
        assertEquals(1f, JiAfkCaptionLayout.entrance(words, 1, 1160));
        assertEquals(0f, JiAfkCaptionLayout.entrance(words, 1, 1400));
    }

    @Test void incompleteTimingStillRevealsTheWholeLineAndWrapsLongCaptions() {
        var line = new LyricLine(1000, 2200, "the whole phrase", List.of(new TimedWord(1000, 1150, "the")),
                "lead", false, null, null);
        var words = JiAfkCaptionLayout.words(line, false);
        assertEquals(List.of("the", "whole", "phrase"), words.stream().map(JiAfkCaptionLayout.Word::text).toList());
        assertTrue(words.getLast().startMillis() > words.getFirst().startMillis());
        var layout = JiAfkCaptionLayout.fit(words, text -> 8 * text.length(), 100, 100);
        assertEquals(words.size(), layout.rows().getLast().end());
        assertTrue(layout.rows().size() > 1);
    }

    @Test void preservesAdlibBeatsAndKeepsLeadVisibleWhileBackingSings() {
        var source = new LyricsDocument(List.of(new LyricLine(1000, 3000, "stay ah-ah oh", List.of(
                new TimedWord(1035, 1400, "stay"), new TimedWord(1810, 2100, "ah-"),
                new TimedWord(2100, 2400, "ah", true), new TimedWord(2450, 2800, "oh")),
                "lead", false, null, null)));
        var timeline = JiAfkCaptionLayout.timeline(source, false);
        assertEquals(List.of(new JiAfkCaptionLayout.Word("stay", 1035, List.of(), 1400)), timeline.leadAt(1900).words());
        assertTrue(timeline.backingAt(1809).isEmpty());
        assertEquals(List.of(1810L, 2100L, 2450L), timeline.backingAt(1810).getFirst().words().stream()
                .map(JiAfkCaptionLayout.Word::startMillis).toList());
    }

    @Test void explicitBackingCanOutlastTheLead() {
        var lead = new LyricLine(1000, 2000, "stay here", List.of(), "lead", false, null, null);
        var backing = new LyricLine(1900, 2500, "sing again", List.of(), "back", true, null, null);
        var timeline = JiAfkCaptionLayout.timeline(new LyricsDocument(List.of(lead, backing)), false);
        assertNotNull(timeline.leadAt(2300));
        assertEquals(1, timeline.backingAt(2300).size());
        assertTrue(timeline.backingAt(2500).isEmpty());
    }

    @Test void lineSyncedParentheticalBackingFollowsItsPositionInTheWrittenLine() {
        var line = new LyricLine(1000, 3000, "stay here (ah ah)", List.of(), "lead", false, null, null);
        var source = new LyricsDocument(List.of(line));
        var display = ParentheticalBackingVocals.infer(source);
        var timeline = JiAfkCaptionLayout.timeline(display, source, false);
        assertTrue(timeline.backingAt(1000).isEmpty());
        assertEquals(List.of("ah", "ah"), timeline.backingAt(2600).getFirst().words().stream()
                .map(JiAfkCaptionLayout.Word::text).toList());
        assertNotNull(timeline.leadAt(2600));
    }
}
