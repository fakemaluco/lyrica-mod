package dev.relaylyrics.client.compat;

import java.awt.Color;
import java.awt.Font;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.IOException;
import java.awt.FontFormatException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Rasterizes the same letter shapes for both the cutout and the light caption. */
public final class JiAfkWhiteMask {
    private static final Font FONT = loadFont();
    private static final Font FALLBACK = new Font(Font.SANS_SERIF, Font.PLAIN, 9);
    private static final FontRenderContext FONT_CONTEXT = new FontRenderContext(null, false, true);
    private final Map<String, TextLayout> glyphs = new LinkedHashMap<>();
    private BufferedImage image;
    private int top, bottom;

    public void begin(int width, int height) {
        if (image == null || image.getWidth() != width || image.getHeight() != height) {
            image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        } else if (top < bottom) {
            java.util.Arrays.fill(pixels(), top * width, bottom * width, (byte) 0);
        }
        top = height;
        bottom = 0;
    }

    public void cut(String text, int advance, float x, float y, float scaleX, float scaleY) {
        if (glyphs.size() >= 256 && !glyphs.containsKey(text)) glyphs.clear();
        TextLayout layout = glyphs.computeIfAbsent(text, word -> new TextLayout(word,
                FONT.canDisplayUpTo(word) < 0 ? FONT : FALLBACK, FONT_CONTEXT));
        var transform = AffineTransform.getTranslateInstance(x, y);
        transform.scale(scaleX * advance / Math.max(1, layout.getAdvance()), scaleY);
        Shape shape = layout.getOutline(transform);
        var bounds = shape.getBounds();
        if (bounds.isEmpty()) return;
        top = Math.min(top, Math.max(0, bounds.y));
        bottom = Math.max(bottom, Math.min(image.getHeight(), bounds.y + bounds.height));
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fill(shape);
        } finally {
            graphics.dispose();
        }
    }

    public void draw(Rectangle fill, boolean outside) {
        if (top >= bottom) return;
        int width = image.getWidth();
        if (outside && top > 0) fill.draw(0, 0, width, top);
        if (outside && bottom < image.getHeight()) fill.draw(0, bottom, width, image.getHeight());
        byte[] pixels = pixels();
        for (int y = top; y < bottom; y++) {
            int offset = y * width;
            int x = 0;
            while (x < width) {
                while (x < width && (pixels[offset + x] == 0) != outside) x++;
                int start = x;
                while (x < width && (pixels[offset + x] == 0) == outside) x++;
                if (x > start) fill.draw(start, y, x, y + 1);
            }
        }
    }

    private byte[] pixels() {
        return ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
    }

    private static Font loadFont() {
        try (var input = JiAfkWhiteMask.class.getResourceAsStream("/assets/relaylyrics/font/ji_caption.ttf")) {
            if (input != null) return Font.createFont(Font.TRUETYPE_FONT, input).deriveFont(9f);
        } catch (IOException | FontFormatException ignored) { }
        return new Font(Font.SANS_SERIF, Font.PLAIN, 9);
    }

    @FunctionalInterface
    public interface Rectangle {
        void draw(int left, int top, int right, int bottom);
    }
}
