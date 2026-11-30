package dev.relaylyrics.client.compat;

import dev.relaylyrics.client.compat.JiAfkCaptionLayout.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class JiAfkPosterGridTest {
    private static Caption caption(long start, String... words) {
        var result = new ArrayList<Word>();
        for (int i = 0; i < words.length; i++) result.add(new Word(words[i], start + i * 200));
        return new Caption(List.copyOf(result), start, start + 900);
    }

    @Test void fourOrFiveRandomCellsNeverOverlapAndAreStableAcrossSeeks() {
        for (int seed = 0; seed < 200; seed++) for (int count : new int[]{4, 5}) {
            var cells = JiAfkPosterGrid.cells(count, seed);
            assertEquals(cells, JiAfkPosterGrid.cells(count, seed));
            for (int i = 0; i < cells.size(); i++) {
                var a = cells.get(i);
                assertTrue(a.x() >= 0 && a.y() >= 0 && a.x() + a.width() <= 1 && a.y() + a.height() <= 1);
                assertTrue(a.width() > .1 && a.height() > .1);
                for (int j = i + 1; j < cells.size(); j++) {
                    var b = cells.get(j);
                    assertFalse(a.x() < b.x() + b.width() && b.x() < a.x() + a.width()
                            && a.y() < b.y() + b.height() && b.y() < a.y() + a.height());
                }
            }
        }
        var lines = new ArrayList<Caption>();
        for (int i = 0; i < 15; i++) lines.add(caption(i * 1000, "frase", "numero" + i));
        var plan = JiAfkPosterGrid.plan(new Timeline(List.copyOf(lines), List.of()));
        assertTrue(plan.pages().size() >= 3);
        var start = plan.pages().get(1).startsAt();
        assertNotNull(plan.frame(start, true).previous());
        assertEquals(0, plan.frame(start, true).progress());
        assertTrue(plan.frame(start + 80, true).progress() < .05);
        assertNotNull(plan.frame(start + 300, true).previous());
        assertNull(plan.frame(start + JiAfkPosterGrid.SLIDE_MILLIS, true).previous());
        assertNull(plan.frame(start, false).previous());
        var original = plan.frame(start + 80, true);
        plan.frame(14000, true);
        assertEquals(original, plan.frame(start + 80, true));
    }

    @Test void repeatedPhrasesAndWordsBecomeOutlineAndEchoBackingsReuseVisibleWords() {
        var first = caption(0, "Comeram", "aqui");
        var again = caption(1000, "comeram", "AQUI!");
        var backing = caption(1500, "distante");
        var echo = caption(1600, "aqui");
        var timeline = new Timeline(List.of(first, again), List.of(backing, echo));
        var page = JiAfkPosterGrid.plan(timeline).pages().getFirst();
        assertEquals(Set.of(0, 1), page.items().get(1).outline());
        assertEquals(3, page.items().size());
        assertEquals(1, page.echoes().size());
        assertEquals(0f, page.fillAmount(1, 1, 1600));
        assertEquals(.5f, page.fillAmount(1, 1, 1640));
        assertEquals(1f, page.fillAmount(1, 1, 1680));
        assertEquals(.5f, page.fillAmount(1, 1, 1750));
        assertEquals(0f, page.fillAmount(1, 1, 1820));
        assertEquals(2, JiAfkPosterGrid.similarity("Coração!", "coracao"));
        assertEquals(1, JiAfkPosterGrid.similarity("stay", "stays"));
        assertEquals(0, JiAfkPosterGrid.similarity("no", "on"));
    }

    @Test void futureWordsNeverBecomeBackingTargetsAndUnmatchedVocalsGetTheirOwnCell() {
        var lead = new Caption(List.of(new Word("agora", 0), new Word("futuro", 3000)), 0, 4000);
        var backing = caption(500, "futuro", "novo");
        var page = JiAfkPosterGrid.plan(new Timeline(List.of(lead), List.of(backing))).pages().getFirst();
        assertTrue(page.echoes().isEmpty());
        assertTrue(page.items().get(1).backing());
        assertTrue(page.items().get(1).hidden().isEmpty());
        assertFalse(page.items().get(1).outline().contains(0));
        assertNull(JiAfkPosterGrid.plan(new Timeline(List.of(), List.of())).frame(1000, true).current());
    }
}
