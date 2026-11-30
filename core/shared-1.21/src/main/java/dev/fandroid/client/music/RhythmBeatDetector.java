package dev.fandroid.client.music;

import dev.fandroid.protocol.music.MusicAudioLevels;
import dev.fandroid.protocol.music.PlaybackSnapshot;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Objects;

/** Tracks the audible beat on a monotonic clock, independently of render and game ticks. */
public final class RhythmBeatDetector {
    private static final long NANOS_PER_MINUTE = 60_000_000_000L;
    private static final long MIN_PERIOD = NANOS_PER_MINUTE / 230;
    private static final long MAX_PERIOD = NANOS_PER_MINUTE / 55;
    private static final long MAX_PREDICTION = 2_400_000_000L;
    private static final Duration MAX_METADATA_AGE = Duration.ofSeconds(1);
    private static final long MAX_METER_GAP = 300_000_000L;
    private static final long SEEK_THRESHOLD_MILLIS = 1_500L;
    private static final long UNSET = Long.MIN_VALUE;
    private static final double[] BAND_WEIGHTS = {0.44, 0.25, 0.15, 0.09, 0.07};

    private final double[] lastBands = new double[BAND_WEIGHTS.length];
    private PlaybackSnapshot playback;
    private long playbackNanos;
    private long activeSince = UNSET;
    private long lastMeter = UNSET;
    private final PulseHistory history = new PulseHistory();
    private final Envelope envelope = new Envelope();
    private long lastFit = UNSET;
    private int alternateFits;
    private long alternatePeriod;
    private long stablePeriod, stableAt = UNSET;
    private double averageFlux;
    private long anchor;
    private long period;
    private long lastMeasured;
    private boolean audioLocked;
    private double audioConfidence;

    /** Returns whether the playing track changed or its position jumped. */
    public synchronized boolean update(PlaybackSnapshot snapshot, long nowNanos) {
        return update(snapshot, nowNanos, true);
    }

    public synchronized boolean update(PlaybackSnapshot snapshot, long nowNanos, boolean useMetadata) {
        return snapshot != playback && update(snapshot, nowNanos, Instant.now(), useMetadata);
    }

    synchronized boolean update(PlaybackSnapshot snapshot, long nowNanos, Instant now) {
        return update(snapshot, nowNanos, now, true);
    }

    private boolean update(PlaybackSnapshot snapshot, long nowNanos, Instant now, boolean useMetadata) {
        if (snapshot == playback) return false;
        PlaybackSnapshot previous = playback;
        long elapsedMillis = (nowNanos - playbackNanos) / 1_000_000L;
        playback = snapshot;
        playbackNanos = nowNanos;

        if (snapshot == null || !snapshot.playing()) {
            clearTiming();
            activeSince = UNSET;
            return false;
        }

        boolean trackChanged = previous == null || !sameTrack(previous, snapshot);
        boolean continuing = !trackChanged && previous.playing();
        boolean seeked = continuing && seeked(previous, snapshot, elapsedMillis);
        if (!continuing || seeked) {
            clearTiming();
            activeSince = nowNanos;
        }
        if (useMetadata && !seeked) acceptMetadata(snapshot, nowNanos, now);
        return trackChanged || seeked;
    }

    private void acceptMetadata(PlaybackSnapshot snapshot, long nowNanos, Instant now) {
        double bpm = snapshot.bpm();
        double phase = snapshot.beatPhase();
        double intensity = snapshot.intensity();
        if (!(bpm >= 55 && bpm <= 230 && phase >= 0 && phase < 1 && intensity > 0.01)
                || !Double.isFinite(intensity) || snapshot.observedAt() == null) return;

        Duration age = Duration.between(snapshot.observedAt(), now);
        if (age.compareTo(MAX_METADATA_AGE) > 0) return;
        long ageNanos = age.isNegative() ? 0 : age.toNanos();
        long measuredAt = nowNanos - ageNanos;
        long measuredPeriod = Math.round(NANOS_PER_MINUTE / bpm);
        long measuredAnchor = measuredAt - Math.round(phase * measuredPeriod);
        if (canPredict(nowNanos)) {
            if (audioLocked || measuredAt <= lastMeasured) return;
            if (similarPeriods(period, measuredPeriod)) {
                align(measuredAnchor, measuredPeriod, 0.22, 30_000_000L);
            } else {
                anchor = measuredAnchor;
                period = measuredPeriod;
            }
        } else {
            anchor = measuredAnchor;
            period = measuredPeriod;
        }
        audioLocked = false;
        lastMeasured = measuredAt;
    }

