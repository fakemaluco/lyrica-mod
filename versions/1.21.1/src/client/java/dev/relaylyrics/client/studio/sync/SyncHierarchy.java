package dev.relaylyrics.client.studio.sync;

import dev.relaylyrics.client.studio.StudioContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Hierarchical representation of lyric synchronization:
 * Song -> Line -> Word -> Segment -> Character (Unicode grapheme clusters),
 * explicitly distinguishing real source timestamps from procedurally estimated ones.
 */
public final class SyncHierarchy {
    private SyncHierarchy() { }

    public enum SyncType {
        NONE("none"),
        LINE("line"),
        WORD("word"),
        SYLLABLE("syllable"),
        SEGMENT("segment");

        private final String id;

        SyncType(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static SyncType parse(String raw) {
            if (raw == null || raw.isBlank()) return LINE;
            return switch (raw.strip().toLowerCase(Locale.ROOT)) {
                case "none" -> NONE;
                case "line", "linha" -> LINE;
                case "word", "palavra" -> WORD;
                case "syllable", "silaba" -> SYLLABLE;
                case "segment", "segmento" -> SEGMENT;
                default -> LINE;
            };
        }
    }

    public enum SyncState {
        UPCOMING("upcoming"),
        ACTIVE("active"),
        SUNG("sung");

        private final String id;

        SyncState(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }
    }

    public record TimingInfo(long startMillis, long endMillis, boolean realTiming) {
        public TimingInfo {
            if (endMillis < startMillis) endMillis = startMillis;
        }

        public boolean isEstimated() {
            return !realTiming;
        }

        public long durationMillis() {
            return Math.max(0L, endMillis - startMillis);
        }

        public double progress(long songTimeMillis) {
            long dur = durationMillis();
            if (dur <= 0L) return songTimeMillis >= startMillis ? 1.0 : 0.0;
            return Math.clamp((songTimeMillis - startMillis) / (double) dur, 0.0, 1.0);
        }

        public SyncState state(long songTimeMillis) {
            if (songTimeMillis < startMillis) return SyncState.UPCOMING;
            if (songTimeMillis >= endMillis && endMillis > startMillis) return SyncState.SUNG;
            return SyncState.ACTIVE;
        }
    }

    public record CharacterNode(int index, int wordIndex, String text, TimingInfo timing) { }

    public record SegmentNode(
            int index,
            int wordIndex,
            String text,
            TimingInfo timing,
            List<CharacterNode> characters) {
        public SegmentNode {
            characters = characters == null ? List.of() : List.copyOf(characters);
        }
    }

    public record WordNode(
            int index,
            String text,
            TimingInfo timing,
            List<SegmentNode> segments,
            List<CharacterNode> characters) {
        public WordNode {
            segments = segments == null ? List.of() : List.copyOf(segments);
            characters = characters == null ? List.of() : List.copyOf(characters);
        }
    }

    public record LineNode(
            String cueId,
            String text,
            SyncType syncType,
            TimingInfo timing,
            List<WordNode> words) {
        public LineNode {
            words = words == null ? List.of() : List.copyOf(words);
        }
    }

    public static LineNode fromPhrase(StudioContext.PhraseContext ctx) {
        if (ctx == null || ctx.line() == null) {
            return new LineNode("", "", SyncType.NONE, new TimingInfo(0L, 0L, false), List.of());
        }
        var line = ctx.line();
        SyncType syncType = SyncType.parse(line.syncType());
        TimingInfo lineTiming = new TimingInfo(line.startMillis(), line.endMillis(), line.endMillis() > line.startMillis());
        List<WordNode> words = new ArrayList<>(ctx.words().size());
        for (var mw : ctx.words()) {
            TimingInfo wordTiming = new TimingInfo(mw.startMillis(), mw.endMillis(), mw.realTiming());
            List<SegmentNode> segNodes = new ArrayList<>();
            List<CharacterNode> wordChars = new ArrayList<>();

            if (mw.segments() != null && !mw.segments().isEmpty()) {
                int charIdx = 0;
                for (var seg : mw.segments()) {
                    TimingInfo segTiming = new TimingInfo(seg.startMillis(), seg.endMillis(), seg.realTiming());
                    List<String> clusters = UnicodeGraphemes.split(seg.text());
                    List<CharacterNode> segChars = estimateChars(clusters, mw.index(), charIdx, segTiming);
                    charIdx += segChars.size();
                    wordChars.addAll(segChars);
                    segNodes.add(new SegmentNode(seg.index(), mw.index(), seg.text(), segTiming, segChars));
                }
            } else {
                List<String> clusters = UnicodeGraphemes.split(mw.text());
                wordChars.addAll(estimateChars(clusters, mw.index(), 0, wordTiming));
                segNodes.add(new SegmentNode(0, mw.index(), mw.text(), wordTiming, wordChars));
            }
            words.add(new WordNode(mw.index(), mw.text(), wordTiming, segNodes, wordChars));
        }
        return new LineNode(line.cueId(), line.text(), syncType, lineTiming, words);
    }

    private static List<CharacterNode> estimateChars(
            List<String> clusters, int wordIndex, int startCharIndex, TimingInfo parentTiming) {
        int n = clusters.size();
        if (n == 0) return List.of();
        List<CharacterNode> out = new ArrayList<>(n);
        long dur = parentTiming.durationMillis();
        for (int i = 0; i < n; i++) {
            long cStart = parentTiming.startMillis() + (dur * i) / n;
            long cEnd = parentTiming.startMillis() + (dur * (i + 1)) / n;
            // Splitting a word/segment into grapheme clusters never produces real per-character sync.
            out.add(new CharacterNode(startCharIndex + i, wordIndex, clusters.get(i),
                    new TimingInfo(cStart, cEnd, false)));
        }
        return out;
    }
}
