package dev.relaylyrics.client.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;

/** Official Lucide exports, sampled at framebuffer density. Sources and license are included. */
final class SettingsIconRaster {
    private static final Map<String, BufferedImage> SOURCES = new ConcurrentHashMap<>();
    static SettingsTextRaster.Raster render(String name, double size, double density) {
        String asset = switch (name) {
            case "POPUP", "GENERAL" -> "panel-right-open";
            case "ISLAND" -> "panel-top-open";
            case "WORLD" -> "box";
            case "COMMUNITY" -> "list-music";
            case "CONNECTION" -> "cable";
            case "SOURCES" -> "list-music";
            case "JI_AFK", "CUSTOM" -> "audio-lines";
            case "EXPERIMENTS", "APPEARANCE" -> "palette";
            case "ADVANCED" -> "settings-2";
            case "close" -> "x";
            default -> name.startsWith("chevron:") ? "chevron-down" : name;
        };
        int pixels = Math.max(1, (int) Math.ceil(size * density));
        var image = new BufferedImage(pixels, pixels, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            if (name.startsWith("chevron:")) g.rotate(-Math.PI * Integer.parseInt(name.substring(8)) / 16., pixels / 2., pixels / 2.);
            if (asset.equals("check")) {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.scale(pixels / 24.0, pixels / 24.0);
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                var path = new Path2D.Double();
                path.moveTo(5, 12);
                path.lineTo(10, 17);
                path.lineTo(19, 8);
                g.draw(path);
            } else if (asset.equals("swap")) {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.scale(pixels / 24.0, pixels / 24.0);
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(2.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                var path = new Path2D.Double();
                path.moveTo(4, 8); path.lineTo(20, 8);
                path.moveTo(16, 4); path.lineTo(20, 8); path.lineTo(16, 12);
                path.moveTo(20, 16); path.lineTo(4, 16);
                path.moveTo(8, 12); path.lineTo(4, 16); path.lineTo(8, 20);
                g.draw(path);
            } else if (asset.equals("discord")) {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.scale(pixels / 24.0, pixels / 24.0);
                var body = new Path2D.Double();
                body.moveTo(19.27, 5.33);
                body.curveTo(17.94, 4.71, 16.50, 4.26, 15.00, 4.00);
                body.curveTo(14.81, 4.33, 14.59, 4.78, 14.44, 5.13);
                body.curveTo(12.84, 4.89, 11.24, 4.89, 9.66, 5.13);
                body.curveTo(9.51, 4.78, 9.29, 4.33, 9.10, 4.00);
                body.curveTo(7.59, 4.26, 6.15, 4.71, 4.82, 5.34);
                body.curveTo(2.12, 9.38, 1.39, 13.32, 1.75, 17.20);
                body.curveTo(3.52, 18.51, 5.23, 19.30, 6.91, 19.82);
                body.curveTo(7.33, 19.25, 7.70, 18.64, 8.02, 18.00);
                body.curveTo(7.41, 17.77, 6.83, 17.49, 6.28, 17.16);
                body.curveTo(6.43, 17.05, 6.57, 16.94, 6.71, 16.82);
                body.curveTo(10.07, 18.37, 13.94, 18.37, 17.26, 16.82);
                body.curveTo(17.40, 16.94, 17.54, 17.05, 17.69, 17.16);
                body.curveTo(17.14, 17.49, 16.56, 17.77, 15.95, 18.00);
                body.curveTo(16.27, 18.64, 16.64, 19.25, 17.06, 19.82);
                body.curveTo(18.74, 19.30, 20.45, 18.51, 22.22, 17.20);
                body.curveTo(22.65, 12.70, 21.49, 8.80, 19.27, 5.33);
                body.closePath();
                var area = new java.awt.geom.Area(body);
                area.subtract(new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Double(7.35, 10.6, 2.9, 3.2)));
                area.subtract(new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Double(13.75, 10.6, 2.9, 3.2)));
                g.setColor(Color.WHITE);
                g.fill(area);
            } else {
                BufferedImage source = SOURCES.computeIfAbsent(asset, SettingsIconRaster::load);
                g.drawImage(source, 0, 0, pixels, pixels, null);
            }
        } finally { g.dispose(); }
        byte[] alpha = new byte[pixels * pixels];
        for (int y = 0; y < pixels; y++) for (int x = 0; x < pixels; x++) alpha[y * pixels + x] = (byte) (image.getRGB(x, y) >>> 24);
        return new SettingsTextRaster.Raster(pixels, pixels, 0, 0, density, alpha);
    }
    private static BufferedImage load(String name) {
        try (var stream = SettingsIconRaster.class.getResourceAsStream("/assets/relaylyrics/textures/gui/lucide/" + name + ".png")) {
            if (stream != null) {
                var image = ImageIO.read(stream);
                if (image != null) return image;
            }
        } catch (java.io.IOException ignored) { }
        throw new IllegalArgumentException("Missing bundled Lucide icon: " + name);
    }
    private SettingsIconRaster() { }
}
