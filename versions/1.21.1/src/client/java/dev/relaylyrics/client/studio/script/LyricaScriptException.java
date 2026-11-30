package dev.relaylyrics.client.studio.script;

/**
 * Structured error thrown during LyricaScript lexing, parsing, or sandboxed execution.
 * Always carries 1-based line and column coordinates when available.
 */
public final class LyricaScriptException extends RuntimeException {
    public enum Kind { SYNTAX, RUNTIME, SANDBOX }

    private final Kind kind;
    private final int line;
    private final int column;
    private final String detail;

    public LyricaScriptException(Kind kind, int line, int column, String detail) {
        super(format(line, column, detail));
        this.kind = kind == null ? Kind.RUNTIME : kind;
        this.line = Math.max(0, line);
        this.column = Math.max(0, column);
        this.detail = detail == null ? "Erro desconhecido" : detail;
    }

    public Kind kind() {
        return kind;
    }

    public int line() {
        return line;
    }

    public int column() {
        return column;
    }

    public String detail() {
        return detail;
    }

    public String formattedMessage() {
        return format(line, column, detail);
    }

    private static String format(int line, int column, String detail) {
        String msg = detail == null ? "Erro desconhecido" : detail;
        if (line <= 0) return msg;
        if (column <= 0) return "Linha " + line + ": " + msg;
        return "Linha " + line + ", coluna " + column + ": " + msg;
    }
}
