package dev.relaylyrics.client.studio.script;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Lightweight per-script and per-property profiler for Lyrica Studio.
 */
public final class StudioProfiler {
    private static final int MAX_PROP_COUNTERS = 64;

    private volatile long lastCompileNanos;
    private volatile long lastPhraseEvalNanos;
    private volatile long lastAnimEvalNanos;
    private volatile long lastExprEvalNanos;
    private volatile long lastLayoutEvalNanos;
    private final AtomicLong totalEvaluations = new AtomicLong();
    private final Map<String, AtomicLong> propertyEvalNanos = Collections.synchronizedMap(
            new LinkedHashMap<>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, AtomicLong> eldest) {
                    return size() > MAX_PROP_COUNTERS;
                }
            });

    public void recordCompile(long nanos) {
        lastCompileNanos = Math.max(0L, nanos);
    }

    public void recordPhraseEval(long totalNanos, long animNanos, long exprNanos, long layoutNanos) {
        lastPhraseEvalNanos = Math.max(0L, totalNanos);
        lastAnimEvalNanos = Math.max(0L, animNanos);
        lastExprEvalNanos = Math.max(0L, exprNanos);
        lastLayoutEvalNanos = Math.max(0L, layoutNanos);
        totalEvaluations.incrementAndGet();
    }

    public void recordProperty(String property, long nanos) {
        if (property == null || property.isBlank() || nanos <= 0L) return;
        propertyEvalNanos.computeIfAbsent(property, k -> new AtomicLong()).addAndGet(nanos);
    }

    public long lastCompileNanos() { return lastCompileNanos; }
    public long lastPhraseEvalNanos() { return lastPhraseEvalNanos; }
    public long lastAnimEvalNanos() { return lastAnimEvalNanos; }
    public long lastExprEvalNanos() { return lastExprEvalNanos; }
    public long lastLayoutEvalNanos() { return lastLayoutEvalNanos; }
    public long totalEvaluations() { return totalEvaluations.get(); }

    public Map<String, Long> propertyTimingsNanos() {
        Map<String, Long> snap = new LinkedHashMap<>();
        synchronized (propertyEvalNanos) {
            for (var e : propertyEvalNanos.entrySet()) {
                snap.put(e.getKey(), e.getValue().get());
            }
        }
        return Collections.unmodifiableMap(snap);
    }

    public void reset() {
        lastCompileNanos = 0L;
        lastPhraseEvalNanos = 0L;
        lastAnimEvalNanos = 0L;
        lastExprEvalNanos = 0L;
        lastLayoutEvalNanos = 0L;
        totalEvaluations.set(0L);
        propertyEvalNanos.clear();
    }
}
