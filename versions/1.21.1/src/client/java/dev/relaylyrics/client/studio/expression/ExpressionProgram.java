package dev.relaylyrics.client.studio.expression;

import dev.relaylyrics.client.studio.StudioContext;
import dev.relaylyrics.client.studio.StudioOverrides;
import dev.relaylyrics.client.studio.script.LyricaScriptException;
import dev.relaylyrics.client.studio.script.ScriptAst;
import dev.relaylyrics.client.studio.script.ScriptValue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pre-compiled After Effects–style procedural expression program.
 * Performs compile-time circular reference detection across property assignments,
 * evaluates in topological order with bounded instruction budget, and applies
 * additive/dynamic overrides on top of base layout + keyframe animations.
 */
public final class ExpressionProgram {
    public static final ExpressionProgram EMPTY = new ExpressionProgram(List.of(), Set.of());
    private static final int MAX_EXPR_STEPS = 512;

    private static final Set<String> LIVE_BUILTINS = Set.of(
            "wiggle", "noise", "bounce", "spring", "loop", "pingpong", "pulse",
            "overshoot", "stagger",
            "beat", "beat_phase", "bpm", "audio_intensity",
            "bass", "mid", "treble", "has_beat", "has_bpm", "has_audio",
            "beat_index", "bar_index", "is_downbeat", "next_beat", "prev_beat",
            "onset", "vocal_intensity", "music_section", "has_section", "smooth_audio", "envelope"
    );

    private static final Set<String> LIVE_VARS = Set.of(
            "time", "delta_time", "base_value", "value"
    );

    private static final Set<String> ANIMATABLE_PROPS = Set.of(
            "x", "position.x", "offset_x",
            "y", "position.y", "offset_y",
            "z", "position.z", "depth", "offset_z",
            "scale", "scale.x", "scale_x", "scale.y", "scale_y", "scale.z", "scale_z",
            "rotation", "rotation.z", "rotation_z",
            "rotation.x", "rotation_x", "rotation.y", "rotation_y",
            "opacity", "alpha", "glow", "emissive",
            "spacing", "char_spacing",
            "anchor.x", "anchor_x", "anchor.y", "anchor_y",
            "color", "face_color",
            "blur", "bloom_radius", "bloom_intensity", "bloom",
            "shadow_blur", "shadow_opacity", "shadow_spread"
    );

    public record CompiledPropExpr(
            String canonicalProp,
            List<ScriptAst.Expr> conditions,
            ScriptAst.Expr expr,
            int line,
            int column) {
    }

    private final List<CompiledPropExpr> orderedExprs;
    private final Set<String> overriddenProps;
    private final AudioEnvelopeState envelopeState = new AudioEnvelopeState();

    private ExpressionProgram(List<CompiledPropExpr> orderedExprs, Set<String> overriddenProps) {
        this.orderedExprs = List.copyOf(orderedExprs);
        this.overriddenProps = Set.copyOf(overriddenProps);
    }

    public boolean isEmpty() {
        return orderedExprs.isEmpty();
    }

    public boolean handlesProperty(String prop) {
        return overriddenProps.contains(canonicalize(prop));
    }

    public static ExpressionProgram compile(List<ScriptAst.Stmt> statements) {
        if (statements == null || statements.isEmpty()) return EMPTY;
        List<CompiledPropExpr> allAssigns = new ArrayList<>();
        List<CompiledPropExpr> liveList = new ArrayList<>();
        collectStatements(statements, List.of(), allAssigns, liveList);
        if (allAssigns.isEmpty()) return EMPTY;

        Map<String, CompiledPropExpr> allMap = new LinkedHashMap<>();
        for (CompiledPropExpr c : allAssigns) {
            allMap.putIfAbsent(c.canonicalProp(), c);
        }

        // Build dependency graph among ALL word property assignments and detect cycles
        Map<String, Set<String>> deps = new LinkedHashMap<>();
        for (CompiledPropExpr c : allAssigns) {
            Set<String> refs = deps.computeIfAbsent(c.canonicalProp(), k -> new LinkedHashSet<>());
            collectWordPropRefs(c.expr(), refs);
            refs.remove(c.canonicalProp());
        }

        List<String> topoProps = new ArrayList<>(allMap.size());
        Map<String, Integer> visitState = new HashMap<>(); // 1=visiting, 2=visited
        for (String prop : allMap.keySet()) {
            topoVisit(prop, allMap, deps, visitState, topoProps, new ArrayList<>());
        }
        if (liveList.isEmpty()) return EMPTY;

        Set<String> liveProps = new LinkedHashSet<>();
        List<CompiledPropExpr> ordered = new ArrayList<>(liveList.size());
        for (String prop : topoProps) {
            for (CompiledPropExpr c : liveList) {
                if (c.canonicalProp().equals(prop)) {
                    ordered.add(c);
                    liveProps.add(prop);
                }
            }
        }
        return new ExpressionProgram(ordered, liveProps);
    }

