package dev.relaylyrics.client.compat;

import dev.relaylyrics.client.rhythm.MusicRhythm.Pulse;
import dev.relaylyrics.protocol.music.MusicAudioLevels;

/** Beat-grid choreography and optional dynamics measured from the existing authorized audio source. */
public final class JiAfkPosterMotion {
    private static final long MS = 1_000_000L;
    private static final long NEVER = Long.MIN_VALUE;
    private static final long MIN_POLARITY_INTERVAL = 333_333_334L;

    private JiAfkPosterMotion() { }

    public static Frame frame(Pulse pulse, Accent accent, long now, boolean invertEnabled) {
        float build = recent(accent.measuredAt(), now, 650 * MS) ? accent.build() : 0;
        boolean hit = recent(accent.hitAt(), now, 150 * MS);
        boolean drop = recent(accent.dropAt(), now, 270 * MS);
        if (pulse == null || pulse.period() <= 0) {
            return new Frame(0, false, false, hit, false, build, 1 + Math.round(2 * build));
        }

        long group = Math.max(1, Math.ceilDiv(MIN_POLARITY_INTERVAL, pulse.period()));
        boolean reverse = invertEnabled && (pulse.beat() / group & 1) != 0;
        boolean beatCut = pulse.sinceBeat() < 90 * MS;
        long phase = (pulse.beat() % group) * pulse.period() + pulse.sinceBeat();
        long beatAt = now - pulse.sinceBeat();
        if (drop) drop = Math.abs(accent.dropAt() - beatAt) <= Math.min(pulse.period() / 3, 140 * MS);
        return new Frame(drop ? 0 : Math.floorMod(pulse.bar(), 3), reverse, (pulse.beat() & 1) != 0,
                hit || beatCut, drop, build, 1 + (phase < 125 * MS ? 1 : 0) + (build > .44f ? 1 : 0));
    }

    private static boolean recent(long stamp, long now, long hold) {
        return stamp != NEVER && now >= stamp && now - stamp < hold;
    }

    public record Frame(int grid, boolean reverse, boolean outline, boolean impact,
                        boolean drop, float build, int echoes) { }

    public record Accent(long measuredAt, long hitAt, long dropAt, float build) {
        public static final Accent NONE = new Accent(NEVER, NEVER, NEVER, 0);
    }

    public static final class Meter {
        private long sampledAt = NEVER, hitAt = NEVER, dropAt = NEVER, riseAt = NEVER;
        private double fast, slow, previousBass, previousSnare;
        private volatile Accent accent = Accent.NONE;

        public Accent snapshot() { return accent; }

        public synchronized void accept(MusicAudioLevels levels) {
            long now = levels.sampledNanos();
            if (now == 0 || (sampledAt != NEVER && now <= sampledAt)) return;
            double bass = clean(levels.level(0));
            double snare = clean(levels.level(1)) * .65 + clean(levels.level(2)) * .35;
            double energy = .56 * bass + .32 * snare + .12 * clean(levels.level(3));
            if (sampledAt == NEVER || now - sampledAt > 350 * MS) {
                reset();
                sampledAt = now;
                fast = slow = energy;
                previousBass = bass;
                previousSnare = snare;
                return;
            }
            double elapsed = (now - sampledAt) / 1_000_000_000.0;
            sampledAt = now;
            fast += (energy - fast) * (1 - Math.exp(-elapsed / .26));
            slow += (energy - slow) * (1 - Math.exp(-elapsed / 1.65));
            double increase = fast - slow;
            if (increase > .045) {
                if (riseAt == NEVER) riseAt = now;
            } else if (increase < .022) {
                riseAt = NEVER;
            }

            double bassHit = bass - previousBass;
            double attack = Math.max(bassHit, (snare - previousSnare) * .75);
            previousBass = bass;
            previousSnare = snare;
            float build = riseAt == NEVER ? 0 : (float) (Math.clamp(increase / .18, 0, 1)
                    * Math.clamp((now - riseAt) / (650.0 * MS), 0, 1));
            if (attack > .15 && energy > .16 && !recent(hitAt, now, 170 * MS)) hitAt = now;
            if (riseAt != NEVER && now - riseAt >= 620 * MS && bassHit > .20 && build > .32f
                    && !recent(dropAt, now, 1_100 * MS)) {
                dropAt = now;
                riseAt = NEVER;
                build = 0;
            }
            accent = new Accent(now, hitAt, dropAt, build);
        }

        public synchronized void reset() {
            sampledAt = hitAt = dropAt = riseAt = NEVER;
            accent = Accent.NONE;
        }

        private static double clean(double raw) { return Double.isFinite(raw) ? Math.clamp(raw, 0, 1) : 0; }
    }
}
