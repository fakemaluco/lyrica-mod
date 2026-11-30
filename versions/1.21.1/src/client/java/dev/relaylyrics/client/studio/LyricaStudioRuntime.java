package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.ClientPreferences;
import dev.relaylyrics.client.studio.script.LyricaScriptException;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.script.LyricaScriptRule;
import dev.relaylyrics.client.studio.script.ScriptAst;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Shared client runtime holder for the experimental Lyrica Studio engine and LyricaScript. */
public final class LyricaStudioRuntime {
    public record ApplyResult(boolean ok, String errorMessage, int errorLine, int errorColumn) {
        public static final ApplyResult SUCCESS = new ApplyResult(true, "", 0, 0);
    }

    private static final LyricaStudioEngine ENGINE = new LyricaStudioEngine();
    private static LyricaStudioEngine webPresetEngine;
    private static String webPresetOwner;

    public static LyricaStudioEngine renderEngine() {
        return hasWebPreset() ? webPresetEngine : ENGINE;
    }

    public static boolean renderEnabled(ClientPreferences preferences) {
        return hasWebPreset() || preferences.isLyricaStudioEnabled();
    }

    public static boolean hasWebPreset() {
        return webPresetEngine != null && webPresetOwner != null;
    }

    public static void selectWebPresetAccount(ClientPreferences preferences, java.util.UUID owner) {
        if (owner == null) return;
        String current = owner.toString();
        if (webPresetEngine != null && !current.equals(webPresetOwner)) {
            webPresetEngine = null;
            webPresetOwner = null;
            SCRIPT_REVISION.incrementAndGet();
        }
        if (webPresetEngine == null && current.equals(preferences.webPresetOwner())) {
            installWebPreset(owner, preferences.webPresetScript());
        }
    }

    public static boolean installWebPreset(java.util.UUID owner, String source) {
        if (source == null || source.isBlank()) return false;
        try {
            var compiled = LyricaScriptParser.compile(source);
            var next = new LyricaStudioEngine();
            configure(next, compiled, SCRIPT_REVISION.incrementAndGet());
            webPresetEngine = next;
            webPresetOwner = owner.toString();
            return true;
        } catch (LyricaScriptException invalid) {
            return false;
        }
    }

    public static void removeWebPreset(ClientPreferences preferences) {
        webPresetEngine = null;
        webPresetOwner = null;
        preferences.clearWebPreset();
        preferences.save();
        dev.relaylyrics.client.ProfileReporter.discardPendingWebPreset();
        SCRIPT_REVISION.incrementAndGet();
    }
    private static final AtomicLong SCRIPT_REVISION = new AtomicLong();
    private static final java.util.concurrent.ConcurrentHashMap<String, Double> PARAM_OVERRIDES =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile List<ScriptAst.ParamDecl> declaredParams = List.of();
    private static volatile String activeScript = "";
    private static volatile String lastCompileError = "";
    private static volatile int lastErrorLine;
    private static volatile int lastErrorColumn;

    private LyricaStudioRuntime() { }

    public static LyricaStudioEngine engine() {
        return ENGINE;
    }

    public static void resetFallback() {
        ENGINE.resetFallback();
        if (webPresetEngine != null) webPresetEngine.resetFallback();
    }

    public static long scriptRevision() {
        return SCRIPT_REVISION.get();
    }

    public static String activeScript() {
        return activeScript;
    }

    public static String lastCompileError() {
        return lastCompileError;
    }

    public static int lastErrorLine() {
        return lastErrorLine;
    }

    public static int lastErrorColumn() {
        return lastErrorColumn;
    }

    public static List<ScriptAst.ParamDecl> declaredParams() {
        return declaredParams;
    }

    public static void setParamOverride(String name, double value) {
        if (name == null || name.isBlank() || !Double.isFinite(value)) return;
        PARAM_OVERRIDES.put(name, value);
    }

    public static double paramOverride(String name, double defaultValue) {
        Double v = name == null ? null : PARAM_OVERRIDES.get(name);
        return v != null && Double.isFinite(v) ? v : defaultValue;
    }

    public static void clearParamOverrides() {
        PARAM_OVERRIDES.clear();
    }

    public static void initialize(ClientPreferences preferences) {
        if (preferences == null) return;
        String saved = preferences.getLyricaStudioScript();
        if (saved.isBlank()) {
            resetScript();
        } else {
            applyScript(saved);
        }
        String presetScript = preferences.webPresetScript();
        String presetOwner = preferences.webPresetOwner();
        if (presetScript != null && !presetScript.isBlank() && presetOwner != null && !presetOwner.isBlank()) {
            try {
                installWebPreset(java.util.UUID.fromString(presetOwner), presetScript);
            } catch (IllegalArgumentException ignored) { }
        }
    }

    public static synchronized ApplyResult applyScript(String source) {
        String normalized = source == null ? "" : source;
        if (normalized.isBlank()) {
            resetScript();
            return ApplyResult.SUCCESS;
        }
        try {
            ScriptAst.CompiledLyricaScript compiled = LyricaScriptParser.compile(normalized);
            long rev = SCRIPT_REVISION.incrementAndGet();
            declaredParams = compiled.params();
            configure(ENGINE, compiled, rev);
            activeScript = normalized;
            lastCompileError = "";
            lastErrorLine = 0;
            lastErrorColumn = 0;
            return ApplyResult.SUCCESS;
        } catch (LyricaScriptException ex) {
            lastCompileError = ex.formattedMessage();
            lastErrorLine = ex.line();
            lastErrorColumn = ex.column();
            return new ApplyResult(false, lastCompileError, lastErrorLine, lastErrorColumn);
        } catch (Throwable failure) {
            String msg = failure.getMessage();
            lastCompileError = msg == null || msg.isBlank() ? failure.getClass().getSimpleName() : msg;
            lastErrorLine = 0;
            lastErrorColumn = 0;
            return new ApplyResult(false, lastCompileError, 0, 0);
        }
    }

    private static void configure(LyricaStudioEngine engine, ScriptAst.CompiledLyricaScript compiled, long revision) {
        var rule = new LyricaScriptRule(compiled, revision);
        engine.setAnimationProgram(compiled.animationProgram());
        engine.setParticleSpecs(compiled.particleSpecs());
        engine.setWorldReactive(compiled.worldReactive());
        engine.setRuleSet(new StudioRule.StudioRuleSet(
                "lyricascript-v1", "LyricaScript v1", List.of(rule),
                List.of(), List.of(), List.of(rule)));
        dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.setEmitters(compiled.particleSpecs());
        dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime.setConfig(compiled.worldReactive());
    }

    public static synchronized void resetScript() {
        activeScript = "";
        lastCompileError = "";
        lastErrorLine = 0;
        lastErrorColumn = 0;
        declaredParams = List.of();
        PARAM_OVERRIDES.clear();
        SCRIPT_REVISION.incrementAndGet();
        ENGINE.setAnimationProgram(dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram.EMPTY);
        ENGINE.setParticleSpecs(List.of());
        ENGINE.setWorldReactive(dev.relaylyrics.client.studio.reactive.WorldReactiveConfig.EMPTY);
        ENGINE.setRuleSet(StudioRule.StudioRuleSet.EMPTY);
        dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.clear();
        dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime.reset();
        dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime.setConfig(
                dev.relaylyrics.client.studio.reactive.WorldReactiveConfig.EMPTY);
    }
}
