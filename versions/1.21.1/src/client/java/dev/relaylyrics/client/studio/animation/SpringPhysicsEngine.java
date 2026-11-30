package dev.relaylyrics.client.studio.animation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stateful damped harmonic oscillator spring solver for LyricaScript's {@code spring_to(...)}.
 * Preserves velocity when interrupted by a new target, and resets cleanly on seek or script change.
 */
public final class SpringPhysicsEngine {
    private static final int MAX_ENTRIES = 2048;
    private static final double MAX_SUBSTEP_SEC = 1.0 / 120.0;

    private static final class SpringState {
        double value;
        double velocity;
        double lastTarget;
        boolean initialized;
    }

    private final Map<String, SpringState> states = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, SpringState> eldest) {
                    return size() > MAX_ENTRIES;
                }
            });

    public void reset() {
        states.clear();
    }

    public double step(
            String key,
            double target,
            double stiffness,
            double damping,
            double mass,
            double initialVelocity,
            double dtSec,
            double initialValue) {
        SpringState state = states.computeIfAbsent(key, k -> new SpringState());
        if (!state.initialized) {
            state.value = Double.isFinite(initialValue) ? initialValue : target;
            state.velocity = Double.isFinite(initialVelocity) ? initialVelocity : 0.0;
            state.lastTarget = target;
            state.initialized = true;
            return state.value;
        }
        if (Math.abs(target - state.lastTarget) > 1e-6) {
            // Preserve current velocity when interrupted!
            state.lastTarget = target;
        }
        if (dtSec <= 0.0 || !Double.isFinite(dtSec)) {
            return state.value;
        }
        double remaining = Math.min(dtSec, 0.25);
        double m = Math.max(0.1, mass);
        double k = Math.max(1.0, stiffness);
        double c = Math.max(0.5, damping);
        while (remaining > 1e-6) {
            double h = Math.min(remaining, MAX_SUBSTEP_SEC);
            double accel = (-k * (state.value - target) - c * state.velocity) / m;
            state.velocity += accel * h;
            state.value += state.velocity * h;
            remaining -= h;
        }
        if (!Double.isFinite(state.value)) {
            state.value = target;
            state.velocity = 0.0;
        }
        return state.value;
    }
}
