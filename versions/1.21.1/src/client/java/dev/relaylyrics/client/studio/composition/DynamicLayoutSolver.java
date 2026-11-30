package dev.relaylyrics.client.studio.composition;

import dev.relaylyrics.client.studio.StudioContext;
import dev.relaylyrics.client.studio.StudioOverrides;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Post-animation, post-expression deterministic Dynamic Layout & Reflow solver.
 * Supports FIXED, DYNAMIC, PUSH, ELASTIC, and OVERLAP modes.
 * Runs cleanly without frame-to-frame state so seek/pause/scrub are 100% deterministic.
 */
public final class DynamicLayoutSolver {
    private DynamicLayoutSolver() { }

    public enum Mode {
        FIXED,
        DYNAMIC,
        PUSH,
        ELASTIC,
        OVERLAP;

        public static Mode parse(String raw) {
            if (raw == null || raw.isBlank()) return FIXED;
            return switch (raw.strip().toLowerCase(Locale.ROOT)) {
                case "dynamic" -> DYNAMIC;
                case "push" -> PUSH;
                case "elastic" -> ELASTIC;
                case "overlap" -> OVERLAP;
                default -> FIXED;
            };
        }
    }

    public static List<StudioOverrides.PieceOverride> apply(
            List<StudioOverrides.PieceOverride> overrides,
            StudioContext.PhraseContext ctx,
            double minGap) {
        if (overrides == null || overrides.size() <= 1 || ctx == null || ctx.words().size() != overrides.size()) {
            return overrides;
        }
        Mode mode = Mode.FIXED;
        for (var ov : overrides) {
            if (ov != null && ov.layoutMode() != null && !ov.layoutMode().isBlank()) {
                mode = Mode.parse(ov.layoutMode());
                break;
            }
        }
        if (mode == Mode.FIXED || mode == Mode.OVERLAP) {
            return overrides;
        }

        int n = overrides.size();
        double[] extraX = new double[n];
        double[] widths = new double[n];
        double[] centers = new double[n];
        for (int i = 0; i < n; i++) {
            var mw = ctx.words().get(i);
            var ov = overrides.get(i) == null ? StudioOverrides.PieceOverride.EMPTY : overrides.get(i);
            double sx = (ov.scaleMultiplier() != null ? ov.scaleMultiplier() : 1.0)
                    * (ov.scaleX() != null ? ov.scaleX() : 1.0);
            widths[i] = Math.max(0.1, mw.baseWidth() * sx);
            centers[i] = mw.baseX() + (ov.offsetX() != null ? ov.offsetX() : 0.0);
        }

        double elasticity = mode == Mode.ELASTIC ? 1.18 : 1.0;
        double gap = Math.max(0.05, minGap);
        for (int i = 1; i < n; i++) {
            var prevW = ctx.words().get(i - 1);
            var curW = ctx.words().get(i);
            if (Math.abs(prevW.baseY() - curW.baseY()) > 0.35) continue;
            double prevRight = centers[i - 1] + extraX[i - 1] + widths[i - 1] * 0.5;
            double curLeft = centers[i] + extraX[i] - widths[i] * 0.5;
            double overlap = (prevRight + gap) - curLeft;
            if (overlap > 1e-4) {
                extraX[i] += overlap * elasticity;
            }
        }
        // Keep each measured row centered independently. Unaffected rows must not drift.
        double[] rowShift = new double[n];
        for (int start = 0; start < n;) {
            int end = start + 1;
            while (end < n && Math.abs(ctx.words().get(end).baseY() - ctx.words().get(start).baseY()) <= .35) end++;
            double shift = 0;
            for (int k = start; k < end; k++) shift += extraX[k];
            java.util.Arrays.fill(rowShift, start, end, shift / (end - start));
            start = end;
        }

        List<StudioOverrides.PieceOverride> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            var ov = overrides.get(i);
            double shift = extraX[i] - rowShift[i];
            if (Math.abs(shift) < 1e-4) {
                out.add(ov);
                continue;
            }
            double nextX = (ov.offsetX() != null ? ov.offsetX() : 0.0) + shift;
            out.add(new StudioOverrides.PieceOverride(
                    ov.alphaMultiplier(), ov.scaleMultiplier(),
                    nextX, ov.offsetY(), ov.offsetDepth(),
                    ov.rotationDegrees(), ov.rotationX(), ov.rotationY(),
                    ov.faceColor(), ov.sideColor(), ov.volumetric(), ov.outline(), ov.outlineColor(),
                    ov.bold(), ov.italic(), ov.underline(), ov.strikethrough(), ov.obfuscated(),
                    ov.emissive(), ov.ambientLight(), ov.lightBlend(),
                    ov.scaleX(), ov.scaleY(), ov.scaleZ(), ov.charSpacing(), ov.anchorX(), ov.anchorY(),
                    ov.skewX(), ov.skewY(), ov.textCase(), ov.fontFamily(), ov.fontWeight(), ov.outlineWidth(),
                    ov.fillEnabled(), ov.hollow(), ov.gradientEnd(), ov.shadow(), ov.shadowColor(),
                    ov.shadowOffsetX(), ov.shadowOffsetY(), ov.layoutMode(), ov.visuals(),
                    ov.shadowBlur(), ov.shadowOpacity(), ov.shadowSpread(), ov.bloomRadius(), ov.bloomIntensity(), ov.blur()).sanitize());
        }
        return out;
    }
}
