package dev.relaylyrics.client.studio.script;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/**
 * Python-inspired indentation-aware lexer for LyricaScript.
 */
public final class LyricaScriptLexer {
    public static final int MAX_SCRIPT_CHARS = 16_384;
    public static final int MAX_TOKENS = 4_096;

    public static boolean isKeyword(String text) { return KEYWORDS.containsKey(text); }

    private static final Map<String, ScriptToken.Type> KEYWORDS = Map.ofEntries(
            Map.entry("if", ScriptToken.Type.IF),
            Map.entry("elif", ScriptToken.Type.ELIF),
            Map.entry("else", ScriptToken.Type.ELSE),
            Map.entry("for", ScriptToken.Type.FOR),
            Map.entry("in", ScriptToken.Type.IN),
            Map.entry("and", ScriptToken.Type.AND),
            Map.entry("or", ScriptToken.Type.OR),
            Map.entry("not", ScriptToken.Type.NOT),
            Map.entry("const", ScriptToken.Type.CONST),
            Map.entry("def", ScriptToken.Type.DEF),
            Map.entry("return", ScriptToken.Type.RETURN),
            Map.entry("pass", ScriptToken.Type.PASS),
            Map.entry("on_enter", ScriptToken.Type.ON_ENTER),
            Map.entry("on_active", ScriptToken.Type.ON_ACTIVE),
            Map.entry("on_exit", ScriptToken.Type.ON_EXIT),
            Map.entry("on_idle", ScriptToken.Type.ON_IDLE),
            Map.entry("on_line_enter", ScriptToken.Type.ON_LINE_ENTER),
            Map.entry("on_word_enter", ScriptToken.Type.ON_WORD_ENTER),
            Map.entry("on_word_active", ScriptToken.Type.ON_WORD_ACTIVE),
            Map.entry("on_word_end", ScriptToken.Type.ON_WORD_END),
            Map.entry("on_line_exit", ScriptToken.Type.ON_LINE_EXIT),
            Map.entry("on_char_enter", ScriptToken.Type.ON_CHAR_ENTER),
            Map.entry("on_char_exit", ScriptToken.Type.ON_CHAR_EXIT),
            Map.entry("on_ground_impact", ScriptToken.Type.ON_GROUND_IMPACT),
            Map.entry("on_beat", ScriptToken.Type.ON_BEAT),
            Map.entry("on_bar", ScriptToken.Type.ON_BAR),
            Map.entry("on_drop", ScriptToken.Type.ON_DROP),
            Map.entry("on_chorus", ScriptToken.Type.ON_CHORUS),
            Map.entry("on_kick", ScriptToken.Type.ON_KICK),
            Map.entry("on_snare", ScriptToken.Type.ON_SNARE),
            Map.entry("on_vocal_peak", ScriptToken.Type.ON_VOCAL_PEAK),
            Map.entry("on_vocal_hold", ScriptToken.Type.ON_VOCAL_HOLD),
            Map.entry("on_silence", ScriptToken.Type.ON_SILENCE),
            Map.entry("on_section_change", ScriptToken.Type.ON_SECTION_CHANGE),
            Map.entry("layer", ScriptToken.Type.LAYER),
            Map.entry("particles", ScriptToken.Type.PARTICLES),
            Map.entry("param", ScriptToken.Type.PARAM),
            Map.entry("sequence", ScriptToken.Type.SEQUENCE),
            Map.entry("parallel", ScriptToken.Type.PARALLEL),
            Map.entry("true", ScriptToken.Type.TRUE),
            Map.entry("True", ScriptToken.Type.TRUE),
            Map.entry("false", ScriptToken.Type.FALSE),
            Map.entry("False", ScriptToken.Type.FALSE),
            Map.entry("none", ScriptToken.Type.NONE),
            Map.entry("None", ScriptToken.Type.NONE)
    );

    private LyricaScriptLexer() { }

