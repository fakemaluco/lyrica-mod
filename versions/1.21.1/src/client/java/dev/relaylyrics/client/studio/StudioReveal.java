package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsPlan;

import java.util.ArrayList;
import java.util.List;

/** Controls when already laid-out fragments can appear. Timing never reorders the layout. */
public enum StudioReveal {
    FULL, WORDS, HALF, HALF_THEN_WORDS, SYLLABLES, AUTO;

    public static StudioReveal fromScript(String text) {
        return switch (text) {
            case "full", "whole", "whole_phrase" -> FULL;
            case "words" -> WORDS;
            case "half", "halves" -> HALF;
            case "half_then_words" -> HALF_THEN_WORDS;
            case "syllables" -> SYLLABLES;
            case "auto" -> AUTO;
            default -> null;
        };
    }

    public Timeline schedule(List<WorldLyricsPlan.Token> tokens, long lineStart) {
        var starts = new ArrayList<Integer>();
        for (int i = 0; i < tokens.size(); i++) {
            if (i == 0 || tokens.get(i).startsWord()) starts.add(i);
        }
        StudioReveal effective = this == AUTO ? automatic(starts.size()) : this;
        long[] times = new long[tokens.size()];
        if (starts.isEmpty()) return new Timeline(effective, times);
        int split = starts.size() > 1 ? starts.get((starts.size() + 1) / 2) : tokens.size();
        long wordStart = lineStart;
        for (int i = 0; i < tokens.size(); i++) {
            var token = tokens.get(i);
            if (i == 0 || token.startsWord()) wordStart = Math.max(lineStart, token.startMillis());
            times[i] = switch (effective) {
                case FULL -> lineStart;
                case HALF -> i < split ? lineStart : Math.max(lineStart, tokens.get(split).startMillis());
                case WORDS -> wordStart;
                case HALF_THEN_WORDS -> i < split ? lineStart : wordStart;
                case SYLLABLES -> Math.max(lineStart, token.startMillis());
                case AUTO -> throw new AssertionError("Unresolved automatic reveal");
            };
        }
        return new Timeline(effective, times);
    }

    private static StudioReveal automatic(int count) {
        return count <= 3 ? FULL : count <= 7 ? HALF : WORDS;
    }

    public static final class Timeline {
        private final StudioReveal mode;
        private final long[] starts;

        private Timeline(StudioReveal mode, long[] starts) {
            this.mode = mode;
            this.starts = starts;
        }

        public StudioReveal mode() { return mode; }

        public long startsAt(int tokenIndex) { return starts[tokenIndex]; }
    }
}
