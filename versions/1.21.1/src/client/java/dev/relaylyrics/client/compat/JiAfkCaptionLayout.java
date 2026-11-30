package dev.relaylyrics.client.compat;

import dev.relaylyrics.client.music.LyricsRenderText;
import dev.relaylyrics.client.music.WorldLyricsPlan;
import dev.relaylyrics.protocol.lyrics.LyricLine;
import dev.relaylyrics.protocol.lyrics.LyricsDocument;
import dev.relaylyrics.protocol.lyrics.LyricVocalGroup;
import dev.relaylyrics.protocol.lyrics.ParentheticalBackingVocals;
import dev.relaylyrics.protocol.lyrics.TimedWord;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

public final class JiAfkCaptionLayout {
    private static final Pattern SPACES = Pattern.compile("(?U)\\s+");
    private static final Pattern NONSPACE = Pattern.compile("(?U)\\S+");
    private static final Pattern ADLIB = Pattern.compile("(?iu)(?:a+h+|u+h+|o+h+)[\\p{P}]*");
    private static final long ENTRANCE_MILLIS = 240;
    public static final int ROW_HEIGHT = 13;

    private JiAfkCaptionLayout() { }

    public static List<Word> words(LyricLine line, boolean romanized) {
        // Partial provider timing must not hide the rest of a line.
        boolean timed = WorldLyricsPlan.hasWordTiming(line, romanized);
        LyricLine source = timed ? line
                : new LyricLine(line.startMillis(), line.endMillis(), line.text(), List.of(),
                        line.agent(), line.background(), line.translation(), line.romanization());
        List<Word> words = new ArrayList<>();
        for (var visual : LyricsRenderText.visualWords(source, romanized)) {
            if (visual.fragments().size() > 1 && visual.fragments().stream()
                    .allMatch(fragment -> ADLIB.matcher(fragment.text()).matches())) {
                for (var fragment : visual.fragments()) {
                    words.add(new Word(fragment.text(), fragment.timing().startMillis(), List.of(),
                            fragment.timing().endMillis()));
                }
                continue;
            }
            String[] parts = SPACES.split(visual.text());
            if (parts.length == 1 && visual.fragments().size() > 1) {
                List<Syllable> syllables = new ArrayList<>();
                int end = 0;
                for (var fragment : visual.fragments()) {
                    end += fragment.text().length();
                    syllables.add(new Syllable(end, fragment.timing().startMillis()));
                }
                words.add(new Word(visual.text(), visual.startMillis(), List.copyOf(syllables), visual.endMillis()));
                continue;
            }
            for (int i = 0; i < parts.length; i++) {
                long start = visual.startMillis() + visual.durationMillis() * i / parts.length;
                long end = timed && parts.length == 1 ? visual.endMillis() : start;
                words.add(new Word(parts[i], start, List.of(), end));
            }
        }
        return List.copyOf(words);
    }

    public static Timeline timeline(LyricsDocument document, boolean romanized) {
        return timeline(document, romanized, Set.of());
    }

    private static Timeline timeline(LyricsDocument document, boolean romanized, Set<LyricLine> estimated) {
        var groupEnds = new IdentityHashMap<LyricLine, Long>();
        for (var group : document.groups()) {
            if (!group.backingVocals().isEmpty()) groupEnds.put(group.lead(), group.endMillis());
        }
        List<Caption> leads = new ArrayList<>();
        List<Caption> backing = new ArrayList<>();
        for (var line : document.lines()) {
            var words = words(line, romanized);
            if (estimated.contains(line)) words = words.stream()
                    .map(word -> new Word(word.text(), word.startMillis(), word.syllables())).toList();
            if (words.isEmpty()) continue;
            if (line.background()) {
                backing.add(new Caption(words, line.startMillis(), line.endMillis()));
                continue;
            }
            // Some providers transcribe an ad-lib at the end of the lead line without a vocal role.
            int tail = unmarkedAdlibStart(words);
            if (tail < words.size()) {
                backing.add(new Caption(words.subList(tail, words.size()), words.get(tail).startMillis(), line.endMillis()));
            }
            if (tail > 0) {
                leads.add(new Caption(words.subList(0, tail), line.startMillis(),
                        groupEnds.getOrDefault(line, line.endMillis())));
            }
        }
        return new Timeline(List.copyOf(leads), List.copyOf(backing));
    }

