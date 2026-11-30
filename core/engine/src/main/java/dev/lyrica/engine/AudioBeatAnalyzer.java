package dev.lyrica.engine;

import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.FrameGrabber;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CancellationException;

/** Offline beat-grid estimation. PCM is consumed in blocks and never saved. */
public final class AudioBeatAnalyzer {
    public static final int VERSION = 1;
    private static final int SAMPLE_RATE = 11025;
    private static final int FFT = 1024;
    private static final int HOP = 110;
    private static final double HOP_MS = 1000.0 * HOP / SAMPLE_RATE;
    private static final int MAX_FRAMES = (int) (60 * 60 * SAMPLE_RATE / (double) HOP);
    private static final Set<String> FORMATS = Set.of("mp3", "wav", "ogg", "flac");
    private static final double[] WINDOW = new double[FFT];
    static {
        for (int i = 0; i < FFT; i++) WINDOW[i] = .5 - .5 * Math.cos(2 * Math.PI * i / FFT);
    }

    private AudioBeatAnalyzer() { }

    public record Analysis(long durationMillis, List<Long> beatsMillis, double bpm, double confidence) { }

    public static Analysis analyze(Path path) throws IOException {
        var name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        int separator = name.lastIndexOf('.');
        String format = separator < 0 ? "" : name.substring(separator + 1);
        if (!Files.isRegularFile(path) || !FORMATS.contains(format)) {
            throw new IOException("Choose a local MP3, WAV, OGG or FLAC file");
        }
        var flux = new Flux();
        try (var grabber = new FFmpegFrameGrabber(path.toFile())) {
            grabber.setFormat(format);
            grabber.setOption("protocol_whitelist", "file");
            grabber.setAudioOption("threads", "1");
            grabber.setAudioChannels(1);
            grabber.setSampleRate(SAMPLE_RATE);
            grabber.setSampleMode(FrameGrabber.SampleMode.FLOAT);
            grabber.start();
            if (grabber.getAudioChannels() < 1) throw new IOException("No audio stream");
            for (var frame = grabber.grabSamples(); frame != null; frame = grabber.grabSamples()) {
                interrupted();
                if (!(frame.samples[0] instanceof FloatBuffer data)) throw new IOException("PCM conversion unavailable");
                FloatBuffer samples = data.duplicate();
                while (samples.hasRemaining()) flux.push(samples.get());
            }
        }
        return fit(flux.envelope, flux.count, Math.round(flux.samples * 1000.0 / SAMPLE_RATE));
    }

    /** Fits tempo by multiscale onset autocorrelation, then follows onsets along the coarse grid. */
    static Analysis fit(double[] onsets, int count, long duration) throws IOException {
        interrupted();
        if (count < 350) throw new IOException("Audio is too short to estimate a beat grid");
        double best = 0;
        for (int i = 0; i < count; i++) best = Math.max(best, onsets[i]);
        if (best < 1e-5) throw new IOException("No audible beat evidence");

        int start = 0;
        while (start < count - 350 && onsets[start] < best * .08) start++;
        Tempo tempo = tempo(onsets, start, Math.min(count, start + 1200), 0);
        if (tempo.score < .22) throw new IOException("A reliable beat grid could not be detected");

        int seedEnd = Math.min(count, start + (int) (tempo.period * 3));
        int anchor = peak(onsets, start, Math.min(count, start + (int) tempo.period));
        double phaseScore = 0;
        for (int candidate = start; candidate < seedEnd; candidate++) {
            if (onsets[candidate] < best * .06) continue;
            double score = onsets[candidate];
            for (int n = 1; n <= 8; n++) {
                int target = candidate + (int) Math.round(n * tempo.period);
                if (target + 2 >= count) break;
                score += onsets[peak(onsets, Math.max(0, target - 3), target + 4)];
            }
            if (score > phaseScore) { phaseScore = score; anchor = candidate; }
        }
        double period = tempo.period;
        double next = anchor;
        var times = new ArrayList<Long>();
        int detected = 0;
        int recheckAt = anchor + 650;
        while (next < count - 1) {
            interrupted();
            int center = (int) Math.round(next);
            if (center >= recheckAt) {
                Tempo upcoming = tempo(onsets, Math.max(0, center - 100), Math.min(count, center + 620), period);
                if (upcoming.score > .28 && Math.abs(upcoming.period - period) < period * .32) {
                    period += (upcoming.period - period) * .65;
                }
                recheckAt = center + 350;
            }
            int window = Math.min(9, Math.max(3, (int) (period * .14)));
            int onset = peak(onsets, Math.max(0, center - window), Math.min(count, center + window + 1));
            if (onsets[onset] >= best * .065) {
                next = onset;
                detected++;
            }
            // Positive spectral flux peaks on the rising edge of the Hann window.
            long beat = Math.round((next + 1) * HOP_MS - FFT * 250.0 / SAMPLE_RATE);
            if (beat >= 0 && beat < duration && (times.isEmpty() || beat - times.getLast() >= 120)) times.add(beat);
            next += period;
        }
        double confidence = Math.clamp(.55 * tempo.score + .45 * detected / Math.max(1, times.size()), 0, 1);
        if (times.size() < 4 || confidence < .32) throw new IOException("A reliable beat grid could not be detected");
        return new Analysis(duration, List.copyOf(times), 60_000 / (tempo.period * HOP_MS), confidence);
    }

