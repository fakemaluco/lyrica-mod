package dev.relaylyrics.client.studio.particles;

import dev.relaylyrics.client.studio.StudioAdaptiveQuality;

import java.util.Random;

/**
 * Zero-GC pre-allocated ring-buffer particle pool for custom sprite particles
 * and pooled simulation with strict spawn-rate and active-count caps.
 */
public final class CustomParticlePool {
    public static final int CAPACITY = 600;
    public static final double MAX_DISTANCE = 256.0;

    private final boolean[] active = new boolean[CAPACITY];
    private final double[] x = new double[CAPACITY];
    private final double[] y = new double[CAPACITY];
    private final double[] z = new double[CAPACITY];
    private final double[] vx = new double[CAPACITY];
    private final double[] vy = new double[CAPACITY];
    private final double[] vz = new double[CAPACITY];
    private final double[] age = new double[CAPACITY];
    private final double[] lifetime = new double[CAPACITY];
    private final double[] sizeStart = new double[CAPACITY];
    private final double[] sizeEnd = new double[CAPACITY];
    private final double[] rotStart = new double[CAPACITY];
    private final double[] rotEnd = new double[CAPACITY];
    private final double[] fadeIn = new double[CAPACITY];
    private final double[] fadeOut = new double[CAPACITY];
    private final double[] gravity = new double[CAPACITY];
    private final double[] amplitude = new double[CAPACITY];
    private final double[] frequency = new double[CAPACITY];
    private final double[] drag = new double[CAPACITY];
    private final double[] phase = new double[CAPACITY];
    private final boolean[] seeThrough = new boolean[CAPACITY];
    private final int[] rgb = new int[CAPACITY];
    private final String[] spriteIds = new String[CAPACITY];

    private int cursor;
    private int activeCount;
    private long windowStartNanos;
    private int spawnsInWindow;

    public int activeCount() {
        return activeCount;
    }

    public int capacity() {
        return CAPACITY;
    }

    public boolean tryReserveSpawn(StudioAdaptiveQuality.Tier tier, double distanceToCamera, long nowNanos) {
        return tryReserveSpawn(tier, distanceToCamera, nowNanos, false);
    }

    public boolean tryReserveSpawn(StudioAdaptiveQuality.Tier tier, double distanceToCamera, long nowNanos, boolean alwaysVisible) {
        if (tier == null || tier == StudioAdaptiveQuality.Tier.LOW) return false;
        if (!alwaysVisible && distanceToCamera > MAX_DISTANCE) return false;
        if (activeCount >= Math.min(CAPACITY, tier.maxActiveParticles())) return false;
        if (windowStartNanos == 0 || nowNanos - windowStartNanos >= 1_000_000_000L || nowNanos < windowStartNanos) {
            windowStartNanos = nowNanos;
            spawnsInWindow = 0;
        }
        if (spawnsInWindow >= tier.maxSpawnsPerSecond()) return false;
        spawnsInWindow++;
        return true;
    }

    public boolean spawn(
            StudioAdaptiveQuality.Tier tier,
            double distanceToCamera,
            long nowNanos,
            double px, double py, double pz,
            double pvx, double pvy, double pvz,
            double lifeSec,
            double sStart, double sEnd,
            double rStart, double rEnd,
            double fIn, double fOut,
            double grav,
            int colorRgb,
            String spriteId) {
        return spawn(tier, distanceToCamera, nowNanos, px, py, pz, pvx, pvy, pvz,
                lifeSec, sStart, sEnd, rStart, rEnd, fIn, fOut, grav,
                0.0, 3.5, 0.0, false, false, colorRgb, spriteId);
    }