    private static void collectStatements(
            List<ScriptAst.Stmt> statements,
            List<ScriptAst.Expr> activeConditions,
            List<CompiledPropExpr> allAssigns,
            List<CompiledPropExpr> liveOut) {
        for (ScriptAst.Stmt stmt : statements) {
            if (stmt instanceof ScriptAst.PropAssignStmt p && "word".equals(p.target())) {
                String canon = canonicalize(p.property());
                if (ANIMATABLE_PROPS.contains(p.property())) {
                    var compiled = new CompiledPropExpr(canon, activeConditions, p.value(), p.line(), p.column());
                    allAssigns.add(compiled);
                    if (isLiveExpression(p.value()) || activeConditions.stream().anyMatch(ExpressionProgram::isLiveExpression)) {
                        liveOut.add(compiled);
                    }
                }
            } else if (stmt instanceof ScriptAst.IfStmt ifStmt) {
                List<ScriptAst.Expr> negPrev = new ArrayList<>(activeConditions);
                for (ScriptAst.Branch b : ifStmt.branches()) {
                    List<ScriptAst.Expr> branchConds = new ArrayList<>(negPrev);
                    branchConds.add(b.condition());
                    collectStatements(b.body(), branchConds, allAssigns, liveOut);
                    negPrev.add(new ScriptAst.UnaryExpr(ScriptAst.UnaryOp.NOT, b.condition(), b.line(), b.column()));
                }
                if (!ifStmt.elseBody().isEmpty()) {
                    collectStatements(ifStmt.elseBody(), negPrev, allAssigns, liveOut);
                }
            }
        }
    }

