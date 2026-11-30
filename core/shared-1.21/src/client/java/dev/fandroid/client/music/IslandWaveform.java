package dev.fandroid.client.music;

import dev.fandroid.client.ClientPreferences.WaveChannel;
import dev.fandroid.client.ClientPreferences.WaveColor;
import dev.fandroid.client.ClientPreferences.WaveHistory;
import dev.fandroid.protocol.music.MusicAudioLevels.Waveform;

import java.util.Arrays;

/** Packed, bounded history shared by the audio reader and the HUD. */
public final class IslandWaveform {
    private static final double BASE_SECONDS = 4;
    private static final int HISTORY_SECONDS = 16;
    private static final int STRIDE = Waveform.BIN_BYTES;
    private byte[] ring = new byte[0];
    private int rate, capacity;
    private long end, lastNanos;

    public synchronized void accept(Waveform packet, long now) {
        if (packet == null || packet.rate() < 1000 || packet.rate() > 16000) return;
        byte[] bytes = packet.bins();
        int count = bytes.length / STRIDE;
        if (count == 0) return;
        if (rate != packet.rate()) {
            rate = packet.rate();
            capacity = rate * HISTORY_SECONDS;
            ring = new byte[capacity * STRIDE];
            end = 0;
            lastNanos = 0;
        }
        if (lastNanos != 0) {
            long elapsed = now - lastNanos;
            long dropped = elapsed * rate / 1_000_000_000L - count;
            if (dropped > rate / 24) addSilence((int) Math.min(capacity, dropped));
        }
        int from = Math.max(0, count - capacity);
        int bins = count - from;
        int offset = (int) (end % capacity);
        int first = Math.min(bins, capacity - offset);
        System.arraycopy(bytes, from * STRIDE, ring, offset * STRIDE, first * STRIDE);
        System.arraycopy(bytes, (from + first) * STRIDE, ring, 0, (bins - first) * STRIDE);
        end += bins;
        lastNanos = now;
    }

    private void addSilence(int bins) {
        int offset = (int) (end % capacity);
        int first = Math.min(bins, capacity - offset);
        Arrays.fill(ring, offset * STRIDE, (offset + first) * STRIDE, (byte) 0);
        Arrays.fill(ring, 0, (bins - first) * STRIDE, (byte) 0);
        end += bins;
    }

    static int windowBins(int rate, double speed) {
        return Math.max(1, (int) Math.round(rate * BASE_SECONDS / Math.clamp(speed, .25, 8)));
    }

    /** Copies the signed mid waveform at its capture cadence for the scope and its pitch tracker. */
    synchronized int recentMid(float[] samples, long now) {
        if (rate == 0 || now - lastNanos > 160_000_000L) return 0;
        int count = (int) Math.min(samples.length, Math.min(end, capacity));
        int offset = (int) ((end - count) % capacity) * STRIDE;
        for (int i = samples.length - count; i < samples.length; i++) {
            samples[i] = (Column.signed(ring, offset + 8) + Column.signed(ring, offset + 10)) / 65_536f;
            offset += STRIDE;
            if (offset == ring.length) offset = 0;
        }
        Arrays.fill(samples, 0, samples.length - count, 0);
        return rate;
    }

    synchronized long revision() { return end; }

    public record Options(WaveChannel channelOne, WaveChannel channelTwo, WaveColor color, WaveHistory history,
                          double speed, boolean loop, int staticColor) {}

    public static final class Raster {
        public static final int WIDTH = 768, HEIGHT = 96;
        private static final int[] BAND_INK = {0xFD5775, 0xFFCE76, 0x8C9FFF};
        private final int[] pixels = new int[WIDTH * HEIGHT];
        private final Column column = new Column();
        private long lastEnd = -1;
        private int lastRate;
        private IslandWaveform lastSource;
        private Options lastOptions;

        public int[] pixels() { return pixels; }

        public boolean update(IslandWaveform source, Options options, long now) {
            synchronized (source) {
                int rate = source.rate;
                // Advance through actual gaps in the output. A brief gap between packets does not erase the plot.
                long elapsed = Math.max(0, now - source.lastNanos - 25_000_000L);
                long silence = options.loop() ? 0 : Math.min(rate * (long) HISTORY_SECONDS, (elapsed / 16_000_000L) * rate * 16 / 1000);
                long cursor = source.end + silence;
                if (options.equals(lastOptions) && source == lastSource && lastRate == rate && lastEnd == cursor) return false;
                lastSource = source;
                lastOptions = options;
                lastRate = rate;
                lastEnd = cursor;
                Arrays.fill(pixels, 0);
                int padding = 18;
                int width = WIDTH - padding * 2;
                int bins = windowBins(rate, options.speed());
                boolean dual = options.channelTwo() != WaveChannel.OFF;
                lane(source, options, options.channelOne(), cursor, bins, padding, width, dual ? 24 : 48, dual ? 18 : 37);
                if (dual) lane(source, options, options.channelTwo(), cursor, bins, padding, width, 72, 18);
                if (options.loop() && rate > 0 && source.end > 0) {
                    int playhead = padding + (int) ((cursor % bins) * width / bins);
                    vertical(playhead, 8, HEIGHT - 9, 0x608B96AD);
                }
                return true;
            }
        }

