package dev.relaylyrics.client.compat;

import dev.relaylyrics.client.compat.JiAfkCaptionLayout.Timeline;
import dev.relaylyrics.client.compat.JiAfkCaptionLayout.Word;
import dev.relaylyrics.client.music.LyricsAnimation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToIntFunction;

/** Composes the Cartaz in GUI coordinates. Minecraft draws the selected font in each adapter. */
public final class JiAfkPoster {
    private static final int BACKGROUND = 0xFF080808;
    private static final float ROW = 12;
    private static final long GLYPH_ENTRY_MILLIS = 200;
    private static final long ECHO_STEP_MILLIS = 195;
    private final Map<LayoutKey, List<Placement>> layouts = new HashMap<>();
    private Timeline lastTimeline;
    private JiAfkPosterGrid.Plan plan;
    private Object lastFont;

    public interface Canvas {
        void background(int color);
        void rect(int left, int top, int right, int bottom, int color);
        void text(String value, float x, float y, float scale, int ink, int background, boolean outline);
    }

    public void draw(int width, int height, Timeline timeline, long position, int tint, boolean animated,
                     String title, String artist, Object fontKey, ToIntFunction<String> measure, Canvas canvas) {
        if (width < 24 || height < 24) return;
        if (lastTimeline != timeline) {
            lastTimeline = timeline;
            plan = JiAfkPosterGrid.plan(timeline);
            layouts.clear();
        }
        if (!Objects.equals(lastFont, fontKey)) {
            lastFont = fontKey;
            layouts.clear();
        }
        var frame = plan.frame(position, animated);
        if (frame.current() == null) {
            if (!plan.pages().isEmpty() && title != null && !title.isBlank()) {
                long first = plan.pages().getFirst().startsAt();
                if (first >= 1400 && position >= 0 && position < first) {
                    int background = tintedBackground(tint, false);
                    canvas.background(background);
                    float opacity = animated ? (float) LyricsAnimation.smoother(Math.min(position, first - position) / 420.0) : 1;
                    centeredTitle(title, width, height * .49f, height * .13f, opacity, background, false, measure, canvas);
                    if (artist != null && !artist.isBlank())
                        centeredTitle(artist, width, height * .40f, height * .06f, opacity, background, true, measure, canvas);
                    return;
                }
            }
            if ((tint >>> 24) != 0) canvas.background(tint);
            return;
        }
        var current = frame.current();
        int background = tintedBackground(tint, current.scene() == JiAfkPosterGrid.Scene.REFRAIN);
        if (frame.previous() != null) {
            int previous = tintedBackground(tint, frame.previous().scene() == JiAfkPosterGrid.Scene.REFRAIN);
            int level = (int) Math.round(LyricsAnimation.mix(previous & 255, background & 255, frame.progress()));
            background = 0xFF000000 | level * 0x010101;
        }
        canvas.background(background);
        float progress = (float) frame.progress();
        if (frame.previous() != null) {
            paintPage(frame.previous(), width, height, current.startsAt() - 1, progress * .16f,
                    current.direction(), (1 - progress) * tailOpacity(frame.previous(), current.startsAt() - 1), background, animated, measure, canvas);
        }
        float entrance = frame.previous() == null ? 0 : (progress - 1) * .055f;
        float tail = animated ? tailOpacity(current, position) : 1;
        if (frame.previous() != null) tail *= .25f + .75f * progress;
        paintPage(current, width, height, position, entrance, current.direction(), tail, background, animated, measure, canvas);
    }

    private static float tailOpacity(JiAfkPosterGrid.Page page, long position) {
        return (float) LyricsAnimation.smoother(1 - (position - page.endsAt()) / (double) JiAfkPosterGrid.SLIDE_MILLIS);
    }

    private static void centeredTitle(String value, int width, float y, float maxHeight, float opacity,
                                      int background, boolean outline, ToIntFunction<String> measure, Canvas canvas) {
        int advance = Math.max(1, measure.applyAsInt(value));
        float scale = Math.min(width * .88f / advance, maxHeight / 9);
        drawText(canvas, value, (width - advance * scale) / 2, y, scale, opacity, background, outline);
    }

    private void paintPage(JiAfkPosterGrid.Page page, int width, int height, long position, float shift,
                           int direction, float opacity, int background, boolean animated,
                           ToIntFunction<String> measure, Canvas canvas) {
        if (opacity <= .02f) return;
        float travel = Math.min(Math.min(width, height), 320);
        float dx = direction == 0 ? -shift * travel : direction == 2 ? shift * travel : 0;
        float dy = direction == 1 ? -shift * travel : 0;
        if (page.focusWord() >= 0) {
            paintFocus(page, width, height, dx, dy, position, opacity, background, animated, measure, canvas);
            return;
        }
        if (page.scene() == JiAfkPosterGrid.Scene.REFRAIN) {
            paintRefrainPanel(page, width, height, dx, dy, position, opacity, animated, background, canvas);
        }
        for (int i = 0; i < page.items().size(); i++) {
            var cell = page.cells().get(i);
            float inset = Math.max(2, Math.min(width, height) * .014f);
            paintCaption(page, i, new Box((float) (cell.x() * width) + dx + inset,
                    (float) (cell.y() * height) + dy + inset, (float) (cell.width() * width) - 2 * inset,
                    (float) (cell.height() * height) - 2 * inset), 0, page.items().get(i).caption().words().size(), position, opacity, background,
                    animated, measure, canvas);
        }
    }

