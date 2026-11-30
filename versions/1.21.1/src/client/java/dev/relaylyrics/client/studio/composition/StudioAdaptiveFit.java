package dev.relaylyrics.client.studio.composition;

import dev.relaylyrics.client.studio.StudioContext;
import dev.relaylyrics.client.studio.StudioOverrides;
import dev.relaylyrics.client.studio.StudioRenderTransform;
import org.joml.Vector3f;

import java.util.List;

/** Conservative animated word envelope in line-height units. Never enlarges past the native fit. */
public final class StudioAdaptiveFit {
    private StudioAdaptiveFit() {}

    public static double factor(List<StudioContext.MeasuredWord> words,
                                List<StudioOverrides.PieceOverride> overrides,
                                StudioOverrides.PieceOverride phrase,
                                double unit, double panelWidth, double panelHeight, double groupRotation) {
        if (words.isEmpty() || unit <= 0 || panelWidth <= 0 || panelHeight <= 0) return 1;
        var pose = StudioRenderTransform.phrase(phrase, 1);
        var point = new Vector3f();
        double maxX = 0, maxY = 0;
        double angle = Math.toRadians(groupRotation), cos = Math.cos(angle), sin = Math.sin(angle);
        for (int i = 0; i < Math.min(words.size(), overrides.size()); i++) {
            var w = words.get(i);
            var o = overrides.get(i);
            if (o == null) o = StudioOverrides.PieceOverride.EMPTY;
            double width = Math.max(.05, w.baseWidth() + Math.abs(value(o.charSpacing(), 0)) * .14
                    * Math.max(0, w.text().codePointCount(0, w.text().length()) - 1));
            double scale = Math.abs(value(o.scaleMultiplier(), 1));
            // Include pivot displacement and the rotated, scaled word bounds.
            var bounds = WordBounds.compute(w.baseX() + value(o.offsetX(), 0), w.baseY() + value(o.offsetY(), 0),
                    value(o.offsetDepth(), 0), width, w.baseHeight(), scale,
                    value(o.scaleX(), 1), value(o.scaleY(), 1), value(o.scaleZ(), 1),
                    value(o.rotationX(), 0), value(o.rotationY(), 0), value(o.rotationDegrees(), 0),
                    value(o.skewX(), 0), value(o.skewY(), 0), "center");
            double padX = Math.abs(value(o.anchorX(), 0)) * width * Math.max(1, scale);
            double padY = Math.abs(value(o.anchorY(), 0)) * Math.max(1, scale);
            for (int corner = 0; corner < 8; corner++) {
                double x = (corner & 1) == 0 ? bounds.minX() - padX : bounds.maxX() + padX;
                double y = (corner & 2) == 0 ? bounds.minY() - padY : bounds.maxY() + padY;
                double z = (corner & 4) == 0 ? bounds.minZ() : bounds.maxZ();
                point.set((float)(x * cos - y * sin), (float)(x * sin + y * cos), (float)z);
                if (pose != null) pose.transformPosition(point);
                maxX = Math.max(maxX, Math.abs(point.x));
                maxY = Math.max(maxY, Math.abs(point.y));
            }
        }
        double result = Math.min(1, Math.min(panelWidth * .94 / Math.max(.001, 2 * maxX * unit),
                panelHeight * .94 / Math.max(.001, 2 * maxY * unit)));
        return Double.isFinite(result) ? Math.max(.01, result) : 1;
    }

    private static double value(Double v, double fallback) {
        return v == null || !Double.isFinite(v) ? fallback : v;
    }

    /** Shrink immediately to stay inside the panel, recover slowly to avoid size pumping. */
    public static final class State {
        private double scale = 1;
        private long sampledAt = Long.MIN_VALUE;
        public double update(double target, long nowNanos) {
            target = Double.isFinite(target) ? Math.clamp(target, .01, 1) : 1;
            if (sampledAt == Long.MIN_VALUE || nowNanos < sampledAt || target < scale) scale = target;
            else {
                double dt = Math.clamp((nowNanos - sampledAt) / 1_000_000_000.0, 0, .1);
                scale += (target - scale) * (1 - Math.exp(-dt * 4));
            }
            sampledAt = nowNanos;
            return scale;
        }
    }
}
