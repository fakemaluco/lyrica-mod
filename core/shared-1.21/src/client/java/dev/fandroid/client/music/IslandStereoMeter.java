package dev.fandroid.client.music;

import dev.fandroid.client.ClientPreferences.StereoColor;
import dev.fandroid.client.ClientPreferences.StereoPlot;
import dev.fandroid.protocol.music.MusicAudioLevels;
import java.util.Arrays;
import java.util.List;

/** Square HUD meter for the default audio output. Coordinates are in GUI pixels. */
public final class IslandStereoMeter {
    private static final int[] BAND_INK = { 0xFF6D75, 0x6CF097, 0x83A9FF };

    private IslandStereoMeter() { }

    @FunctionalInterface
    public interface Rect {
        void fill(int left, int top, int right, int bottom, int color);
    }

    public record Options(StereoPlot plot, StereoColor color, int staticColor,
                          int pointSize, boolean normalize, int physicalSize) {
        public Options(StereoPlot plot, StereoColor color, int staticColor, int pointSize, boolean normalize) {
            this(plot, color, staticColor, pointSize, normalize, Raster.SIZE);
        }
    }

    /** Rasterized at a fixed density so resizing the island does not rerender or upload the graph. */
    public static final class Raster {
        public static final int SIZE = 192;
        private static final long PEAK_HOLD_NANOS = 260_000_000L;
        private final int[] pixels = new int[SIZE * SIZE];
        private final Rect surface = this::fill;
        private MusicAudioLevels lastSample;
        private MusicAudioLevels previousSample;
        private MusicAudioLevels olderSample;
        private Options lastOptions;
        private double gain = 1;
        private double heldPeak, shownPeak, contour;
        private long holdUntil, updatedAt;

        public int[] pixels() { return pixels; }

        public boolean update(Options options, MusicAudioLevels input, long now) {
            var sample = input.fresh(now) ? input : MusicAudioLevels.SILENT;
            boolean newSample = sample != lastSample;
            if (newSample) {
                olderSample = previousSample;
                previousSample = lastSample;
                long elapsed = previousSample == null ? 0 : sample.sampledNanos() - previousSample.sampledNanos();
                double amplitude = stereoPeak(sample.stereo());
                if (amplitude > 0 && (amplitude >= heldPeak || now >= holdUntil)) {
                    heldPeak = amplitude;
                    holdUntil = now + PEAK_HOLD_NANOS;
                }
                if (amplitude > 0) gain = normalizedGain(gain, Math.max(amplitude, heldPeak), elapsed);
                lastSample = sample;
            }
            double amplitude = stereoPeak(sample.stereo());
            double target = now < holdUntil ? heldPeak : amplitude;
            target = Math.min(1, target * (options.normalize() ? gain : 1));
            double elapsed = Math.max(0, now - updatedAt);
            if (lastOptions == null || lastOptions.normalize() != options.normalize()) shownPeak = target;
            else shownPeak = LyricsAnimation.mix(shownPeak, target,
                    -Math.expm1(-elapsed / (target > shownPeak ? 35_000_000 : 145_000_000)));
            updatedAt = now;
            double nextContour = shownPeak < .012 ? 0 : Math.rint(shownPeak * 1024) / 1024;
            if (!newSample && nextContour == contour && options.equals(lastOptions)) return false;
            contour = nextContour;
            lastOptions = options;
            Arrays.fill(pixels, 0);
            draw(0, 0, SIZE, surface, options.plot(), options.color(), options.staticColor(),
                    options.pointSize(), options.physicalSize(), sample, previousSample, olderSample,
                    options.normalize() ? gain : 1, contour);
            return true;
        }

