package dev.relaylyrics.client.studio.expression;

import dev.relaylyrics.client.studio.animation.EasingCurves;

import java.util.SplittableRandom;

/**
 * Continuous procedural math, smooth gradient/value noise, physics-inspired curves,
 * and deterministic seeded randomness for LyricaScript Expressions.
 */
public final class ProceduralMath {
    private ProceduralMath() { }

    public static double smoothstep(double edge0, double edge1, double x) {
        double span = edge1 - edge0;
        if (Math.abs(span) < 1e-9) return x >= edge1 ? 1.0 : 0.0;
        double t = Math.clamp((x - edge0) / span, 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    public static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    public static double map(double v, double inMin, double inMax, double outMin, double outMax, boolean clampResult) {
        double span = inMax - inMin;
        double t = Math.abs(span) < 1e-9 ? 0.0 : (v - inMin) / span;
        if (clampResult) t = Math.clamp(t, 0.0, 1.0);
        return outMin + (outMax - outMin) * t;
    }

    public static double clamp(double v, double min, double max) {
        double lo = Math.min(min, max);
        double hi = Math.max(min, max);
        return Math.clamp(v, lo, hi);
    }

    public static double ease(double t, double outMin, double outMax, String curveName) {
        double eased = EasingCurves.EasingSpec.named(curveName, 1.70158).sample(Math.clamp(t, 0.0, 1.0));
        return lerp(outMin, outMax, eased);
    }

    public static double easeRange(double t, double tMin, double tMax, double outMin, double outMax) {
        double norm = Math.abs(tMax - tMin) < 1e-9 ? 1.0 : Math.clamp((t - tMin) / (tMax - tMin), 0.0, 1.0);
        double eased = EasingCurves.EasingSpec.EASE_OUT_CUBIC.sample(norm);
        return lerp(outMin, outMax, eased);
    }

    public static double loop(double t, double duration) {
        if (!Double.isFinite(duration) || duration <= 1e-6) return 0.0;
        double m = t % duration;
        return m < 0 ? m + duration : m;
    }

    public static double pingpong(double t, double duration) {
        if (!Double.isFinite(duration) || duration <= 1e-6) return 0.0;
        double cycle = loop(t, duration * 2.0);
        return cycle <= duration ? cycle : (duration * 2.0 - cycle);
    }

    public static double pulse(double t, double freq, double duty) {
        if (!Double.isFinite(freq) || freq <= 1e-6) return 0.0;
        double phase = loop(t * freq, 1.0);
        double d = Math.clamp(duty, 0.01, 0.99);
        if (phase < d) {
            return Math.sin((phase / d) * Math.PI);
        }
        return 0.0;
    }

    public static double bounce(double t, double amp, double freq, double decay) {
        if (t <= 0.0) return 0.0;
        double f = Math.max(0.1, freq);
        double d = Math.max(0.0, decay);
        return Math.abs(Math.sin(t * f * Math.PI)) * amp * Math.exp(-d * t);
    }

    public static double spring(double t, double stiffness, double damping, double mass) {
        if (t <= 0.0) return 0.0;
        double m = Math.max(0.05, mass);
        double k = Math.max(0.1, stiffness);
        double c = Math.max(0.0, damping);
        double omega0 = Math.sqrt(k / m);
        double zeta = c / (2.0 * Math.sqrt(k * m));
        if (zeta < 1.0) {
            double omegaD = omega0 * Math.sqrt(1.0 - zeta * zeta);
            return 1.0 - Math.exp(-zeta * omega0 * t) * (Math.cos(omegaD * t) + (zeta * omega0 / omegaD) * Math.sin(omegaD * t));
        }
        return 1.0 - Math.exp(-omega0 * t) * (1.0 + omega0 * t);
    }

    public static double overshoot(double t, double strength) {
        double x = Math.clamp(t, 0.0, 1.0);
        double s = Double.isFinite(strength) ? Math.clamp(strength, 0.0, 10.0) : 1.70158;
        double xm1 = x - 1.0;
        return 1.0 + (s + 1.0) * xm1 * xm1 * xm1 + s * xm1 * xm1;
    }

    public static double stagger(int index, double delayPerItem, double timeSec) {
        return Math.max(0.0, timeSec - Math.max(0, index) * Math.max(0.0, delayPerItem));
    }

    /** Continuous 1D noise in [-1, 1] using quintic fade interpolation. */
    public static double noise1D(double x) {
        int xi = (int) Math.floor(x);
        double xf = x - xi;
        double u = fade(xf);
        double g0 = grad1(hash1(xi), xf);
        double g1 = grad1(hash1(xi + 1), xf - 1.0);
        return Math.clamp(lerp(g0, g1, u) * 1.4, -1.0, 1.0);
    }

    /** Continuous 2D value/gradient noise in [-1, 1]. */
    public static double noise2D(double x, double y) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        double xf = x - xi, yf = y - yi;
        double u = fade(xf), v = fade(yf);
        double n00 = hashUnit(xi, yi, 0);
        double n10 = hashUnit(xi + 1, yi, 0);
        double n01 = hashUnit(xi, yi + 1, 0);
        double n11 = hashUnit(xi + 1, yi + 1, 0);
        return lerp(lerp(n00, n10, u), lerp(n01, n11, u), v);
    }

    /** Continuous 3D value noise in [-1, 1]. */
    public static double noise3D(double x, double y, double z) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y), zi = (int) Math.floor(z);
        double xf = x - xi, yf = y - yi, zf = z - zi;
        double u = fade(xf), v = fade(yf), w = fade(zf);
        double n000 = hashUnit(xi, yi, zi), n100 = hashUnit(xi + 1, yi, zi);
        double n010 = hashUnit(xi, yi + 1, zi), n110 = hashUnit(xi + 1, yi + 1, zi);
        double n001 = hashUnit(xi, yi, zi + 1), n101 = hashUnit(xi + 1, yi, zi + 1);
        double n011 = hashUnit(xi, yi + 1, zi + 1), n111 = hashUnit(xi + 1, yi + 1, zi + 1);
        double x00 = lerp(n000, n100, u), x10 = lerp(n010, n110, u);
        double x01 = lerp(n001, n101, u), x11 = lerp(n011, n111, u);
        return lerp(lerp(x00, x10, v), lerp(x01, x11, v), w);
    }

    /**
     * Continuous multi-octave After Effects–style wiggle in [-amp, +amp].
     * Never jumps randomly between frames.
     */
    public static double wiggle(double freq, double amp, double timeSec, long seed, int octaves) {
        double f = Math.max(0.0, freq);
        if (f <= 1e-6 || amp == 0.0) return 0.0;
        int oct = Math.clamp(octaves, 1, 4);
        double sum = 0.0;
        double norm = 0.0;
        double weight = 1.0;
        double curFreq = f;
        double seedOffset = (seed & 0xFFFFL) * 0.0371;
        for (int i = 0; i < oct; i++) {
            sum += noise1D(timeSec * curFreq + seedOffset + i * 31.7) * weight;
            norm += weight;
            weight *= 0.5;
            curFreq *= 2.0;
        }
        return (sum / Math.max(1e-9, norm)) * amp;
    }

    public static double seededRandom(long seed, double min, double max) {
        double lo = Math.min(min, max);
        double hi = Math.max(min, max);
        double u = new SplittableRandom(seed).nextDouble();
        return lo + (hi - lo) * u;
    }

    private static double fade(double t) {
        return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    }

    private static long hash1(int x) {
        long h = x * 0x9E3779B97F4A7C15L;
        h ^= (h >>> 30);
        h *= 0xBF58476D1CE4E5B9L;
        h ^= (h >>> 27);
        return h;
    }

    private static double grad1(long hash, double dx) {
        return ((hash & 1L) == 0L ? dx : -dx);
    }

    public static int lerpColor(int a, int b, double t) {
        double c = clamp(t, 0.0, 1.0);
        int ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        int rr = (int) Math.round(ar + (br - ar) * c);
        int rg = (int) Math.round(ag + (bg - ag) * c);
        int rb = (int) Math.round(ab + (bb - ab) * c);
        return (rr << 16) | (rg << 8) | rb;
    }

    private static double hashUnit(int x, int y, int z) {
        long h = x * 374761393L + y * 668265263L + z * 2147483647L;
        h = (h ^ (h >> 13)) * 1274126177L;
        h = h ^ (h >> 16);
        return ((h & 0xFFFFL) / 32767.5) - 1.0;
    }
}
