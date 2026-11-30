package dev.relaylyrics.client.rhythm;

import dev.lyrica.engine.AudioBeatAnalyzer;
import dev.relaylyrics.client.music.RhythmBeatDetector.Beat;

import java.util.Collections;
import java.util.List;

public record AnalyzedBeatGrid(int version, long durationMillis, double bpm, double confidence,
                              List<Long> beatsMillis) implements BeatGrid {
    public AnalyzedBeatGrid {
        beatsMillis = List.copyOf(beatsMillis);
        if (version != AudioBeatAnalyzer.VERSION || durationMillis <= 0 || durationMillis > 3_600_000
                || !(bpm >= 50 && bpm <= 240) || !(confidence >= 0 && confidence <= 1)
                || beatsMillis.size() < 4 || beatsMillis.size() > 30_000) throw new IllegalArgumentException("Invalid grid");
        long previous = -1;
        for (long beat : beatsMillis) {
            if (beat < 0 || beat >= durationMillis || (previous >= 0 && beat - previous < 120))
                throw new IllegalArgumentException("Invalid beat time");
            previous = beat;
        }
    }

    @Override public Beat sample(double position) {
        long first = beatsMillis.getFirst(), last = beatsMillis.getLast();
        long initialPeriod = beatsMillis.get(1) - first;
        if (position < first - initialPeriod || position > last) return new Beat(0, false, 0, 0);
        if (position < first) return new Beat(60_000.0 / initialPeriod, true, ns(position - first),
                ns(position - first + initialPeriod));
        int index = Collections.binarySearch(beatsMillis, (long) Math.floor(position));
        int left = index < 0 ? -index - 2 : index;
        if (left == beatsMillis.size() - 1) {
            return new Beat(60_000.0 / (last - beatsMillis.get(left - 1)), true, ns(position - last), ns(position - last));
        }
        long before = beatsMillis.get(left), after = beatsMillis.get(left + 1);
        double since = position - before, until = after - position;
        return new Beat(60_000.0 / (after - before), true, ns(since < until ? since : -until), ns(since));
    }

    private static long ns(double millis) { return Math.round(millis * 1_000_000); }

    @Override public Meter meter(double position, int beatsPerBar) {
        if (position < beatsMillis.getFirst() || position > beatsMillis.getLast()) return null;
        int index = Collections.binarySearch(beatsMillis, (long) Math.floor(position));
        int beat = index < 0 ? -index - 2 : index;
        return new Meter(beat, beat / (beatsPerBar == 0 ? 4 : beatsPerBar));
    }
}