    public synchronized void acceptAudio(MusicAudioLevels levels) {
        long time = levels.sampledNanos();
        if (activeSince == UNSET || time == 0 || time < activeSince || time <= lastMeter) return;
        boolean continuous = lastMeter != UNSET && time - lastMeter <= MAX_METER_GAP;
        lastMeter = time;
        double flux = 0;
        double lowFlux = 0;
        double energy = 0;
        for (int i = 0; i < BAND_WEIGHTS.length; i++) {
            double raw = levels.level(i);
            double band = Double.isFinite(raw) ? Math.clamp(raw, 0.0, 1.0) : 0.0;
            double rise = BAND_WEIGHTS[i] * Math.max(0.0, band - lastBands[i]);
            flux += rise;
            if (i < 2) lowFlux += rise;
            energy += BAND_WEIGHTS[i] * band;
            lastBands[i] = band;
        }
        if (!continuous) {
            history.clear();
            envelope.clear();
            envelope.add(time, lastBands);
            lastFit = UNSET;
            alternateFits = 0;
            averageFlux = 0;
            return;
        }

        double onsetThreshold = Math.max(.020, averageFlux * 1.6 + .013);
        averageFlux += (flux - averageFlux) * .10;
        envelope.add(time, lastBands);
        // Bass attacks get more influence on phase, but drum-light songs can still lock.
        double weight = lowFlux + .28 * (flux - lowFlux);
        boolean attack = energy >= .055 && flux >= onsetThreshold && weight >= .012;
        if (attack) history.add(time, weight);
        if (energy < .035 || lastFit != UNSET && time - lastFit < 225_000_000L && (audioLocked || !attack)) return;
        lastFit = time;

        long prior = stableAt != UNSET && time - stableAt <= 8_000_000_000L ? stablePeriod : 0;
        Grid fit = history.fit(time, prior, anchor);
        Grid envelopeFit = envelope.fit(prior, canPredict(time) && audioConfidence >= .55 ? anchor : UNSET);
        if (envelopeFit != null && (fit == null || fit.score < .82
                || Math.abs(envelopeFit.period - fit.period) > fit.period * .08)) fit = envelopeFit;
        if (fit == null || fit.latest < time - Math.max(fit.period * 2, 750_000_000L)) return;
        boolean established = (fit == envelopeFit || history.span() >= 2_000_000_000L && fit.score >= .80) && fit.support >= 4;
        if (prior > 0 && (!established || fit != envelopeFit && isOctave(fit.period, prior))) return;
        boolean locked = prior > 0 && canPredict(time);
        if (locked && Math.abs(fit.period - period) > period * .085) {
            if (Math.abs(fit.period - alternatePeriod) > fit.period * .05) alternateFits = 0;
            alternatePeriod = fit.period;
            if (++alternateFits < 3) return;
            locked = false;
        } else {
            alternateFits = 0;
        }
        if (locked) {
            align(fit.anchor, fit.period, .38, 15_000_000L);
        } else {
            anchor = fit.anchor;
            period = fit.period;
        }
        lastMeasured = Math.max(locked ? lastMeasured : Long.MIN_VALUE, fit.latest);
        audioLocked = true;
        if (established) {
            stablePeriod = period;
            stableAt = time;
        }
        audioConfidence = established ? Math.clamp(fit.score, .55, .96) : .46;
    }

