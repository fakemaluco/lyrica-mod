package dev.relaylyrics.client.ui;

import dev.relaylyrics.client.ClientPreferences;
import dev.relaylyrics.client.ClientPreferences.JiAfkTypography;
import dev.relaylyrics.client.RelayLyricsClient;
import dev.relaylyrics.client.compat.JiAfkPoster;
import dev.relaylyrics.client.compat.JiAfkRhythm;
import dev.relaylyrics.client.compat.JiAfkCaptionLayout;
import dev.relaylyrics.protocol.lyrics.LyricsDocument;

import java.util.IdentityHashMap;
import java.util.function.ToIntFunction;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

/** Draws in Ji's HUD pass so the cinematic can keep its normal HUD suppression. */
public final class JiAfkCaption {
    private static final JiAfkCaptionLayout.Timeline EMPTY = new JiAfkCaptionLayout.Timeline(java.util.List.of(), java.util.List.of());
    private static final JiAfkPoster POSTER = new JiAfkPoster();
    private static final IdentityHashMap<JiAfkCaptionLayout.Caption, JiAfkCaptionLayout.Layout> layouts =
            new IdentityHashMap<>();
    private static LyricsDocument cachedDocument;
    private static JiAfkCaptionLayout.Timeline timeline = EMPTY;
    private static boolean cachedRomanized;
    private static FontKey cachedFont;
    private static int cachedWidth, cachedHeight;

    private JiAfkCaption() { }

    public static void draw(DrawContext context) {
        var overlay = RelayLyricsClient.overlay();
        if (overlay == null) return;
        var client = MinecraftClient.getInstance();
        var preferences = RelayLyricsClient.preferences();
        if (!JiAfkRhythm.active()) {
            overlay.renderCinematicCaption(context);
            return;
        }
        if (client.currentScreen != null || !overlay.worldPlayback().playing()) return;
        int width = context.getScaledWindowWidth(), height = context.getScaledWindowHeight();
        boolean showLyrics = preferences.isLyricsVisible() && !overlay.isLyricsTransitionWaiting();
        long position = overlay.currentLyricsPositionMillis();
        long now = System.nanoTime();
        boolean centered = preferences.isJiAfkCenteredLyrics();
        boolean poster = centered && preferences.getJiAfkTypography() == JiAfkTypography.BRUTALIST;
        var look = JiAfkRhythm.look(preferences, now);
        if (!poster && look.tint() >>> 24 > 0) {
            context.fill(0, 0, width, height, look.tint());
            GuiTransform.nextLayer(context);
        }
        if (!centered) {
            overlay.renderCinematicCaption(context);
            return;
        }

        var document = overlay.document();
        boolean romanized = preferences.isLyricsRomanization();
        if (cachedDocument != document || cachedRomanized != romanized) {
            timeline = JiAfkCaptionLayout.timeline(document, overlay.sourceDocument(), romanized);
            cachedDocument = document;
            cachedRomanized = romanized;
            layouts.clear();
        }
        var font = client.textRenderer;
        var fontKey = new FontKey(font, preferences.getLyricsFont(), preferences.getLyricsFontWeight(),
                preferences.getGoogleFontFamily(), overlay.fontLayoutRevision());
        ToIntFunction<String> measure = value -> font.getWidth(styled(value, preferences));
        if (poster) {
            var music = RelayLyricsClient.music();
            var track = music == null ? null : music.snapshot();
            POSTER.draw(width, height, showLyrics ? timeline : EMPTY, position,
                    look.tint(), preferences.isLyricsAnimations(), track == null ? null : track.title(),
                    track == null ? null : track.artist(), fontKey, measure, new JiAfkPoster.Canvas() {
                        public void background(int color) {
                            context.fill(0, 0, width, height, color);
                            GuiTransform.nextLayer(context);
                        }
                        public void rect(int left, int top, int right, int bottom, int color) {
                            context.fill(left, top, right, bottom, color);
                        }
                        public void text(String value, float x, float y, float scale, int ink, int backdrop, boolean outline) {
                            drawPosterWord(context, client, styled(value, preferences), x, y, scale, ink, backdrop, outline);
                        }
                    });
            return;
        }
        if (!showLyrics) return;
        if (cachedWidth != width || cachedHeight != height || !fontKey.equals(cachedFont)) {
            cachedWidth = width;
            cachedHeight = height;
            cachedFont = fontKey;
            layouts.clear();
        }

        float y = height * .5f;
        var lead = timeline.leadAt(position);
        if (lead != null) {
            var layout = layout(lead, measure, width, height);
            float rowSpan = (layout.rows().size() - 1) * JiAfkCaptionLayout.ROW_HEIGHT * layout.scale();
            drawLine(context, client, lead, layout, width, position, y - rowSpan / 2 + 4 * layout.scale(),
                    1, 0xFFF5F5F5, preferences);
            y += rowSpan / 2 + 5 * layout.scale();
        }
        y += height * (lead == null ? .045f : .012f);
        var backing = timeline.backingAt(position);
        float backingSize = Math.min(.64f, 1.3f / Math.max(1, backing.size()));
        int backingColor = 0xE0F5F5F5;
        for (var line : backing) {
            var layout = layout(line, measure, width, height);
            float scale = layout.scale() * backingSize;
            y += JiAfkCaptionLayout.ROW_HEIGHT * scale;
            drawLine(context, client, line, layout, width, position, y, backingSize, backingColor, preferences);
            y += (layout.rows().size() - 1) * JiAfkCaptionLayout.ROW_HEIGHT * scale;
        }
    }

