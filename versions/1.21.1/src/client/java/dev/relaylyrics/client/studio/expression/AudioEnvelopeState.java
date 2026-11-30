package dev.relaylyrics.client.studio.expression;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stateful asymmetric attack/release envelope follower for LyricaScript's {@code envelope(signal, attack, release)}.
 */
public final class AudioEnvelopeState {
    private static final int MAX_ENTRIES = 512;

    private final Map<String, Double> levels = Collections.synchronizedMap(
            new LinkedHashMap<>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Double> eldest) {
                    return size() > MAX_ENTRIES;
                }
            });

    public void reset() {
        levels.clear();
    }

    public double step(String key, double input, double attackSec, double releaseSec, double dtSec) {
        double safeInput = Double.isFinite(input) ? input : 0.0;
        double prev = levels.getOrDefault(key, 0.0);
        if (dtSec <= 0.0 || !Double.isFinite(dtSec)) {
            levels.put(key, prev);
            return prev;
        }
        double tau = safeInput > prev ? Math.max(0.001, attackSec) : Math.max(0.001, releaseSec);
        double coeff = 1.0 - Math.exp(-dtSec / tau);
        double next = prev + (safeInput - prev) * Math.clamp(coeff, 0.0, 1.0);
        levels.put(key, next);
        return next;
    }
}
