package dev.fandroid.client.music;

import dev.fandroid.client.ClientPreferences.ScopeCycle;
import dev.fandroid.client.ClientPreferences.ScopeMode;

import java.util.Arrays;

/** A short time-domain view of the system's mid channel. */
public final class IslandOscilloscope {
    public static final int WIDTH = 512, HEIGHT = 128;
    private static final int TRACE = 0xFFE72B57;
    private static final int FILL = 0xA84560;
    private static final int CENTER = HEIGHT / 2;
    private final int[] pixels = new int[WIDTH * HEIGHT];
    private final float[] samples = new float[1800];
    private final float[] detector = new float[samples.length];
    private double displayPeak;
    private long lastNanos;
    private IslandWaveform previousSource;
    private long revision = -1;
    private ScopeMode previousMode;
    private ScopeCycle previousCycle;
    private int previousRate;
    private int previousWidth, previousHeight;
    private double previousPeriod, previousTrigger;

    public int[] pixels() { return pixels; }

    public boolean update(IslandWaveform source, ScopeMode mode, ScopeCycle cycle, long now) {
        return update(source, mode, cycle, now, WIDTH, HEIGHT);
    }

    public boolean update(IslandWaveform source, ScopeMode mode, ScopeCycle cycle, long now, int physicalWidth, int physicalHeight) {
        long end;
        int rate;
        synchronized (source) {
            end = source.revision();
            rate = source.recentMid(samples, now);
        }
        if (source == previousSource && end == revision && mode == previousMode
                && cycle == previousCycle && rate == previousRate && physicalWidth == previousWidth && physicalHeight == previousHeight) return false;
        boolean reset = source != previousSource || rate != previousRate || end < revision || mode != previousMode;
        previousSource = source;
        revision = end;
        previousMode = mode;
        previousCycle = cycle;
        previousRate = rate;
        previousWidth = physicalWidth;
        previousHeight = physicalHeight;
        if (reset) { displayPeak = 0; previousPeriod = 0; lastNanos = now; }
        Arrays.fill(pixels, 0);
        if (rate == 0) return true;
        int cycles = cycle == ScopeCycle.SINGLE ? 1 : 3;
        double span = rate * (cycles == 1 ? .012 : .040);
        double start = samples.length - 1 - span;
        if (mode == ScopeMode.PITCH) {
            filterDetector(rate);
            double period = findPeriod(detector, rate, previousPeriod);
            boolean continuing = previousPeriod > 0 && Math.abs(period - previousPeriod) <= previousPeriod * .10;
            if (continuing) period = LyricsAnimation.mix(previousPeriod, period, .35);
            if (period > 0) {
                double pitchStart = samples.length - 1 - period * cycles;
                double bufferStart = end - samples.length;
                double trigger = findTrigger(pitchStart, period, continuing ? previousTrigger - bufferStart : Double.NaN);
                if (Double.isFinite(trigger)) {
                    start = trigger;
                    span = period * cycles;
                    previousTrigger = bufferStart + trigger;
                } else {
                    period = 0;
                }
            }
            previousPeriod = period;
        }
        double peak = Math.max(Math.abs(sampleAt(start)), Math.abs(sampleAt(start + span)));
        for (int i = (int) Math.ceil(start); i <= (int) (start + span); i++)
            peak = Math.max(peak, Math.abs(samples[i]));
        double elapsed = Math.clamp((now - lastNanos) / 1e9, 0, .5);
        displayPeak = Math.max(peak, displayPeak * Math.exp(-elapsed / .28));
        lastNanos = now;
        if (peak < .002) return true;
        double scale = HEIGHT * .30 * Math.min(4, 1 / Math.max(.001, displayPeak));
        int first = 14, last = WIDTH - 15;
        int axisAlpha = (int) Math.round(78 * LyricsAnimation.smooth(
                Math.clamp((peak * scale / HEIGHT - .13) / .14, 0, 1)));
        if (axisAlpha > 0)
            Arrays.fill(pixels, CENTER * WIDTH + first, CENTER * WIDTH + last + 1, axisAlpha << 24 | TRACE & 0xFFFFFF);
        double footprint = Math.clamp((last - first) * .5 / Math.max(16, physicalWidth), .5, 1);
        double stroke = Math.clamp(HEIGHT * .66 / Math.max(18, physicalHeight), .75, 2);
        for (int x = first; x <= last; x++) {
            double left = start + Math.max(0, x - first - footprint) * span / (last - first);
            double right = start + Math.min(last - first, x - first + footprint) * span / (last - first);
            double a = sampleAt(left), b = sampleAt(right);
            double min = Math.min(a, b), max = Math.max(a, b);
            // Cover the entire interval represented by a display pixel before downsampling.
            for (int i = (int) Math.ceil(left); i <= (int) Math.floor(right); i++) {
                min = Math.min(min, samples[i]);
                max = Math.max(max, samples[i]);
            }
            double upper = CENTER - max * scale, lower = CENTER - min * scale;
            double middle = CENTER - sampleAt(start + (x - first) * span / (last - first)) * scale;
            int fillTop = Math.max(3, Math.min(CENTER, (int) Math.ceil(middle)));
            int fillBottom = Math.min(HEIGHT - 4, Math.max(CENTER, (int) Math.floor(middle)));
            double fillHeight = Math.max(1, Math.abs(CENTER - middle));
            for (int row = fillTop; row <= fillBottom; row++) {
                if (row == CENTER) continue;
                int opacity = (int) Math.round(9 + 54 * Math.abs(row - CENTER) / fillHeight);
                pixels[row * WIDTH + x] = opacity << 24 | FILL;
            }
            int top = Math.max(3, (int) Math.floor(upper - stroke));
            int bottom = Math.min(HEIGHT - 4, (int) Math.ceil(lower + stroke));
            for (int row = top; row <= bottom; row++) {
                double distance = Math.max(upper - row, row - lower);
                int alpha = (int) Math.round(255 * Math.clamp(stroke - distance, 0, 1));
                int index = row * WIDTH + x;
                int baseAlpha = pixels[index] >>> 24;
                if (alpha >= baseAlpha && alpha > 0) pixels[index] = alpha << 24 | TRACE & 0xFFFFFF;
            }
        }
        return true;
    }

