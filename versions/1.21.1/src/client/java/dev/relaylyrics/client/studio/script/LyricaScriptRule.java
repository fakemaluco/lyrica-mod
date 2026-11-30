package dev.relaylyrics.client.studio.script;

import dev.relaylyrics.client.studio.StudioContext;
import dev.relaylyrics.client.studio.StudioOverrides;
import dev.relaylyrics.client.studio.StudioRule;
import dev.relaylyrics.client.studio.composition.PhraseCompositionSolver;
import dev.relaylyrics.client.studio.world.StudioWorldSession;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Modular rule backed by a pre-compiled {@link ScriptAst.CompiledLyricaScript}.
 * Implements both full-phrase procedural composition and per-token styling,
 * caching static results across frames for stability and zero re-parsing overhead.
 */
public final class LyricaScriptRule implements StudioRule.PositioningRule, StudioRule.StylingRule {
    private static final int MAX_CACHE_ENTRIES = 512;
    private static final int MAX_PHRASE_CACHE_ENTRIES = 256;

    private final ScriptAst.CompiledLyricaScript compiled;
    private final long revision;
    private final StudioProfiler profiler = new StudioProfiler();
    private final dev.relaylyrics.client.studio.animation.SpringPhysicsEngine springEngine =
            new dev.relaylyrics.client.studio.animation.SpringPhysicsEngine();
    private volatile long lastSongTimeMillis = Long.MIN_VALUE;
    private volatile dev.relaylyrics.client.studio.sync.SyncDirectives lastSyncDirectives =
            dev.relaylyrics.client.studio.sync.SyncDirectives.EMPTY;
    private volatile dev.relaylyrics.client.studio.sync.SyncHierarchy.LineNode lastSyncLine;
    private volatile StudioOverrides.CueOverride lastCueOverride = StudioOverrides.CueOverride.EMPTY;
    private final Map<String, StudioOverrides.CueOverride> cueOverrides = Collections.synchronizedMap(
            new LinkedHashMap<>(32, .75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, StudioOverrides.CueOverride> entry) {
                    return size() > 256;
                }
            });

    private final Map<String, StudioOverrides.PieceOverride> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, StudioOverrides.PieceOverride> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            });

    private final Map<String, PhraseCompositionSolver.CompositionResult> phraseCache = Collections.synchronizedMap(
            new LinkedHashMap<>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, PhraseCompositionSolver.CompositionResult> eldest) {
                    return size() > MAX_PHRASE_CACHE_ENTRIES;
                }
            });

    public LyricaScriptRule(ScriptAst.CompiledLyricaScript compiled, long revision) {
        this.compiled = compiled;
        this.revision = revision;
    }

    public ScriptAst.CompiledLyricaScript compiled() {
        return compiled;
    }

    public long revision() {
        return revision;
    }

    public StudioProfiler profiler() {
        return profiler;
    }

    public int cacheSize() {
        return cache.size();
    }

    public int phraseCacheSize() {
        return phraseCache.size();
    }

    public dev.relaylyrics.client.studio.sync.SyncDirectives lastSyncDirectives() {
        return lastSyncDirectives;
    }

    public dev.relaylyrics.client.studio.sync.SyncHierarchy.LineNode lastSyncLine() {
        return lastSyncLine;
    }

    @Override
    public List<StudioOverrides.PieceOverride> evaluatePhrase(StudioContext.PhraseContext ctx) {
        return evaluatePhrase(ctx, false);
    }

    public List<StudioOverrides.PieceOverride> evaluatePhrase(StudioContext.PhraseContext ctx, boolean separateTransform) {
        if (compiled == null || ctx == null || ctx.words().isEmpty()) {
            return List.of();
        }
        long profStart = System.nanoTime();
        PhraseCompositionSolver.CompositionResult solved;
        if (compiled.readsDynamicTime()) {
            solved = PhraseCompositionSolver.solve(compiled, ctx);
        } else {
            String key = phraseCacheKey(ctx);
            solved = phraseCache.get(key);
            if (solved == null) {
                solved = PhraseCompositionSolver.solve(compiled, ctx);
                phraseCache.put(key, solved);
            }
        }
        var base = solved.overrides();
        var syncDir = solved.syncDirectives();
        var syncLine = solved.syncLine();
        lastSyncDirectives = syncDir;
        lastSyncLine = syncLine;
        var anim = compiled.animationProgram();
        var exprProg = compiled.expressionProgram();
        boolean hasSyncDir = syncLine != null && syncDir != null && (!syncDir.line.animation.isEmpty() || !syncDir.words.isEmpty());
        if ((anim == null || anim.isEmpty()) && (exprProg == null || exprProg.isEmpty()) && !hasSyncDir) {
            List<StudioOverrides.PieceOverride> reflowed = dev.relaylyrics.client.studio.composition.DynamicLayoutSolver.apply(base, ctx, 0.08);
            profiler.recordPhraseEval(System.nanoTime() - profStart, 0L, 0L, 0L);
            return reflowed;
        }
        long prevTime = this.lastSongTimeMillis;
        this.lastSongTimeMillis = ctx.songTimeMillis();
        if (prevTime != Long.MIN_VALUE && (ctx.songTimeMillis() < prevTime || ctx.songTimeMillis() - prevTime > 500L)) {
            springEngine.reset();
        }
        double deltaTimeSec = prevTime == Long.MIN_VALUE ? 0.0
                : Math.clamp((ctx.songTimeMillis() - prevTime) / 1000.0, 0.0, 0.1);
        long lineStart = ctx.line() != null ? ctx.line().startMillis() : ctx.songTimeMillis();
        long lineEnd = ctx.line() != null ? ctx.line().endMillis() : (lineStart + 2000L);
        int wordCount = ctx.words().size();
        var cueForPhrase = ctx.line() == null ? StudioOverrides.CueOverride.EMPTY
                : cueOverrides.getOrDefault(ctx.line().cueId(), StudioOverrides.CueOverride.EMPTY);
        List<StudioOverrides.PieceOverride> animated = new java.util.ArrayList<>(wordCount);
        for (int i = 0; i < wordCount; i++) {
            var mw = ctx.words().get(i);
            StudioOverrides.PieceOverride ov = i < base.size() ? base.get(i) : StudioOverrides.PieceOverride.EMPTY;
            if (hasSyncDir && i < syncLine.words().size()) {
                ov = syncDir.applyWord(ov, syncLine, syncLine.words().get(i), ctx.songTimeMillis());
            }
            if (anim != null && !anim.isEmpty()) {
                Map<String, Double> dynamicVars = collectStaticNumericVars(compiled.statements(), i, wordCount);
                var timing = new dev.relaylyrics.client.studio.animation.AnimationEvaluator.ElementTiming(
                        ctx.songTimeMillis(), lineStart, lineEnd,
                        cueForPhrase.scene().studioReveal() == dev.relaylyrics.client.studio.StudioReveal.FULL
                                ? lineStart : mw.startMillis(), mw.endMillis(), i, wordCount, anim.transitionOverlapSec(), ctx.music());
                ov = dev.relaylyrics.client.studio.animation.AnimationEvaluator.applyToOverride(
                        ov, anim, dev.relaylyrics.client.studio.animation.AnimationModels.Scope.PHRASE, timing, dynamicVars,
                        property -> !separateTransform || !dev.relaylyrics.client.studio.animation.AnimationEvaluator.isPhraseTransform(property));
                ov = dev.relaylyrics.client.studio.animation.AnimationEvaluator.applyToOverride(
                        ov, anim, dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, timing, dynamicVars);
                if (!anim.springTracks().isEmpty()) {
                    String springPrefix = (ctx.line() != null ? ctx.line().cueId() : "line") + ":" + i;
                    ov = dev.relaylyrics.client.studio.animation.AnimationEvaluator.applySpringsToOverride(
                            ov, anim, dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD,
                            timing, springEngine, deltaTimeSec, springPrefix);
                }
            }
            if (exprProg != null && !exprProg.isEmpty()) {
                ov = exprProg.evaluate(ov, ctx, mw, deltaTimeSec);
            }
            animated.add(ov);
        }
        List<StudioOverrides.PieceOverride> reflowed = dev.relaylyrics.client.studio.composition.DynamicLayoutSolver.apply(animated, ctx, 0.08);
        profiler.recordPhraseEval(System.nanoTime() - profStart, 0L, 0L, 0L);
        return reflowed;
    }

    public StudioOverrides.PieceOverride evaluatePhraseTransform(
            dev.relaylyrics.client.studio.animation.AnimationEvaluator.ElementTiming timing) {
        return dev.relaylyrics.client.studio.animation.AnimationEvaluator.applyToOverride(
                StudioOverrides.PieceOverride.EMPTY, compiled.animationProgram(),
                dev.relaylyrics.client.studio.animation.AnimationModels.Scope.PHRASE, timing,
                collectStaticNumericVars(compiled.statements(), 0, 1),
                dev.relaylyrics.client.studio.animation.AnimationEvaluator::isPhraseTransform);
    }

    public double evaluatePhraseEffect(
            dev.relaylyrics.client.studio.animation.AnimationModels.AnimProperty property,
            dev.relaylyrics.client.studio.animation.AnimationEvaluator.ElementTiming timing, double base) {
        return dev.relaylyrics.client.studio.animation.AnimationEvaluator.phraseEffect(
                compiled.animationProgram(), property, timing,
                collectStaticNumericVars(compiled.statements(), 0, 1), base);
    }

    @Override
    public StudioOverrides.CueOverride evaluatePositioning(StudioContext.LineContext ctx) {
        if (compiled == null || compiled.statements().isEmpty() || ctx == null) {
            return StudioOverrides.CueOverride.EMPTY;
        }
        StudioOverrides.CueOverride cue = LyricaScriptInterpreter.executeCue(compiled, ctx);
        lastCueOverride = cue;
        cueOverrides.put(ctx.cueId(), cue);
        return cue;
    }

    public StudioOverrides.CueOverride lastCueOverride() {
        return lastCueOverride;
    }

    @Override
    public StudioOverrides.PieceOverride evaluatePieceStyle(StudioContext.TokenContext ctx) {
        if (compiled == null || compiled.statements().isEmpty() || ctx == null) {
            return StudioOverrides.PieceOverride.EMPTY;
        }
        if (compiled.readsDynamicTime()) {
            return LyricaScriptInterpreter.execute(compiled, ctx);
        }
        String key = cacheKey(ctx);
        StudioOverrides.PieceOverride cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        StudioOverrides.PieceOverride computed = LyricaScriptInterpreter.execute(compiled, ctx);
        cache.put(key, computed);
        return computed;
    }

    private String cacheKey(StudioContext.TokenContext ctx) {
        String track = ctx.song() != null ? ctx.song().trackKey() : "";
        String cueId = ctx.line() != null ? ctx.line().cueId() : "";
        return revision + "|" + track + "|" + cueId + "|" + ctx.tokenIndex() + "|" + ctx.text();
    }

    private String phraseCacheKey(StudioContext.PhraseContext ctx) {
        String track = ctx.song() != null ? ctx.song().trackKey() : "";
        String cueId = ctx.line() != null ? ctx.line().cueId() : "";
        String base = revision + "|" + track + "|" + cueId + "|" + ctx.pageIndex() + "|" + ctx.words().hashCode();
        if (compiled.readsWorldEnvironment()) {
            return base + "|" + StudioWorldSession.environmentCacheKey(ctx.world());
        }
        return base;
    }

    private static Map<String, Double> collectStaticNumericVars(List<ScriptAst.Stmt> statements, int index, int total) {
        Map<String, Double> vars = new java.util.HashMap<>();
        vars.put("index", (double) index);
        vars.put("total", (double) total);
        collectVarsInto(statements, vars);
        return vars;
    }

    private static void collectVarsInto(List<ScriptAst.Stmt> statements, Map<String, Double> vars) {
        if (statements == null) return;
        for (var st : statements) {
            if (st instanceof ScriptAst.AssignStmt a) {
                Double val = evalSimpleNum(a.value(), vars);
                if (val != null) vars.put(a.name(), val);
            } else if (st instanceof ScriptAst.IfStmt ifs) {
                boolean matched = false;
                for (var br : ifs.branches()) {
                    Double cond = evalSimpleNum(br.condition(), vars);
                    if (cond != null && Math.abs(cond) > 1e-9) {
                        collectVarsInto(br.body(), vars);
                        matched = true;
                        break;
                    }
                }
                if (!matched && ifs.elseBody() != null) {
                    collectVarsInto(ifs.elseBody(), vars);
                }
            }
        }
    }

    private static Double evalSimpleNum(ScriptAst.Expr expr, Map<String, Double> vars) {
        if (expr instanceof ScriptAst.LiteralExpr l && l.value() instanceof ScriptValue.Num n) return n.value();
        if (expr instanceof ScriptAst.LiteralExpr l && l.value() instanceof ScriptValue.Bool b) return b.isTruthy() ? 1.0 : 0.0;
        if (expr instanceof ScriptAst.VarExpr v) return vars.get(v.name());
        if (expr instanceof ScriptAst.UnaryExpr u && u.op() == ScriptAst.UnaryOp.NEG) {
            Double r = evalSimpleNum(u.operand(), vars);
            return r == null ? null : -r;
        }
        if (expr instanceof ScriptAst.BinaryExpr b) {
            Double l = evalSimpleNum(b.left(), vars);
            Double r = evalSimpleNum(b.right(), vars);
            if (l == null || r == null) return null;
            return switch (b.op()) {
                case ADD -> l + r;
                case SUB -> l - r;
                case MUL -> l * r;
                case DIV -> Math.abs(r) < 1e-9 ? 0.0 : l / r;
                case MOD -> Math.abs(r) < 1e-9 ? 0.0 : l % r;
                case EQ -> Math.abs(l - r) < 1e-9 ? 1.0 : 0.0;
                case NEQ -> Math.abs(l - r) >= 1e-9 ? 1.0 : 0.0;
                case LT -> l < r ? 1.0 : 0.0;
                case LTE -> l <= r ? 1.0 : 0.0;
                case GT -> l > r ? 1.0 : 0.0;
                case GTE -> l >= r ? 1.0 : 0.0;
                case AND -> (Math.abs(l) > 1e-9 && Math.abs(r) > 1e-9) ? 1.0 : 0.0;
                case OR -> (Math.abs(l) > 1e-9 || Math.abs(r) > 1e-9) ? 1.0 : 0.0;
            };
        }
        return null;
    }
}
