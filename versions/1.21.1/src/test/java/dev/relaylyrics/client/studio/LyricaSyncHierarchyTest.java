package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.script.LyricaScriptException;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.script.LyricaScriptRule;
import dev.relaylyrics.client.studio.sync.SyncHierarchy;
import dev.relaylyrics.client.studio.sync.UnicodeGraphemes;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class LyricaSyncHierarchyTest {

    private static StudioContext.PhraseContext phrase(String syncType, long songMs, long lineStart, long lineEnd, boolean realWordTiming, String... words) {
        var line = new StudioContext.LineContext("cue-sync", String.join(" ", words), lineStart, lineEnd, songMs, false, words.length, 6.0, false, false, syncType);
        var song = new StudioContext.SongContext("track-sync", "Track", "Artist", "Album", songMs, 180_000L, true, syncType);
        var measured = new java.util.ArrayList<StudioContext.MeasuredWord>(words.length);
        double x = 0;
        long span = Math.max(100L, (lineEnd - lineStart) / Math.max(1, words.length));
        for (int i = 0; i < words.length; i++) {
            long ws = realWordTiming ? lineStart + i * span : lineStart;
            long we = realWordTiming ? lineStart + (i + 1) * span : lineEnd;
            var segs = "syllable".equals(syncType)
                    ? List.of(
                            new StudioContext.SegmentSnapshot(0, words[i].substring(0, Math.max(1, words[i].length() / 2)), ws, (ws + we) / 2, true),
                            new StudioContext.SegmentSnapshot(1, words[i].substring(Math.max(1, words[i].length() / 2)), (ws + we) / 2, we, true))
                    : List.<StudioContext.SegmentSnapshot>of();
            measured.add(new StudioContext.MeasuredWord(
                    i, i, i, 0, words[i], ws, we, words[i].length() * 6.0, 9.0, x, 0.0, 0.0, false, realWordTiming, segs));
            x += words[i].length() * 6.0 + 4.0;
        }
        return new StudioContext.PhraseContext(line, song, 0, measured, songMs);
    }

    @Test
    void splitsUnicodeGraphemesAccentsAndEmojisCorrectly() {
        String text = "caf\u0065\u0301🔥👨‍👩‍👧";
        List<String> clusters = UnicodeGraphemes.split(text);
        assertEquals(6, clusters.size(), "Expected c, a, f, e+combining_acute, fire, family ZWJ");
        assertEquals("e\u0301", clusters.get(3));
        assertEquals("🔥", clusters.get(4));
        assertEquals("👨‍👩‍👧", clusters.get(5));
    }

    @Test
    void distinguishesRealTimestampsFromEstimatedCharacterTimestamps() {
        var ctx = phrase("syllable", 1200L, 1000L, 3000L, true, "hello", "world");
        var lineNode = SyncHierarchy.fromPhrase(ctx);
        assertEquals(SyncHierarchy.SyncType.SYLLABLE, lineNode.syncType());
        assertTrue(lineNode.timing().realTiming());
        assertTrue(lineNode.words().get(0).timing().realTiming());
        assertEquals(2, lineNode.words().get(0).segments().size());
        assertTrue(lineNode.words().get(0).segments().get(0).timing().realTiming());
        // Character timestamps are always estimated, never claimed as real sync
        assertFalse(lineNode.words().get(0).characters().get(0).timing().realTiming());
        assertTrue(lineNode.words().get(0).characters().get(0).timing().isEstimated());
    }

    @Test
    void userExampleWordSyncRiseAndForLoopOverCharacters() {
        String script = """
                if song.sync_type == "word":
                    word.animation = "rise"

                    for character in word.characters:
                        character.delay = character.index * 0.035
                        character.animation = "scale_in"
                else:
                    line.animation = "fade_in"
                """;
        var compiled = LyricaScriptParser.compile(script);
        var rule = new LyricaScriptRule(compiled, 1L);

        // With word sync -> rise animation moves word.y > 0 during active word
        var wordCtx = phrase("word", 1500L, 1000L, 3000L, true, "rise", "up");
        var wordOvs = rule.evaluatePhrase(wordCtx);
        assertTrue(wordOvs.get(0).offsetY() > 0.01);
        assertTrue(rule.lastSyncDirectives().hasCharacterDirectives());
        var char0 = rule.lastSyncDirectives().applyCharacter(StudioOverrides.PieceOverride.EMPTY, rule.lastSyncLine().words().get(0), 0, 1050L);
        var char3 = rule.lastSyncDirectives().applyCharacter(StudioOverrides.PieceOverride.EMPTY, rule.lastSyncLine().words().get(0), 3, 1050L);
        assertTrue(char0.scaleMultiplier() > char3.scaleMultiplier(), "Staggered character 0 should scale in before character 3");

        // With line sync -> fallback to line.animation = "fade_in"
        var lineCtx = phrase("line", 1050L, 1000L, 3000L, false, "fade", "in");
        var ruleLine = new LyricaScriptRule(compiled, 2L);
        var lineOvs = ruleLine.evaluatePhrase(lineCtx);
        assertTrue(lineOvs.get(0).alphaMultiplier() < 0.5);
    }

    @Test
    void boundedForLoopRejectsExcessiveIterations() {
        String hugeWord = "a".repeat(140);
        String script = """
                for ch in word.characters:
                    ch.delay = 0.01
                """;
        var rule = new LyricaScriptRule(LyricaScriptParser.compile(script), 1L);
        var ctx = phrase("word", 1200L, 1000L, 3000L, true, hugeWord);
        LyricaScriptException ex = assertThrows(LyricaScriptException.class, () -> rule.evaluatePhrase(ctx));
        assertEquals(LyricaScriptException.Kind.SANDBOX, ex.kind());
    }

    @Test
    void lifecycleEventsGroupingDistributionAndSeekStability() {
        String script = """
                on_line_enter:
                    animate(opacity, 0.0, 1.0, duration=0.2)
                on_word_active:
                    animate(scale, 1.0, 1.2, duration=0.3)
                on_word_end:
                    animate(opacity, 1.0, 0.5, duration=0.2)
                on_line_exit:
                    animate(position.y, 0.0, 1.0, duration=0.2, relative=true)

                groups = group_words(line.words, 2)
                if length(groups) >= 1 and word.state == "active":
                    distribute_characters(word, "arc", 1.0)
                    word.fill_style = "progressive"
                """;
        var rule = new LyricaScriptRule(LyricaScriptParser.compile(script), 1L);
        var ctxA = phrase("word", 1500L, 1000L, 3000L, true, "one", "two", "three");
        var res1 = rule.evaluatePhrase(ctxA);
        // Simulate seek backward & forward back to 1500ms: result must be identical
        rule.evaluatePhrase(phrase("word", 2800L, 1000L, 3000L, true, "one", "two", "three"));
        var res2 = rule.evaluatePhrase(ctxA);
        assertEquals(res1, res2);
    }

    @Test
    void allSyncExamplesCompileAndRunCleanly() {
        var ctx = phrase("word", 1500L, 1000L, 3000L, true, "Lyrica", "Sync", "Test");
        for (var ex : StudioScriptExamples.all()) {
            var rule = new LyricaScriptRule(LyricaScriptParser.compile(ex.script()), 1L);
            var res = rule.evaluatePhrase(ctx);
            assertNotNull(res);
            assertEquals(3, res.size(), "Example " + ex.name() + " failed");
        }
    }
}