    private double sampleAt(double position) {
        int index = Math.min(samples.length - 2, (int) position);
        return LyricsAnimation.mix(samples[index], samples[index + 1], position - index);
    }

    private void filterDetector(int rate) {
        int radius = Math.clamp((int) Math.round(rate * .00028), 1, 5);
        double offset = 0;
        int count = Math.min(samples.length, rate / 18);
        for (int i = samples.length - count; i < samples.length; i++) offset += samples[i];
        offset /= count;
        for (int i = 0; i < samples.length; i++) {
            double sum = samples[i] * (radius + 1);
            for (int j = 1; j <= radius; j++)
                sum += (samples[Math.max(0, i - j)] + samples[Math.min(samples.length - 1, i + j)]) * (radius + 1 - j);
            detector[i] = (float) (sum / ((radius + 1) * (radius + 1)) - offset);
        }
    }

    private double findTrigger(double latest, double period, double previous) {
        double predicted = previous + Math.floor((latest - previous) / period) * period;
        double best = Double.NEGATIVE_INFINITY;
        double result = Double.NaN;
        int first = Math.max(1, (int) Math.floor(latest - period * 1.3));
        int last = Math.min(detector.length - 1, (int) Math.ceil(latest));
        for (int i = first; i <= last; i++) {
            double before = detector[i - 1], after = detector[i];
            if (before > 0 || after <= 0) continue;
            double crossing = i - after / (after - before);
            if (crossing > latest) continue;
            double score = Double.isFinite(predicted)
                    ? -Math.abs(crossing - predicted)
                    : detector[Math.min(detector.length - 1, i + 1)] - detector[Math.max(0, i - 2)];
            if (score > best) {
                result = crossing;
                best = score;
            }
        }
        return result;
    }

    /** Pick the first credible correlation peak so harmonics do not select a later cycle. */
    static int estimatePeriod(float[] samples, int rate) {
        return (int) Math.round(findPeriod(samples, rate, 0));
    }

    private static double findPeriod(float[] samples, int rate, double previous) {
        int minLag = Math.max(4, rate / 1400), maxLag = rate / 32;
        int count = Math.min(rate / 28, samples.length - maxLag - 3);
        if (count < 12) return 0;
        int offset = samples.length - count;
        double old = correlation(samples, offset, count, minLag - 1), middle = correlation(samples, offset, count, minLag);
        double best = .84, candidate = 0, firstStrong = 0, locked = 0;
        for (int lag = minLag + 1; lag <= maxLag; lag++) {
            double next = correlation(samples, offset, count, lag);
            if (middle > old && middle >= next) {
                double period = lag - 1 + .5 * (old - next) / (old - 2 * middle + next);
                if (middle >= .92 && firstStrong == 0) firstStrong = period;
                if (previous > 0 && Math.abs(period - previous) <= previous * .10 && middle >= .78) locked = period;
                if (middle > best) {
                    best = middle;
                    candidate = period;
                }
            }
            if (firstStrong > 0 && (previous == 0 || lag > previous * 1.10 + 1)) break;
            old = middle;
            middle = next;
        }
        if (locked > 0) return locked;
        return firstStrong > 0 ? firstStrong : candidate;
    }

    private static double correlation(float[] data, int offset, int count, int lag) {
        double a = 0, b = 0, dot = 0;
        for (int i = offset; i < offset + count; i++) {
            double x = data[i], y = data[i-lag];
            a += x*x;
            b += y*y;
            dot += x*y;
        }
        return a * b > 1e-8 ? dot / Math.sqrt(a*b) : 0;
    }
}
