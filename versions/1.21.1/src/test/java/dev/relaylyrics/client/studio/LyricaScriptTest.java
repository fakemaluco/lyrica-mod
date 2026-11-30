package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.ClientPreferences;
import dev.relaylyrics.client.studio.script.LyricaScriptException;
import dev.relaylyrics.client.studio.script.LyricaScriptInterpreter;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.script.LyricaScriptRule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

final class LyricaScriptTest {

    @AfterEach
    void cleanupRuntime() {
        LyricaStudioRuntime.resetScript();
    }

    private static StudioContext.TokenContext token(
            String text, int tokenIndex, String prevText, String nextText, long songTime) {
        var line = new StudioContext.LineContext(
                "cue-42", "Hello wonderful world", 1000L, 5000L, songTime,
                false, 3, 10.0, false, false);
        var song = new StudioContext.SongContext(
                "track-abc", "Midnight City", "M83", "Hurry Up",
                songTime, 240_000L, true);
        var prev = prevText == null
                ? StudioContext.NeighborWord.EMPTY
                : new StudioContext.NeighborWord(prevText, tokenIndex - 1, 1000L, 2000L);
        var next = nextText == null
                ? StudioContext.NeighborWord.EMPTY
                : new StudioContext.NeighborWord(nextText, tokenIndex + 1, 3000L, 4000L);
        return new StudioContext.TokenContext(
                line, tokenIndex, tokenIndex, 0, text, 2000L, 3000L,
                0.5, 0.5, false, song, prev, next);
    }

    @Test
    void executesUserExampleWithConditionsAndDeterministicRandomization() {
        String script = """
                # Estilo condicional por tamanho
                if word.length >= 6:
                    word.scale = random(30, 50)
                    word.bold = true
                else:
                    word.scale = 20
                    word.italic = true
                """;
        var compiled = LyricaScriptParser.compile(script);
        assertThat(compiled.readsDynamicTime()).isFalse();

        var longWord = token("wonderful", 1, "Hello", "world", 2500L);
        var out1 = LyricaScriptInterpreter.execute(compiled, longWord);
        var out2 = LyricaScriptInterpreter.execute(compiled, longWord);

        assertThat(out1.bold()).isTrue();
        assertThat(out1.italic()).isNull();
        assertThat(out1.scaleMultiplier()).isBetween(1.5, 2.5);
        // Deterministic across frames for the same word
        assertThat(out1.scaleMultiplier()).isEqualTo(out2.scaleMultiplier());

        // Different word gets its own deterministic random roll
        var anotherLong = token("beautiful", 2, "Hello", "world", 2500L);
        var outOther = LyricaScriptInterpreter.execute(compiled, anotherLong);
        assertThat(outOther.scaleMultiplier()).isBetween(1.5, 2.5);
        assertThat(outOther.scaleMultiplier()).isNotEqualTo(out1.scaleMultiplier());

        var shortWord = token("world", 2, "wonderful", null, 2500L);
        var outShort = LyricaScriptInterpreter.execute(compiled, shortWord);
        assertThat(outShort.scaleMultiplier()).isCloseTo(1.0, within(0.0001));
        assertThat(outShort.italic()).isTrue();
        assertThat(outShort.bold()).isNull();
    }

    @Test
    void supportsElifLogicalOperatorsVariablesConstantsListsAndBuiltins() {
        String script = """
                const BASE = 20
                palette = ["#FF00AA", "cyan", "gold"]
                def boost(v, factor):
                    return clamp(v * factor, 10, 60)

                if (word.index == 0 and previous.exists == false) or not (line.backing):
                    if word.text == "Hello":
                        word.scale = lerp(BASE, boost(BASE, 2), 0.5)
                        word.color = palette[0]
                        word.underline = true
                    elif next.exists and length(next.text) > 3:
                        word.scale = max(20, min(30, round(24.6)))
                        word.color = choose(palette)
                        word.strikethrough = true
                    else:
                        word.scale = abs(-20)
                        word.obfuscated = true
                word.opacity = 0.75
                """;
        var compiled = LyricaScriptParser.compile(script);

        var first = LyricaScriptInterpreter.execute(compiled, token("Hello", 0, null, "wonderful", 2500L));
        assertThat(first.scaleMultiplier()).isCloseTo(1.5, within(0.0001));
        assertThat(first.faceColor()).isEqualTo(0xFF00AA);
        assertThat(first.underline()).isTrue();
        assertThat(first.alphaMultiplier()).isCloseTo(0.75, within(0.0001));

        var second = LyricaScriptInterpreter.execute(compiled, token("mid", 1, "Hello", "wonderful", 2500L));
        assertThat(second.scaleMultiplier()).isCloseTo(25.0 / 20.0, within(0.0001));
        assertThat(second.strikethrough()).isTrue();
        assertThat(second.faceColor()).isIn(0xFF00AA, 0x0006B6D4 & 0xFFFFFF, 0x06B6D4, 0xFACC15);

        var third = LyricaScriptInterpreter.execute(compiled, token("end", 2, "mid", null, 2500L));
        assertThat(third.obfuscated()).isTrue();
    }

    @Test
    void readsSongLineAndNeighborProperties() {
        String script = """
                if song.title == "Midnight City" and line.duration == 4000 and previous.text == "Hello":
                    if song.playing and word.duration == 1000:
                        word.color = "lavender"
                        word.bold = true
                """;
        var compiled = LyricaScriptParser.compile(script);
        var out = LyricaScriptInterpreter.execute(compiled, token("wonderful", 1, "Hello", "world", 2500L));
        assertThat(out.faceColor()).isEqualTo(0xC4B5FD);
        assertThat(out.bold()).isTrue();
    }

