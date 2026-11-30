package dev.relaylyrics.client.studio.script;

import dev.relaylyrics.client.studio.StudioContext;

/**
 * Execution budget, memory caps, and deterministic per-element PRNG for LyricaScript.
 */
public final class LyricaScriptSandbox {
    public static final int MAX_STEPS = 8_192;
    public static final int MAX_CALL_DEPTH = 24;
    public static final long MAX_EXECUTION_NANOS = 12_000_000L;
    public static final int MAX_VARIABLES = 192;
    public static final int MAX_STRING_LENGTH = 512;
    public static final int MAX_LIST_SIZE = 128;
    public static final int MAX_ALLOCATED_ITEMS = 4_096;

    private final long startNanos;
    private final long deadlineNanos;
    private final DeterministicRng rng;
    private int steps;
    private int callDepth;
    private int allocatedItems;

    public LyricaScriptSandbox(StudioContext.TokenContext ctx) {
        this.startNanos = System.nanoTime();
        this.deadlineNanos = this.startNanos + MAX_EXECUTION_NANOS;
        this.rng = new DeterministicRng(seedFor(ctx));
    }

    public int stepsExecuted() {
        return steps;
    }

    public long elapsedNanos() {
        return Math.max(0L, System.nanoTime() - startNanos);
    }

    public DeterministicRng rng() {
        return rng;
    }

    public void step(int line, int col) {
        steps++;
        if (steps > MAX_STEPS) {
            double ms = elapsedNanos() / 1_000_000.0;
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SANDBOX, line, col,
                    String.format(java.util.Locale.ROOT,
                            "Limite de instruções excedido (%d/%d passos em %.2fms)", steps, MAX_STEPS, ms));
        }
        if ((steps & 63) == 0) {
            long now = System.nanoTime();
            if (now > deadlineNanos) {
                double ms = (now - startNanos) / 1_000_000.0;
                throw new LyricaScriptException(
                        LyricaScriptException.Kind.SANDBOX, line, col,
                        String.format(java.util.Locale.ROOT,
                                "Timeout de execução na linha %d, coluna %d: %.2fms > %.2fms (%d passos executados)",
                                line, col, ms, MAX_EXECUTION_NANOS / 1_000_000.0, steps));
            }
        }
    }

    public void enterCall(int line, int col) {
        callDepth++;
        if (callDepth > MAX_CALL_DEPTH) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SANDBOX, line, col,
                    "Profundidade máxima de chamadas excedida (" + MAX_CALL_DEPTH + ")");
        }
    }

    public void exitCall() {
        if (callDepth > 0) callDepth--;
    }

    public void checkVariableCount(int count, int line, int col) {
        if (count > MAX_VARIABLES) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SANDBOX, line, col,
                    "Limite de variáveis excedido (" + MAX_VARIABLES + ")");
        }
    }

    public void checkStringLength(int length, int line, int col) {
        if (length > MAX_STRING_LENGTH) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SANDBOX, line, col,
                    "String excede o limite de " + MAX_STRING_LENGTH + " caracteres");
        }
        allocate(length, line, col);
    }

    public void checkListSize(int size, int line, int col) {
        if (size > MAX_LIST_SIZE) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SANDBOX, line, col,
                    "Lista excede o limite de " + MAX_LIST_SIZE + " elementos");
        }
        allocate(size, line, col);
    }

    private void allocate(int units, int line, int col) {
        allocatedItems += Math.max(1, units);
        if (allocatedItems > MAX_ALLOCATED_ITEMS) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SANDBOX, line, col,
                    "Limite de memória do script excedido");
        }
    }

    private static long seedFor(StudioContext.TokenContext ctx) {
        long h = 0x9E3779B97F4A7C15L;
        if (ctx != null) {
            h = mixHash(h, ctx.song() != null ? ctx.song().trackKey() : "");
            h = mixHash(h, ctx.line() != null ? ctx.line().cueId() : "");
            h = mix64(h ^ (ctx.tokenIndex() * 0xBF58476D1CE4E5B9L));
            h = mix64(h ^ (ctx.wordIndex() * 0x94D049BB133111EBL));
            h = mixHash(h, ctx.text());
        }
        return h == 0L ? 0x2545F4914F6CDD1DL : h;
    }

    private static long mixHash(long h, String value) {
        if (value == null) return mix64(h);
        for (int i = 0; i < value.length(); i++) {
            h = mix64(h ^ value.charAt(i));
        }
        return h;
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Deterministic SplitMix64 generator stable across frames for each lyric element. */
    public static final class DeterministicRng {
        private long state;

        DeterministicRng(long seed) {
            this.state = seed;
        }

        public double nextDouble() {
            state += 0x9E3779B97F4A7C15L;
            long z = state;
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            z = z ^ (z >>> 31);
            return ((z >>> 11) * 0x1.0p-53);
        }

        public int nextInt(int bound) {
            return (int) Math.floor(nextDouble() * bound);
        }
    }
}
