package dev.relaylyrics.client.studio;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StudioCodeModelTest {
    @Test
    void highlightsColorsIndependentlyOfCommentsAndToleratesAnUnfinishedString() {
        var spans = StudioCodeModel.highlight("    word.color = \"#847CFF\" # note");
        assertTrue(spans.stream().anyMatch(span -> Integer.valueOf(0x847CFF).equals(span.swatch())));
        assertEquals(StudioCodeModel.Tone.COMMENT, spans.getLast().tone());
        assertEquals(StudioCodeModel.Tone.STRING, StudioCodeModel.highlight("word.color = \"#84").getLast().tone());
        assertTrue(StudioCodeModel.highlight("word.gradient = 'red'").stream()
                .anyMatch(span -> Integer.valueOf(0xEF4444).equals(span.swatch())));
    }

    @Test
    void completionReplacesOnlyTheTokenAndKeepsTheExistingClosingQuote() {
        String script = "scene.reveal = \"half_broken\" # note";
        int caret = script.indexOf("broken");
        var options = StudioCodeModel.suggestions(script, caret, false);
        assertEquals(List.of("half_then_words"), options.stream().map(StudioCodeModel.Suggestion::label).toList());
        var selected = options.getFirst();
        var buffer = new StudioScriptBuffer();
        buffer.setText(script);
        buffer.replaceRange(selected.start(), selected.end(), selected.insertion());
        assertEquals("scene.reveal = \"half_then_words\" # note", buffer.getText());
    }

    @Test
    void offersContextualPropertiesAndSkipsComments() {
        assertTrue(StudioCodeModel.suggestions("", 0, false).isEmpty());
        assertFalse(StudioCodeModel.suggestions("", 0, true).isEmpty());
        assertTrue(StudioCodeModel.suggestions("# word.co", 9, true).isEmpty());
        assertEquals("color", StudioCodeModel.suggestions("word.co", 7, false).getFirst().label());
        assertEquals("x", StudioCodeModel.suggestions("word.position.", 14, false).getFirst().label());
    }
}