    @Test
    void clampsOutOfRangePropertiesAndRejectsConstReassignment() {
        var extreme = LyricaScriptParser.compile("""
                word.scale = 999
                word.opacity = -2.5
                """);
        var out = LyricaScriptInterpreter.execute(extreme, token("hi", 0, null, null, 2000L));
        assertThat(out.scaleMultiplier()).isEqualTo(4.0);
        assertThat(out.alphaMultiplier()).isEqualTo(0.0);

        var constMutate = LyricaScriptParser.compile("""
                const X = 10
                X = 20
                """);
        assertThatThrownBy(() -> LyricaScriptInterpreter.execute(constMutate, token("hi", 0, null, null, 2000L)))
                .isInstanceOf(LyricaScriptException.class)
                .satisfies(ex -> {
                    var se = (LyricaScriptException) ex;
                    assertThat(se.kind()).isEqualTo(LyricaScriptException.Kind.RUNTIME);
                    assertThat(se.line()).isEqualTo(2);
                });
    }

    @Test
    void reportsLineAndColumnOnInvalidSyntax() {
        assertThatThrownBy(() -> LyricaScriptParser.compile("if word.length > 2\n    word.bold = true\n"))
                .isInstanceOf(LyricaScriptException.class)
                .satisfies(ex -> {
                    var se = (LyricaScriptException) ex;
                    assertThat(se.kind()).isEqualTo(LyricaScriptException.Kind.SYNTAX);
                    assertThat(se.line()).isEqualTo(1);
                    assertThat(se.column()).isGreaterThan(1);
                });

        assertThatThrownBy(() -> LyricaScriptParser.compile("if true:\n    a = 1\n  b = 2\n"))
                .isInstanceOf(LyricaScriptException.class)
                .satisfies(ex -> {
                    var se = (LyricaScriptException) ex;
                    assertThat(se.kind()).isEqualTo(LyricaScriptException.Kind.SYNTAX);
                    assertThat(se.line()).isEqualTo(3);
                });

        assertThatThrownBy(() -> LyricaScriptParser.compile("x = \"unterminated\n"))
                .isInstanceOf(LyricaScriptException.class)
                .satisfies(ex -> {
                    var se = (LyricaScriptException) ex;
                    assertThat(se.kind()).isEqualTo(LyricaScriptException.Kind.SYNTAX);
                    assertThat(se.line()).isEqualTo(1);
                    assertThat(se.column()).isEqualTo(5);
                });
    }

    @Test
    void sandboxBlocksDeepRecursionAndOversizedAllocations() {
        var recursive = LyricaScriptParser.compile("""
                def bomb(n):
                    return bomb(n + 1)
                word.scale = bomb(1)
                """);
        assertThatThrownBy(() -> LyricaScriptInterpreter.execute(recursive, token("hi", 0, null, null, 2000L)))
                .isInstanceOf(LyricaScriptException.class)
                .satisfies(ex -> assertThat(((LyricaScriptException) ex).kind())
                        .isEqualTo(LyricaScriptException.Kind.SANDBOX));

        var stringBomb = LyricaScriptParser.compile("""
                s = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                s = s + s
                s = s + s
                s = s + s
                s = s + s
                """);
        assertThatThrownBy(() -> LyricaScriptInterpreter.execute(stringBomb, token("hi", 0, null, null, 2000L)))
                .isInstanceOf(LyricaScriptException.class)
                .satisfies(ex -> assertThat(((LyricaScriptException) ex).kind())
                        .isEqualTo(LyricaScriptException.Kind.SANDBOX));
    }

    @Test
    void runtimeErrorsTriggerEngineFallbackAndStaticScriptsUseCache() {
        var applyFaulty = LyricaStudioRuntime.applyScript("word.scale = 20 / 0\n");
        assertThat(applyFaulty.ok()).isTrue();

        var ctx = token("hi", 0, null, null, 2000L);
        var first = LyricaStudioRuntime.engine().evaluatePiece(true, ctx);
        assertThat(first).isEqualTo(StudioOverrides.PieceOverride.EMPTY);
        assertThat(LyricaStudioRuntime.engine().isFallbackActive()).isTrue();
        assertThat(LyricaStudioRuntime.engine().status(true).lastError()).contains("Linha 1");

        var applyValid = LyricaStudioRuntime.applyScript("word.bold = true\n");
        assertThat(applyValid.ok()).isTrue();
        assertThat(LyricaStudioRuntime.engine().isFallbackActive()).isFalse();
        var rule = (LyricaScriptRule) LyricaStudioRuntime.engine().ruleSet().styling().getFirst();
        assertThat(rule.cacheSize()).isZero();
        assertThat(LyricaStudioRuntime.engine().evaluatePiece(true, ctx).bold()).isTrue();
        assertThat(rule.cacheSize()).isEqualTo(1);
        assertThat(LyricaStudioRuntime.engine().evaluatePiece(true, ctx).bold()).isTrue();
        assertThat(rule.cacheSize()).isEqualTo(1);
    }

    @Test
    void scriptBufferSupportsMultilineEditingAndPreferencesPersistScript() {
        var buf = new StudioScriptBuffer();
        buf.insertText("if word.length > 3:");
        buf.newLine();
        buf.insertText("word.bold = true");
        assertThat(buf.getText()).isEqualTo("if word.length > 3:\n    word.bold = true");
        assertThat(buf.cursorLine()).isEqualTo(2);

        var prefs = new ClientPreferences();
        prefs.setLyricaStudioEnabled(true);
        prefs.setLyricaStudioScript(buf.getText());
        LyricaStudioRuntime.initialize(prefs);
        assertThat(LyricaStudioRuntime.engine().hasPieceRules(true)).isTrue();
    }
}