    private static Tempo tempo(double[] onsets, int start, int end, double prior) {
        double maxScore = 0;
        int best = 0;
        for (int lag = 26; lag <= 110 && lag * 3 < end - start; lag++) {
            double cross = 0, left = 0, right = 0;
            for (int i = start + lag; i < end; i++) {
                double a = onsets[i], b = onsets[i - lag];
                cross += a * b;
                left += a * a;
                right += b * b;
            }
            double correlation = cross / (Math.sqrt(left * right) + 1e-12);
            // Prefer the shorter grid when its repetitions explain an octave equally well.
            double score = correlation * (1 - .0013 * (lag - 26));
            if (prior > 0) score *= 1 - .20 * Math.min(1, Math.abs(Math.log(lag / prior)));
            if (score > maxScore) { maxScore = score; best = lag; }
        }
        return new Tempo(best, maxScore);
    }

    private static int peak(double[] values, int start, int end) {
        int best = start;
        for (int i = start + 1; i < end; i++) if (values[i] > values[best]) best = i;
        return best;
    }

    private static void interrupted() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    private record Tempo(double period, double score) { }

    private static final class Flux {
        private final float[] pcm = new float[FFT];
        private final double[] real = new double[FFT], imag = new double[FFT], previous = new double[FFT / 2];
        private double[] envelope = new double[8192];
        private int count, samples;
        private double average;

        void push(float value) throws IOException {
            pcm[samples++ & (FFT - 1)] = Float.isFinite(value) ? value : 0;
            if (samples % HOP != 0) return;
            if (count == MAX_FRAMES) throw new IOException("Audio analysis is limited to one hour");
            for (int i = 0; i < FFT; i++) {
                real[i] = pcm[(samples + i) & (FFT - 1)] * WINDOW[i];
                imag[i] = 0;
            }
            fft(real, imag);
            double onset = 0;
            for (int i = 1; i < previous.length; i++) {
                double band = Math.log1p(Math.hypot(real[i], imag[i]) * 4);
                onset += Math.max(0, band - previous[i]) * (i < 22 ? 2 : 1);
                previous[i] = band;
            }
            average += .035 * (onset - average);
            if (count == envelope.length) envelope = java.util.Arrays.copyOf(envelope, Math.min(MAX_FRAMES, count * 2));
            envelope[count++] = Math.max(0, onset - average * 1.25);
        }
    }

    private static void fft(double[] real, double[] imag) {
        for (int i = 1, j = 0; i < FFT; i++) {
            int bit = FFT >>> 1;
            while ((j & bit) != 0) { j ^= bit; bit >>>= 1; }
            j ^= bit;
            if (i < j) { double v = real[i]; real[i] = real[j]; real[j] = v; }
        }
        for (int width = 2; width <= FFT; width *= 2) {
            double multiplierReal = Math.cos(-2 * Math.PI / width), multiplierImag = Math.sin(-2 * Math.PI / width);
            for (int start = 0; start < FFT; start += width) {
                double phaseReal = 1, phaseImag = 0;
                for (int i = start; i < start + width / 2; i++) {
                    int other = i + width / 2;
                    double r = phaseReal * real[other] - phaseImag * imag[other];
                    double im = phaseReal * imag[other] + phaseImag * real[other];
                    real[other] = real[i] - r; imag[other] = imag[i] - im;
                    real[i] += r; imag[i] += im;
                    double next = phaseReal * multiplierReal - phaseImag * multiplierImag;
                    phaseImag = phaseReal * multiplierImag + phaseImag * multiplierReal;
                    phaseReal = next;
                }
            }
        }
    }
}