    // A square lattice recedes into nested frames in the side panel as the refrain is sung.
    private static void paintRefrainPanel(JiAfkPosterGrid.Page page, int width, int height, float dx, float dy,
                                          long position, float opacity, boolean animated, int background, Canvas canvas) {
        int side = Math.max(8, (int) Math.min(width * .25f, height * .70f));
        float panelCenter = page.composition() == JiAfkPosterGrid.Composition.GRID_LEFT ? .19f : .81f;
        int x = Math.round(width * panelCenter + dx) - side / 2;
        int y = Math.round(height * .5f + dy) - side / 2;
        int ink = Math.round(210 * opacity) << 24 | foreground(background);
        int stroke = Math.max(1, side / 90);
        double phase = animated ? LyricsAnimation.smoother((position - page.startsAt())
                / (double) Math.max(1, page.endsAt() - page.startsAt())) : 0;
        if (page.composition() == JiAfkPosterGrid.Composition.BARS) {
            for (int i = 0; i < 7; i++) {
                int row = y + i * side / 7;
                int inset = (int) Math.round(side * .36 * LyricsAnimation.mix(i / 6.0, 1 - i / 6.0, phase));
                canvas.rect(x + inset, row, x + side - inset, row + stroke, ink);
            }
            return;
        }
        for (int i = 0; i <= 3; i++) {
            int grid = Math.round(i * side / 6f);
            int edge = (int) Math.round(LyricsAnimation.mix(grid, (i + .15) * side / 8, phase));
            int inset = (int) Math.round(phase * edge);
            canvas.rect(x + edge, y + inset, x + edge + stroke, y + side - inset + stroke, ink);
            canvas.rect(x + inset, y + edge, x + side - inset + stroke, y + edge + stroke, ink);
            if (edge != side - edge) {
                canvas.rect(x + side - edge, y + inset, x + side - edge + stroke, y + side - inset + stroke, ink);
                canvas.rect(x + inset, y + side - edge, x + side - inset + stroke, y + side - edge + stroke, ink);
            }
        }
    }

    private void paintFocus(JiAfkPosterGrid.Page page, int width, int height, float dx, float dy, long position,
                            float opacity, int background, boolean animated, ToIntFunction<String> measure, Canvas canvas) {
        var words = page.items().getFirst().caption().words();
        int focus = page.focusWord();
        var word = words.get(focus);
        int advance = Math.max(1, measure.applyAsInt(word.text()));
        float scale = Math.min(width * .84f / advance, height * .23f / 9);
        float columnWidth = Math.max(advance * scale, width * .32f);
        float x = (width - columnWidth) / 2 + dx;
        float spacing = scale * 8.4f;
        long echoStart = word.fullyRevealedAt();
        long duration = Math.max(0, word.endMillis() - echoStart);
        long step = Math.min(ECHO_STEP_MILLIS, Math.max(1, duration / 3));
        long elapsed = Math.clamp(position - echoStart, 0, duration);
        long rows = elapsed / step;
        // Every row has a permanent position on the poster. Ease the camera up to scrolling speed.
        double travel = elapsed / (double) step;
        double ramp = Math.min(1, travel);
        float camera = animated ? (float) (spacing * (travel - ramp + .5 * ramp * ramp)) : 0;
        float y = height * .33f + dy - camera;
        paintCaption(page, 0, new Box(x, y - height * .20f, columnWidth, height * .18f),
                0, focus, position, opacity, background, false, measure, canvas);
        if (position < word.startMillis()) return;
        boolean rtl = LyricsAnimation.isRightToLeft(word.text());
        float wordX = rtl ? x + columnWidth - advance * scale : x;
        long firstVisible = Math.max(1, (long) Math.floor((-y - spacing) / spacing));
        long lastVisible = Math.min(rows, (long) Math.ceil((height - y) / spacing));
        if (!animated && focus + 1 < words.size()) lastVisible = Math.min(lastVisible, 2);
        for (long row = firstVisible; row <= lastVisible; row++) {
            float alpha = animated ? (float) LyricsAnimation.smoother((elapsed - row * step)
                    / (double) Math.min(step, GLYPH_ENTRY_MILLIS)) : 1;
            drawText(canvas, word.text(), wordX, y + row * spacing, scale, opacity * alpha * .80f, background, true);
        }
        // Reveal the sung prefix at its final baseline; the camera is the only source of motion.
        paintWord(word, wordX, y, scale, position, opacity, background, false, false, measure, canvas);
        if (focus + 1 < words.size()) {
            long tailRow = animated ? duration / step + 1 : Math.min(2, duration / step) + 1;
            paintCaption(page, 0, new Box(x, y + tailRow * spacing, columnWidth, height * .17f),
                    focus + 1, words.size(), position, opacity, background, false, measure, canvas);
        }
    }