    public static Timeline timeline(LyricsDocument display, LyricsDocument source, boolean romanized) {
        if (display == source) return timeline(display, romanized);
        // Estimate words against the unsplit line, so a parenthetical at its end does not start with the lead.
        var estimatedGroups = new java.util.HashSet<Long>();
        var groups = source.groups().stream().map(group -> {
            var line = group.lead();
            if (!line.words().isEmpty() || line.text().indexOf('(') < 0) return group;
            estimatedGroups.add(group.startMillis());
            var matcher = NONSPACE.matcher(line.text());
            List<TimedWord> words = new ArrayList<>();
            long duration = line.endMillis() - line.startMillis();
            while (matcher.find()) {
                long start = line.startMillis() + duration * matcher.start() / line.text().length();
                long end = line.startMillis() + duration * matcher.end() / line.text().length();
                words.add(new TimedWord(start, end, matcher.group()));
            }
            var timed = new LyricLine(line.startMillis(), line.endMillis(), line.text(), words,
                    line.agent(), line.background(), line.translation(), line.romanization());
            return new LyricVocalGroup(group.startMillis(), group.endMillis(), timed, group.backingVocals(), group.alignment());
        }).toList();
        var inferred = ParentheticalBackingVocals.infer(new LyricsDocument(groups, source.metadata()));
        Set<LyricLine> estimated = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (var group : inferred.groups()) if (estimatedGroups.contains(group.startMillis())) {
            estimated.add(group.lead());
            estimated.addAll(group.backingVocals());
        }
        return timeline(inferred, romanized, estimated);
    }

    private static int unmarkedAdlibStart(List<Word> words) {
        int from = words.size();
        int vocalizations = 0;
        while (from > 0) {
            String[] pieces = words.get(from - 1).text().split("[-–—]+");
            if (pieces.length == 0 || java.util.Arrays.stream(pieces).anyMatch(piece -> !ADLIB.matcher(piece).matches())) break;
            from--;
            vocalizations += pieces.length;
        }
        return vocalizations >= 2 ? from : words.size();
    }

    public static Layout fit(List<Word> words, ToIntFunction<String> measure, int width, int height) {
        float scale = Math.clamp(Math.min(width / 204f, height / 118f), 1.4f, 4.5f);
        int[] widths = words.stream().mapToInt(word -> measure.applyAsInt(word.text())).toArray();
        int longest = java.util.Arrays.stream(widths).max().orElse(1);
        float widthLimit = width * .84f;
        scale = Math.min(scale, widthLimit / (Math.max(1, longest) * 1.18f));
        int rowLimit = (int) (widthLimit / (scale * 1.18f));
        int space = measure.applyAsInt(" ");
        List<Row> rows = new ArrayList<>();
        int first = 0;
        int used = 0;
        int[] offsets = new int[words.size()];
        for (int i = 0; i < words.size(); i++) {
            int gap = i > first && LyricsRenderText.needsWordSeparator(words.get(i - 1).text(), words.get(i).text())
                    ? space : 0;
            if (i > first && used + gap + widths[i] > rowLimit) {
                rows.add(new Row(first, i, used));
                first = i;
                used = 0;
                gap = 0;
            }
            offsets[i] = used + gap;
            used = offsets[i] + widths[i];
        }
        if (!words.isEmpty()) rows.add(new Row(first, words.size(), used));
        scale = Math.min(scale, height * .65f / Math.max(ROW_HEIGHT, rows.size() * ROW_HEIGHT));
        return new Layout(List.copyOf(rows), offsets, scale);
    }

    public static float entrance(List<Word> words, int index, long positionMillis) {
        long start = words.get(index).startMillis();
        long duration = ENTRANCE_MILLIS;
        if (index + 1 < words.size()) {
            long interval = words.get(index + 1).startMillis() - start;
            if (interval > 0) duration = Math.min(duration, interval);
        }
        float remaining = 1f - Math.clamp((positionMillis - start) / (float) duration, 0f, 1f);
        return remaining * remaining;
    }

    public record Word(String text, long startMillis, List<Syllable> syllables, long endMillis) {
        public Word(String text, long startMillis) { this(text, startMillis, List.of(), startMillis); }
        public Word(String text, long startMillis, List<Syllable> syllables) { this(text, startMillis, syllables, startMillis); }

        public long fullyRevealedAt() { return syllables.isEmpty() ? startMillis : syllables.getLast().startMillis(); }

        public List<Syllable> parts() {
            return syllables.isEmpty() ? List.of(new Syllable(text.length(), startMillis)) : syllables;
        }

        public int visibleAt(long positionMillis) {
            if (positionMillis < startMillis) return 0;
            if (syllables.isEmpty()) return text.length();
            int end = 0;
            for (var syllable : syllables) {
                if (positionMillis < syllable.startMillis()) break;
                end = syllable.end();
            }
            return end;
        }
    }
    public record Syllable(int end, long startMillis) { }
    public record Row(int first, int end, int width) { }
    public record Layout(List<Row> rows, int[] offsets, float scale) { }

    public record Caption(List<Word> words, long startMillis, long endMillis) {
        boolean activeAt(long positionMillis) {
            return positionMillis >= startMillis && positionMillis < endMillis;
        }
    }

    public record Timeline(List<Caption> leads, List<Caption> backing) {
        public Caption leadAt(long positionMillis) {
            Caption active = null;
            for (Caption lead : leads) {
                if (lead.startMillis() > positionMillis) break;
                if (lead.activeAt(positionMillis)) active = lead;
            }
            return active;
        }

        public List<Caption> backingAt(long positionMillis) {
            return backing.stream().filter(line -> line.activeAt(positionMillis)).toList();
        }
    }
}