        private void lane(IslandWaveform source, Options options, WaveChannel channel, long cursor, int bins,
                          int padding, int width, int center, int height) {
            Arrays.fill(pixels, center * WIDTH + padding, center * WIDTH + padding + width, 0x55485364);
            double decay = switch (options.history()) {
                case OFF -> 0;
                case FAST -> Math.exp(-BASE_SECONDS / (options.speed() * width * .25));
                case SLOW -> Math.exp(-BASE_SECONDS / (options.speed() * width * .85));
            };
            double high = 0, low = 0;
            long loopStart = cursor - cursor % bins;
            long previousStart = Long.MIN_VALUE;
            int channelBytes = channel.ordinal() * 4;
            long firstStored = Math.max(0, source.end - source.capacity);
            for (int x = 0; x < width; x++) {
                long start = (cursor - bins) + (long) x * bins / width;
                if (options.loop()) {
                    start = loopStart + (long) x * bins / width;
                    if (start >= cursor) start -= bins;
                    if (start < previousStart) high = low = 0;
                    previousStart = start;
                }
                long length = (long) (x + 1) * bins / width - (long) x * bins / width;
                long end = Math.min(source.end, start + Math.max(1, length));
                column.read(source, Math.max(firstStored, start), end, channelBytes);
                double min = column.min / 32768.0, max = column.max / 32767.0;
                low = Math.min(min, low * decay);
                high = Math.max(max, high * decay);
                if (decay > 0 && high - low > .005)
                    vertical(padding + x, center - offset(high, height), center - offset(low, height), 0x385CA5DE);
                if (min == 0 && max == 0) continue;
                int top = center - offset(max, height), bottom = center - offset(min, height);
                if (options.color() == WaveColor.MULTIBAND) {
                    int sum = Math.max(1, column.low + column.mid + column.high);
                    // Divide the measured outline by band energy, preserving even single-pixel transients.
                    int lengthPixels = bottom - top + 1;
                    if (lengthPixels == 1 || sum == 1) {
                        int band = column.low >= Math.max(column.mid, column.high) ? 0 : column.mid >= column.high ? 1 : 2;
                        vertical(padding + x, top, bottom, 0xE4000000 | BAND_INK[band]);
                    } else {
                        int a = top + lengthPixels * column.low / sum;
                        int b = top + lengthPixels * (column.low + column.mid) / sum;
                        vertical(padding + x, top, a - 1, 0xE4000000 | BAND_INK[0]);
                        vertical(padding + x, a, b - 1, 0xE4000000 | BAND_INK[1]);
                        vertical(padding + x, b, bottom, 0xE4000000 | BAND_INK[2]);
                    }
                } else {
                    int color = options.color() == WaveColor.STATIC ? options.staticColor() : column.color();
                    vertical(padding + x, top, bottom, 0xF2000000 | color);
                }
            }
        }

        private static int offset(double amplitude, int height) {
            return (int) Math.round(amplitude * height);
        }

        private void vertical(int x, int top, int bottom, int color) {
            for (int at = top * WIDTH + x, last = bottom * WIDTH + x; at <= last; at += WIDTH)
                pixels[at] = color;
        }
    }

    private static final class Column {
        int min, max, low, mid, high;

        void read(IslandWaveform source, long from, long to, int channel) {
            min = max = low = mid = high = 0;
            if (from >= to) return;
            min = Short.MAX_VALUE;
            max = Short.MIN_VALUE;
            int offset = (int) (from % source.capacity) * STRIDE;
            for (long i = from; i < to; i++) {
                byte[] data = source.ring;
                min = Math.min(min, signed(data, offset + channel));
                max = Math.max(max, signed(data, offset + channel + 2));
                low += Byte.toUnsignedInt(data[offset + 16]);
                mid += Byte.toUnsignedInt(data[offset + 17]);
                high += Byte.toUnsignedInt(data[offset + 18]);
                offset += STRIDE;
                if (offset == data.length) offset = 0;
            }
        }

        int color() {
            int total = Math.max(1, low + mid + high);
            double warmth = (low + .4 * mid) / total;
            double hue = .69 - .64 * Math.pow(warmth, 1.65);
            double peak = Math.max(Math.abs(min), max) / 32768.0;
            int rgb = java.awt.Color.HSBtoRGB((float) hue, .72f - (float) peak * .36f, .95f);
            return rgb & 0xFFFFFF;
        }

        private static int signed(byte[] data, int offset) {
            return (short) (Byte.toUnsignedInt(data[offset]) | data[offset + 1] << 8);
        }
    }
}