    public boolean spawn(
            StudioAdaptiveQuality.Tier tier,
            double distanceToCamera,
            long nowNanos,
            double px, double py, double pz,
            double pvx, double pvy, double pvz,
            double lifeSec,
            double sStart, double sEnd,
            double rStart, double rEnd,
            double fIn, double fOut,
            double grav,
            double amp,
            double freq,
            double dragVal,
            boolean alwaysVisible,
            boolean isSeeThrough,
            int colorRgb,
            String spriteId) {
        if (!tryReserveSpawn(tier, distanceToCamera, nowNanos, alwaysVisible)) return false;
        int slot = findSlot();
        if (slot < 0) return false;
        if (!active[slot]) activeCount++;
        active[slot] = true;
        x[slot] = px; y[slot] = py; z[slot] = pz;
        vx[slot] = pvx; vy[slot] = pvy; vz[slot] = pvz;
        age[slot] = 0.0;
        lifetime[slot] = Math.max(0.05, lifeSec);
        sizeStart[slot] = sStart;
        sizeEnd[slot] = sEnd;
        rotStart[slot] = rStart;
        rotEnd[slot] = rEnd;
        fadeIn[slot] = Math.max(0.0, fIn);
        fadeOut[slot] = Math.max(0.0, fOut);
        gravity[slot] = grav;
        amplitude[slot] = amp;
        frequency[slot] = freq;
        drag[slot] = Math.max(0.0, dragVal);
        phase[slot] = (slot * 1.61803398875) % (Math.PI * 2.0);
        seeThrough[slot] = isSeeThrough;
        rgb[slot] = colorRgb & 0xFFFFFF;
        spriteIds[slot] = spriteId == null ? "" : spriteId;
        return true;
    }

    private int findSlot() {
        for (int i = 0; i < CAPACITY; i++) {
            int idx = (cursor + i) % CAPACITY;
            if (!active[idx]) {
                cursor = (idx + 1) % CAPACITY;
                return idx;
            }
        }
        return -1;
    }

    public void step(double dtSec) {
        if (activeCount == 0 || dtSec <= 0.0) return;
        double clampedDt = Math.min(0.1, dtSec);
        for (int i = 0; i < CAPACITY; i++) {
            if (!active[i]) continue;
            age[i] += clampedDt;
            if (age[i] >= lifetime[i]) {
                active[i] = false;
                spriteIds[i] = null;
                activeCount = Math.max(0, activeCount - 1);
                continue;
            }
            vy[i] += gravity[i] * clampedDt;
            if (drag[i] > 0.0) {
                double damp = Math.exp(-drag[i] * clampedDt);
                vx[i] *= damp;
                vy[i] *= damp;
                vz[i] *= damp;
            }
            double driftX = 0.0, driftY = 0.0;
            if (amplitude[i] > 1e-4) {
                double w = frequency[i] * age[i] + phase[i];
                driftX = Math.cos(w) * amplitude[i] * clampedDt;
                driftY = Math.sin(w * 1.15) * amplitude[i] * 0.65 * clampedDt;
            } else {
                double w = 3.2 * age[i] + phase[i];
                driftX = Math.cos(w) * 0.025 * clampedDt;
                driftY = Math.sin(w * 1.2) * 0.018 * clampedDt;
            }
            x[i] += vx[i] * clampedDt + driftX;
            y[i] += vy[i] * clampedDt + driftY;
            z[i] += vz[i] * clampedDt;
        }
    }

    public interface ParticleConsumer {
        void accept(double x, double y, double z, double size, double rotDeg, double alpha, int rgb, String spriteId);
    }

    public interface RichParticleConsumer {
        void accept(double x, double y, double z, double size, double rotDeg, double alpha, int rgb, String spriteId, boolean seeThrough);
    }

    public void forEachActive(ParticleConsumer consumer) {
        if (consumer == null) return;
        forEachActive((px, py, pz, size, rot, alpha, c, sid, st) -> consumer.accept(px, py, pz, size, rot, alpha, c, sid));
    }

    public void forEachActive(RichParticleConsumer consumer) {
        if (activeCount == 0 || consumer == null) return;
        for (int i = 0; i < CAPACITY; i++) {
            if (!active[i]) continue;
            double t = Math.clamp(age[i] / lifetime[i], 0.0, 1.0);
            double size = sizeStart[i] + (sizeEnd[i] - sizeStart[i]) * t;
            double rot = rotStart[i] + (rotEnd[i] - rotStart[i]) * t;
            double alpha = 1.0;
            double effFadeIn = Math.max(0.055, fadeIn[i]);
            if (age[i] < effFadeIn) {
                double u = Math.clamp(age[i] / effFadeIn, 0.0, 1.0);
                alpha = Math.min(alpha, u * u * (3.0 - 2.0 * u));
            }
            double remaining = lifetime[i] - age[i];
            double effFadeOut = Math.max(fadeOut[i], lifetime[i] * 0.25);
            if (effFadeOut > 1e-4 && remaining < effFadeOut) {
                double u = Math.clamp(remaining / effFadeOut, 0.0, 1.0);
                alpha = Math.min(alpha, u * u * (3.0 - 2.0 * u));
            }
            consumer.accept(x[i], y[i], z[i], size, rot, Math.clamp(alpha, 0.0, 1.0), rgb[i], spriteIds[i], seeThrough[i]);
        }
    }