    private void paintCaption(JiAfkPosterGrid.Page page, int index, Box box, int from, int to, long position,
                              float opacity, int background, boolean animated, ToIntFunction<String> measure, Canvas canvas) {
        var item = page.items().get(index);
        var words = item.caption().words();
        if (position < item.caption().startMillis() || box.width <= 0 || box.height <= 0) return;
        boolean stacked = page.scene() != JiAfkPosterGrid.Scene.COLLAGE;
        var key = new LayoutKey(item, from, to, (int) box.width, (int) box.height, stacked);
        if (layouts.size() >= 128 && !layouts.containsKey(key)) layouts.clear();
        var slots = layouts.computeIfAbsent(key, k -> place(k, measure));
        for (var slot : slots) {
            var word = words.get(slot.word);
            float fill = animated ? page.fillAmount(index, slot.word, position) : item.outline().contains(slot.word) ? 0 : 1;
            if (fill > 0 && fill < 1)
                paintWord(word, box.x + slot.x, box.y + slot.y, slot.scale, position,
                        opacity, background, true, animated, measure, canvas);
            paintWord(word, box.x + slot.x, box.y + slot.y, slot.scale, position,
                    opacity * (fill == 0 ? 1 : fill), background, fill == 0, animated, measure, canvas);
        }
    }

    private static void paintWord(Word word, float x, float y, float scale, long position, float opacity,
                                  int background, boolean outline, boolean animated, ToIntFunction<String> measure, Canvas canvas) {
        int visible = word.visibleAt(position);
        if (visible == 0) return;
        if (!animated || position - word.fullyRevealedAt() >= GLYPH_ENTRY_MILLIS) {
            drawText(canvas, word.text().substring(0, visible), x, y, scale, opacity, background, outline);
            return;
        }
        int begin = 0;
        boolean rtl = LyricsAnimation.isRightToLeft(word.text());
        for (var part : word.parts()) {
            if (position < part.startMillis()) break;
            double remaining = 1 - LyricsAnimation.smoother((position - part.startMillis()) / (double) GLYPH_ENTRY_MILLIS);
            String fragment = word.text().substring(begin, part.end());
            String offset = rtl ? word.text().substring(part.end()) : word.text().substring(0, begin);
            drawText(canvas, fragment, x + measure.applyAsInt(offset) * scale, y - (float) remaining * Math.min(3f, scale * .75f),
                    scale, opacity * (1 - .65f * (float) remaining), background, outline);
            begin = part.end();
        }
    }

    private static void drawText(Canvas canvas, String text, float x, float y, float scale,
                                 float opacity, int background, boolean outline) {
        int alpha = Math.round(255 * opacity);
        if (alpha < 6 || text.isBlank()) return;
        canvas.text(text, x, y, scale, alpha << 24 | foreground(background), background, outline);
    }

    private static List<Placement> place(LayoutKey key, ToIntFunction<String> measure) {
        var words = new ArrayList<Word>();
        var originalIndexes = new ArrayList<Integer>();
        for (int i = key.from; i < key.to; i++) {
            if (key.item.hidden().contains(i)) continue;
            words.add(key.item.caption().words().get(i));
            originalIndexes.add(i);
        }
        if (words.isEmpty()) return List.of();
        var layout = JiAfkCaptionLayout.fit(words, measure, Math.max(1, key.width), Math.max(1, key.height));
        float scale = layout.scale();
        boolean rtl = LyricsAnimation.isRightToLeft(words.getFirst().text());
        if (key.stacked) {
            int widest = layout.rows().stream().mapToInt(JiAfkCaptionLayout.Row::width).max().orElse(1);
            scale = Math.min(key.width * .98f / Math.max(1, widest),
                    key.height * .92f / (layout.rows().size() * ROW));
        }
        float y = (key.height - layout.rows().size() * ROW * scale) / 2;
        var result = new ArrayList<Placement>();
        for (var row : layout.rows()) {
            float left = (key.width - row.width() * scale) / 2;
            if (key.stacked) left = rtl ? left * 2 : 0;
            for (int i = row.first(); i < row.end(); i++) {
                int offset = layout.offsets()[i];
                if (rtl) offset = row.width() - offset - measure.applyAsInt(words.get(i).text());
                result.add(new Placement(originalIndexes.get(i), left + offset * scale, y, scale));
            }
            y += ROW * scale;
        }
        return List.copyOf(result);
    }

    private static int foreground(int background) {
        return (background & 255) > 128 ? 0x121212 : 0xFFFFFF;
    }

    private static int tintedBackground(int tint, boolean paper) {
        int ratio = tint >>> 24;
        int base = paper ? 235 : BACKGROUND & 255;
        int light = ((tint & 255) * ratio + base * (255 - ratio)) / 255;
        return 0xFF000000 | light * 0x010101;
    }

    private record Box(float x, float y, float width, float height) { }
    private record Placement(int word, float x, float y, float scale) { }
    private record LayoutKey(JiAfkPosterGrid.Item item, int from, int to, int width, int height, boolean stacked) { }
}
