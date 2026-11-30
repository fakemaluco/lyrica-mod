package dev.relaylyrics.client.rhythm;

import dev.relaylyrics.client.music.RhythmBeatDetector.Beat;
import java.util.List;
import java.util.TreeMap;

/** A tempo grid from uninherited osu! timing points. Slider speed and hit objects are ignored. */
public record OsuBeatmap(String title, String artist, List<Point> points, int offsetMillis) implements BeatGrid {
    public OsuBeatmap {
        points = List.copyOf(points);
        double previous = Double.NEGATIVE_INFINITY;
        for (Point point : points) {
            if (!Double.isFinite(point.start()) || Math.abs(point.start()) > 86_400_000
                    || point.start() <= previous || !(point.length() >= 100 && point.length() <= 3000))
                throw new IllegalArgumentException("Invalid osu! timing point");
            previous = point.start();
        }
        if (points.isEmpty()) throw new IllegalArgumentException("Missing osu! timing points");
    }

    public static OsuBeatmap parse(String text) {
        String section = "", title = "", artist = "";
        var points = new TreeMap<Double, Point>();
        for (String line : text.split("\\R")) {
            line = line.strip();
            if (line.startsWith("[")) { section = line; continue; }
            if (section.equals("[Metadata]")) {
                if (line.startsWith("Title:")) title = line.substring(6).strip();
                if (line.startsWith("Artist:")) artist = line.substring(7).strip();
            } else if (section.equals("[TimingPoints]") && !line.isBlank() && !line.startsWith("//")) {
                String[] fields = line.split(",", -1);
                if (fields.length < 7 || !fields[6].strip().equals("1")) continue;
                double start = Double.parseDouble(fields[0]);
                points.put(start, new Point(start, Double.parseDouble(fields[1]), Integer.parseInt(fields[2].strip())));
            }
        }
        return new OsuBeatmap(title, artist, List.copyOf(points.values()), 0);
    }

    public Beat sample(double position) {
        position -= offsetMillis;
        int low = nextPoint(position);
        Point point = points.get(Math.max(0, low - 1));
        if (position < point.start()) {
            double remaining = point.start() - position;
            if (remaining > point.length()) return new Beat(0, false, 0, 0);
            return new Beat(60_000 / point.length(), true, nano(-remaining), nano(point.length() - remaining));
        }
        double previous = point.start() + point.length() * Math.floor((position - point.start()) / point.length());
        double next = previous + point.length();
        if (low < points.size()) next = Math.min(next, points.get(low).start());
        double elapsed = position - previous;
        double remaining = next - position;
        return new Beat(60_000 / (next - previous), true, nano(elapsed < remaining ? elapsed : -remaining), nano(elapsed));
    }

    private int nextPoint(double position) {
        int low = 0, high = points.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (points.get(mid).start() <= position) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    @Override public Meter meter(double position, int beatsPerBar) {
        position -= offsetMillis;
        int segment = nextPoint(position) - 1;
        if (segment < 0) return null;
        long beats = 0, bars = 0;
        for (int i = 0; i <= segment; i++) {
            Point point = points.get(i);
            int meter = beatsPerBar > 0 ? beatsPerBar : point.meter();
            if (i == segment) {
                long count = (long) Math.floor((position - point.start()) / point.length());
                return new Meter(beats + count, bars + count / meter);
            }
            long count = Math.max(1, (long) Math.ceil((points.get(i + 1).start() - point.start()) / point.length() - .000001));
            beats += count;
            bars += Math.ceilDiv(count, meter);
        }
        throw new IllegalStateException("Missing active timing point");
    }

    private static long nano(double millis) { return Math.round(millis * 1_000_000); }
    public record Point(double start, double length, int meter) {
        public Point { if (meter < 1 || meter > 32) meter = 4; }
        public Point(double start, double length) { this(start, length, 4); }
    }
}
