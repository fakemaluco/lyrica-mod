package dev.relaylyrics.client.studio.script;

/**
 * Lexer token emitted by {@link LyricaScriptLexer}.
 */
public record ScriptToken(
        Type type,
        String lexeme,
        int line,
        int column) {

    public enum Type {
        IDENT,
        NUMBER,
        STRING,
        NEWLINE,
        INDENT,
        DEDENT,
        EOF,

        // Keywords
        IF, ELIF, ELSE,
        FOR, IN,
        AND, OR, NOT,
        CONST, DEF, RETURN, PASS,
        ON_ENTER, ON_ACTIVE, ON_EXIT,
        ON_IDLE,
        ON_LINE_ENTER, ON_WORD_ENTER, ON_WORD_ACTIVE, ON_WORD_END, ON_LINE_EXIT,
        ON_CHAR_ENTER, ON_CHAR_EXIT, ON_GROUND_IMPACT,
        ON_BEAT, ON_BAR, ON_DROP, ON_CHORUS,
        ON_KICK, ON_SNARE, ON_VOCAL_PEAK, ON_VOCAL_HOLD, ON_SILENCE, ON_SECTION_CHANGE,
        LAYER, PARTICLES, PARAM,
        SEQUENCE, PARALLEL,
        TRUE, FALSE, NONE,

        // Operators & punctuation
        PLUS, MINUS, STAR, SLASH, PERCENT,
        ASSIGN, EQ, NEQ, LT, LTE, GT, GTE,
        LPAREN, RPAREN, LBRACKET, RBRACKET,
        COMMA, DOT, COLON
    }
}