    private static void topoVisit(
            String prop,
            Map<String, CompiledPropExpr> rawMap,
            Map<String, Set<String>> deps,
            Map<String, Integer> visitState,
            List<String> ordered,
            List<String> stack) {
        int state = visitState.getOrDefault(prop, 0);
        if (state == 2) return;
        if (state == 1) {
            CompiledPropExpr c = rawMap.get(prop);
            stack.add(prop);
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, c.line(), c.column(),
                    "Referência circular detectada entre propriedades: " + String.join(" -> ", stack));
        }
        visitState.put(prop, 1);
        stack.add(prop);
        for (String dep : deps.getOrDefault(prop, Set.of())) {
            if (rawMap.containsKey(dep)) {
                topoVisit(dep, rawMap, deps, visitState, ordered, stack);
            }
        }
        stack.remove(stack.size() - 1);
        visitState.put(prop, 2);
        ordered.add(prop);
    }

    private static void collectWordPropRefs(ScriptAst.Expr expr, Set<String> out) {
        switch (expr) {
            case ScriptAst.PropExpr p -> {
                if (p.target() instanceof ScriptAst.VarExpr v && "word".equals(v.name())) {
                    out.add(canonicalize(p.property()));
                } else if (p.target() instanceof ScriptAst.PropExpr inner
                        && inner.target() instanceof ScriptAst.VarExpr v2
                        && "word".equals(v2.name())) {
                    out.add(canonicalize(inner.property() + "." + p.property()));
                } else {
                    collectWordPropRefs(p.target(), out);
                }
            }
            case ScriptAst.UnaryExpr u -> collectWordPropRefs(u.operand(), out);
            case ScriptAst.BinaryExpr b -> {
                collectWordPropRefs(b.left(), out);
                collectWordPropRefs(b.right(), out);
            }
            case ScriptAst.CallExpr c -> {
                for (var a : c.args()) collectWordPropRefs(a, out);
                for (var a : c.namedArgs().values()) collectWordPropRefs(a, out);
            }
            case ScriptAst.MethodCallExpr m -> {
                collectWordPropRefs(m.target(), out);
                for (var a : m.args()) collectWordPropRefs(a, out);
                for (var a : m.namedArgs().values()) collectWordPropRefs(a, out);
            }
            case ScriptAst.ListExpr l -> {
                for (var e : l.elements()) collectWordPropRefs(e, out);
            }
            case ScriptAst.IndexExpr ix -> {
                collectWordPropRefs(ix.target(), out);
                collectWordPropRefs(ix.index(), out);
            }
            default -> { }
        }
    }

    public static boolean isLiveExpression(ScriptAst.Expr expr) {
        return switch (expr) {
            case ScriptAst.VarExpr v -> LIVE_VARS.contains(v.name());
            case ScriptAst.PropExpr p -> {
                if (p.target() instanceof ScriptAst.VarExpr v) {
                    if ("song".equals(v.name()) && ("time".equals(p.property()) || p.property().startsWith("has_"))) yield true;
                    if ("word".equals(v.name()) && ("age".equals(p.property()) || "progress".equals(p.property()))) yield true;
                    if ("line".equals(v.name()) && "progress".equals(p.property())) yield true;
                }
                yield isLiveExpression(p.target());
            }
            case ScriptAst.UnaryExpr u -> isLiveExpression(u.operand());
            case ScriptAst.BinaryExpr b -> isLiveExpression(b.left()) || isLiveExpression(b.right());
            case ScriptAst.CallExpr c -> {
                if (LIVE_BUILTINS.contains(c.name())) yield true;
                for (var a : c.args()) if (isLiveExpression(a)) yield true;
                for (var a : c.namedArgs().values()) if (isLiveExpression(a)) yield true;
                yield false;
            }
            case ScriptAst.MethodCallExpr m -> {
                if (isLiveExpression(m.target())) yield true;
                for (var a : m.args()) if (isLiveExpression(a)) yield true;
                for (var a : m.namedArgs().values()) if (isLiveExpression(a)) yield true;
                yield false;
            }
            case ScriptAst.ListExpr l -> {
                for (var e : l.elements()) if (isLiveExpression(e)) yield true;
                yield false;
            }
            case ScriptAst.IndexExpr ix -> isLiveExpression(ix.target()) || isLiveExpression(ix.index());
            default -> false;
        };
    }

    public StudioOverrides.PieceOverride evaluate(
            StudioOverrides.PieceOverride base,
            StudioContext.PhraseContext ctx,
            StudioContext.MeasuredWord word,
            double deltaTimeSec) {
        if (orderedExprs.isEmpty() || ctx == null || word == null) {
            return base == null ? StudioOverrides.PieceOverride.EMPTY : base;
        }
        StudioOverrides.PieceOverride cur = base == null ? StudioOverrides.PieceOverride.EMPTY : base;
        Map<String, Double> values = new HashMap<>();
        values.put("position.x", cur.offsetX() != null ? cur.offsetX() : 0.0);
        values.put("position.y", cur.offsetY() != null ? cur.offsetY() : 0.0);
        values.put("position.z", cur.offsetDepth() != null ? cur.offsetDepth() : 0.0);
        values.put("scale", cur.scaleMultiplier() != null ? cur.scaleMultiplier() : 1.0);
        values.put("scale.x", cur.scaleX() != null ? cur.scaleX() : 1.0);
        values.put("scale.y", cur.scaleY() != null ? cur.scaleY() : 1.0);
        values.put("scale.z", cur.scaleZ() != null ? cur.scaleZ() : 1.0);
        values.put("rotation.x", cur.rotationX() != null ? cur.rotationX() : 0.0);
        values.put("rotation.y", cur.rotationY() != null ? cur.rotationY() : 0.0);
        values.put("rotation.z", cur.rotationDegrees() != null ? cur.rotationDegrees() : 0.0);
        values.put("opacity", cur.alphaMultiplier() != null ? cur.alphaMultiplier() : 1.0);
        values.put("glow", cur.emissive() != null ? cur.emissive() : 0.0);
        values.put("char_spacing", cur.charSpacing() != null ? cur.charSpacing() : 0.0);
        values.put("anchor.x", cur.anchorX() != null ? cur.anchorX() : 0.0);
        values.put("anchor.y", cur.anchorY() != null ? cur.anchorY() : 0.0);
        values.put("blur", cur.blur() != null ? cur.blur() : 0.0);
        values.put("bloom_radius", cur.bloomRadius() != null ? cur.bloomRadius() : 0.25);
        values.put("bloom_intensity", cur.bloomIntensity() != null ? cur.bloomIntensity() : 0.0);
        values.put("shadow_blur", cur.shadowBlur() != null ? cur.shadowBlur() : 0.0);
        values.put("shadow_opacity", cur.shadowOpacity() != null ? cur.shadowOpacity() : 0.45);
        values.put("shadow_spread", cur.shadowSpread() != null ? cur.shadowSpread() : 0.0);
        Integer color = cur.faceColor();

        int[] steps = { 0 };
        Set<String> applied = new HashSet<>();
        for (CompiledPropExpr c : orderedExprs) {
            boolean ok = true;
            for (ScriptAst.Expr cond : c.conditions()) {
                if (!evalExpr(cond, ctx, word, values, 0.0, deltaTimeSec, steps).isTruthy()) {
                    ok = false;
                    break;
                }
            }
            if (!ok) continue;
            applied.add(c.canonicalProp());
            double baseVal = values.getOrDefault(c.canonicalProp(), 0.0);
            ScriptValue res = evalExpr(c.expr(), ctx, word, values, baseVal, deltaTimeSec, steps);
            if ("color".equals(c.canonicalProp())) {
                color = ScriptValue.parseColor(res, c.line(), c.column());
            } else {
                double num = res.asNumber(c.line(), c.column());
                if ("scale".equals(c.canonicalProp()) && num > 6.0) {
                    num = num / 20.0;
                }
                values.put(c.canonicalProp(), num);
            }
        }

        return new StudioOverrides.PieceOverride(
                applied.contains("opacity") ? values.get("opacity") : cur.alphaMultiplier(),
                applied.contains("scale") ? values.get("scale") : cur.scaleMultiplier(),
                applied.contains("position.x") ? values.get("position.x") : cur.offsetX(),
                applied.contains("position.y") ? values.get("position.y") : cur.offsetY(),
                applied.contains("position.z") ? values.get("position.z") : cur.offsetDepth(),
                applied.contains("rotation.z") ? values.get("rotation.z") : cur.rotationDegrees(),
                applied.contains("rotation.x") ? values.get("rotation.x") : cur.rotationX(),
                applied.contains("rotation.y") ? values.get("rotation.y") : cur.rotationY(),
                color,
                cur.sideColor(), cur.volumetric(), cur.outline(), cur.outlineColor(),
                cur.bold(), cur.italic(), cur.underline(), cur.strikethrough(), cur.obfuscated(),
                applied.contains("glow") ? values.get("glow") : cur.emissive(),
                cur.ambientLight(), cur.lightBlend(),
                applied.contains("scale.x") ? values.get("scale.x") : cur.scaleX(),
                applied.contains("scale.y") ? values.get("scale.y") : cur.scaleY(),
                applied.contains("scale.z") ? values.get("scale.z") : cur.scaleZ(),
                applied.contains("char_spacing") ? values.get("char_spacing") : cur.charSpacing(),
                applied.contains("anchor.x") ? values.get("anchor.x") : cur.anchorX(),
                applied.contains("anchor.y") ? values.get("anchor.y") : cur.anchorY(),
                cur.skewX(), cur.skewY(), cur.textCase(), cur.fontFamily(), cur.fontWeight(), cur.outlineWidth(),
                cur.fillEnabled(), cur.hollow(), cur.gradientEnd(), cur.shadow(), cur.shadowColor(), cur.shadowOffsetX(), cur.shadowOffsetY(),
                cur.layoutMode(), cur.visuals(),
                applied.contains("shadow_blur") ? values.get("shadow_blur") : cur.shadowBlur(),
                applied.contains("shadow_opacity") ? values.get("shadow_opacity") : cur.shadowOpacity(),
                applied.contains("shadow_spread") ? values.get("shadow_spread") : cur.shadowSpread(),
                applied.contains("bloom_radius") ? values.get("bloom_radius") : cur.bloomRadius(),
                applied.contains("bloom_intensity") ? values.get("bloom_intensity") : cur.bloomIntensity(),
                applied.contains("blur") ? values.get("blur") : cur.blur()
        ).sanitize();
    }

    private ScriptValue evalExpr(
            ScriptAst.Expr expr,
            StudioContext.PhraseContext ctx,
            StudioContext.MeasuredWord word,
            Map<String, Double> values,
            double baseValue,
            double deltaTimeSec,
            int[] steps) {
        if (++steps[0] > MAX_EXPR_STEPS) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SANDBOX, expr.line(), expr.column(),
                    "Expressão excedeu o limite de " + MAX_EXPR_STEPS + " operações");
        }
        long lineStart = ctx.line() != null ? ctx.line().startMillis() : ctx.songTimeMillis();
        long lineEnd = ctx.line() != null ? ctx.line().endMillis() : (lineStart + 2000L);
        double songTimeSec = ctx.songTimeMillis() / 1000.0;
        double wordAgeSec = Math.max(0.0, (ctx.songTimeMillis() - word.startMillis()) / 1000.0);
        double wordDur = Math.max(1.0, word.endMillis() - word.startMillis());
        double wordProgress = Math.clamp((ctx.songTimeMillis() - word.startMillis()) / wordDur, 0.0, 1.0);
        double lineDur = Math.max(1.0, lineEnd - lineStart);
        double lineProgress = Math.clamp((ctx.songTimeMillis() - lineStart) / lineDur, 0.0, 1.0);
        MusicTelemetry music = ctx.music() != null ? ctx.music() : MusicTelemetry.UNAVAILABLE;

        return switch (expr) {
            case ScriptAst.LiteralExpr lit -> lit.value();
            case ScriptAst.VarExpr v -> switch (v.name()) {
                case "time", "song_time" -> new ScriptValue.Num(songTimeSec);
                case "delta_time", "dt" -> new ScriptValue.Num(deltaTimeSec);
                case "base_value", "value" -> new ScriptValue.Num(baseValue);
                case "index" -> new ScriptValue.Num(word.index());
                case "total" -> new ScriptValue.Num(ctx.words().size());
                case "beat_available" -> ScriptValue.Bool.of(music.hasBeat());
                case "audio_available" -> ScriptValue.Bool.of(music.hasAudio());
                default -> new ScriptValue.Num(0.0);
            };
            case ScriptAst.PropExpr p -> {
                if (p.target() instanceof ScriptAst.VarExpr v) {
                    if ("song".equals(v.name())) {
                        yield switch (p.property()) {
                            case "time" -> new ScriptValue.Num(songTimeSec);
                            case "duration" -> new ScriptValue.Num(ctx.song().durationMillis() / 1000.0);
                            case "progress" -> new ScriptValue.Num(ctx.song().progress());
                            case "playing" -> ScriptValue.Bool.of(ctx.song().playing());
                            case "has_beat" -> ScriptValue.Bool.of(music.hasBeat());
                            case "has_bpm" -> ScriptValue.Bool.of(music.hasBpm());
                            case "has_audio" -> ScriptValue.Bool.of(music.hasAudio());
                            case "sync_type" -> new ScriptValue.Str(ctx.song().syncType());
                            case "has_syllable_sync" -> ScriptValue.Bool.of("syllable".equals(ctx.song().syncType()) || "segment".equals(ctx.song().syncType()));
                            default -> new ScriptValue.Num(0.0);
                        };
                    }
                    if ("line".equals(v.name())) {
                        yield switch (p.property()) {
                            case "progress" -> new ScriptValue.Num(lineProgress);
                            case "duration" -> new ScriptValue.Num(lineDur / 1000.0);
                            case "word_count" -> new ScriptValue.Num(ctx.words().size());
                            default -> new ScriptValue.Num(0.0);
                        };
                    }
                    if ("word".equals(v.name())) {
                        yield switch (p.property()) {
                            case "age" -> new ScriptValue.Num(wordAgeSec);
                            case "progress" -> new ScriptValue.Num(wordProgress);
                            case "index" -> new ScriptValue.Num(word.index());
                            case "length" -> new ScriptValue.Num(word.text().length());
                            case "duration" -> new ScriptValue.Num(wordDur / 1000.0);
                            default -> new ScriptValue.Num(values.getOrDefault(canonicalize(p.property()), 0.0));
                        };
                    }
                }
                if (p.target() instanceof ScriptAst.PropExpr inner
                        && inner.target() instanceof ScriptAst.VarExpr v2
                        && "word".equals(v2.name())) {
                    String canon = canonicalize(inner.property() + "." + p.property());
                    yield new ScriptValue.Num(values.getOrDefault(canon, 0.0));
                }
                yield new ScriptValue.Num(0.0);
            }
            case ScriptAst.UnaryExpr u -> {
                ScriptValue val = evalExpr(u.operand(), ctx, word, values, baseValue, deltaTimeSec, steps);
                yield switch (u.op()) {
                    case NEG -> new ScriptValue.Num(-val.asNumber(u.line(), u.column()));
                    case POS -> new ScriptValue.Num(val.asNumber(u.line(), u.column()));
                    case NOT -> ScriptValue.Bool.of(!val.isTruthy());
                };
            }
            case ScriptAst.BinaryExpr b -> evalBinary(b, ctx, word, values, baseValue, deltaTimeSec, steps);
            case ScriptAst.CallExpr c -> evalCall(c, ctx, word, values, baseValue, deltaTimeSec, songTimeSec, wordAgeSec, music, steps);
            default -> new ScriptValue.Num(0.0);
        };
    }

    private ScriptValue evalBinary(
            ScriptAst.BinaryExpr b,
            StudioContext.PhraseContext ctx,
            StudioContext.MeasuredWord word,
            Map<String, Double> values,
            double baseValue,
            double deltaTimeSec,
            int[] steps) {
        if (b.op() == ScriptAst.BinaryOp.AND) {
            ScriptValue l = evalExpr(b.left(), ctx, word, values, baseValue, deltaTimeSec, steps);
            return l.isTruthy() ? ScriptValue.Bool.of(evalExpr(b.right(), ctx, word, values, baseValue, deltaTimeSec, steps).isTruthy()) : ScriptValue.Bool.FALSE;
        }
        if (b.op() == ScriptAst.BinaryOp.OR) {
            ScriptValue l = evalExpr(b.left(), ctx, word, values, baseValue, deltaTimeSec, steps);
            return l.isTruthy() ? ScriptValue.Bool.TRUE : ScriptValue.Bool.of(evalExpr(b.right(), ctx, word, values, baseValue, deltaTimeSec, steps).isTruthy());
        }
        ScriptValue lv = evalExpr(b.left(), ctx, word, values, baseValue, deltaTimeSec, steps);
        ScriptValue rv = evalExpr(b.right(), ctx, word, values, baseValue, deltaTimeSec, steps);
        if (b.op() == ScriptAst.BinaryOp.EQ || b.op() == ScriptAst.BinaryOp.NEQ) {
            boolean eq;
            if (lv instanceof ScriptValue.Str || rv instanceof ScriptValue.Str) {
                eq = lv.asString().equals(rv.asString());
            } else if (lv instanceof ScriptValue.Bool || rv instanceof ScriptValue.Bool) {
                eq = lv.isTruthy() == rv.isTruthy();
            } else {
                eq = Math.abs(lv.asNumber(b.line(), b.column()) - rv.asNumber(b.line(), b.column())) < 1e-9;
            }
            return ScriptValue.Bool.of(b.op() == ScriptAst.BinaryOp.EQ ? eq : !eq);
        }
        double ln = lv.asNumber(b.line(), b.column());
        double rn = rv.asNumber(b.line(), b.column());
        return switch (b.op()) {
            case ADD -> new ScriptValue.Num(ln + rn);
            case SUB -> new ScriptValue.Num(ln - rn);
            case MUL -> new ScriptValue.Num(ln * rn);
            case DIV -> new ScriptValue.Num(Math.abs(rn) < 1e-9 ? 0.0 : ln / rn);
            case MOD -> new ScriptValue.Num(Math.abs(rn) < 1e-9 ? 0.0 : ln % rn);
            case EQ -> ScriptValue.Bool.of(Math.abs(ln - rn) < 1e-9);
            case NEQ -> ScriptValue.Bool.of(Math.abs(ln - rn) >= 1e-9);
            case LT -> ScriptValue.Bool.of(ln < rn);
            case LTE -> ScriptValue.Bool.of(ln <= rn);
            case GT -> ScriptValue.Bool.of(ln > rn);
            case GTE -> ScriptValue.Bool.of(ln >= rn);
            default -> ScriptValue.Bool.FALSE;
        };
    }

    private ScriptValue evalCall(
            ScriptAst.CallExpr c,
            StudioContext.PhraseContext ctx,
            StudioContext.MeasuredWord word,
            Map<String, Double> values,
            double baseValue,
            double deltaTimeSec,
            double songTimeSec,
            double wordAgeSec,
            MusicTelemetry music,
            int[] steps) {
        List<ScriptValue> args = new ArrayList<>(c.args().size());
        for (var a : c.args()) {
            args.add(evalExpr(a, ctx, word, values, baseValue, deltaTimeSec, steps));
        }
        int line = c.line(), col = c.column();
        long phraseSeed = ctx.line() != null ? ctx.line().startMillis() * 0x9E3779B97F4A7C15L : 0L;
        long songSeed = ctx.music() != null && ctx.music().hasBpm() ? Math.round(ctx.music().bpm() * 100.0) * 0xBF58476D1CE4E5B9L : 0L;
        long seed = songSeed ^ phraseSeed ^ (word.index() * 1315423911L) ^ (word.text().hashCode() * 2654435761L);
        return switch (c.name()) {
            case "wiggle" -> {
                double freq = !args.isEmpty() ? args.get(0).asNumber(line, col) : 2.0;
                double amp = args.size() >= 2 ? args.get(1).asNumber(line, col) : 1.0;
                int oct = args.size() >= 3 ? (int) Math.round(args.get(2).asNumber(line, col)) : 2;
                yield new ScriptValue.Num(ProceduralMath.wiggle(freq, amp, songTimeSec, seed, oct));
            }
            case "noise" -> {
                double x = !args.isEmpty() ? args.get(0).asNumber(line, col) : songTimeSec;
                if (args.size() >= 3) {
                    yield new ScriptValue.Num(ProceduralMath.noise3D(x, args.get(1).asNumber(line, col), args.get(2).asNumber(line, col)));
                } else if (args.size() == 2) {
                    yield new ScriptValue.Num(ProceduralMath.noise2D(x, args.get(1).asNumber(line, col)));
                }
                yield new ScriptValue.Num(ProceduralMath.noise1D(x));
            }
            case "bounce" -> {
                double t = !args.isEmpty() ? args.get(0).asNumber(line, col) : wordAgeSec;
                double amp = args.size() >= 2 ? args.get(1).asNumber(line, col) : 1.0;
                double freq = args.size() >= 3 ? args.get(2).asNumber(line, col) : 3.0;
                double decay = args.size() >= 4 ? args.get(3).asNumber(line, col) : 4.0;
                yield new ScriptValue.Num(ProceduralMath.bounce(t, amp, freq, decay));
            }
            case "spring" -> {
                double t = !args.isEmpty() ? args.get(0).asNumber(line, col) : wordAgeSec;
                double stiffness = args.size() >= 2 ? args.get(1).asNumber(line, col) : 120.0;
                double damping = args.size() >= 3 ? args.get(2).asNumber(line, col) : 10.0;
                double mass = args.size() >= 4 ? args.get(3).asNumber(line, col) : 1.0;
                yield new ScriptValue.Num(ProceduralMath.spring(t, stiffness, damping, mass));
            }
            case "loop" -> {
                double t = !args.isEmpty() ? args.get(0).asNumber(line, col) : songTimeSec;
                double dur = args.size() >= 2 ? args.get(1).asNumber(line, col) : 1.0;
                yield new ScriptValue.Num(ProceduralMath.loop(t, dur));
            }
            case "pingpong" -> {
                double t = !args.isEmpty() ? args.get(0).asNumber(line, col) : songTimeSec;
                double dur = args.size() >= 2 ? args.get(1).asNumber(line, col) : 1.0;
                yield new ScriptValue.Num(ProceduralMath.pingpong(t, dur));
            }
            case "pulse" -> {
                double t = !args.isEmpty() ? args.get(0).asNumber(line, col) : songTimeSec;
                double freq = args.size() >= 2 ? args.get(1).asNumber(line, col) : 2.0;
                double duty = args.size() >= 3 ? args.get(2).asNumber(line, col) : 0.35;
                yield new ScriptValue.Num(ProceduralMath.pulse(t, freq, duty));
            }
            case "overshoot" -> {
                double t = !args.isEmpty() ? args.get(0).asNumber(line, col) : wordAgeSec;
                double s = args.size() >= 2 ? args.get(1).asNumber(line, col) : 1.70158;
                yield new ScriptValue.Num(ProceduralMath.overshoot(t, s));
            }
            case "stagger" -> {
                double delay = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.08;
                double t = args.size() >= 2 ? args.get(1).asNumber(line, col) : wordAgeSec;
                yield new ScriptValue.Num(ProceduralMath.stagger(word.index(), delay, t));
            }
            case "lerp" -> new ScriptValue.Num(ProceduralMath.lerp(
                    args.get(0).asNumber(line, col), args.get(1).asNumber(line, col), args.get(2).asNumber(line, col)));
            case "smoothstep" -> new ScriptValue.Num(ProceduralMath.smoothstep(
                    args.get(0).asNumber(line, col), args.get(1).asNumber(line, col), args.get(2).asNumber(line, col)));
            case "ease" -> {
                if (args.size() >= 5) {
                    yield new ScriptValue.Num(ProceduralMath.easeRange(
                            args.get(0).asNumber(line, col), args.get(1).asNumber(line, col),
                            args.get(2).asNumber(line, col), args.get(3).asNumber(line, col), args.get(4).asNumber(line, col)));
                }
                double t = !args.isEmpty() ? args.get(0).asNumber(line, col) : wordAgeSec;
                double outMin = args.size() >= 2 ? args.get(1).asNumber(line, col) : 0.0;
                double outMax = args.size() >= 3 ? args.get(2).asNumber(line, col) : 1.0;
                String curve = args.size() >= 4 ? args.get(3).asString() : "easeOutCubic";
                yield new ScriptValue.Num(ProceduralMath.ease(t, outMin, outMax, curve));
            }
            case "sin" -> new ScriptValue.Num(Math.sin(args.get(0).asNumber(line, col)));
            case "cos" -> new ScriptValue.Num(Math.cos(args.get(0).asNumber(line, col)));
            case "abs" -> new ScriptValue.Num(Math.abs(args.get(0).asNumber(line, col)));
            case "round" -> new ScriptValue.Num(Math.round(args.get(0).asNumber(line, col)));
            case "min" -> new ScriptValue.Num(Math.min(args.get(0).asNumber(line, col), args.get(1).asNumber(line, col)));
            case "max" -> new ScriptValue.Num(Math.max(args.get(0).asNumber(line, col), args.get(1).asNumber(line, col)));
            case "clamp" -> new ScriptValue.Num(ProceduralMath.clamp(
                    args.get(0).asNumber(line, col), args.get(1).asNumber(line, col), args.get(2).asNumber(line, col)));
            case "map" -> {
                boolean cl = args.size() < 6 || args.get(5).isTruthy();
                yield new ScriptValue.Num(ProceduralMath.map(
                        args.get(0).asNumber(line, col), args.get(1).asNumber(line, col),
                        args.get(2).asNumber(line, col), args.get(3).asNumber(line, col),
                        args.get(4).asNumber(line, col), cl));
            }
            case "random" -> {
                double lo = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                double hi = args.size() >= 2 ? args.get(1).asNumber(line, col) : 1.0;
                yield new ScriptValue.Num(ProceduralMath.seededRandom(seed, lo, hi));
            }
            case "seed_random" -> {
                long customSeed = !args.isEmpty() ? Math.round(args.get(0).asNumber(line, col)) : 0L;
                double lo = args.size() >= 2 ? args.get(1).asNumber(line, col) : 0.0;
                double hi = args.size() >= 3 ? args.get(2).asNumber(line, col) : 1.0;
                yield new ScriptValue.Num(ProceduralMath.seededRandom(customSeed ^ seed, lo, hi));
            }
            case "has_beat" -> ScriptValue.Bool.of(music.hasBeat());
            case "has_bpm" -> ScriptValue.Bool.of(music.hasBpm());
            case "has_audio" -> ScriptValue.Bool.of(music.hasAudio());
            case "beat" -> {
                double fallback = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                yield new ScriptValue.Num(music.hasBeat() ? music.beat() : fallback);
            }
            case "beat_phase" -> {
                double fallback = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                yield new ScriptValue.Num(music.hasBeat() ? music.beatPhase() : fallback);
            }
            case "bpm" -> {
                double fallback = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                yield new ScriptValue.Num(music.hasBpm() ? music.bpm() : fallback);
            }
            case "audio_intensity" -> {
                double fallback = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                yield new ScriptValue.Num(music.hasAudio() ? music.audioIntensity() : fallback);
            }
            case "bass" -> new ScriptValue.Num(music.hasAudio() ? music.bass() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "mid" -> new ScriptValue.Num(music.hasAudio() ? music.mid() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "treble" -> new ScriptValue.Num(music.hasAudio() ? music.treble() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "beat_index" -> new ScriptValue.Num(music.hasBeat() ? music.beatIndex() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "bar_index" -> new ScriptValue.Num(music.hasBeat() ? music.barIndex() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "is_downbeat" -> ScriptValue.Bool.of(music.hasBeat() && music.downbeat());
            case "next_beat" -> new ScriptValue.Num(music.hasBeat() ? music.nextBeatSec() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "prev_beat" -> new ScriptValue.Num(music.hasBeat() ? music.prevBeatSec() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "onset" -> new ScriptValue.Num(music.hasAudio() ? music.onset() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "vocal_intensity" -> new ScriptValue.Num(music.hasAudio() ? music.vocalIntensity() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "music_section" -> new ScriptValue.Str(music.hasSection() ? music.section() : (!args.isEmpty() ? args.get(0).asString() : "unknown"));
            case "has_section" -> ScriptValue.Bool.of(music.hasSection());
            case "smooth_audio" -> {
                double fb = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                double raw = music.hasAudio() ? music.audioIntensity() : fb;
                double attack = args.size() >= 2 ? args.get(1).asNumber(line, col) : 0.5;
                yield new ScriptValue.Num(ProceduralMath.clamp(raw * attack + fb * (1.0 - attack), 0.0, 1.0));
            }
            case "envelope" -> {
                double signal = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                double attack = c.namedArgs().containsKey("attack")
                        ? evalExpr(c.namedArgs().get("attack"), ctx, word, values, baseValue, deltaTimeSec, steps).asNumber(line, col)
                        : (args.size() >= 2 ? args.get(1).asNumber(line, col) : 0.04);
                double release = c.namedArgs().containsKey("release")
                        ? evalExpr(c.namedArgs().get("release"), ctx, word, values, baseValue, deltaTimeSec, steps).asNumber(line, col)
                        : (args.size() >= 3 ? args.get(2).asNumber(line, col) : 0.35);
                String envKey = (ctx.line() != null ? ctx.line().cueId() : "line") + ":" + word.index() + ":" + c.line() + ":" + c.column();
                double dt = deltaTimeSec > 0.0 ? deltaTimeSec : 0.016;
                yield new ScriptValue.Num(envelopeState.step(envKey, signal, attack, release, dt));
            }
            default -> new ScriptValue.Num(0.0);
        };
    }

    public static String canonicalize(String prop) {
        if (prop == null) return "";
        return switch (prop.strip().toLowerCase(Locale.ROOT)) {
            case "x", "position.x", "offset_x" -> "position.x";
            case "y", "position.y", "offset_y" -> "position.y";
            case "z", "position.z", "depth", "offset_z" -> "position.z";
            case "scale" -> "scale";
            case "scale.x", "scale_x" -> "scale.x";
            case "scale.y", "scale_y" -> "scale.y";
            case "scale.z", "scale_z" -> "scale.z";
            case "rotation", "rotation.z", "rotation_z" -> "rotation.z";
            case "rotation.x", "rotation_x" -> "rotation.x";
            case "rotation.y", "rotation_y" -> "rotation.y";
            case "opacity", "alpha" -> "opacity";
            case "glow", "emissive" -> "glow";
            case "spacing", "char_spacing" -> "char_spacing";
            case "anchor.x", "anchor_x" -> "anchor.x";
            case "anchor.y", "anchor_y" -> "anchor.y";
            case "color", "face_color" -> "color";
            case "blur" -> "blur";
            case "bloom_radius" -> "bloom_radius";
            case "bloom_intensity", "bloom" -> "bloom_intensity";
            case "shadow_blur" -> "shadow_blur";
            case "shadow_opacity" -> "shadow_opacity";
            case "shadow_spread" -> "shadow_spread";
            default -> prop.strip().toLowerCase(Locale.ROOT);
        };
    }
}
