package dev.relaylyrics.client.studio;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Isolated rule-processing engine for Lyrica Studio.
 * Evaluates modular rule stages and automatically falls back to the original 3D lyrics
 * behavior if any rule throws an error, without ever breaking rendering.
 */
public final class LyricaStudioEngine {
    public record Status(
            boolean enabled,
            boolean fallbackActive,
            String ruleSetId,
            String ruleSetName,
            int positioningRules,
            int compositionRules,
            int animationRules,
            int stylingRules,
            long evaluationErrors,
            String lastError) {
        public int totalRules() {
            return positioningRules + compositionRules + animationRules + stylingRules;
        }
    }

    private volatile StudioRule.StudioRuleSet ruleSet = StudioRule.StudioRuleSet.EMPTY;
    private volatile dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram animationProgram =
            dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram.EMPTY;
    private volatile List<dev.relaylyrics.client.studio.particles.ParticleSpec> particleSpecs = List.of();
    private volatile dev.relaylyrics.client.studio.reactive.WorldReactiveConfig worldReactive =
            dev.relaylyrics.client.studio.reactive.WorldReactiveConfig.EMPTY;
    private volatile boolean fallbackActive;
    private volatile String lastError = "";
    private final AtomicLong evaluationErrors = new AtomicLong();

    public StudioRule.StudioRuleSet ruleSet() {
        return ruleSet;
    }

    public dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram animationProgram() {
        return animationProgram;
    }

    public void setAnimationProgram(dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram program) {
        this.animationProgram = program == null
                ? dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram.EMPTY
                : program;
    }

    public List<dev.relaylyrics.client.studio.particles.ParticleSpec> particleSpecs() {
        return particleSpecs;
    }

    public void setParticleSpecs(List<dev.relaylyrics.client.studio.particles.ParticleSpec> specs) {
        this.particleSpecs = specs == null ? List.of() : List.copyOf(specs);
    }

    public dev.relaylyrics.client.studio.reactive.WorldReactiveConfig worldReactive() {
        return worldReactive;
    }

    public void setWorldReactive(dev.relaylyrics.client.studio.reactive.WorldReactiveConfig config) {
        this.worldReactive = config == null
                ? dev.relaylyrics.client.studio.reactive.WorldReactiveConfig.EMPTY
                : config;
    }

    public boolean hasPhraseTransforms(boolean enabled) {
        return enabled && !fallbackActive && animationProgram.tracks().stream().anyMatch(track ->
                track.scope() == dev.relaylyrics.client.studio.animation.AnimationModels.Scope.PHRASE
                        && dev.relaylyrics.client.studio.animation.AnimationEvaluator.isPhraseTransform(track.property()));
    }

    public boolean hasCharAnimations(boolean enabled) {
        return enabled && !fallbackActive && animationProgram.hasCharScope();
    }

    public boolean hasEnterAnimations(boolean enabled) {
        return enabled && !fallbackActive && (animationProgram.tracks().stream().anyMatch(
                track -> track.stage() == dev.relaylyrics.client.studio.animation.AnimationModels.Stage.ENTER)
                || animationProgram.springTracks().stream().anyMatch(
                track -> track.stage() == dev.relaylyrics.client.studio.animation.AnimationModels.Stage.ENTER));
    }

    public long scriptExitTailMillis(boolean enabled, int words, int chars, long lineDurationMillis) {
        return enabled && !fallbackActive ? animationProgram.exitTailMillis(words, chars, lineDurationMillis) : 0L;
    }

    public boolean hasExitAnimations(boolean enabled) {
        return enabled && !fallbackActive && animationProgram.hasExitStage();
    }

    public long transitionOverlapMillis(boolean enabled) {
        if (!enabled || fallbackActive) return 0L;
        return Math.round(animationProgram.transitionOverlapSec() * 1000.0);
    }

    public dev.relaylyrics.client.studio.animation.AnimationModels.TransitionSpec transitionSpec(boolean enabled) {
        if (!enabled || fallbackActive) {
            return dev.relaylyrics.client.studio.animation.AnimationModels.TransitionSpec.DEFAULT;
        }
        return animationProgram.transitionSpec();
    }

