package dev.relaylyrics.client.karaoke;

/** Clips the world geometry to the painted surface, independently of shader-pack alpha testing. */
final class KaraokeSurfaceMesh {
    private static final int CORNER_STEPS = 8;

    @FunctionalInterface
    interface Strip {
        void draw(float top, float bottom, float topLeft, float topRight, float bottomLeft, float bottomRight);
    }

    private KaraokeSurfaceMesh() { }

    static void draw(float x, float y, float width, float height, float radius,
                     float clipLeft, float clipRight, Strip strip) {
        float left = Math.max(x, clipLeft), right = Math.min(x + width, clipRight);
        if (left >= right || height <= 0) return;
        float r = Math.clamp(radius, 0, Math.min(width, height) / 2);
        if (r == 0) {
            strip.draw(y, y + height, left, right, left, right);
            return;
        }
        for (int i = 0; i < CORNER_STEPS; i++) {
            // Sample the arc by angle so the first segment near the top edge stays small.
            double a = i * Math.PI / (2 * CORNER_STEPS), b = (i + 1) * Math.PI / (2 * CORNER_STEPS);
            float top = r * (1 - (float) Math.cos(a)), bottom = r * (1 - (float) Math.cos(b));
            float insetTop = r * (1 - (float) Math.sin(a)), insetBottom = r * (1 - (float) Math.sin(b));
            emit(strip, x, x + width, left, right, y + top, y + bottom, insetTop, insetBottom);
            emit(strip, x, x + width, left, right, y + height - bottom, y + height - top, insetBottom, insetTop);
        }
        if (height > 2 * r) strip.draw(y + r, y + height - r, left, right, left, right);
    }

    private static void emit(Strip strip, float x, float end, float left, float right,
                             float top, float bottom, float insetTop, float insetBottom) {
        float lt = Math.clamp(x + insetTop, left, right), rt = Math.clamp(end - insetTop, left, right);
        float lb = Math.clamp(x + insetBottom, left, right), rb = Math.clamp(end - insetBottom, left, right);
        if (lt < rt || lb < rb) strip.draw(top, bottom, lt, rt, lb, rb);
    }
}
