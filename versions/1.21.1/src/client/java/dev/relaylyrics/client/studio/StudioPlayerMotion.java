package dev.relaylyrics.client.studio;

import java.util.Locale;

/** Placement relative to the interpolated player or render camera. */
public record StudioPlayerMotion(Mode mode, Double radius, Double height, Double speed,
                                 Double phase, Double spread, Double cameraDistance,
                                 Boolean followYaw, Boolean followPitch, Double followSmoothing,
                                 Double screenAnchorX, Double screenAnchorY, Double parallax,
                                 Boolean constantScreenSize, Double cameraDeadzone) {
    public enum Mode { WORLD, FOLLOW, ORBIT, CIRCLE, CAMERA_FOLLOW }

    public StudioPlayerMotion(Mode mode, Double radius, Double height, Double speed, Double phase, Double spread) {
        this(mode, radius, height, speed, phase, spread, null, null, null, null,
                null, null, null, null, null);
    }

    public StudioPlayerMotion(Mode mode, Double radius, Double height, Double speed,
                              Double phase, Double spread, Double cameraDistance,
                              Boolean followYaw, Boolean followPitch, Double followSmoothing) {
        this(mode, radius, height, speed, phase, spread, cameraDistance, followYaw, followPitch, followSmoothing,
                null, null, null, null, null);
    }

    public boolean cameraFollowing() {
        return mode == Mode.CAMERA_FOLLOW;
    }

    public double cameraFollowDistance() {
        return value(cameraDistance, 6.0, 1.5, 256.0);
    }

    public double cameraFollowHalfLife() {
        return value(followSmoothing, .05, 0, .5);
    }

    public double screenAnchorXOrDefault() {
        return value(screenAnchorX, 0.5, 0.05, 0.95);
    }

    public double screenAnchorYOrDefault() {
        return value(screenAnchorY, 0.5, 0.05, 0.95);
    }

    public double parallaxAmount() {
        return value(parallax, 0.0, -1.0, 1.0);
    }

    public boolean isConstantScreenSize() {
        return Boolean.TRUE.equals(constantScreenSize);
    }

    public double cameraDeadzoneDegrees() {
        return value(cameraDeadzone, 0.0, 0.0, 45.0);
    }

    public static Mode parseMode(String name) {
        return Mode.valueOf(name.strip().toUpperCase(Locale.ROOT));
    }

    public record Offset(double x, double y, double z) { }

    public boolean attached() {
        return mode == Mode.FOLLOW || mode == Mode.ORBIT || mode == Mode.CIRCLE || cameraFollowing();
    }

    public StudioPlayerMotion merge(StudioPlayerMotion next) {
        if (next == null) return this;
        return new StudioPlayerMotion(next.mode != null ? next.mode : mode,
                next.radius != null ? next.radius : radius, next.height != null ? next.height : height,
                next.speed != null ? next.speed : speed, next.phase != null ? next.phase : phase,
                next.spread != null ? next.spread : spread,
                next.cameraDistance != null ? next.cameraDistance : cameraDistance,
                next.followYaw != null ? next.followYaw : followYaw,
                next.followPitch != null ? next.followPitch : followPitch,
                next.followSmoothing != null ? next.followSmoothing : followSmoothing,
                next.screenAnchorX != null ? next.screenAnchorX : screenAnchorX,
                next.screenAnchorY != null ? next.screenAnchorY : screenAnchorY,
                next.parallax != null ? next.parallax : parallax,
                next.constantScreenSize != null ? next.constantScreenSize : constantScreenSize,
                next.cameraDeadzone != null ? next.cameraDeadzone : cameraDeadzone);
    }

    public Offset sampleWord(double initialHeading, int index, int count, double extraHeight) {
        return sampleWord(initialHeading, 0L, index, count, extraHeight);
    }

    /** Circle speed is opt-in; existing circles retain their stationary behavior. */
    public Offset sampleWord(double initialHeading, long songMillis, int index, int count, double extraHeight) {
        return sample(initialHeading + 2 * Math.PI * index / Math.max(1, count), songMillis, 0, extraHeight);
    }

    public Offset sample(double initialHeading, long songMillis, int page, double extraHeight) {
        double angle = initialHeading + Math.toRadians(value(phase, 0, -360, 360)
                + page * value(spread, 24, -180, 180));
        if (mode == Mode.ORBIT || mode == Mode.CIRCLE) {
            double rotation = value(speed, mode == Mode.ORBIT ? 30 : 0, -180, 180) * (songMillis / 1000.0);
            angle += Math.toRadians(rotation % 360);
        }
        double r = value(radius, 4.0, 1.8, 16.0);
        return new Offset(Math.sin(angle) * r, value(height, 0.45, -4, 8) + extraHeight,
                Math.cos(angle) * r);
    }

    private static double value(Double v, double fallback, double min, double max) {
        return v != null && Double.isFinite(v) ? Math.clamp(v, min, max) : fallback;
    }
}
