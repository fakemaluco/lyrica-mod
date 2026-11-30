package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsSpatial.Basis;
import dev.relaylyrics.client.music.WorldLyricsSpatial.Vector;

/** Per-phrase orientation. Translation and local animation belong to the renderer. */
public final class StudioBillboard {
    private static final Vector WORLD_UP = new Vector(0, 1, 0);
    private Basis previous;
    private long lastFrame;
    private double lastRollSign;

    public Basis facing(long frame, Vector center, Vector camera, Vector cameraUp, Basis original) {
        if (previous != null && frame == lastFrame) return previous;
        Vector normal = camera.subtract(center).normalized();
        if (normal.length() == 0) return previous == null ? original : previous;

        Vector upright = WORLD_UP.cross(normal);
        double horizontal = upright.length();
        if (previous == null || frame - lastFrame > 500_000_000L || frame < lastFrame
                || normal.dot(previous.normal()) < -0.5) {
            previous = Basis.facing(normal, horizontal > .08 ? upright : cameraUp.cross(normal));
            lastRollSign = 0;
        } else {
            // Carry the last right axis across the poles, where yaw alone is undefined.
            Basis carried = Basis.facing(normal, previous.right());
            if (horizontal < .08) {
                previous = carried;
            } else {
                Vector desired = upright.normalized();
                double roll = Math.atan2(carried.up().dot(desired), carried.right().dot(desired));
                if (Math.abs(roll) < Math.toRadians(5)) {
                    previous = Basis.facing(normal, desired);
                    lastRollSign = 0;
                } else {
                    if (Math.abs(roll) > Math.toRadians(150)) {
                        if (lastRollSign == 0) lastRollSign = roll < 0 ? -1.0 : 1.0;
                        roll = Math.copySign(Math.abs(roll), lastRollSign);
                    } else if (Math.abs(roll) < Math.toRadians(90)) {
                        lastRollSign = 0;
                    }
                    double limit = Math.toRadians(360) * Math.min(.05, Math.max(.001, (frame - lastFrame) * 1e-9));
                    double step = Math.clamp(roll, -limit, limit);
                    previous = Basis.facing(normal, carried.right().scale(Math.cos(step)).add(carried.up().scale(Math.sin(step))));
                }
            }
        }
        lastFrame = frame;
        return previous;
    }

    public record Rotation(Vector center, Basis from, Basis to) {
        public Vector rotateDirection(Vector direction) {
            return to.right().scale(direction.dot(from.right()))
                    .add(to.up().scale(direction.dot(from.up())))
                    .add(to.normal().scale(direction.dot(from.normal())));
        }

        public Vector rotatePoint(Vector point) {
            return center.add(rotateDirection(point.subtract(center)));
        }
    }
}
