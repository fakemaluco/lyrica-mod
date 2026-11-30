package dev.relaylyrics.client.compat;

import dev.relaylyrics.client.compat.JiAfkCaptionLayout.*;
import dev.relaylyrics.client.music.LyricsAnimation;
import java.text.Normalizer;
import java.util.*;

/** Immutable song-clock layout: seeking rebuilds the same page, cells and echo events. */
public final class JiAfkPosterGrid {
    public static final long SLIDE_MILLIS = 560, BLINK_OFF_MILLIS = 80, BLINK_MILLIS = 220;
    private JiAfkPosterGrid() { }

    public record Cell(double x, double y, double width, double height) { }
    public record Item(Caption caption, boolean backing, Set<Integer> outline, Set<Integer> hidden) { }
    public record Echo(int item, int word, long startsAt) { }
    public enum Scene { VERSE, COLLAGE, REFRAIN, HOLD }
    public enum Composition { STACK, STAGGERED, GRID_RIGHT, GRID_LEFT, BARS }
    private static final long INSTRUMENTAL_GAP = 2400;
    public record Page(long startsAt, List<Cell> cells, List<Item> items, List<Echo> echoes, int direction,
                       int focusWord, Scene scene, Composition composition, long endsAt) {
        public float fillAmount(int item, int word, long position) {
            boolean outlined = items.get(item).outline().contains(word);
            double pulse = 0;
            for (var echo : echoes) {
                long age = position - echo.startsAt();
                if (echo.item() != item || echo.word() != word || age < 0 || age >= BLINK_MILLIS) continue;
                double phase = age < BLINK_OFF_MILLIS ? age / (double) BLINK_OFF_MILLIS
                        : (BLINK_MILLIS - age) / (double) (BLINK_MILLIS - BLINK_OFF_MILLIS);
                pulse = Math.max(pulse, LyricsAnimation.smoother(phase));
            }
            return (float) (outlined ? pulse : 1 - pulse);
        }

    }
    public record Frame(Page current, Page previous, double progress) { }
    public record Plan(List<Page> pages) {
        public Frame frame(long position, boolean animated) {
            int index = -1;
            for (int i = 0; i < pages.size() && pages.get(i).startsAt() <= position; i++) index = i;
            if (index < 0) return new Frame(null, null, 1);
            var current = pages.get(index);
            if (position >= current.endsAt() + SLIDE_MILLIS) return new Frame(null, null, 1);
            long duration = SLIDE_MILLIS;
            if (index + 1 < pages.size()) duration = Math.min(duration, Math.max(1, pages.get(index + 1).startsAt() - current.startsAt()));
            double t = animated ? Math.clamp((position - current.startsAt()) / (double) duration, 0, 1) : 1;
            var previous = index > 0 && t < 1 ? pages.get(index - 1) : null;
            if (previous != null && previous.endsAt() + SLIDE_MILLIS <= current.startsAt()) previous = null;
            return new Frame(current, previous, LyricsAnimation.smoother(t));
        }
    }

    private record Event(Caption caption, boolean backing) { }
    private record Match(Set<Integer> hidden, List<Echo> echoes) { }

