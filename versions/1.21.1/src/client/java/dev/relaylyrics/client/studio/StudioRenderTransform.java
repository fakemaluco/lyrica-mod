package dev.relaylyrics.client.studio;

import org.joml.Matrix4f;

/** Converts a phrase pose in line-height units to the renderer's local coordinates. */
public final class StudioRenderTransform {
    private StudioRenderTransform() { }

    public static Matrix4f phrase(StudioOverrides.PieceOverride pose, float unit) {
        if (pose.isEmpty()) return null;
        float scale = value(pose.scaleMultiplier(), 1);
        float pivotX = value(pose.anchorX(), 0) * unit;
        float pivotY = value(pose.anchorY(), 0) * unit;
        return new Matrix4f()
                .translation(value(pose.offsetX(), 0) * unit + pivotX,
                        value(pose.offsetY(), 0) * unit + pivotY, value(pose.offsetDepth(), 0) * unit)
                .rotateZ(radians(pose.rotationDegrees()))
                .rotateY(radians(pose.rotationY()))
                .rotateX(radians(pose.rotationX()))
                .scale(scale * value(pose.scaleX(), 1), scale * value(pose.scaleY(), 1), scale * value(pose.scaleZ(), 1))
                .translate(-pivotX, -pivotY, 0);
    }

    public static double delta(Double value, Double base) {
        return (value == null ? 0 : value) - (base == null ? 0 : base);
    }

    private static float radians(Double degrees) {
        return (float) Math.toRadians(value(degrees, 0));
    }

    private static float value(Double value, float fallback) {
        return value == null ? fallback : value.floatValue();
    }
}
