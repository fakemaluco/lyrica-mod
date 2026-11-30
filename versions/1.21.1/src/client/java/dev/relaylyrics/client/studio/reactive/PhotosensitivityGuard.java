package dev.relaylyrics.client.studio.reactive;

/**
 * Slew-rate limiter and hard safety clamp for global world/screen reactive parameters
 * to prevent harsh strobing and motion discomfort.
 */
public final class PhotosensitivityGuard {
    public static final double MAX_FOV_PULSE = 10.0;
    public static final double MAX_FOV_RATE_PER_SEC = 45.0;
    public static final double MAX_SKY_PULSE = 0.45;
    public static final double MAX_BLOOM = 0.85;
    public static final double MAX_CHROMATIC = 0.50;
    public static final double MAX_DISTORTION = 0.25;
    public static final double MAX_EXPOSURE_DELTA = 0.35;
    public static final double MAX_LUMINANCE_RATE_PER_SEC = 1.6;

    private double fovPulse;
    private double skyPulse;
    private double bloom;
    private double exposureDelta;
    private double chromatic;
    private double distortion;
    private long lastNanos;

    public record Filtered(
            double fovPulse,
            double skyPulse,
            double bloom,
            double exposureDelta,
            double chromatic,
            double distortion) {
        public static final Filtered NEUTRAL = new Filtered(0, 0, 0, 0, 0, 0);
    }

    public Filtered filter(
            long nowNanos,
            double targetFovPulse,
            double targetSkyPulse,
            double targetBloom,
            double targetExposureDelta,
            double targetChromatic,
            double targetDistortion) {
        double dt = lastNanos == 0 || nowNanos <= lastNanos
                ? 1.0 / 60.0
                : Math.min(0.1, (nowNanos - lastNanos) / 1_000_000_000.0);
        lastNanos = nowNanos;

        double clampedFov = clampFinite(targetFovPulse, -MAX_FOV_PULSE, MAX_FOV_PULSE);
        double clampedSky = clampFinite(targetSkyPulse, 0.0, MAX_SKY_PULSE);
        double clampedBloom = clampFinite(targetBloom, 0.0, MAX_BLOOM);
        double clampedExp = clampFinite(targetExposureDelta, -MAX_EXPOSURE_DELTA, MAX_EXPOSURE_DELTA);
        double clampedChromatic = clampFinite(targetChromatic, 0.0, MAX_CHROMATIC);
        double clampedDistort = clampFinite(targetDistortion, 0.0, MAX_DISTORTION);

        fovPulse = stepToward(fovPulse, clampedFov, MAX_FOV_RATE_PER_SEC * dt);
        double lumStep = MAX_LUMINANCE_RATE_PER_SEC * dt;
        skyPulse = stepToward(skyPulse, clampedSky, lumStep);
        bloom = stepToward(bloom, clampedBloom, lumStep);
        exposureDelta = stepToward(exposureDelta, clampedExp, lumStep * 0.75);
        chromatic = stepToward(chromatic, clampedChromatic, 2.0 * dt);
        distortion = stepToward(distortion, clampedDistort, 1.2 * dt);

        return new Filtered(fovPulse, skyPulse, bloom, exposureDelta, chromatic, distortion);
    }

    public void reset() {
        fovPulse = skyPulse = bloom = exposureDelta = chromatic = distortion = 0.0;
        lastNanos = 0L;
    }

    private static double stepToward(double current, double target, double maxStep) {
        double delta = target - current;
        if (Math.abs(delta) <= maxStep) return target;
        return current + Math.copySign(maxStep, delta);
    }

    private static double clampFinite(double value, double min, double max) {
        return Double.isFinite(value) ? Math.clamp(value, min, max) : 0.0;
    }
}
