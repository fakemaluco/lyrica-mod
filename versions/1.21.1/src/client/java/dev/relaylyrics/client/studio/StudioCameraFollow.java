package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsSpatial.Basis;
import dev.relaylyrics.client.music.WorldLyricsSpatial.Vector;

/** One camera-relative world pose per render frame, shared by every lyric in that frame. */
public final class StudioCameraFollow {
    private static final double HALF_LIFE_EXPONENT = Math.log(2);
    private static final double CUT_DISTANCE = 8;
    private static final double MIN_TARGET_ALIGNMENT = Math.cos(Math.toRadians(45));
    private static final Vector WORLD_UP = new Vector(0, 1, 0);
    private Pose pose;
    private Vector previousCamera;
    private StudioPlayerMotion settings;
    private Object perspective;
    private long frame;
    private double initialYaw, initialPitch;
    private double trackedYaw, trackedPitch;
    private double prevRawYaw, prevRawPitch;

    public record Pose(Vector center, Basis basis, double distance, double screenScaleFactor) {
        public Pose(Vector center, Basis basis, double distance) {
            this(center, basis, distance, 1.0);
        }
    }

    public void reset() {
        pose = null;
        previousCamera = null;
        settings = null;
        perspective = null;
    }

    public Pose sample(long frameNanos, Object perspective, StudioPlayerMotion motion,
                       Vector camera, Vector forward, Vector up) {
        if (pose != null && frame == frameNanos) return pose;
        forward = forward.normalized();
        Vector right = forward.cross(up);
        double horizontal = Math.hypot(forward.x(), forward.z());
        double rawYaw = horizontal > 1e-3 ? Math.atan2(forward.x(), forward.z())
                : (right.length() > 1e-5 ? Math.atan2(right.z(), -right.x()) : (pose != null ? prevRawYaw : 0.0));
        double rawPitch = Math.atan2(forward.y(), horizontal);
        boolean cut = pose == null || this.perspective != perspective || !motion.equals(settings)
                || frameNanos < frame || frameNanos - frame > 500_000_000L
                || camera.subtract(previousCamera).length() > CUT_DISTANCE;
        if (cut) {
            initialYaw = rawYaw;
            initialPitch = rawPitch;
            trackedYaw = rawYaw;
            trackedPitch = rawPitch;
            prevRawYaw = rawYaw;
            prevRawPitch = rawPitch;
        }
        double yaw = rawYaw;
        double pitch = rawPitch;
        double deadzoneRad = Math.toRadians(motion.cameraDeadzoneDegrees());
        if (!cut && deadzoneRad > 1e-6) {
            double yawDiff = wrapAngle(rawYaw - trackedYaw);
            if (Math.abs(yawDiff) > deadzoneRad) {
                trackedYaw = wrapAngle(trackedYaw + yawDiff - Math.copySign(deadzoneRad, yawDiff));
            }
            double pitchDiff = rawPitch - trackedPitch;
            if (Math.abs(pitchDiff) > deadzoneRad) {
                trackedPitch += pitchDiff - Math.copySign(deadzoneRad, pitchDiff);
            }
            yaw = trackedYaw;
            pitch = trackedPitch;
        } else {
            trackedYaw = rawYaw;
            trackedPitch = rawPitch;
        }
        if (Boolean.FALSE.equals(motion.followYaw())) yaw = initialYaw;
        if (Boolean.FALSE.equals(motion.followPitch())) pitch = initialPitch;

        Vector direction = new Vector(Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
        double distance = motion.cameraFollowDistance();
        Vector target = camera.add(direction.scale(distance));

        // Screen anchor offset (0.5, 0.5 = center; y=0.35 = upper third)
        Vector camRight = new Vector(-Math.cos(yaw), 0, Math.sin(yaw)).normalized();
        Vector camUp = camRight.cross(direction).normalized();
        double anchorOffsetX = (motion.screenAnchorXOrDefault() - 0.5) * distance * 1.1;
        double anchorOffsetY = (0.5 - motion.screenAnchorYOrDefault()) * distance * 0.75;
        target = target.add(camRight.scale(anchorOffsetX)).add(camUp.scale(anchorOffsetY));

        // Parallax counter-shift proportional to angular velocity
        double parallaxAmt = motion.parallaxAmount();
        if (!cut && Math.abs(parallaxAmt) > 1e-4) {
            double horizWeight = Math.clamp(horizontal / 0.15, 0.0, 1.0);
            double dYaw = wrapAngle(rawYaw - prevRawYaw) * horizWeight;
            double dPitch = rawPitch - prevRawPitch;
            target = target.add(camRight.scale(-dYaw * parallaxAmt * distance * 0.65))
                    .add(camUp.scale(-dPitch * parallaxAmt * distance * 0.65));
        }

        Vector center = target;
        double halfLife = motion.cameraFollowHalfLife();
        if (!cut && halfLife > 0) {
            double seconds = (frameNanos - frame) / 1_000_000_000.0;
            double weight = -Math.expm1(-HALF_LIFE_EXPONENT * seconds / halfLife);
            Vector candidate = pose.center.add(target.subtract(pose.center).scale(weight));
            Vector offset = candidate.subtract(camera);
            // A quick turn can otherwise drag the panel through or behind the camera.
            if (offset.length() >= distance * .5 && offset.normalized().dot(direction) >= MIN_TARGET_ALIGNMENT) {
                center = candidate;
            }
        }

        // Keep the panel upright with world-up whenever non-vertical; fall back to yaw-derived right at the poles.
        Vector normal = camera.subtract(center).normalized();
        Vector upright = WORLD_UP.cross(normal);
        Vector preferredRight = upright.length() > .08 ? upright : new Vector(-Math.cos(yaw), 0, Math.sin(yaw));
        Basis basis = Basis.facing(normal, preferredRight);
        double screenScaleFactor = motion.isConstantScreenSize() ? (distance / 6.0) : 1.0;
        pose = new Pose(center, basis, distance, screenScaleFactor);
        previousCamera = camera;
        prevRawYaw = rawYaw;
        prevRawPitch = rawPitch;
        settings = motion;
        this.perspective = perspective;
        frame = frameNanos;
        return pose;
    }

    private static double wrapAngle(double rad) {
        double wrapped = (rad + Math.PI) % (2.0 * Math.PI);
        if (wrapped < 0) wrapped += 2.0 * Math.PI;
        return wrapped - Math.PI;
    }
}