    public StudioOverrides.PieceOverride evaluateCharAnimation(
            boolean enabled,
            StudioOverrides.PieceOverride base,
            dev.relaylyrics.client.studio.animation.AnimationEvaluator.ElementTiming timing) {
        if (!enabled || fallbackActive || !animationProgram.hasCharScope()) {
            return base == null ? StudioOverrides.PieceOverride.EMPTY : base;
        }
        try {
            return dev.relaylyrics.client.studio.animation.AnimationEvaluator.applyToOverride(
                    base, animationProgram, dev.relaylyrics.client.studio.animation.AnimationModels.Scope.CHAR, timing);
        } catch (Throwable failure) {
            tripFallback("char-anim", failure);
            return base == null ? StudioOverrides.PieceOverride.EMPTY : base;
        }
    }

    public StudioOverrides.PieceOverride evaluateCharSync(
            boolean enabled,
            StudioOverrides.PieceOverride base,
            dev.relaylyrics.client.studio.sync.SyncHierarchy.WordNode wordNode,
            int charIndex,
            long songTimeMillis) {
        if (!enabled || fallbackActive || wordNode == null) {
            return base == null ? StudioOverrides.PieceOverride.EMPTY : base;
        }
        for (var rule : ruleSet.positioning()) {
            if (rule instanceof dev.relaylyrics.client.studio.script.LyricaScriptRule scriptRule) {
                var directives = scriptRule.lastSyncDirectives();
                if (directives != null && directives.hasCharacterDirectives()) {
                    return directives.applyCharacter(base, wordNode, charIndex, songTimeMillis);
                }
            }
        }
        return base == null ? StudioOverrides.PieceOverride.EMPTY : base;
    }

    public void setRuleSet(StudioRule.StudioRuleSet next) {
        this.ruleSet = next == null ? StudioRule.StudioRuleSet.EMPTY : next;
        resetFallback();
    }

    public void resetFallback() {
        this.fallbackActive = false;
        this.lastError = "";
    }

    public boolean isFallbackActive() {
        return fallbackActive;
    }

    public StudioOverrides.SceneSettings activeSceneSettings(boolean enabled) {
        if (!enabled || fallbackActive) return StudioOverrides.SceneSettings.EMPTY;
        StudioOverrides.SceneSettings out = StudioOverrides.SceneSettings.EMPTY;
        for (var rule : ruleSet.positioning()) {
            if (rule instanceof dev.relaylyrics.client.studio.script.LyricaScriptRule sr) {
                out = out.merge(sr.lastCueOverride().scene());
            }
        }
        return out;
    }

    public boolean hasCueRules(boolean enabled) {
        return enabled && !fallbackActive && ruleSet.hasCueRules();
    }

    public boolean hasPieceRules(boolean enabled) {
        return enabled && !fallbackActive && ruleSet.hasPieceRules();
    }

    public boolean hasPhraseRules(boolean enabled) {
        return enabled && !fallbackActive && !ruleSet.positioning().isEmpty();
    }

    public List<StudioOverrides.PieceOverride> evaluatePhrase(boolean enabled, StudioContext.PhraseContext ctx) {
        return evaluatePhrase(enabled, ctx, false);
    }

    public StudioOverrides.PieceOverride evaluatePhraseTransform(
            dev.relaylyrics.client.studio.animation.AnimationEvaluator.ElementTiming timing) {
        if (fallbackActive) return StudioOverrides.PieceOverride.EMPTY;
        try {
            var result = StudioOverrides.PieceOverride.EMPTY;
            for (var rule : ruleSet.positioning()) {
                if (rule instanceof dev.relaylyrics.client.studio.script.LyricaScriptRule script) {
                    result = result.merge(script.evaluatePhraseTransform(timing));
                }
            }
            return result;
        } catch (Throwable failure) {
            tripFallback("phrase-transform", failure);
            return StudioOverrides.PieceOverride.EMPTY;
        }
    }

    public double evaluatePhraseEffect(
            dev.relaylyrics.client.studio.animation.AnimationModels.AnimProperty property,
            dev.relaylyrics.client.studio.animation.AnimationEvaluator.ElementTiming timing, double base) {
        if (fallbackActive) return base;
        try {
            double result = base;
            for (var rule : ruleSet.positioning()) {
                if (rule instanceof dev.relaylyrics.client.studio.script.LyricaScriptRule script) {
                    result = script.evaluatePhraseEffect(property, timing, result);
                }
            }
            return result;
        } catch (RuntimeException failure) {
            tripFallback("phrase-effect", failure);
            return base;
        }
    }

