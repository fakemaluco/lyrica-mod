package dev.relaylyrics.client.studio.sync;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Splits strings into true Unicode grapheme clusters (preserving combining marks,
 * accents, surrogate pairs, skin-tone modifiers, and ZWJ emojis).
 */
public final class UnicodeGraphemes {
    private UnicodeGraphemes() { }

    public static List<String> split(String text) {
        if (text == null || text.isEmpty()) return List.of();
        BreakIterator it = BreakIterator.getCharacterInstance(Locale.ROOT);
        it.setText(text);
        List<String> clusters = new ArrayList<>();
        int start = it.first();
        for (int end = it.next(); end != BreakIterator.DONE; start = end, end = it.next()) {
            clusters.add(text.substring(start, end));
        }
        return List.copyOf(clusters);
    }

    public static int count(String text) {
        return split(text).size();
    }
}