    private static boolean isOctave(long first, long second) {
        double ratio = first / (double) second;
        return ratio >= 1.88 && ratio <= 2.12 || ratio >= .47 && ratio <= .53;
    }

    private void align(long measuredAnchor, long measuredPeriod, double weight, long maxShift) {
        long cycles = Math.round((measuredAnchor - anchor) / (double) period);
        long predicted = anchor + cycles * period;
        long shift = Math.round((measuredAnchor - predicted) * weight);
        anchor = predicted + Math.clamp(shift, -maxShift, maxShift);
        period += Math.round((measuredPeriod - period) * weight * 0.5);
    }

    private static boolean similarPeriods(long first, long second) {
        return Math.abs(first - second) <= Math.max(first, second) * 0.21;
    }

    private static boolean sameTrack(PlaybackSnapshot first, PlaybackSnapshot second) {
        return Objects.equals(first.title(), second.title()) && Objects.equals(first.artist(), second.artist())
                && Objects.equals(first.album(), second.album());
    }

    private static boolean seeked(PlaybackSnapshot first, PlaybackSnapshot second, long elapsedMillis) {
        long positionDelta = second.positionMillis() - first.positionMillis();
        return positionDelta < -SEEK_THRESHOLD_MILLIS || (positionDelta != 0
                && Math.abs(positionDelta - elapsedMillis) > SEEK_THRESHOLD_MILLIS);
    }

    private boolean canPredict(long nowNanos) {
        return period > 0 && nowNanos >= lastMeasured && nowNanos - lastMeasured <= MAX_PREDICTION;
    }

    public synchronized Beat sample(long nowNanos) {
        return sample(nowNanos, 0);
    }

    public synchronized Beat sample(long nowNanos, long offsetNanos) {
        if (!canPredict(nowNanos)) return Beat.INACTIVE;
        long since = Math.floorMod(nowNanos - anchor - offsetNanos, period);
        long nearest = since * 2 >= period ? since - period : since;
        return new Beat((double) NANOS_PER_MINUTE / period, true, nearest, since);
    }

    public synchronized double confidence(long nowNanos) {
        if (!canPredict(nowNanos)) return 0;
        if (!audioLocked) return .33;
        double age = (nowNanos - lastMeasured) / (double) period;
        return audioConfidence * Math.max(0, 1 - Math.max(0, age - 1.3) * .25);
    }

    public synchronized void reset() {
        playback = null;
        activeSince = UNSET;
        clearTiming();
    }

    private void clearTiming() {
        period = 0;
        audioLocked = false;
        audioConfidence = 0;
        averageFlux = 0;
        lastMeter = UNSET;
        lastFit = UNSET;
        alternateFits = 0;
        stableAt = UNSET;
        history.clear();
        envelope.clear();
    }

    /**
     * Timestamped autocorrelation of the onset envelope, followed by a separate phase fit.
     * Gaps in captured frames do not add artificial samples or turn into tempo changes.
     */
    private static final class PulseHistory {
        private static final long WINDOW = 7_500_000_000L;
        private static final long BIN = 5_000_000L;
        private static final long PHASE_WINDOW = 72_000_000L;
        private static final int MIN_BIN = (int) (MIN_PERIOD / BIN);
        private static final int MAX_BIN = (int) (MAX_PERIOD / BIN);
        private final ArrayList<Attack> attacks = new ArrayList<>(80);
        private final double[] lag = new double[2 * MAX_BIN + 16];
        private final double[] scores = new double[MAX_BIN + 2];

        void clear() { attacks.clear(); }

        void add(long time, double strength) {
            while (!attacks.isEmpty() && (time - attacks.getFirst().time > WINDOW || attacks.size() >= 80)) {
                attacks.removeFirst();
            }
            if (!attacks.isEmpty() && time - attacks.getLast().time < 90_000_000L) {
                if (strength > attacks.getLast().strength) attacks.set(attacks.size() - 1, new Attack(time, strength));
            } else {
                attacks.add(new Attack(time, strength));
            }
        }