        private void fill(int left, int top, int right, int bottom, int color) {
            int sourceAlpha = color >>> 24;
            for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) {
                int index = y * SIZE + x;
                int base = pixels[index];
                if (sourceAlpha == 255 || base == 0) {
                    pixels[index] = color;
                    continue;
                }
                int baseAlpha = ((base >>> 24) * (255 - sourceAlpha) + 127) / 255;
                int alpha = sourceAlpha + baseAlpha;
                if (alpha == 0) continue;
                int r = (sourceAlpha * (color >> 16 & 255) + baseAlpha * (base >> 16 & 255)) / alpha;
                int g = (sourceAlpha * (color >> 8 & 255) + baseAlpha * (base >> 8 & 255)) / alpha;
                int b = (sourceAlpha * (color & 255) + baseAlpha * (base & 255)) / alpha;
                pixels[index] = alpha << 24 | r << 16 | g << 8 | b;
            }
        }
    }

    static double normalizedGain(double oldGain, MusicAudioLevels.Stereo stereo, long elapsed) {
        return normalizedGain(oldGain, stereoPeak(stereo), elapsed);
    }

    private static double normalizedGain(double oldGain, double peak, long elapsed) {
        if (peak < .003) return 1;
        double target = Math.clamp(.92 / peak, .92, 12);
        // Pull back as soon as a loud transient arrives and recover more gradually.
        if (elapsed <= 0 || elapsed > 160_000_000L || target < oldGain) return target;
        return LyricsAnimation.mix(oldGain, target, -Math.expm1(-elapsed / 145_000_000.0));
    }

    private static double stereoPeak(MusicAudioLevels.Stereo stereo) {
        return stereo == null || stereo.points().isEmpty() ? 0 : Math.max(stereo.leftPeak(), stereo.rightPeak());
    }

    private static void draw(int x, int y, int size, Rect draw, StereoPlot plot,
                             StereoColor color, int staticColor, int pointSize, int physicalSize, MusicAudioLevels sample,
                             MusicAudioLevels previous, MusicAudioLevels older, double gain, double peak) {
        int padding = Math.max(2, size / 9);
        int extent = size - 2 * padding;
        var field = new PlotField(plot, x + size / 2, unipolar(plot) ? y + size - padding - 1 : y + size / 2, extent / 2.0);
        field.guides(draw, peak);
        var stereo = sample.stereo();
        if (stereo == null || stereo.points().isEmpty()) return;
        double radius = pointSize < 0 ? Math.clamp(size * .76 / Math.max(24, physicalSize), .9, 3.25)
                : Math.max(.58, pointSize * size / 152.0);
        trail(draw, older, sample, field, color, staticColor, radius, gain, .20);
        trail(draw, previous, sample, field, color, staticColor, radius, gain, .42);
        plotFrame(draw, stereo, field, color, staticColor, radius, gain, 1);
    }

    private static void trail(Rect draw, MusicAudioLevels frame, MusicAudioLevels sample, PlotField field,
                              StereoColor color, int staticColor, double radius, double gain, double opacity) {
        if (frame == null || frame.stereo() == null) return;
        long age = sample.sampledNanos() - frame.sampledNanos();
        if (age > 0 && age <= 48_000_000L)
            plotFrame(draw, frame.stereo(), field, color, staticColor, radius, gain, opacity);
    }

    public static void drawBridge(Rect draw, PopupDockLayout.Rect island, PopupDockLayout.Rect bubble,
                                  boolean left, double neck, int color) {
        if (neck < .015) return;
        double near = left ? bubble.right() : island.right();
        double far = left ? island.x() : bubble.x();
        if (far <= near) return;
        double overlap = Math.max(1, Math.min(island.height(), bubble.height()) * .14);
        double start = near - overlap, end = far + overlap;
        double center = (island.centerY() + bubble.centerY()) / 2;
        double shoulder = Math.min(island.height(), bubble.height()) * .32;
        int ink = ((int) Math.round((color >>> 24) * Math.min(1, neck * 3))) << 24 | color & 0xFFFFFF;
        for (int x = (int) Math.floor(start); x < Math.ceil(end); x++) {
            double edge = Math.abs(Math.clamp((x + .5 - start) / (end - start), 0, 1) * 2 - 1);
            double half = shoulder * (neck * .54 + (1 - neck * .54) * edge * edge);
            if (half < .5) continue;
            int top = (int) Math.round(center - half), bottom = (int) Math.round(center + half);
            if (bottom > top) draw.fill(x, top, x + 1, bottom, ink);
        }
    }

    private record PlotField(StereoPlot style, double x, double y, double radius) {
        boolean scaled() {
            return style == StereoPlot.SCALED_BIPOLAR || style == StereoPlot.SCALED_UNIPOLAR;
        }

        void guides(Rect draw, double peak) {
            boolean half = unipolar(style);
            if (style != StereoPlot.LISSAJOUS) {
                int axes = 0xFF303944;
                line(draw, x - radius, y, x + radius, y, axes);
                line(draw, x, y - radius, x, half ? y : y + radius, axes);
                double diagonal = radius * (scaled() ? Math.sqrt(.5) : .5);
                line(draw, x, y, x - diagonal, y - diagonal, axes);
                line(draw, x, y, x + diagonal, y - diagonal, axes);
                if (!half) {
                    line(draw, x, y, x - diagonal, y + diagonal, axes);
                    line(draw, x, y, x + diagonal, y + diagonal, axes);
                }
            }
            // The contour is constant peak amplitude in the selected projection (0, -6 and -12 dB).
            contour(draw, 1, 0xFF56616D, 1.4);
            contour(draw, .5, 0xFF434D58, 1.15);
            contour(draw, .25, 0xFF37414B, 1.15);
            if (peak > 0) {
                int alpha = (int) Math.round(Math.min(1, peak / .06) * 164);
                contour(draw, peak, alpha << 24 | 0x95A4B4, 1.2);
            }
        }

        private void contour(Rect draw, double amplitude, int ink, double stroke) {
            double r = radius * displayLevel(amplitude, scaled());
            boolean square = style == StereoPlot.LISSAJOUS;
            boolean round = scaled();
            int bottom = (int) Math.ceil(y + (unipolar(style) ? 0 : r + 2));
            for (int row = (int) Math.floor(y - r - 2); row <= bottom; row++) {
                double dy = Math.abs(row - y);
                double edge = square ? r : round
                        ? Math.sqrt(Math.max(0, (r + 2) * (r + 2) - dy * dy)) : Math.max(0, r - dy);
                double inner = 0;
                if (dy < r - 2) {
                    inner = square ? r - 2 : round
                            ? Math.sqrt((r - 2) * (r - 2) - dy * dy) : Math.max(0, r - dy - 2);
                }
                int left = (int) Math.floor(x - edge - 2), right = (int) Math.ceil(x + edge + 2);
                for (int col = left; col <= right; col++) {
                    if (inner > 0 && col > x - inner && col < x + inner) col = (int) Math.ceil(x + inner);
                    double dx = Math.abs(col - x);
                    double distance = square ? Math.max(dx, dy) - r
                            : round ? Math.hypot(dx, dy) - r : (dx + dy - r) * Math.sqrt(.5);
                    int alpha = (int) Math.round((ink >>> 24) * Math.clamp(stroke - Math.abs(distance), 0, 1));
                    if (alpha > 0) draw.fill(col, row, col + 1, row + 1, alpha << 24 | ink & 0xFFFFFF);
                }
            }
        }
    }

    private static double displayLevel(double amplitude, boolean scaled) {
        return scaled ? Math.sqrt(amplitude) : amplitude;
    }

    private static void line(Rect draw, double fromX, double fromY, double toX, double toY, int ink) {
        double dx = toX - fromX, dy = toY - fromY;
        int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy))));
        int lastX = -1, lastY = -1;
        for (int step = 0; step <= steps; step++) {
            int x = (int) Math.round(fromX + dx * step / steps), y = (int) Math.round(fromY + dy * step / steps);
            if (x == lastX && y == lastY) continue;
            draw.fill(x, y, x + 1, y + 1, ink);
            lastX = x; lastY = y;
        }
    }

    private static void plotFrame(Rect draw, MusicAudioLevels.Stereo stereo, PlotField field,
                                  StereoColor color, int staticColor, double radius, double gain, double opacity) {
        if (color == StereoColor.MULTIBAND && stereo.bands().size() == 3) {
            for (int band = 0; band < 3; band++)
                dots(draw, stereo.bands().get(band), field, radius, BAND_INK[band], gain, opacity);
        } else {
            int ink = color == StereoColor.RGB && stereo.bands().size() == 3 ? frequencyColor(stereo.bands()) : staticColor;
            dots(draw, stereo.points(), field, radius, ink, gain, opacity);
        }
    }

    private static boolean unipolar(StereoPlot plot) {
        return plot == StereoPlot.LINEAR_UNIPOLAR || plot == StereoPlot.SCALED_UNIPOLAR;
    }

    private static int frequencyColor(List<List<MusicAudioLevels.Point>> bands) {
        double[] amplitude = new double[3];
        for (int band = 0; band < amplitude.length; band++) {
            var points = bands.get(band);
            double power = 0;
            for (var point : points) power += point.left() * point.left() + point.right() * point.right();
            amplitude[band] = Math.sqrt(power / Math.max(1, points.size()));
        }
        double peak = Math.max(.001, Math.max(amplitude[0], Math.max(amplitude[1], amplitude[2])));
        int rgb = 0;
        for (double band : amplitude) rgb = rgb << 8 | (int) Math.round(48 + 207 * band / peak);
        return rgb;
    }

    private static void dots(Rect draw, List<MusicAudioLevels.Point> points, PlotField field,
                             double radius, int color, double gain, double opacity) {
        boolean unipolar = unipolar(field.style()), scaled = field.scaled();
        boolean lissajous = field.style() == StereoPlot.LISSAJOUS;
        double inkOpacity = opacity * Math.sqrt(Math.min(1, 96.0 / Math.max(1, points.size())));
        for (int i = 0; i < points.size(); i++) {
            var point = points.get(i);
            double l = point.left(), r = point.right();
            double peak = Math.max(Math.abs(l), Math.abs(r));
            if (peak < .0003) continue;
            double x = lissajous ? l : (r - l) * .5;
            double y = lissajous ? r : (r + l) * .5;
            if (unipolar && y < 0) {
                // Fold both polarities into the upper half while preserving the stereo angle.
                x = -x;
                y = -y;
            }
            double length = scaled ? Math.hypot(x, y) : peak;
            double spread = field.radius() * displayLevel(Math.min(peak * gain, 1), scaled) / length;
            double px = field.x() + x * spread, py = field.y() - y * spread;
            int alpha = (int) Math.round(inkOpacity * (128 + 104 * i / Math.max(1, points.size() - 1)));
            circle(draw, px, py, radius, alpha << 24 | color);
        }
    }

    private static void circle(Rect draw, double x, double y, double radius, int color) {
        double radiusSquared = radius * radius;
        for (int row = (int) Math.floor(y - radius); row < Math.ceil(y + radius); row++) {
            double upper = halfSpan(row + .25 - y, radiusSquared);
            double lower = halfSpan(row + .75 - y, radiusSquared);
            double bound = Math.max(upper, lower);
            for (int col = (int) Math.floor(x - bound); col < Math.ceil(x + bound); col++) {
                double coverage = (pixelCoverage(col, x, upper) + pixelCoverage(col, x, lower)) * .5;
                int alpha = (int) Math.round((color >>> 24) * coverage);
                if (alpha > 0) draw.fill(col, row, col + 1, row + 1, alpha << 24 | color & 0xFFFFFF);
            }
        }
    }

    private static double halfSpan(double dy, double radiusSquared) {
        return Math.sqrt(Math.max(0, radiusSquared - dy * dy));
    }

    private static double pixelCoverage(int column, double center, double half) {
        return Math.max(0, Math.min(column + 1, center + half) - Math.max(column, center - half));
    }

}