    public void clear() {
        for (int i = 0; i < CAPACITY; i++) {
            active[i] = false;
            spriteIds[i] = null;
        }
        activeCount = 0;
        cursor = 0;
        spawnsInWindow = 0;
        windowStartNanos = 0L;
    }

    public static void sampleOrigin(
            ParticleSpec.Origin origin,
            double cx, double cy, double cz,
            double rx, double ry, double rz,
            double ux, double uy, double uz,
            double width, double height,
            Random rng,
            double[] outXyzu) {
        sampleOrigin(origin, cx, cy, cz, rx, ry, rz, ux, uy, uz, width, height, 0.0,
                rng.nextDouble(), rng.nextDouble(), rng.nextDouble(), outXyzu);
    }

    public static void sampleOrigin(
            ParticleSpec.Origin origin,
            double cx, double cy, double cz,
            double rx, double ry, double rz,
            double ux, double uy, double uz,
            double width, double height,
            double spread,
            double r1,
            double r2,
            double r3,
            double[] outXyzu) {
        double effSpread = Math.max(0.0, spread);
        double uNorm = 0.5;
        double vNorm = 0.5;
        double localX;
        double localY;
        switch (origin) {
            case CENTER -> {
                double angle = r1 * Math.PI * 2.0;
                double rad = Math.sqrt(r2);
                double radX = width * 0.18 + effSpread * 0.28;
                double radY = height * 0.18 + effSpread * 0.22;
                localX = Math.cos(angle) * rad * radX;
                localY = Math.sin(angle) * rad * radY;
                uNorm = Math.clamp(0.5 + localX / Math.max(0.1, width), 0.0, 1.0);
            }
            case EDGES -> {
                uNorm = r1 < 0.5 ? 0.0 : 1.0;
                vNorm = r2;
                localX = (uNorm - 0.5) * (width + effSpread * 0.20);
                localY = (vNorm - 0.5) * (height + effSpread * 0.20);
            }
            case BOUNDS, SURFACE -> {
                uNorm = r1;
                vNorm = r2;
                localX = (uNorm - 0.5) * (width + effSpread * 0.35);
                localY = (vNorm - 0.5) * (height + effSpread * 0.35);
            }
            case OUTLINE -> {
                int side = Math.min(3, (int) (r1 * 4.0));
                double edgeT = r2;
                switch (side) {
                    case 0 -> { uNorm = edgeT; vNorm = 0.0; }
                    case 1 -> { uNorm = edgeT; vNorm = 1.0; }
                    case 2 -> { uNorm = 0.0; vNorm = edgeT; }
                    default -> { uNorm = 1.0; vNorm = edgeT; }
                }
                localX = (uNorm - 0.5) * (width + effSpread * 0.24);
                localY = (vNorm - 0.5) * (height + effSpread * 0.24);
            }
            default -> {
                localX = 0.0;
                localY = 0.0;
            }
        }
        // Normal axis (right x up) gives subtle 3D depth jitter proportional to spread.
        double nx = ry * uz - rz * uy;
        double ny = rz * ux - rx * uz;
        double nz = rx * uy - ry * ux;
        double localZ = (r3 - 0.5) * (0.12 + effSpread * 0.28);
        outXyzu[0] = cx + rx * localX + ux * localY + nx * localZ;
        outXyzu[1] = cy + ry * localX + uy * localY + ny * localZ;
        outXyzu[2] = cz + rz * localX + uz * localY + nz * localZ;
        outXyzu[3] = uNorm;
    }

    public static int lerpRgb(int startRgb, int endRgb, double t) {
        double clamped = Math.clamp(t, 0.0, 1.0);
        int r1 = (startRgb >> 16) & 0xFF, g1 = (startRgb >> 8) & 0xFF, b1 = startRgb & 0xFF;
        int r2 = (endRgb >> 16) & 0xFF, g2 = (endRgb >> 8) & 0xFF, b2 = endRgb & 0xFF;
        int r = (int) Math.round(r1 + (r2 - r1) * clamped);
        int g = (int) Math.round(g1 + (g2 - g1) * clamped);
        int b = (int) Math.round(b1 + (b2 - b1) * clamped);
        return (r << 16) | (g << 8) | b;
    }
}
