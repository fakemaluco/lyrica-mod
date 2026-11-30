package dev.relaylyrics.client.studio.composition;

import java.util.Locale;

/**
 * 3D axis-aligned bounding box computed from a word's real measured glyph width,
 * line height, scale, 3D rotation (X/Y/Z), and anchor point.
 */
public record WordBounds(
        double minX,
        double maxX,
        double minY,
        double maxY,
        double minZ,
        double maxZ) {

    public static final WordBounds EMPTY = new WordBounds(0, 0, 0, 0, 0, 0);

    public double width() {
        return Math.max(0.0, maxX - minX);
    }

    public double height() {
        return Math.max(0.0, maxY - minY);
    }

    public double depth() {
        return Math.max(0.0, maxZ - minZ);
    }

    public double centerX() {
        return (minX + maxX) * 0.5;
    }

    public double centerY() {
        return (minY + maxY) * 0.5;
    }

    public double centerZ() {
        return (minZ + maxZ) * 0.5;
    }

    public boolean overlaps2D(WordBounds other, double minSpacing) {
        if (other == null) return false;
        double pad = Math.max(0.0, minSpacing) * 0.5;
        return (minX - pad) < (other.maxX + pad) && (maxX + pad) > (other.minX - pad)
                && (minY - pad) < (other.maxY + pad) && (maxY + pad) > (other.minY - pad);
    }

    public double overlapDepthX(WordBounds other, double minSpacing) {
        if (other == null) return 0.0;
        double pad = Math.max(0.0, minSpacing);
        return Math.min(maxX + pad - other.minX, other.maxX + pad - minX);
    }

    public double overlapDepthY(WordBounds other, double minSpacing) {
        if (other == null) return 0.0;
        double pad = Math.max(0.0, minSpacing);
        return Math.min(maxY + pad - other.minY, other.maxY + pad - minY);
    }

    public static WordBounds compute(
            double x,
            double y,
            double z,
            double baseWidth,
            double baseHeight,
            double scaleMultiplier,
            double rotXDeg,
            double rotYDeg,
            double rotZDeg,
            String anchor) {
        return compute(x, y, z, baseWidth, baseHeight, scaleMultiplier, 1.0, 1.0, 1.0,
                rotXDeg, rotYDeg, rotZDeg, 0.0, 0.0, anchor);
    }

    public static WordBounds compute(
            double x,
            double y,
            double z,
            double baseWidth,
            double baseHeight,
            double scaleMultiplier,
            double scaleX,
            double scaleY,
            double scaleZ,
            double rotXDeg,
            double rotYDeg,
            double rotZDeg,
            double skewX,
            double skewY,
            String anchor) {
        double scale = Math.clamp(scaleMultiplier, 0.05, 6.0);
        double sx = Math.clamp(Double.isFinite(scaleX) ? scaleX : 1.0, 0.05, 6.0);
        double sy = Math.clamp(Double.isFinite(scaleY) ? scaleY : 1.0, 0.05, 6.0);
        double sz = Math.clamp(Double.isFinite(scaleZ) ? scaleZ : 1.0, 0.05, 6.0);
        double w = Math.max(0.1, baseWidth) * scale * sx + Math.abs(skewX) * baseHeight * scale * sy * 0.5;
        double h = Math.max(0.1, baseHeight) * scale * sy + Math.abs(skewY) * baseWidth * scale * sx * 0.5;
        double d = 0.25 * scale * sz;

        double rx = Math.toRadians(rotXDeg);
        double ry = Math.toRadians(rotYDeg);
        double rz = Math.toRadians(rotZDeg);

        double cosX = Math.abs(Math.cos(rx));
        double sinX = Math.abs(Math.sin(rx));
        double cosY = Math.abs(Math.cos(ry));
        double sinY = Math.abs(Math.sin(ry));
        double cosZ = Math.abs(Math.cos(rz));
        double sinZ = Math.abs(Math.sin(rz));

        double halfW = Math.max(0.05, 0.5 * (w * cosZ * cosY + h * sinZ * cosX));
        double halfH = Math.max(0.05, 0.5 * (w * sinZ + h * cosZ * cosX));
        double halfD = 0.5 * (w * sinY + h * sinX);

        double cx = x;
        double cy = y;
        String norm = anchor == null ? "center" : anchor.strip().toLowerCase(Locale.ROOT);
        switch (norm) {
            case "left" -> cx = x + halfW;
            case "right" -> cx = x - halfW;
            case "top" -> cy = y - halfH;
            case "bottom" -> cy = y + halfH;
            case "top_left" -> { cx = x + halfW; cy = y - halfH; }
            case "top_right" -> { cx = x - halfW; cy = y - halfH; }
            case "bottom_left" -> { cx = x + halfW; cy = y + halfH; }
            case "bottom_right" -> { cx = x - halfW; cy = y + halfH; }
            default -> { }
        }

        return new WordBounds(
                cx - halfW, cx + halfW,
                cy - halfH, cy + halfH,
                z - halfD, z + halfD);
    }
}
