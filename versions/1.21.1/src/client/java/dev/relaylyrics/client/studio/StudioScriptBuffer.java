package dev.relaylyrics.client.studio;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java multi-line text buffer shared across Minecraft versions for the
 * provisional LyricaScript editor.
 */
public final class StudioScriptBuffer {
    public static final int MAX_CHARS = 16_384;

    private String text = "";
    private int cursor;
    private int selectionAnchor = -1;
    private int scrollLine;

    public String getText() {
        return text;
    }

    public void setText(String next) {
        String normalized = normalize(next);
        if (normalized.length() > MAX_CHARS) {
            normalized = normalized.substring(0, MAX_CHARS);
        }
        this.text = normalized;
        this.cursor = Math.clamp(this.cursor, 0, this.text.length());
        this.selectionAnchor = -1;
        this.scrollLine = 0;
    }

    public int cursor() {
        return cursor;
    }

    public int scrollLine() {
        return scrollLine;
    }

    public void selectAll() {
        if (text.isEmpty()) return;
        selectionAnchor = 0;
        cursor = text.length();
    }

    public boolean hasSelection() {
        return selectionAnchor >= 0 && selectionAnchor != cursor;
    }

    public int selectionStart() {
        return hasSelection() ? Math.min(selectionAnchor, cursor) : cursor;
    }

    public int selectionEnd() {
        return hasSelection() ? Math.max(selectionAnchor, cursor) : cursor;
    }

    public String selectedText() {
        return hasSelection() ? text.substring(selectionStart(), selectionEnd()) : "";
    }

    public void clearSelection() {
        selectionAnchor = -1;
    }

    public void insertChar(char ch) {
        if (ch < ' ' && ch != '\t' && ch != '\n') return;
        if (ch == '\t') {
            insertText("    ");
            return;
        }
        insertText(String.valueOf(ch));
    }

    public void insertText(String raw) {
        String normalized = normalize(raw).replace("\t", "    ");
        if (normalized.isEmpty()) return;
        int start = selectionStart();
        int end = selectionEnd();
        String prefix = text.substring(0, start);
        String suffix = text.substring(end);
        int room = MAX_CHARS - (prefix.length() + suffix.length());
        if (room <= 0) return;
        if (normalized.length() > room) {
            normalized = normalized.substring(0, room);
        }
        text = prefix + normalized + suffix;
        cursor = start + normalized.length();
        selectionAnchor = -1;
    }

    public void replaceRange(int start, int end, String value) {
        selectionAnchor = Math.clamp(start, 0, text.length());
        cursor = Math.clamp(end, selectionAnchor, text.length());
        insertText(value);
    }

    public void newLine() {
        int start = selectionStart();
        int lineStart = text.lastIndexOf('\n', start - 1) + 1;
        String before = text.substring(lineStart, start);
        int spaces = 0;
        while (spaces < before.length() && before.charAt(spaces) == ' ') {
            spaces++;
        }
        String trimmed = before.stripTrailing();
        if (trimmed.endsWith(":")) {
            spaces += 4;
        }
        insertText("\n" + " ".repeat(Math.min(spaces, 32)));
    }

    public void backspace() {
        if (hasSelection()) {
            deleteSelection();
            return;
        }
        if (cursor <= 0) return;
        text = text.substring(0, cursor - 1) + text.substring(cursor);
        cursor--;
    }

    public void delete() {
        if (hasSelection()) {
            deleteSelection();
            return;
        }
        if (cursor >= text.length()) return;
        text = text.substring(0, cursor) + text.substring(cursor + 1);
    }

    public void moveLeft() {
        if (hasSelection()) {
            cursor = selectionStart();
            clearSelection();
            return;
        }
        if (cursor > 0) cursor--;
    }

    public void moveRight() {
        if (hasSelection()) {
            cursor = selectionEnd();
            clearSelection();
            return;
        }
        if (cursor < text.length()) cursor++;
    }

    public void moveHome() {
        clearSelection();
        int lineStart = text.lastIndexOf('\n', cursor - 1) + 1;
        cursor = lineStart;
    }

    public void moveEnd() {
        clearSelection();
        int lineEnd = text.indexOf('\n', cursor);
        cursor = lineEnd < 0 ? text.length() : lineEnd;
    }

    public void moveUp() {
        clearSelection();
        int line = cursorLine() - 1;
        if (line <= 0) {
            cursor = 0;
            return;
        }
        int col = cursorColumn() - 1;
        cursor = offsetAt(line - 1, col);
    }

    public void moveDown() {
        clearSelection();
        List<String> all = lines();
        int line = cursorLine() - 1;
        if (line >= all.size() - 1) {
            cursor = text.length();
            return;
        }
        int col = cursorColumn() - 1;
        cursor = offsetAt(line + 1, col);
    }

    public List<String> lines() {
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                out.add(text.substring(start, i));
                start = i + 1;
            }
        }
        out.add(text.substring(start));
        return out;
    }

    public int cursorLine() {
        int line = 1;
        for (int i = 0; i < cursor && i < text.length(); i++) {
            if (text.charAt(i) == '\n') line++;
        }
        return line;
    }

    public int cursorColumn() {
        int lineStart = text.lastIndexOf('\n', cursor - 1) + 1;
        return (cursor - lineStart) + 1;
    }

    public void scrollBy(int delta, int visibleLines) {
        int maxScroll = Math.max(0, lines().size() - Math.max(1, visibleLines));
        scrollLine = Math.clamp(scrollLine + delta, 0, maxScroll);
    }

    public void ensureCursorVisible(int visibleLines) {
        int vis = Math.max(1, visibleLines);
        int lineZero = cursorLine() - 1;
        if (lineZero < scrollLine) {
            scrollLine = lineZero;
        } else if (lineZero >= scrollLine + vis) {
            scrollLine = lineZero - vis + 1;
        }
        int maxScroll = Math.max(0, lines().size() - vis);
        scrollLine = Math.clamp(scrollLine, 0, maxScroll);
    }

    public void setCursorLineColumn(int line1, int col1) {
        clearSelection();
        cursor = offsetAt(Math.max(0, line1 - 1), Math.max(0, col1 - 1));
    }

    private void deleteSelection() {
        int start = selectionStart();
        int end = selectionEnd();
        text = text.substring(0, start) + text.substring(end);
        cursor = start;
        selectionAnchor = -1;
    }

    private int offsetAt(int targetLineZero, int targetColZero) {
        List<String> all = lines();
        int line = Math.clamp(targetLineZero, 0, Math.max(0, all.size() - 1));
        int offset = 0;
        for (int i = 0; i < line; i++) {
            offset += all.get(i).length() + 1;
        }
        return offset + Math.clamp(targetColZero, 0, all.get(line).length());
    }

    private static String normalize(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        return raw.replace("\r\n", "\n").replace('\r', '\n');
    }
}
