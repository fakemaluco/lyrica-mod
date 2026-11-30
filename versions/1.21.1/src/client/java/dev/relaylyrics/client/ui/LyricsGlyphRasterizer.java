package dev.relaylyrics.client.ui;

import dev.relaylyrics.client.music.LyricsEffectRaster;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.*;
import net.minecraft.text.Text;
import org.joml.Matrix4f;
import java.util.*;

/** Captures the exact shaped font quads without drawing a second copy of the text. */
final class LyricsGlyphRasterizer {
    private LyricsGlyphRasterizer() { }

    private static final Map<Text, VerticalBounds> VERTICAL_CACHE = new LinkedHashMap<>(256, .75f, true);
    record VerticalBounds(double minY, double maxY) { }
    static void clearVerticalBounds() { VERTICAL_CACHE.clear(); }

    static VerticalBounds verticalBounds(Text text) {
        var cached = VERTICAL_CACHE.get(text);
        if (cached != null) return cached;
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (var capture : captureQuads(text).values()) {
            capture.flush();
            for (var quad : capture.quads) {
                min = Math.min(min, quad.y0());
                max = Math.max(max, quad.y1());
            }
        }
        if (!(max > min)) return null;
        var bounds = new VerticalBounds(min, max);
        if (VERTICAL_CACHE.size() >= 256) VERTICAL_CACHE.remove(VERTICAL_CACHE.keySet().iterator().next());
        VERTICAL_CACHE.put(text, bounds);
        return bounds;
    }

    private static Map<RenderLayer, Capture> captureQuads(Text text) {
        Map<RenderLayer, Capture> captures = new LinkedHashMap<>();
        MinecraftClient.getInstance().textRenderer.draw(text, 0, 0, 0xFFFFFFFF, false, new Matrix4f(),
                layer -> captures.computeIfAbsent(layer, ignored -> new Capture()),
                TextRenderer.TextLayerType.NORMAL, 0, LightmapTextureManager.MAX_LIGHT_COORDINATE);
        return captures;
    }

    static LyricsEffectRaster.Mask capture(Text text) {
        var captures = captureQuads(text);
        List<LyricsEffectRaster.Quad> quads = new ArrayList<>();
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        for (var item : captures.entrySet()) {
            item.getValue().flush();
            var atlas = WorldGlyphAtlas.snapshot(item.getKey());
            if (atlas == null) return null;
            for (Quad quad : item.getValue().quads) {
                int x0 = Math.round(quad.u0 * atlas.width()), x1 = Math.round(quad.u1 * atlas.width());
                int y0 = Math.round(quad.v0 * atlas.height()), y1 = Math.round(quad.v1 * atlas.height());
                int width = x1 - x0, height = y1 - y0;
                if (width <= 0 || height <= 0 || width > 1024 || height > 1024) continue;
                float shear = (quad.topX0 - quad.botX0);
                float qLeft = Math.min(quad.topX0, quad.botX0);
                float qRight = Math.max(quad.topX1, quad.botX1);
                minX = Math.min(minX, qLeft);
                minY = Math.min(minY, quad.y0);
                maxX = Math.max(maxX, qRight);
                maxY = Math.max(maxY, quad.y1);
                if (Math.abs(shear) < 0.05f) {
                    byte[] alpha = new byte[width * height];
                    for (int y = 0; y < height; y++) for (int x = 0; x < width; x++)
                        alpha[y * width + x] = (byte) atlas.alpha(x0 + x, y0 + y);
                    quads.add(new LyricsEffectRaster.Quad(qLeft, quad.y0, qRight, quad.y1,
                            width, height, alpha));
                } else {
                    int scale = 4;
                    int outH = height * scale;
                    double baseW = Math.max(1.0, quad.topX1 - quad.topX0);
                    double totalW = Math.max(1.0, qRight - qLeft);
                    int outW = Math.max(1, (int) Math.ceil(width * scale * (totalW / baseW)));
                    byte[] alpha = new byte[outW * outH];
                    for (int oy = 0; oy < outH; oy++) {
                        double ty = (oy + 0.5) / outH;
                        double rowShiftX = (quad.topX0 + (quad.botX0 - quad.topX0) * ty) - qLeft;
                        double rowSpanX = (quad.topX1 + (quad.botX1 - quad.topX1) * ty) - (quad.topX0 + (quad.botX0 - quad.topX0) * ty);
                        int sy = Math.clamp((int) Math.floor(ty * height), 0, height - 1);
                        for (int ox = 0; ox < outW; ox++) {
                            double worldX = ((ox + 0.5) / outW) * totalW;
                            double tx = (worldX - rowShiftX) / Math.max(1e-4, rowSpanX);
                            if (tx < 0 || tx >= 1) continue;
                            int sx = Math.clamp((int) Math.floor(tx * width), 0, width - 1);
                            alpha[oy * outW + ox] = (byte) atlas.alpha(x0 + sx, y0 + sy);
                        }
                    }
                    quads.add(new LyricsEffectRaster.Quad(qLeft, quad.y0, qRight, quad.y1, outW, outH, alpha));
                }
            }
        }
        double extent = Math.max(1.0, Math.max(maxX - minX, maxY - minY));
        double ppu = quads.isEmpty() ? 12.0 : Math.clamp((LyricsEffectRaster.MAX_SIDE - 48.0) / extent, 6.0, 16.0);
        return LyricsEffectRaster.compose(quads, ppu);
    }

    private static final class Capture implements VertexConsumer {
        final List<Quad> quads = new ArrayList<>();
        final float[] vx = new float[4], vy = new float[4];
        float y0, y1, u0, v0, u1, v1;
        int count;
        public VertexConsumer vertex(float x, float y, float z) {
            if (count == 4) flush();
            vx[count] = x; vy[count] = y;
            if (count++ == 0) {
                y0 = y1 = y;
                u0 = v0 = Float.MAX_VALUE; u1 = v1 = -Float.MAX_VALUE;
            } else {
                y0 = Math.min(y0, y);
                y1 = Math.max(y1, y);
            }
            return this;
        }
        public VertexConsumer texture(float u, float v) {
            u0 = Math.min(u0, u); v0 = Math.min(v0, v);
            u1 = Math.max(u1, u); v1 = Math.max(v1, v);
            return this;
        }
        public VertexConsumer color(int r, int g, int b, int a) { return this; }
        public VertexConsumer color(int color) { return this; }
        public VertexConsumer overlay(int u, int v) { return this; }
        public VertexConsumer light(int u, int v) { return this; }
        public VertexConsumer normal(float x, float y, float z) { return this; }
        public VertexConsumer lineWidth(float width) { return this; }
        void flush() {
            if (count == 4) {
                float midY = (y0 + y1) * 0.5f;
                float topX0 = Float.MAX_VALUE, topX1 = -Float.MAX_VALUE;
                float botX0 = Float.MAX_VALUE, botX1 = -Float.MAX_VALUE;
                for (int i = 0; i < 4; i++) {
                    if (vy[i] <= midY) {
                        topX0 = Math.min(topX0, vx[i]);
                        topX1 = Math.max(topX1, vx[i]);
                    } else {
                        botX0 = Math.min(botX0, vx[i]);
                        botX1 = Math.max(botX1, vx[i]);
                    }
                }
                if (topX0 <= topX1 && botX0 <= botX1) {
                    quads.add(new Quad(topX0, topX1, botX0, botX1, y0, y1, u0, v0, u1, v1));
                }
            }
            count = 0;
        }
    }
    private record Quad(float topX0, float topX1, float botX0, float botX1, float y0, float y1,
                        float u0, float v0, float u1, float v1) { }
}