    public static List<ScriptToken> tokenize(String source) {
        if (source == null) return List.of(new ScriptToken(ScriptToken.Type.EOF, "", 1, 1));
        if (source.length() > MAX_SCRIPT_CHARS) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SANDBOX, 1, 1,
                    "Script excede o limite de " + MAX_SCRIPT_CHARS + " caracteres");
        }

        String normalized = source.replace("\r\n", "\n").replace('\r', '\n');
        List<ScriptToken> tokens = new ArrayList<>();
        Deque<Integer> indentStack = new ArrayDeque<>();
        indentStack.push(0);

        int len = normalized.length();
        int i = 0;
        int line = 1;
        int col = 1;
        int bracketDepth = 0;
        boolean atLineStart = true;

        while (i < len) {
            if (atLineStart && bracketDepth == 0) {
                int indent = 0;
                int startCol = 1;
                int scan = i;
                while (scan < len) {
                    char c = normalized.charAt(scan);
                    if (c == ' ') {
                        indent++;
                        scan++;
                    } else if (c == '\t') {
                        indent += 4;
                        scan++;
                    } else {
                        break;
                    }
                }
                i = scan;
                col = startCol + indent;

                if (i >= len) {
                    break;
                }
                char next = normalized.charAt(i);
                if (next == '\n') {
                    i++;
                    line++;
                    col = 1;
                    continue;
                }
                if (next == '#') {
                    while (i < len && normalized.charAt(i) != '\n') i++;
                    continue;
                }

                int currentIndent = indentStack.peek();
                if (indent > currentIndent) {
                    indentStack.push(indent);
                    emit(tokens, ScriptToken.Type.INDENT, "", line, col);
                } else if (indent < currentIndent) {
                    while (indentStack.size() > 1 && indentStack.peek() > indent) {
                        indentStack.pop();
                        emit(tokens, ScriptToken.Type.DEDENT, "", line, col);
                    }
                    if (indentStack.peek() != indent) {
                        throw new LyricaScriptException(
                                LyricaScriptException.Kind.SYNTAX, line, col,
                                "Indentação inválida");
                    }
                }
                atLineStart = false;
            }

            if (i >= len) break;
            char c = normalized.charAt(i);

            if (c == ' ' || c == '\t') {
                i++;
                col += (c == '\t' ? 4 : 1);
                continue;
            }

            if (c == '#') {
                while (i < len && normalized.charAt(i) != '\n') i++;
                continue;
            }

            if (c == '\n') {
                if (bracketDepth == 0) {
                    if (!tokens.isEmpty() && tokens.getLast().type() != ScriptToken.Type.NEWLINE
                            && tokens.getLast().type() != ScriptToken.Type.INDENT
                            && tokens.getLast().type() != ScriptToken.Type.DEDENT) {
                        emit(tokens, ScriptToken.Type.NEWLINE, "\n", line, col);
                    }
                    atLineStart = true;
                }
                i++;
                line++;
                col = 1;
                continue;
            }

            int tokLine = line;
            int tokCol = col;

            if (c == '"' || c == '\'') {
                StringBuilder sb = new StringBuilder();
                char quote = c;
                i++;
                col++;
                boolean closed = false;
                while (i < len) {
                    char ch = normalized.charAt(i);
                    if (ch == '\n') break;
                    if (ch == quote) {
                        closed = true;
                        i++;
                        col++;
                        break;
                    }
                    if (ch == '\\') {
                        i++;
                        col++;
                        if (i >= len) break;
                        char esc = normalized.charAt(i);
                        switch (esc) {
                            case 'n' -> sb.append('\n');
                            case 't' -> sb.append('\t');
                            case '\\' -> sb.append('\\');
                            case '"' -> sb.append('"');
                            case '\'' -> sb.append('\'');
                            default -> throw new LyricaScriptException(
                                    LyricaScriptException.Kind.SYNTAX, tokLine, col,
                                    "Escape inválido '\\" + esc + "'");
                        }
                        i++;
                        col++;
                    } else {
                        sb.append(ch);
                        i++;
                        col++;
                    }
                }
                if (!closed) {
                    throw new LyricaScriptException(
                            LyricaScriptException.Kind.SYNTAX, tokLine, tokCol,
                            "String não fechada");
                }
                emit(tokens, ScriptToken.Type.STRING, sb.toString(), tokLine, tokCol);
                continue;
            }

            if (isDigit(c)) {
                int start = i;
                boolean seenDot = false;
                while (i < len) {
                    char ch = normalized.charAt(i);
                    if (isDigit(ch)) {
                        i++;
                        col++;
                    } else if (ch == '.' && !seenDot && i + 1 < len && isDigit(normalized.charAt(i + 1))) {
                        seenDot = true;
                        i++;
                        col++;
                    } else {
                        break;
                    }
                }
                emit(tokens, ScriptToken.Type.NUMBER, normalized.substring(start, i), tokLine, tokCol);
                continue;
            }

            if (isIdentStart(c)) {
                int start = i;
                while (i < len && isIdentPart(normalized.charAt(i))) {
                    i++;
                    col++;
                }
                String ident = normalized.substring(start, i);
                ScriptToken.Type kw = KEYWORDS.get(ident);
                emit(tokens, kw != null ? kw : ScriptToken.Type.IDENT, ident, tokLine, tokCol);
                continue;
            }

            char next = i + 1 < len ? normalized.charAt(i + 1) : '\0';
            switch (c) {
                case '=' -> {
                    if (next == '=') {
                        emit(tokens, ScriptToken.Type.EQ, "==", tokLine, tokCol);
                        i += 2;
                        col += 2;
                    } else {
                        emit(tokens, ScriptToken.Type.ASSIGN, "=", tokLine, tokCol);
                        i++;
                        col++;
                    }
                }
                case '!' -> {
                    if (next == '=') {
                        emit(tokens, ScriptToken.Type.NEQ, "!=", tokLine, tokCol);
                        i += 2;
                        col += 2;
                    } else {
                        throw new LyricaScriptException(
                                LyricaScriptException.Kind.SYNTAX, tokLine, tokCol,
                                "Use 'not' para negação lógica ou '!=' para comparação");
                    }
                }
                case '<' -> {
                    if (next == '=') {
                        emit(tokens, ScriptToken.Type.LTE, "<=", tokLine, tokCol);
                        i += 2;
                        col += 2;
                    } else {
                        emit(tokens, ScriptToken.Type.LT, "<", tokLine, tokCol);
                        i++;
                        col++;
                    }
                }
                case '>' -> {
                    if (next == '=') {
                        emit(tokens, ScriptToken.Type.GTE, ">=", tokLine, tokCol);
                        i += 2;
                        col += 2;
                    } else {
                        emit(tokens, ScriptToken.Type.GT, ">", tokLine, tokCol);
                        i++;
                        col++;
                    }
                }
                case '+' -> { emit(tokens, ScriptToken.Type.PLUS, "+", tokLine, tokCol); i++; col++; }
                case '-' -> { emit(tokens, ScriptToken.Type.MINUS, "-", tokLine, tokCol); i++; col++; }
                case '*' -> { emit(tokens, ScriptToken.Type.STAR, "*", tokLine, tokCol); i++; col++; }
                case '/' -> { emit(tokens, ScriptToken.Type.SLASH, "/", tokLine, tokCol); i++; col++; }
                case '%' -> { emit(tokens, ScriptToken.Type.PERCENT, "%", tokLine, tokCol); i++; col++; }
                case '(' -> { bracketDepth++; emit(tokens, ScriptToken.Type.LPAREN, "(", tokLine, tokCol); i++; col++; }
                case ')' -> { bracketDepth = Math.max(0, bracketDepth - 1); emit(tokens, ScriptToken.Type.RPAREN, ")", tokLine, tokCol); i++; col++; }
                case '[' -> { bracketDepth++; emit(tokens, ScriptToken.Type.LBRACKET, "[", tokLine, tokCol); i++; col++; }
                case ']' -> { bracketDepth = Math.max(0, bracketDepth - 1); emit(tokens, ScriptToken.Type.RBRACKET, "]", tokLine, tokCol); i++; col++; }
                case ',' -> { emit(tokens, ScriptToken.Type.COMMA, ",", tokLine, tokCol); i++; col++; }
                case '.' -> { emit(tokens, ScriptToken.Type.DOT, ".", tokLine, tokCol); i++; col++; }
                case ':' -> { emit(tokens, ScriptToken.Type.COLON, ":", tokLine, tokCol); i++; col++; }
                default -> throw new LyricaScriptException(
                        LyricaScriptException.Kind.SYNTAX, tokLine, tokCol,
                        "Caractere inesperado '" + c + "'");
            }
        }

        if (!tokens.isEmpty() && tokens.getLast().type() != ScriptToken.Type.NEWLINE
                && tokens.getLast().type() != ScriptToken.Type.INDENT
                && tokens.getLast().type() != ScriptToken.Type.DEDENT) {
            emit(tokens, ScriptToken.Type.NEWLINE, "\n", line, col);
        }
        while (indentStack.size() > 1) {
            indentStack.pop();
            emit(tokens, ScriptToken.Type.DEDENT, "", line, col);
        }
        emit(tokens, ScriptToken.Type.EOF, "", line, col);
        return tokens;
    }

    private static void emit(List<ScriptToken> tokens, ScriptToken.Type type, String lexeme, int line, int col) {
        if (tokens.size() >= MAX_TOKENS) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SANDBOX, line, col,
                    "Script excede o limite de " + MAX_TOKENS + " tokens");
        }
        tokens.add(new ScriptToken(type, lexeme, line, col));
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isIdentStart(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_';
    }

    private static boolean isIdentPart(char c) {
        return isIdentStart(c) || isDigit(c);
    }
}