        long span() {
            return attacks.size() < 2 ? 0 : attacks.getLast().time - attacks.getFirst().time;
        }

        Grid fit(long now, long previousPeriod, long previousAnchor) {
            if (attacks.size() < 3 || span() < MIN_PERIOD * 2 - BIN * 4) return null;
            java.util.Arrays.fill(lag, 0);
            double total = 0;
            for (int i = 0; i < attacks.size(); i++) {
                Attack attack = attacks.get(i);
                double weight = weight(attack, now);
                total += weight;
                for (int j = i - 1; j >= 0; j--) {
                    Attack earlier = attacks.get(j);
                    int bin = (int) Math.round((attack.time - earlier.time) / (double) BIN);
                    if (bin >= lag.length) break;
                    lag[bin] += Math.min(weight, weight(earlier, now));
                }
            }
            for (int i = MIN_BIN; i <= MAX_BIN; i++) {
                scores[i] = (.78 * recurrence(i, 9) + .22 * recurrence(i * 2, 12)) / total;
            }

            Grid best = null;
            // Local maxima in tempo space avoid testing many essentially identical grids.
            for (int i = MIN_BIN; i <= MAX_BIN; i++) {
                if (scores[i] < .18 || scores[i] < scores[i - 1] || scores[i] <= scores[i + 1]) continue;
                Grid grid = phase(i * BIN, scores[i], total, now, previousPeriod, previousAnchor);
                if (grid != null && (best == null || grid.score > best.score)) best = grid;
            }
            return best != null && best.score >= .56 ? best : null;
        }

        private double recurrence(int center, int radius) {
            double result = 0;
            for (int d = -radius; d <= radius; d++) {
                result += lag[center + d] * (1 - Math.abs(d) / (double) (radius + 1));
            }
            return result;
        }

        private Grid phase(long period, double recurrence, double total, long now,
                           long previousPeriod, long previousAnchor) {
            Grid best = null;
            for (Attack attack : attacks) {
                Grid candidate = score(attack.time, period, recurrence, total, now, previousPeriod, previousAnchor);
                if (candidate != null && (best == null || candidate.score > best.score)) best = candidate;
            }
            return best;
        }

        private Grid score(long seed, long period, double recurrence, double total, long now,
                           long previousPeriod, long previousAnchor) {
            double sum = 0, x = 0, y = 0, xx = 0, xy = 0;
            int support = 0;
            long first = UNSET, last = UNSET, latest = UNSET;
            for (Attack attack : attacks) {
                long cycle = Math.round((attack.time - seed) / (double) period);
                long residual = attack.time - seed - cycle * period;
                if (Math.abs(residual) > PHASE_WINDOW || cycle == last) continue;
                double weight = weight(attack, now);
                sum += weight;
                x += weight * cycle;
                y += weight * residual;
                xx += weight * cycle * cycle;
                xy += weight * cycle * residual;
                if (first == UNSET) first = cycle;
                last = cycle;
                latest = attack.time;
                support++;
            }
            if (support < 3 || last - first < 2) return null;
            double coverage = support / (double) (last - first + 1);
            double score = .53 * sum / total + .25 * coverage + .22 * Math.min(1, recurrence);
            // A weak tactus prior breaks octave ties without overpowering audio evidence.
            score += .025 * Math.exp(-2 * Math.abs(Math.log(period / 520_000_000.0)));
            if (previousPeriod > 0 && Math.abs(period - previousPeriod) < previousPeriod * .09) {
                long previousCycle = Math.round((seed - previousAnchor) / (double) previousPeriod);
                long displacement = Math.abs(seed - previousAnchor - previousCycle * previousPeriod);
                score += .025 * (1 - Math.min(1, displacement / (double) PHASE_WINDOW));
            }
            double denominator = sum * xx - x * x;
            double slope = denominator > 0 ? (sum * xy - x * y) / denominator : 0;
            long refined = Math.clamp(period + Math.round(slope), MIN_PERIOD, MAX_PERIOD);
            long anchor = seed + Math.round((y - slope * x) / sum);
            return new Grid(refined, anchor, latest, support, score);
        }