    private static JiAfkCaptionLayout.Layout layout(JiAfkCaptionLayout.Caption line,
                                                   ToIntFunction<String> measure, int width, int height) {
        return layouts.computeIfAbsent(line, cue -> JiAfkCaptionLayout.fit(cue.words(), measure, width, height));
    }

    private static Text styled(String value, ClientPreferences preferences) {
        var font = preferences.getLyricsFont();
        var text = Text.literal(value);
        return preferences.getLyricsFontWeight().syntheticBold(font)
                ? PlatformTextStyles.withFontBold(text, font.id())
                : PlatformTextStyles.withFont(text, font.id());
    }

    private static void drawPosterWord(DrawContext context, MinecraftClient client, Text value,
                                       float x, float y, float scale, int ink, int background, boolean outline) {
        var font = client.textRenderer;
        var text = value.asOrderedText();
        if (outline) {
            float stroke = Math.clamp(scale * .11f, .55f, 2f);
            for (int row = -1; row <= 1; row++) for (int column = -1; column <= 1; column++) {
                if (row == 0 && column == 0) continue;
                drawPosterGlyph(context, font, text, x + column * stroke, y + row * stroke, scale, ink);
            }
            drawPosterGlyph(context, font, text, x, y, scale, background);
        } else {
            drawPosterGlyph(context, font, text, x, y, scale, ink);
        }
    }

    private static void drawPosterGlyph(DrawContext context, net.minecraft.client.font.TextRenderer font,
                                       net.minecraft.text.OrderedText text,
                                       float x, float y, float scale, int color) {
        GuiTransform.push(context);
        try {
            GuiTransform.translate(context, x, y);
            GuiTransform.scale(context, scale, scale);
            context.drawText(font, text, 0, 0, color, false);
        } finally {
            GuiTransform.pop(context);
        }
    }

    private record FontKey(Object renderer, Object font, Object weight, String family, long revision) { }

    private static void drawLine(DrawContext context, MinecraftClient client,
                                 JiAfkCaptionLayout.Caption line, JiAfkCaptionLayout.Layout layout,
                                 int width, long position, float baseline, float size, int color, ClientPreferences preferences) {
        var font = client.textRenderer;
        var words = line.words();
        float scale = layout.scale() * size;
        float scaleX = 1.18f * scale;
        int rowHeight = JiAfkCaptionLayout.ROW_HEIGHT;
        float stretch = layout.rows().size() > 1 || size < 1 ? .07f : .14f;
        int shadow = 0x88000000;
        for (var row : layout.rows()) {
            float x = width * .5f - row.width() * scaleX / 2;
            for (int i = row.first(); i < row.end(); i++) {
                var word = words.get(i);
                int visible = word.visibleAt(position);
                if (visible == 0) continue;
                String revealed = word.text().substring(0, visible);
                float entrance = preferences.isLyricsAnimations()
                        ? JiAfkCaptionLayout.entrance(words, i, position) : 0;
                var styled = styled(revealed, preferences);
                float left = x + layout.offsets()[i] * scaleX;
                float bottom = baseline - .6f * scale * entrance;
                float scaleY = scale * (1 + stretch * entrance);
                var text = styled.asOrderedText();
                GuiTransform.push(context);
                try {
                    GuiTransform.translate(context, left, bottom);
                    GuiTransform.scale(context, scaleX, scaleY);
                    context.drawText(font, text, 0, -7, shadow, false);
                    context.drawText(font, text, 0, -8, color, false);
                } finally {
                    GuiTransform.pop(context);
                }
            }
            baseline += rowHeight * scale;
        }
    }
}