    public List<StudioOverrides.PieceOverride> evaluatePhrase(boolean enabled, StudioContext.PhraseContext ctx,
                                                              boolean separateTransform) {
        StudioRule.StudioRuleSet active = ruleSet;
        if (!enabled || fallbackActive || ctx == null || active.positioning().isEmpty()) {
            return List.of();
        }
        try {
            List<StudioOverrides.PieceOverride> merged = new ArrayList<>();
            for (var rule : active.positioning()) {
                List<StudioOverrides.PieceOverride> part = separateTransform && rule instanceof dev.relaylyrics.client.studio.script.LyricaScriptRule script
                        ? script.evaluatePhrase(ctx, true) : rule.evaluatePhrase(ctx);
                if (part == null || part.isEmpty()) continue;
                for (int i = 0; i < part.size(); i++) {
                    StudioOverrides.PieceOverride next = part.get(i);
                    if (next == null) next = StudioOverrides.PieceOverride.EMPTY;
                    if (i >= merged.size()) {
                        merged.add(next.sanitize());
                    } else {
                        merged.set(i, merged.get(i).merge(next).sanitize());
                    }
                }
            }
            return merged;
        } catch (Throwable failure) {
            tripFallback("phrase", failure);
            return List.of();
        }
    }

    public StudioOverrides.CueOverride evaluateCue(boolean enabled, StudioContext.LineContext ctx) {
        StudioRule.StudioRuleSet active = ruleSet;
        if (!enabled || fallbackActive || ctx == null || !active.hasCueRules()) {
            return StudioOverrides.CueOverride.EMPTY;
        }
        try {
            StudioOverrides.CueOverride result = StudioOverrides.CueOverride.EMPTY;
            for (var rule : active.composition()) {
                result = result.merge(rule.evaluateComposition(ctx));
            }
            for (var rule : active.positioning()) {
                result = result.merge(rule.evaluatePositioning(ctx));
            }
            for (var rule : active.styling()) {
                result = result.merge(rule.evaluateCueStyle(ctx));
            }
            return result.sanitize();
        } catch (Throwable failure) {
            tripFallback("cue", failure);
            return StudioOverrides.CueOverride.EMPTY;
        }
    }

    public StudioOverrides.PieceOverride evaluatePiece(boolean enabled, StudioContext.TokenContext ctx) {
        StudioRule.StudioRuleSet active = ruleSet;
        if (!enabled || fallbackActive || ctx == null || !active.hasPieceRules()) {
            return StudioOverrides.PieceOverride.EMPTY;
        }
        try {
            StudioOverrides.PieceOverride result = StudioOverrides.PieceOverride.EMPTY;
            for (var rule : active.positioning()) {
                result = result.merge(rule.evaluateOffset(ctx));
            }
            for (var rule : active.animation()) {
                result = result.merge(rule.evaluateAnimation(ctx));
            }
            for (var rule : active.styling()) {
                result = result.merge(rule.evaluatePieceStyle(ctx));
            }
            return result.sanitize();
        } catch (Throwable failure) {
            tripFallback("piece", failure);
            return StudioOverrides.PieceOverride.EMPTY;
        }
    }

    public Status status(boolean enabled) {
        StudioRule.StudioRuleSet active = ruleSet;
        return new Status(
                enabled,
                fallbackActive,
                active.id(),
                active.name(),
                active.positioning().size(),
                active.composition().size(),
                active.animation().size(),
                active.styling().size(),
                evaluationErrors.get(),
                lastError);
    }

    private void tripFallback(String stage, Throwable failure) {
        fallbackActive = true;
        evaluationErrors.incrementAndGet();
        String message = failure.getMessage();
        String name = failure.getClass().getSimpleName();
        lastError = stage + ": " + (message == null || message.isBlank() ? name : name + " (" + message + ")");
        dev.relaylyrics.FanDroidMod.LOGGER.warn("Lyrica Studio fallback tripped at {}", lastError);
    }
}
