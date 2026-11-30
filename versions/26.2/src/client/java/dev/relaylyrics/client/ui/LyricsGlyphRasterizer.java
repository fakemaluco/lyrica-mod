package dev.relaylyrics.client.ui;

import dev.relaylyrics.client.music.LyricsEffectRaster;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;
import java.util.*;

/** Captures the exact shaped font quads without drawing a second copy of the text. */
final class LyricsGlyphRasterizer {
    private LyricsGlyphRasterizer() { }

    private static final Map<Component, VerticalBounds> VERTICAL_CACHE = new LinkedHashMap<>(256, .75f, true);
    record VerticalBounds(double minY, double maxY) { }
    static void clearVerticalBounds() { VERTICAL_CACHE.clear(); }

    static VerticalBounds verticalBounds(Component text) {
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

    private static Map<RenderType, Capture> captureQuads(Component text) {
        Map<RenderType, Capture> captures = new LinkedHashMap<>();
        FontCompat.drawInBatch(Minecraft.getInstance().font, text, 0, 0, 0xFFFFFFFF, false, new Matrix4f(),
                layer -> captures.computeIfAbsent(layer, ignored -> new Capture()),
                Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        return captures;
    }

    static LyricsEffectRaster.Mask capture(Component text) {
        var captures = captureQuads(text);
        List<LyricsEffectRaster.Quad> quads = new ArrayList<>();
        for (var item : captures.entrySet()) {
            item.getValue().flush();
            var atlas = WorldGlyphAtlas.snapshot(item.getKey());
            if (atlas == null) return null;
            for (Quad quad : item.getValue().quads) {
                int x0 = Math.round(quad.u0 * atlas.width()), x1 = Math.round(quad.u1 * atlas.width());
                int y0 = Math.round(quad.v0 * atlas.height()), y1 = Math.round(quad.v1 * atlas.height());
                int width = x1 - x0, height = y1 - y0;
                if (width <= 0 || height <= 0 || width > 1024 || height > 1024) continue;
                byte[] alpha = new byte[width * height];
                for (int y = 0; y < height; y++) for (int x = 0; x < width; x++)
                    alpha[y * width + x] = (byte) atlas.alpha(x0 + x, y0 + y);
                quads.add(new LyricsEffectRaster.Quad(quad.x0, quad.y0, quad.x1, quad.y1,
                        width, height, alpha));
            }
        }
        return LyricsEffectRaster.compose(quads, 4);
    }

    private static final class Capture implements VertexConsumer {
        final List<Quad> quads = new ArrayList<>();
        float x0, y0, x1, y1, u0, v0, u1, v1;
        int count;
        public VertexConsumer addVertex(float x, float y, float z) {
            if (count == 4) flush();
            if (count++ == 0) {
                x0 = x1 = x; y0 = y1 = y;
                u0 = v0 = Float.MAX_VALUE; u1 = v1 = -Float.MAX_VALUE;
            } else {
                x0 = Math.min(x0, x); y0 = Math.min(y0, y);
                x1 = Math.max(x1, x); y1 = Math.max(y1, y);
            }
            return this;
        }
        public VertexConsumer setUv(float u, float v) {
            u0 = Math.min(u0, u); v0 = Math.min(v0, v);
            u1 = Math.max(u1, u); v1 = Math.max(v1, v);
            return this;
        }
        public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        public VertexConsumer setColor(int color) { return this; }
        public VertexConsumer setUv1(int u, int v) { return this; }
        public VertexConsumer setUv2(int u, int v) { return this; }
        public VertexConsumer setOverlay(int u, int v) { return this; }
        public VertexConsumer setLight(int u, int v) { return this; }
        public VertexConsumer setNormal(float x, float y, float z) { return this; }
        public VertexConsumer setUv3(float u, float v) { return this; }
        public VertexConsumer setLineWidth(float width) { return this; }
        void flush() {
            if (count == 4) quads.add(new Quad(x0, y0, x1, y1, u0, v0, u1, v1));
            count = 0;
        }
    }
    private record Quad(float x0, float y0, float x1, float y1,
                        float u0, float v0, float u1, float v1) { }
}