        private static double weight(Attack attack, long now) {
            double recent = 1 - Math.clamp((now - attack.time) / (double) WINDOW, 0, 1) * .55;
            return Math.min(.36, attack.strength) * recent;
        }

        private record Attack(long time, double strength) { }
    }

    /** Regularized, multiband tempogram. The sustained envelope still carries tempo when attacks are smeared. */
    private static final class Envelope {
        private static final long HOP = 25_000_000L;
        private static final int SIZE = 320;
        private static final double[] CORRELATION_WEIGHTS = {.18, .19, .27, .21, .15};
        private final double[][] samples = new double[5][SIZE];
        private final double[] previous = new double[5];
        private final double[] correlations = new double[98];
        private long last = UNSET, next;
        private int head, size;

        void clear() { last = UNSET; head = 0; size = 0; }

        void add(long time, double[] levels) {
            if (last == UNSET || time - last > 145_000_000L) {
                clear();
                next = time;
                last = time;
                System.arraycopy(levels, 0, previous, 0, levels.length);
            }
            while (next <= time) {
                double mix = time == last ? 1 : (next - last) / (double) (time - last);
                for (int band = 0; band < samples.length; band++) {
                    samples[band][head] = previous[band] + (levels[band] - previous[band]) * mix;
                }
                head = (head + 1) % SIZE;
                size = Math.min(size + 1, SIZE);
                next += HOP;
            }
            System.arraycopy(levels, 0, previous, 0, levels.length);
            last = time;
        }