    public static Plan plan(Timeline timeline) {
        var events = new ArrayList<Event>();
        timeline.leads().forEach(c -> events.add(new Event(c, false)));
        timeline.backing().forEach(c -> events.add(new Event(c, true)));
        events.sort(Comparator.comparingLong((Event e) -> e.caption().startMillis()).thenComparing(Event::backing));
        long seed = events.stream().mapToLong(e -> e.caption().words().hashCode()).reduce(17, (a, b) -> 31 * a + b);
        var random = new Random(seed);
        var pages = new ArrayList<Page>();
        int refrainIndex = 0;
        var items = new ArrayList<Item>();
        var echoes = new ArrayList<Echo>();
        var firstOnset = new HashMap<String, Long>();
        for (var event : events) for (var word : event.caption().words())
            firstOnset.merge(normalize(word.text()), word.startMillis(), Math::min);
        var seenFirst = new HashSet<String>();
        var phrases = new HashSet<List<String>>();
        List<String> lastPhrase = List.of();
        boolean refrain = false;
        int capacity = 4 + random.nextInt(2);
        int focusWord = -1;
        long start = 0;
        long end = 0;
        for (var event : events) {
            if (event.caption().words().isEmpty()) continue;
            long onsetMillis = event.caption().startMillis();
            boolean afterGap = !items.isEmpty() && onsetMillis - end >= INSTRUMENTAL_GAP;
            boolean hook = false;
            if (!event.backing()) {
                var phrase = event.caption().words().stream().map(w -> normalize(w.text()))
                        .filter(s -> !s.isEmpty()).toList();
                if (!phrase.isEmpty()) {
                    boolean returning = !phrases.add(phrase);
                    boolean chant = phrase.size() >= 2 && Collections.frequency(phrase, phrase.getFirst()) == phrase.size();
                    hook = chant || returning && (!phrase.equals(lastPhrase) || items.isEmpty() || items.size() == capacity);
                    lastPhrase = phrase;
                }
            }
            var match = event.backing() && !afterGap ? match(event.caption(), items) : new Match(Set.of(), List.of());
            if (match.hidden().size() == event.caption().words().size()) {
                echoes.addAll(match.echoes());
                end = Math.max(end, event.caption().endMillis());
                continue;
            }
            if (focusWord >= 0 && event.backing() && event.caption().startMillis() < items.getFirst().caption().endMillis()) {
                echoes.addAll(match.echoes());
                continue;
            }
            int nextFocus = event.backing() ? -1 : focusWord(event.caption());
            boolean isolate = focusWord >= 0 || nextFocus >= 0;
            if (!items.isEmpty() && (items.size() == capacity || isolate || afterGap || hook && !refrain)) {
                pages.add(page(start, end, items, echoes, random, focusWord, refrain, pages.size(), refrainIndex));
                if (pages.getLast().scene() == Scene.REFRAIN) refrainIndex++;
                items.clear(); echoes.clear();
                capacity = 4 + random.nextInt(2);
                match = new Match(Set.of(), List.of());
            }
            focusWord = nextFocus;
            if (items.isEmpty()) {
                start = onsetMillis;
                end = start;
                refrain = hook;
            }
            end = Math.max(end, event.caption().endMillis());
            var outline = new HashSet<Integer>();
            for (int w = 0; w < event.caption().words().size(); w++) {
                String key = normalize(event.caption().words().get(w).text());
                long onset = event.caption().words().get(w).startMillis();
                if (!key.isEmpty() && (onset > firstOnset.get(key) || !seenFirst.add(key))) outline.add(w);
            }
            items.add(new Item(event.caption(), event.backing(), Set.copyOf(outline), match.hidden()));
            echoes.addAll(match.echoes());
        }
        if (!items.isEmpty()) pages.add(page(start, end, items, echoes, random, focusWord, refrain, pages.size(), refrainIndex));
        return new Plan(List.copyOf(pages));
    }

    private static int focusWord(Caption caption) {
        int focus = -1;
        long longest = 0;
        for (int i = 0; i < caption.words().size(); i++) {
            var word = caption.words().get(i);
            long duration = word.endMillis() - word.startMillis();
            if (duration > longest && LyricsAnimation.usesPerGlyphMotion(duration)
                    && word.text().codePoints().anyMatch(Character::isLetterOrDigit)) {
                longest = duration;
                focus = i;
            }
        }
        return focus;
    }