        Grid fit(long prior, long priorAnchor) {
            if (size < 168) return null;
            int count = Math.min(296, size);
            int from = head + SIZE - count;
            int tail = Math.max(0, count - 225);
            for (int lag = 6; lag <= 94; lag++) correlations[lag] = correlation(from, count, tail, lag);
            int best = 0;
            double bestScore = 0, bestPeriodicity = 0;
            for (int lag = 11; lag <= 43; lag++) {
                double peak = correlations[lag];
                if (peak < .065 || peak < correlations[lag - 1] || peak <= correlations[lag + 1]) continue;
                double periodicity = .51 * peak + .16 * Math.max(0, correlations[lag * 2])
                        + .20 * Math.max(0, correlations[(lag + 1) / 2])
                        + .13 * Math.max(0, correlations[(lag * 3 + 1) / 2]);
                if (periodicity < .085) continue;
                double score = periodicity + .115 * Math.exp(-2.4 * Math.abs(Math.log(lag * HOP / 520_000_000.0)));
                if (prior > 0) score += .125 * Math.max(0, 1 - Math.abs(lag * HOP - prior) / (prior * .12));
                if (score > bestScore) {
                    best = lag;
                    bestScore = score;
                    bestPeriodicity = periodicity;
                }
            }
            if (best == 0) return null;
            double left = correlations[best - 1], middle = correlations[best], right = correlations[best + 1];
            double curvature = 2 * middle - left - right;
            double fraction = curvature <= 1e-8 ? 0 : Math.clamp(.5 * (right - left) / curvature, -.5, .5);
            long period = Math.round((best + fraction) * HOP);
            if (prior > 0) {
                // An alternating accent can overpower the single-beat lag. Keep the already audible
                // tactus through an octave ambiguity and refit its phase at that same metrical level.
                if (isOctave(period, prior)) {
                    period = period > prior ? period / 2 : period * 2;
                } else if (Math.abs(period - prior) > prior * .095 && bestPeriodicity < .30) {
                    int reference = (int) Math.round(prior / (double) HOP);
                    double support = Math.max(correlations[reference],
                            Math.max(correlations[reference / 2], correlations[reference * 2]));
                    if (support < .075) return null;
                    period = prior;
                }
            }
            if (period < MIN_PERIOD || period > MAX_PERIOD) return null;
            best = (int) Math.round(period / (double) HOP);
            long latest = next - HOP;
            long origin = latest - (count - 1L) * HOP;
            double[] phase = new double[best];
            for (int i = Math.max(2, count - 236); i < count; i++) {
                int index = (from + i) % SIZE;
                int older = (index + SIZE - 2) % SIZE;
                double flux = .58 * rise(0, index, older) + .18 * rise(1, index, older)
                        + .13 * rise(2, index, older) + .08 * rise(3, index, older) + .03 * rise(4, index, older);
                long relative = Math.floorMod(i * HOP - HOP / 2, period);
                int phaseBin = (int) Math.round(relative * best / (double) period) % best;
                phase[phaseBin] += flux;
            }
            int seed = 0;
            double max = -1, rawMax = 0, mean = 0;
            for (int i = 0; i < phase.length; i++) {
                // Neighboring bins pool timestamp quantization from the system bridge.
                double value = .72 * phase[i] + .14 * (phase[(i + best - 1) % best] + phase[(i + 1) % best]);
                rawMax = Math.max(rawMax, value);
                mean += value / best;
                if (priorAnchor != UNSET && prior > 0 && Math.abs(prior - period) < prior * .08) {
                    long offset = origin + Math.round(i * period / (double) best) - priorAnchor;
                    long distance = Math.abs(offset - prior * Math.round(offset / (double) prior));
                    value *= 1 + .18 * Math.max(0, 1 - distance / 100_000_000.0);
                }
                if (value > max) { max = value; seed = i; }
            }
            if (rawMax < .012 || rawMax < mean * 1.28) return null;
            long anchor = origin + Math.round(seed * period / (double) best);
            // Store a recent equivalent phase so corrections stay numerically local.
            anchor += Math.round((latest - anchor) / (double) period) * period;
            double confidence = Math.clamp(.52 + bestPeriodicity * .54, .56, .92);
            if (prior > 0 && Math.abs(prior - period) <= prior * .085 && bestPeriodicity < .24) {
                period = Math.round(prior * .65 + period * .35);
            }
            return new Grid(period, anchor, latest, count / best, confidence);
        }

        private double rise(int band, int index, int older) {
            return Math.max(0, samples[band][index] - samples[band][older]);
        }

        private double correlation(int from, int count, int tail, int lag) {
            double score = 0, strongest = 0;
            int begin = Math.max(tail, lag);
            int n = count - begin;
            for (int band = 0; band < samples.length; band++) {
                double[] values = samples[band];
                double x = 0, y = 0, xx = 0, yy = 0, xy = 0;
                for (int i = begin; i < count; i++) {
                    double a = values[(from + i) % SIZE], b = values[(from + i - lag) % SIZE];
                    x += a;
                    y += b;
                    xx += a * a;
                    yy += b * b;
                    xy += a * b;
                }
                double vx = xx - x * x / n, vy = yy - y * y / n;
                if (vx > .001 && vy > .001) {
                    double value = (xy - x * y / n) / Math.sqrt(vx * vy);
                    score += CORRELATION_WEIGHTS[band] * value;
                    strongest = Math.max(strongest, value);
                }
            }
            return score * .80 + strongest * .20;
        }
    }

    private record Grid(long period, long anchor, long latest, int support, double score) { }

    /** Offsets are signed from the nearest beat and nonnegative from the preceding beat. */
    public record Beat(double bpm, boolean ready, long offsetNanos, long sinceBeatNanos) {
        private static final Beat INACTIVE = new Beat(0, false, 0, 0);
    }
}