    private static Page page(long start, long end, List<Item> items, List<Echo> echoes, Random random,
                             int focusWord, boolean refrain, int index, int refrainIndex) {
        Scene scene = focusWord >= 0 ? Scene.HOLD : refrain ? Scene.REFRAIN
                : index % 2 == 1 || items.stream().anyMatch(Item::backing) ? Scene.COLLAGE : Scene.VERSE;
        Composition composition = switch (scene) {
            case REFRAIN -> switch (refrainIndex % 3) {
                case 0 -> Composition.GRID_RIGHT;
                case 1 -> Composition.GRID_LEFT;
                default -> Composition.BARS;
            };
            case VERSE -> index % 4 == 2 ? Composition.STAGGERED : Composition.STACK;
            default -> Composition.STACK;
        };
        int count = items.size();
        List<Cell> cells;
        if (scene == Scene.VERSE || scene == Scene.REFRAIN) {
            var rows = new ArrayList<Cell>(count);
            double rowHeight = Math.min(.27, .86 / count);
            double top = (.99 - count * rowHeight) / 2;
            for (int i = 0; i < count; i++) {
                double x = switch (composition) {
                    case GRID_LEFT -> .35;
                    case STAGGERED -> .055 + .08 * (i % 3);
                    default -> .055;
                };
                double width = switch (composition) {
                    case GRID_LEFT, GRID_RIGHT, BARS -> .60;
                    case STAGGERED -> .70;
                    default -> .89;
                };
                rows.add(new Cell(x, top + i * rowHeight, width, rowHeight));
            }
            cells = List.copyOf(rows);
        } else {
            cells = cells(count, random.nextLong());
        }
        return new Page(start, cells, List.copyOf(items), List.copyOf(echoes),
                random.nextInt(3), focusWord, scene, composition, end);
    }

    private static Match match(Caption backing, List<Item> items) {
        var hidden = new HashSet<Integer>();
        var echoes = new ArrayList<Echo>();
        for (int b = 0; b < backing.words().size(); b++) {
            var word = backing.words().get(b);
            int bestItem = -1, bestWord = -1, bestScore = 0;
            for (int i = 0; i < items.size(); i++) {
                var candidate = items.get(i);
                for (int w = 0; w < candidate.caption().words().size(); w++) {
                    var target = candidate.caption().words().get(w);
                    if (candidate.hidden().contains(w) || target.startMillis() > word.startMillis()) continue;
                    int score = similarity(word.text(), target.text());
                    if (score > 0 && score >= bestScore) { bestScore = score; bestItem = i; bestWord = w; }
                }
            }
            if (bestItem >= 0) {
                hidden.add(b);
                echoes.add(new Echo(bestItem, bestWord, word.startMillis()));
            }
        }
        return new Match(Set.copyOf(hidden), List.copyOf(echoes));
    }

    static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    static int similarity(String a, String b) {
        a = normalize(a); b = normalize(b);
        if (a.isEmpty() || b.isEmpty()) return 0;
        if (a.equals(b)) return 2;
        if (Math.min(a.length(), b.length()) < 4 || Math.abs(a.length() - b.length()) > 1) return 0;
        int i = 0, j = 0, edits = 0;
        while (i < a.length() && j < b.length()) {
            if (a.charAt(i) == b.charAt(j)) { i++; j++; continue; }
            if (++edits > 1) return 0;
            if (a.length() >= b.length()) i++;
            if (b.length() >= a.length()) j++;
        }
        return edits + (a.length() - i) + (b.length() - j) <= 1 ? 1 : 0;
    }

    public static List<Cell> cells(int count, long seed) {
        var random = new Random(seed);
        var cells = new ArrayList<Cell>();
        cells.add(new Cell(.04, .05, .92, .90));
        while (cells.size() < count) {
            int largest = 0;
            for (int i = 1; i < cells.size(); i++)
                if (cells.get(i).width() * cells.get(i).height() > cells.get(largest).width() * cells.get(largest).height()) largest = i;
            var cell = cells.remove(largest);
            double split = .40 + random.nextDouble() * .20, gap = .018;
            boolean vertical = cell.width() > cell.height() * 1.3 || cell.width() > cell.height() * .7 && random.nextBoolean();
            if (vertical) {
                double first = cell.width() * split;
                cells.add(new Cell(cell.x(), cell.y(), first - gap / 2, cell.height()));
                cells.add(new Cell(cell.x() + first + gap / 2, cell.y(), cell.width() - first - gap / 2, cell.height()));
            } else {
                double first = cell.height() * split;
                cells.add(new Cell(cell.x(), cell.y(), cell.width(), first - gap / 2));
                cells.add(new Cell(cell.x(), cell.y() + first + gap / 2, cell.width(), cell.height() - first - gap / 2));
            }
        }
        Collections.shuffle(cells, random);
        return List.copyOf(cells);
    }
}
