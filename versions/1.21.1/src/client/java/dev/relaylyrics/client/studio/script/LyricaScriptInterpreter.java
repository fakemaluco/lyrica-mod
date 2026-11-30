package dev.relaylyrics.client.studio.script;

import dev.relaylyrics.client.studio.StudioContext;
import dev.relaylyrics.client.studio.StudioOverrides;
import dev.relaylyrics.client.studio.composition.PhraseCompositionSolver;
import dev.relaylyrics.client.studio.composition.StudioPhraseLayout;
import dev.relaylyrics.client.studio.composition.WordBounds;
import dev.relaylyrics.client.studio.composition.WordLayoutState;
import dev.relaylyrics.client.studio.world.StudioWorldModels;
import dev.relaylyrics.client.studio.world.StudioWorldSession;
import dev.relaylyrics.client.studio.world.StudioWorldView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Sandboxed AST interpreter for pre-compiled LyricaScript, supporting both
 * single-token styling and multi-pass procedural phrase composition.
 */
public final class LyricaScriptInterpreter {
    private static final class ReturnSignal extends RuntimeException {
        final ScriptValue value;
        ReturnSignal(ScriptValue value) {
            super(null, null, false, false);
            this.value = value;
        }
    }

    private static final class Scope {
        final Map<String, ScriptValue> vars = new HashMap<>();
        final Set<String> constants = new HashSet<>();
        final Scope parent;

        Scope(Scope parent) {
            this.parent = parent;
        }

        ScriptValue get(String name) {
            if (vars.containsKey(name)) return vars.get(name);
            return parent != null ? parent.get(name) : null;
        }

        void defineConst(String name, ScriptValue value, LyricaScriptSandbox sandbox, int line, int col) {
            if (constants.contains(name) || vars.containsKey(name)) {
                throw new LyricaScriptException(
                        LyricaScriptException.Kind.RUNTIME, line, col,
                        "Identificador já definido neste escopo: '" + name + "'");
            }
            vars.put(name, value);
            constants.add(name);
            sandbox.checkVariableCount(vars.size(), line, col);
        }

        void setVar(String name, ScriptValue value, LyricaScriptSandbox sandbox, int line, int col) {
            if (constants.contains(name)) {
                throw new LyricaScriptException(
                        LyricaScriptException.Kind.RUNTIME, line, col,
                        "Não é permitido alterar a constante '" + name + "'");
            }
            vars.put(name, value);
            sandbox.checkVariableCount(vars.size(), line, col);
        }
    }

    private final ScriptAst.CompiledLyricaScript script;
    private final StudioContext.PhraseContext phrase;
    private final List<WordLayoutState> states;
    private final int currentIndex;
    private final PhraseCompositionSolver.Pass pass;
    private final Set<Integer> depOut;
    private final StudioWorldSession worldSession;
    private final dev.relaylyrics.client.studio.sync.SyncHierarchy.LineNode syncLine;
    private final dev.relaylyrics.client.studio.sync.SyncDirectives syncDirectives;
    private final LyricaScriptSandbox sandbox;
    private final SceneBuilder sceneBuilder = new SceneBuilder();

    private static final class SceneBuilder {
        String renderMode;
        Boolean spawnNear;
        Double distance;
        Double distanceMin;
        Double distanceMax;
        dev.relaylyrics.client.music.WorldLyricsSpace.Position position;
        dev.relaylyrics.client.music.WorldLyricsExperience.Style style;
        dev.relaylyrics.client.music.WorldLyricsPresentation.Reveal reveal;
        Boolean sungOnly;
        dev.relaylyrics.client.studio.StudioReveal studioReveal;
        dev.relaylyrics.client.music.WorldLyricsPresentation.Intensity intensity;
        Double worldSize;
        Boolean reposition;
        Boolean cinematic;
        Integer luminance;
        Boolean terrainLight;
        dev.relaylyrics.client.music.WorldLyricsDirector.Quality quality;
        String fontFamily;
        String textCase;
        Double extrudeDepth;
        Integer faceColor;
        Integer sideColor;
        Boolean outline;
        Integer outlineColor;
        Double outlineWidth;
        Double animationStrength;
        Double transitionSpeed;
        Boolean ambientLight;
        Boolean shadow;
        Integer shadowColor;
        Double shadowOffsetX;
        Double shadowOffsetY;
        Boolean seeThrough, compose, billboard, bevel;
        Double wiggleAmplitude, wiggleFrequency;
        dev.relaylyrics.client.studio.StudioWorldPlacement.Grouping grouping;
        dev.relaylyrics.client.studio.StudioWorldPlacement.Ground ground;
        Double groundTilt, groundOffset;
        Boolean groundPhysics, impactShadow, groundTerrain, impactParticles, impactWave;
        dev.relaylyrics.client.studio.StudioGroundPhysics.Unit fallUnit;
        Double fallHeight, impactBounce, impactSquash, gravity, fallDuration;
        dev.relaylyrics.client.studio.StudioPlayerMotion.Mode playerMotion;
        Double motionRadius, motionHeight, motionSpeed, motionPhase, motionSpread, followSmoothing;
        Boolean followYaw, followPitch, constantScreenSize;
        Double screenAnchorX, screenAnchorY, parallax, cameraDeadzone;

        StudioOverrides.SceneSettings build() {
            var motion = playerMotion == null && motionRadius == null && motionHeight == null
                    && motionSpeed == null && motionPhase == null && motionSpread == null
                    && followYaw == null && followPitch == null && followSmoothing == null
                    && screenAnchorX == null && screenAnchorY == null && parallax == null
                    && constantScreenSize == null && cameraDeadzone == null ? null
                    : new dev.relaylyrics.client.studio.StudioPlayerMotion(
                            playerMotion, motionRadius, motionHeight, motionSpeed, motionPhase, motionSpread,
                            distance, followYaw, followPitch, followSmoothing,
                            screenAnchorX, screenAnchorY, parallax, constantScreenSize, cameraDeadzone);
            return new StudioOverrides.SceneSettings(
                    renderMode, spawnNear, distanceMin, distanceMax, position, style, reveal, sungOnly,
                    intensity, worldSize, reposition, cinematic, luminance, terrainLight, quality,
                    fontFamily, textCase, extrudeDepth, faceColor, sideColor, outline, outlineColor,
                    outlineWidth, animationStrength, transitionSpeed, ambientLight, shadow, shadowColor,
                    shadowOffsetX, shadowOffsetY, seeThrough, motion, compose, studioReveal, billboard, bevel,
                    wiggleAmplitude, wiggleFrequency, grouping, ground, groundTilt, groundOffset,
                    groundPhysics == null && impactShadow == null && groundTerrain == null && impactParticles == null && impactWave == null && fallUnit == null && fallHeight == null
                            && impactBounce == null && impactSquash == null && gravity == null && fallDuration == null ? null
                            : new dev.relaylyrics.client.studio.StudioGroundPhysics.Settings(groundPhysics, fallUnit,
                                    fallHeight, impactBounce, impactSquash, gravity, fallDuration, impactShadow,
                                    groundTerrain, impactParticles, impactWave)).sanitize();
        }
    }

    private LyricaScriptInterpreter(
            ScriptAst.CompiledLyricaScript script,
            StudioContext.PhraseContext phrase,
            List<WordLayoutState> states,
            int currentIndex,
            PhraseCompositionSolver.Pass pass,
            Set<Integer> depOut,
            StudioWorldSession worldSession,
            dev.relaylyrics.client.studio.sync.SyncHierarchy.LineNode syncLine,
            dev.relaylyrics.client.studio.sync.SyncDirectives syncDirectives) {
        this.script = script;
        this.phrase = phrase;
        this.states = states;
        this.currentIndex = currentIndex;
        this.pass = pass;
        this.depOut = depOut;
        this.worldSession = worldSession == null ? new StudioWorldSession(StudioWorldView.EMPTY) : worldSession;
        this.syncLine = syncLine != null ? syncLine : dev.relaylyrics.client.studio.sync.SyncHierarchy.fromPhrase(phrase);
        this.syncDirectives = syncDirectives != null ? syncDirectives : new dev.relaylyrics.client.studio.sync.SyncDirectives();
        WordLayoutState cur = states.get(currentIndex);
        StudioContext.TokenContext rngCtx = new StudioContext.TokenContext(
                phrase.line(), cur.tokenIndex, cur.wordIndex, cur.groupIndex, cur.text,
                cur.startMillis, cur.endMillis, 0.0, cur.linePosition, cur.rtl,
                phrase.song(), StudioContext.NeighborWord.EMPTY, StudioContext.NeighborWord.EMPTY);
        this.sandbox = new LyricaScriptSandbox(rngCtx);
    }

    /** Executes the script for a single token (used by unit tests and fallback single-piece path). */
    public static StudioOverrides.PieceOverride execute(
            ScriptAst.CompiledLyricaScript script, StudioContext.TokenContext ctx) {
        if (script == null || script.statements().isEmpty() || ctx == null) {
            return StudioOverrides.PieceOverride.EMPTY;
        }
        List<StudioContext.MeasuredWord> words = new ArrayList<>();
        int selfIdx = 0;
        if (ctx.previous() != null && ctx.previous().exists()) {
            var p = ctx.previous();
            words.add(new StudioContext.MeasuredWord(
                    0, p.index(), p.index(), 0, p.text(), p.startMillis(), p.endMillis(),
                    Math.max(0.4, p.text().length() * 0.52), 1.0, -2.0, 0.0, 0.0, false));
            selfIdx = 1;
        }
        words.add(new StudioContext.MeasuredWord(
                selfIdx, ctx.tokenIndex(), ctx.wordIndex(), ctx.groupIndex(), ctx.text(),
                ctx.startMillis(), ctx.endMillis(),
                Math.max(0.4, ctx.text().length() * 0.52), 1.0, 0.0, 0.0, ctx.linePosition(), ctx.rtl()));
        if (ctx.next() != null && ctx.next().exists()) {
            var n = ctx.next();
            words.add(new StudioContext.MeasuredWord(
                    selfIdx + 1, n.index(), n.index(), 0, n.text(), n.startMillis(), n.endMillis(),
                    Math.max(0.4, n.text().length() * 0.52), 1.0, 2.0, 0.0, 1.0, false));
        }

        StudioContext.LineContext line = ctx.line() != null ? ctx.line()
                : new StudioContext.LineContext("single", ctx.text(), ctx.startMillis(), ctx.endMillis(),
                        ctx.startMillis(), false, words.size(), 10.0, false, false);
        var phrase = new StudioContext.PhraseContext(line, ctx.song(), 0, words, line.songTimeMillis());
        List<WordLayoutState> states = new ArrayList<>(words.size());
        for (var w : words) states.add(new WordLayoutState(w));

        var session = new StudioWorldSession(phrase.world());
        executeWordInPhrase(script, phrase, states, selfIdx, PhraseCompositionSolver.Pass.SIZING, null, session);
        executeWordInPhrase(script, phrase, states, selfIdx, PhraseCompositionSolver.Pass.POSITIONING, null, session);
        WordLayoutState self = states.get(selfIdx);
        return self.toPieceOverride(0.0, 0.0, self.positionExplicit);
    }

    public static StudioOverrides.CueOverride executeCue(
            ScriptAst.CompiledLyricaScript script, StudioContext.LineContext lineCtx) {
        if (script == null || script.statements().isEmpty() || lineCtx == null) {
            return StudioOverrides.CueOverride.EMPTY;
        }
        String text = lineCtx.text() == null || lineCtx.text().isBlank() ? "lyric" : lineCtx.text();
        var dummyWord = new StudioContext.MeasuredWord(
                0, 0, 0, 0, text, lineCtx.startMillis(), lineCtx.endMillis(),
                1.0, 1.0, 0.0, 0.0, 0.0, false);
        var phrase = new StudioContext.PhraseContext(
                lineCtx, StudioContext.SongContext.EMPTY, 0, List.of(dummyWord), lineCtx.songTimeMillis());
        List<WordLayoutState> states = List.of(new WordLayoutState(dummyWord));
        LyricaScriptInterpreter interpreter = new LyricaScriptInterpreter(
                script, phrase, states, 0, PhraseCompositionSolver.Pass.SIZING, null,
                new StudioWorldSession(phrase.world()), null, null);
        interpreter.execBlock(script.statements(), new Scope(null));
        StudioOverrides.SceneSettings scene = interpreter.sceneBuilder.build();
        Boolean vol = null;
        if ("2d".equals(scene.renderMode()) || "2d_fixed".equals(scene.renderMode())) vol = Boolean.FALSE;
        else if ("3d".equals(scene.renderMode())) vol = Boolean.TRUE;
        Double dist = interpreter.sceneBuilder.distance;
        if (dist == null && Boolean.TRUE.equals(scene.spawnNear())) dist = 4.0;
        return new StudioOverrides.CueOverride(
                null, null, null, vol, null, dist, null, null, scene).sanitize();
    }

    public static void executeWordInPhrase(
            ScriptAst.CompiledLyricaScript script,
            StudioContext.PhraseContext phrase,
            List<WordLayoutState> states,
            int wordIndex,
            PhraseCompositionSolver.Pass pass,
            Set<Integer> depOut) {
        executeWordInPhrase(script, phrase, states, wordIndex, pass, depOut, new StudioWorldSession(phrase == null ? null : phrase.world()));
    }

    public static void executeWordInPhrase(
            ScriptAst.CompiledLyricaScript script,
            StudioContext.PhraseContext phrase,
            List<WordLayoutState> states,
            int wordIndex,
            PhraseCompositionSolver.Pass pass,
            Set<Integer> depOut,
            StudioWorldSession worldSession) {
        executeWordInPhrase(script, phrase, states, wordIndex, pass, depOut, worldSession, null, null);
    }

    public static void executeWordInPhrase(
            ScriptAst.CompiledLyricaScript script,
            StudioContext.PhraseContext phrase,
            List<WordLayoutState> states,
            int wordIndex,
            PhraseCompositionSolver.Pass pass,
            Set<Integer> depOut,
            StudioWorldSession worldSession,
            dev.relaylyrics.client.studio.sync.SyncHierarchy.LineNode syncLine,
            dev.relaylyrics.client.studio.sync.SyncDirectives syncDirectives) {
        if (script == null || script.statements().isEmpty() || phrase == null || wordIndex < 0 || wordIndex >= states.size()) {
            return;
        }
        LyricaScriptInterpreter interpreter = new LyricaScriptInterpreter(
                script, phrase, states, wordIndex, pass, depOut, worldSession, syncLine, syncDirectives);
        Scope root = new Scope(null);
        interpreter.execBlock(script.statements(), root);
    }

    private WordLayoutState self() {
        return states.get(currentIndex);
    }

    private void execBlock(List<ScriptAst.Stmt> statements, Scope scope) {
        for (ScriptAst.Stmt stmt : statements) {
            execStmt(stmt, scope);
        }
    }

    private void execStmt(ScriptAst.Stmt stmt, Scope scope) {
        sandbox.step(stmt.line(), stmt.column());
        switch (stmt) {
            case ScriptAst.PassStmt ignored -> { }
            case ScriptAst.DefStmt ignored -> { }
            case ScriptAst.StageBlockStmt ignored -> { }
            case ScriptAst.SequenceBlockStmt ignored -> { }
            case ScriptAst.ParamStmt paramStmt -> {
                var decl = paramStmt.decl();
                double v = Math.clamp(
                        dev.relaylyrics.client.studio.LyricaStudioRuntime.paramOverride(decl.name(), decl.defaultValue()),
                        decl.min(), decl.max());
                scope.defineConst(decl.name(), new ScriptValue.Num(v), sandbox, paramStmt.line(), paramStmt.column());
            }
            case ScriptAst.LayerBlockStmt layerBlock -> execLayerBlock(layerBlock, scope);
            case ScriptAst.ParticlesBlockStmt ignored -> { }
            case ScriptAst.AssignStmt a -> {
                ScriptValue val = eval(a.value(), scope);
                if (a.isConst()) {
                    scope.defineConst(a.name(), val, sandbox, a.line(), a.column());
                } else {
                    scope.setVar(a.name(), val, sandbox, a.line(), a.column());
                }
            }
            case ScriptAst.PropAssignStmt p -> {
                if ("word".equals(p.target())
                        && dev.relaylyrics.client.studio.expression.ExpressionProgram.isLiveExpression(p.value())) {
                    return;
                }
                ScriptValue val = eval(p.value(), scope);
                assignProperty(p.target(), p.property(), val, scope, p.line(), p.column());
            }
            case ScriptAst.ForStmt forStmt -> {
                ScriptValue iterVal = eval(forStmt.iterable(), scope);
                if (!(iterVal instanceof ScriptValue.ListVal listVal)) {
                    throw new LyricaScriptException(
                            LyricaScriptException.Kind.RUNTIME, forStmt.line(), forStmt.column(),
                            "Loop 'for' requer uma lista, encontrado " + iterVal.typeName());
                }
                if (listVal.elements().size() > 128) {
                    throw new LyricaScriptException(
                            LyricaScriptException.Kind.SANDBOX, forStmt.line(), forStmt.column(),
                            "Loop 'for' excede o limite de 128 iterações (" + listVal.elements().size() + ")");
                }
                Scope loopScope = new Scope(scope);
                for (ScriptValue elem : listVal.elements()) {
                    sandbox.step(forStmt.line(), forStmt.column());
                    loopScope.setVar(forStmt.varName(), elem, sandbox, forStmt.line(), forStmt.column());
                    execBlock(forStmt.body(), loopScope);
                }
            }
            case ScriptAst.IfStmt ifStmt -> {
                boolean matched = false;
                for (ScriptAst.Branch branch : ifStmt.branches()) {
                    if (eval(branch.condition(), scope).isTruthy()) {
                        execBlock(branch.body(), scope);
                        matched = true;
                        break;
                    }
                }
                if (!matched && !ifStmt.elseBody().isEmpty()) {
                    execBlock(ifStmt.elseBody(), scope);
                }
            }
            case ScriptAst.ReturnStmt ret -> {
                ScriptValue val = ret.value() == null ? ScriptValue.NoneVal.NONE : eval(ret.value(), scope);
                throw new ReturnSignal(val);
            }
            case ScriptAst.ExprStmt exprStmt -> eval(exprStmt.expr(), scope);
        }
    }

    private void execLayerBlock(ScriptAst.LayerBlockStmt layerBlock, Scope scope) {
        if (pass != PhraseCompositionSolver.Pass.POSITIONING) return;
        Integer color = null;
        Boolean hollow = null;
        Double opacity = null;
        double ox = 0.0, oy = 0.0, oz = 0.0;
        double scale = 1.0, rotZ = 0.0, animDelay = 0.0;
        Double blur = null, glow = null;
        Scope layerScope = new Scope(scope);

        for (ScriptAst.Stmt s : layerBlock.body()) {
            sandbox.step(s.line(), s.column());
            if (s instanceof ScriptAst.PassStmt) continue;
            String propName = null;
            ScriptAst.Expr valueExpr = null;
            if (s instanceof ScriptAst.AssignStmt a) {
                propName = a.name();
                valueExpr = a.value();
            } else if (s instanceof ScriptAst.PropAssignStmt p) {
                propName = p.target() + "." + p.property();
                valueExpr = p.value();
            } else {
                execStmt(s, layerScope);
                continue;
            }
            ScriptValue val = eval(valueExpr, layerScope);
            switch (propName.toLowerCase(Locale.ROOT)) {
                case "color", "face_color" -> color = ScriptValue.parseColor(val, s.line(), s.column());
                case "hollow" -> hollow = val.isTruthy();
                case "opacity", "alpha" -> opacity = Math.clamp(val.asNumber(s.line(), s.column()), 0.0, 1.0);
                case "x", "position.x", "offset_x" -> ox = val.asNumber(s.line(), s.column());
                case "y", "position.y", "offset_y" -> oy = val.asNumber(s.line(), s.column());
                case "z", "position.z", "offset_z", "depth" -> oz = val.asNumber(s.line(), s.column());
                case "scale" -> scale = val.asNumber(s.line(), s.column());
                case "rotation.z", "rotation_z", "rotation", "rot_z" -> rotZ = val.asNumber(s.line(), s.column());
                case "animation_delay", "delay" -> animDelay = val.asNumber(s.line(), s.column());
                case "blur" -> blur = Math.clamp(val.asNumber(s.line(), s.column()), 0.0, 2.0);
                case "glow", "emissive" -> glow = Math.clamp(val.asNumber(s.line(), s.column()), 0.0, 1.0);
                default -> layerScope.setVar(propName, val, sandbox, s.line(), s.column());
            }
        }
        var spec = new dev.relaylyrics.client.studio.graphics.GraphicElements.LayerSpec(
                layerBlock.name(), color, hollow, opacity, ox, oy, oz, scale, rotZ, animDelay, blur, glow);
        var baseVis = self().visuals == null
                ? dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals.EMPTY
                : self().visuals;
        self().visuals = baseVis.merge(new dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals(
                null, List.of(), null, null, null, null, 0.0, List.of(spec)));
    }

    private void assignProperty(String target, String prop, ScriptValue val, Scope scope, int line, int col) {
        if ("line".equals(target)) {
            assignDirective(syncDirectives.line, prop, val, line, col);
            return;
        }
        ScriptValue varVal = scope.get(target);
        if (varVal instanceof ScriptValue.SyncNodeVal sn) {
            var dir = "segment".equals(sn.kind())
                    ? syncDirectives.segment(sn.wordIndex(), sn.nodeIndex())
                    : syncDirectives.character(sn.wordIndex(), sn.nodeIndex());
            assignDirective(dir, prop, val, line, col);
            return;
        }
        if (varVal instanceof ScriptValue.WordRefVal wr && wr.exists()) {
            assignDirective(syncDirectives.word(wr.wordIndex()), prop, val, line, col);
            return;
        }
        if ("scene".equals(target) || "world_config".equals(target) || "config".equals(target)) {
            assignSceneProperty(prop, val, line, col);
            return;
        }
        if ("world".equals(target)) {
            return;
        }
        if (!"word".equals(target)) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.RUNTIME, line, col,
                    "Objeto '" + target + "' é somente leitura");
        }
        WordLayoutState w = self();
        switch (prop) {
            case "animation" -> syncDirectives.word(w.index).animation = val.asString();
            case "direction" -> syncDirectives.word(w.index).direction = val.asString();
            case "delay" -> syncDirectives.word(w.index).delaySec = Math.clamp(val.asNumber(line, col), 0.0, 5.0);
            case "stagger" -> syncDirectives.word(w.index).staggerSec = Math.clamp(val.asNumber(line, col), 0.0, 2.0);
            case "fill_style" -> syncDirectives.word(w.index).fillStyle = val.asString();
            case "scale" -> {
                double rawScale = val.asNumber(line, col);
                // Unified scale: values <= 6.0 are normalized multipliers (1.0 = 20 font units),
                // while values > 6.0 remain backwards-compatible font units (20 = 1.0x).
                double units = rawScale <= 6.0 ? rawScale * WordLayoutState.DEFAULT_SCALE_UNITS : rawScale;
                w.scale = Math.clamp(units, 2.0, 120.0);
                w.scaleExplicit = true;
            }
            case "scale_factor" -> {
                w.scale = Math.clamp(val.asNumber(line, col) * WordLayoutState.DEFAULT_SCALE_UNITS, 2.0, 120.0);
                w.scaleExplicit = true;
            }
            case "font_size" -> {
                w.scale = Math.clamp(val.asNumber(line, col), 2.0, 120.0);
                w.scaleExplicit = true;
            }
            case "scale.x", "scale_x" -> w.scaleX = Math.clamp(val.asNumber(line, col), 0.05, 6.0);
            case "scale.y", "scale_y" -> w.scaleY = Math.clamp(val.asNumber(line, col), 0.05, 6.0);
            case "scale.z", "scale_z" -> w.scaleZ = Math.clamp(val.asNumber(line, col), 0.05, 6.0);
            case "x", "position.x", "offset_x" -> {
                if (pass == PhraseCompositionSolver.Pass.POSITIONING) {
                    w.trySetPosition(val.asNumber(line, col), w.y, w.z, w.priority);
                }
            }
            case "y", "position.y", "offset_y" -> {
                if (pass == PhraseCompositionSolver.Pass.POSITIONING) {
                    w.trySetPosition(w.x, val.asNumber(line, col), w.z, w.priority);
                }
            }
            case "z", "position.z", "depth", "offset_z" -> {
                if (pass == PhraseCompositionSolver.Pass.POSITIONING) {
                    w.trySetPosition(w.x, w.y, val.asNumber(line, col), w.priority);
                }
            }
            case "position" -> {
                if (pass == PhraseCompositionSolver.Pass.POSITIONING) {
                    double[] vec = parseVec3(val, w.z, line, col);
                    w.trySetPosition(vec[0], vec[1], vec[2], w.priority);
                }
            }
            case "rot_x", "rotation_x", "rotation.x" -> {
                w.rotX = Math.clamp(val.asNumber(line, col), -360.0, 360.0);
                w.rotExplicit = true;
            }
            case "rot_y", "rotation_y", "rotation.y" -> {
                w.rotY = Math.clamp(val.asNumber(line, col), -360.0, 360.0);
                w.rotExplicit = true;
            }
            case "rot_z", "rotation_z", "rotation.z" -> {
                w.rotZ = Math.clamp(val.asNumber(line, col), -360.0, 360.0);
                w.rotExplicit = true;
            }
            case "rotation" -> {
                if (val instanceof ScriptValue.Num n) {
                    w.rotZ = Math.clamp(n.value(), -360.0, 360.0);
                } else {
                    double[] vec = parseVec3(val, 0.0, line, col);
                    w.rotX = Math.clamp(vec[0], -360.0, 360.0);
                    w.rotY = Math.clamp(vec[1], -360.0, 360.0);
                    w.rotZ = Math.clamp(vec[2], -360.0, 360.0);
                }
                w.rotExplicit = true;
            }
            case "spacing" -> w.spacing = Math.clamp(val.asNumber(line, col), 0.0, 4.0);
            case "char_spacing", "letter_spacing", "tracking" -> w.charSpacing = Math.clamp(val.asNumber(line, col), -4.0, 8.0);
            case "anchor" -> {
                if (val instanceof ScriptValue.Str s) {
                    w.anchor = s.value().strip().toLowerCase(Locale.ROOT);
                } else {
                    double[] vec = parseVec3(val, 0.0, line, col);
                    w.anchorX = Math.clamp(vec[0], -2.0, 2.0);
                    w.anchorY = Math.clamp(vec[1], -2.0, 2.0);
                }
            }
            case "anchor.x", "anchor_x" -> w.anchorX = Math.clamp(val.asNumber(line, col), -2.0, 2.0);
            case "anchor.y", "anchor_y" -> w.anchorY = Math.clamp(val.asNumber(line, col), -2.0, 2.0);
            case "skew.x", "skew_x" -> w.skewX = Math.clamp(val.asNumber(line, col), -45.0, 45.0);
            case "skew.y", "skew_y" -> w.skewY = Math.clamp(val.asNumber(line, col), -45.0, 45.0);
            case "skew" -> {
                double[] vec = parseVec3(val, 0.0, line, col);
                w.skewX = Math.clamp(vec[0], -45.0, 45.0);
                w.skewY = Math.clamp(vec[1], -45.0, 45.0);
            }
            case "text_case" -> w.textCase = val.asString().strip().toLowerCase(Locale.ROOT);
            case "uppercase" -> w.textCase = val.isTruthy() ? "upper" : "";
            case "lowercase" -> w.textCase = val.isTruthy() ? "lower" : "";
            case "font", "font_family" -> w.fontFamily = val.asString().strip();
            case "font_weight", "weight" -> w.fontWeight = (int) Math.clamp(Math.round(val.asNumber(line, col)), 100, 900);
            case "outline" -> w.outline = val.isTruthy();
            case "outline_color" -> w.outlineColor = ScriptValue.parseColor(val, line, col);
            case "outline_width" -> w.outlineWidth = Math.clamp(val.asNumber(line, col), 0.1, 6.0);
            case "fill", "fill_enabled" -> w.fillEnabled = val.isTruthy();
            case "hollow" -> { w.hollow = val.isTruthy(); w.fillEnabled = !w.hollow; if (w.hollow) w.outline = true; }
            case "gradient", "gradient_end" -> w.gradientEnd = ScriptValue.parseColor(val, line, col);
            case "shadow" -> w.shadow = val.isTruthy();
            case "shadow_color" -> w.shadowColor = ScriptValue.parseColor(val, line, col);
            case "shadow_offset_x" -> w.shadowOffsetX = Math.clamp(val.asNumber(line, col), -8.0, 8.0);
            case "shadow_offset_y" -> w.shadowOffsetY = Math.clamp(val.asNumber(line, col), -8.0, 8.0);
            case "shadow_offset" -> {
                double[] vec = parseVec3(val, 0.0, line, col);
                w.shadowOffsetX = Math.clamp(vec[0], -8.0, 8.0);
                w.shadowOffsetY = Math.clamp(vec[1], -8.0, 8.0);
            }
            case "shadow_blur" -> w.shadowBlur = Math.clamp(val.asNumber(line, col), 0.0, 2.0);
            case "shadow_opacity" -> w.shadowOpacity = Math.clamp(val.asNumber(line, col), 0.0, 1.0);
            case "shadow_spread" -> w.shadowSpread = Math.clamp(val.asNumber(line, col), 0.0, 1.0);
            case "bloom_radius" -> w.bloomRadius = Math.clamp(val.asNumber(line, col), 0.0, 2.0);
            case "bloom_intensity", "bloom" -> w.bloomIntensity = Math.clamp(val.asNumber(line, col), 0.0, 2.0);
            case "blur" -> w.blur = Math.clamp(val.asNumber(line, col), 0.0, 2.0);
            case "volumetric" -> sceneBuilder.renderMode = val.isTruthy() ? "3d" : "2d";
            case "mode", "render_mode" -> sceneBuilder.renderMode = normalizeRenderMode(val.asString());
            case "fixed_2d" -> sceneBuilder.renderMode = val.isTruthy() ? "2d_fixed" : "3d";
            case "extrude_depth" -> sceneBuilder.extrudeDepth = Math.clamp(val.asNumber(line, col), 0.0, 1.0);
            case "side_color" -> sceneBuilder.sideColor = ScriptValue.parseColor(val, line, col);
            case "spawn_near", "near_player" -> sceneBuilder.spawnNear = val.isTruthy();
            case "see_through", "through_walls" -> sceneBuilder.seeThrough = val.isTruthy();
            case "layout_mode" -> w.layoutMode = val.asString().strip().toLowerCase(Locale.ROOT);
            case "align" -> w.align = val.asString().strip().toLowerCase(Locale.ROOT);
            case "group" -> w.group = val.asString();
            case "priority" -> w.priority = (int) Math.round(val.asNumber(line, col));
            case "avoid_overlap" -> w.avoidOverlap = val.isTruthy();
            case "color" -> w.faceColor = ScriptValue.parseColor(val, line, col);
            case "opacity" -> w.opacity = Math.clamp(val.asNumber(line, col), 0.0, 1.0);
            case "bold" -> w.bold = val.isTruthy();
            case "italic" -> w.italic = val.isTruthy();
            case "underline" -> w.underline = val.isTruthy();
            case "strikethrough" -> w.strikethrough = val.isTruthy();
            case "obfuscated" -> w.obfuscated = val.isTruthy();
            case "glow" -> w.emissive = val.isTruthy() ? 1.0 : 0.0;
            case "emissive" -> w.emissive = Math.clamp(val.asNumber(line, col), 0.0, 1.0);
            case "ambient_light" -> w.ambientLight = Math.clamp(val.asNumber(line, col), 0.0, 1.0);
            case "light_blend" -> w.lightBlend = Math.clamp(val.asNumber(line, col), 0.0, 1.0);
            default -> throw new LyricaScriptException(
                    LyricaScriptException.Kind.RUNTIME, line, col,
                    "Propriedade '" + prop + "' não pode ser modificada em 'word'");
        }
    }

    private void assignSceneProperty(String prop, ScriptValue val, int line, int col) {
        GroundScriptValidation.validate(prop,val,line,col,LyricaScriptException.Kind.RUNTIME);
        switch (prop.strip().toLowerCase(Locale.ROOT)) {
            case "mode", "render_mode" -> sceneBuilder.renderMode = normalizeRenderMode(val.asString());
            case "fixed_2d" -> sceneBuilder.renderMode = val.isTruthy() ? "2d_fixed" : "3d";
            case "volumetric", "thickness_3d" -> {
                boolean v = val.isTruthy();
                if (!v && !"2d_fixed".equals(sceneBuilder.renderMode)) sceneBuilder.renderMode = "2d";
                else if (v) sceneBuilder.renderMode = "3d";
            }
            case "spawn_near", "near_player" -> sceneBuilder.spawnNear = val.isTruthy();
            case "see_through", "through_walls" -> sceneBuilder.seeThrough = val.isTruthy();
            case "motion" -> {
                try {
                    sceneBuilder.playerMotion = dev.relaylyrics.client.studio.StudioPlayerMotion.parseMode(val.asString());
                } catch (IllegalArgumentException invalid) {
                    throw new LyricaScriptException(LyricaScriptException.Kind.RUNTIME, line, col,
                            "scene.motion: use world, follow, orbit, circle ou camera_follow");
                }
            }
            case "compose" -> sceneBuilder.compose = val.isTruthy();
            case "motion_radius" -> sceneBuilder.motionRadius = val.asNumber(line, col);
            case "motion_height" -> sceneBuilder.motionHeight = val.asNumber(line, col);
            case "motion_speed" -> sceneBuilder.motionSpeed = val.asNumber(line, col);
            case "motion_phase" -> sceneBuilder.motionPhase = val.asNumber(line, col);
            case "motion_spread" -> sceneBuilder.motionSpread = val.asNumber(line, col);
            case "follow_yaw" -> sceneBuilder.followYaw = val.isTruthy();
            case "follow_pitch" -> sceneBuilder.followPitch = val.isTruthy();
            case "billboard" -> sceneBuilder.billboard = val.isTruthy();
            case "bevel" -> sceneBuilder.bevel = val.isTruthy();
            case "wiggle_amplitude" -> sceneBuilder.wiggleAmplitude = val.asNumber(line, col);
            case "wiggle_frequency" -> sceneBuilder.wiggleFrequency = val.asNumber(line, col);
            case "follow_smoothing" -> sceneBuilder.followSmoothing = val.asNumber(line, col);
            case "screen_anchor" -> {
                if (val instanceof ScriptValue.Vec3Val v) {
                    sceneBuilder.screenAnchorX = Math.clamp(v.x(), 0.05, 0.95);
                    sceneBuilder.screenAnchorY = Math.clamp(v.y(), 0.05, 0.95);
                } else if (val instanceof ScriptValue.ListVal list && list.elements().size() >= 2) {
                    sceneBuilder.screenAnchorX = Math.clamp(list.elements().get(0).asNumber(line, col), 0.05, 0.95);
                    sceneBuilder.screenAnchorY = Math.clamp(list.elements().get(1).asNumber(line, col), 0.05, 0.95);
                } else {
                    throw new LyricaScriptException(LyricaScriptException.Kind.RUNTIME, line, col,
                            "scene.screen_anchor requer vec(x, y) ou [x, y]");
                }
            }
            case "screen_anchor_x" -> sceneBuilder.screenAnchorX = Math.clamp(val.asNumber(line, col), 0.05, 0.95);
            case "screen_anchor_y" -> sceneBuilder.screenAnchorY = Math.clamp(val.asNumber(line, col), 0.05, 0.95);
            case "parallax" -> sceneBuilder.parallax = Math.clamp(val.asNumber(line, col), -1.0, 1.0);
            case "constant_screen_size" -> sceneBuilder.constantScreenSize = val.isTruthy();
            case "camera_deadzone" -> sceneBuilder.cameraDeadzone = Math.clamp(val.asNumber(line, col), 0.0, 45.0);
            case "distance" -> {
                double d = Math.clamp(val.asNumber(line, col), 1.5, 256.0);
                sceneBuilder.distance = d;
                sceneBuilder.distanceMin = d;
                sceneBuilder.distanceMax = Math.max(d + 2.0, d);
            }
            case "distance_min", "min_distance" -> sceneBuilder.distanceMin = Math.clamp(val.asNumber(line, col), 1.5, 256.0);
            case "distance_max", "max_distance" -> sceneBuilder.distanceMax = Math.clamp(val.asNumber(line, col), 2.0, 256.0);
            case "ground_physics" -> sceneBuilder.groundPhysics = val.isTruthy();
            case "fall_unit" -> {
                sceneBuilder.fallUnit = dev.relaylyrics.client.studio.StudioGroundPhysics.Unit.parse(val.asString());
                if (sceneBuilder.fallUnit == null) throw new LyricaScriptException(LyricaScriptException.Kind.RUNTIME, line, col,
                        "scene.fall_unit: character, word, chunk ou phrase");
            }
            case "fall_height" -> sceneBuilder.fallHeight = val.asNumber(line, col);
            case "impact_bounce" -> sceneBuilder.impactBounce = val.asNumber(line, col);
            case "impact_squash" -> sceneBuilder.impactSquash = val.asNumber(line, col);
            case "gravity" -> sceneBuilder.gravity = val.asNumber(line, col);
            case "fall_duration" -> sceneBuilder.fallDuration = val.asNumber(line, col);
            case "impact_shadow" -> sceneBuilder.impactShadow = val.isTruthy();
            case "ground_terrain" -> sceneBuilder.groundTerrain = val.isTruthy();
            case "impact_particles" -> sceneBuilder.impactParticles = val.isTruthy();
            case "impact_wave" -> sceneBuilder.impactWave = val.isTruthy();
            case "ground_tilt" -> sceneBuilder.groundTilt = val.asNumber(line, col);
            case "ground_offset" -> sceneBuilder.groundOffset = val.asNumber(line, col);
            case "ground_orientation" -> {
                String orientation = val.asString().strip().toLowerCase(Locale.ROOT);
                sceneBuilder.groundTilt = switch (orientation) {
                    case "vertical", "standing" -> 0.0;
                    case "horizontal", "flat" -> 90.0;
                    default -> throw new LyricaScriptException(LyricaScriptException.Kind.RUNTIME, line, col,
                            "scene.ground_orientation: vertical ou horizontal; use ground_tilt para angulos");
                };
            }
            case "grouping" -> {
                sceneBuilder.grouping = dev.relaylyrics.client.studio.StudioWorldPlacement.Grouping.parse(val.asString().strip());
                if (sceneBuilder.grouping == null) throw new LyricaScriptException(LyricaScriptException.Kind.RUNTIME, line, col,
                        "scene.grouping: adaptive, word, short, medium ou full");
            }
            case "position" -> {
                String position = val.asString().strip().toLowerCase(Locale.ROOT);
                sceneBuilder.ground = dev.relaylyrics.client.studio.StudioWorldPlacement.Ground.parse(position);
                sceneBuilder.position = switch (position) {
                    case "around", "ao_redor" -> dev.relaylyrics.client.music.WorldLyricsSpace.Position.AROUND;
                    case "sky", "ceu", "céu" -> dev.relaylyrics.client.music.WorldLyricsSpace.Position.SKY;
                    default -> dev.relaylyrics.client.music.WorldLyricsSpace.Position.ADAPTIVE;
                };
            }
            case "style" -> sceneBuilder.style = switch (val.asString().strip().toLowerCase(Locale.ROOT)) {
                case "sculpted", "esculpido" -> dev.relaylyrics.client.music.WorldLyricsExperience.Style.SCULPTED;
                case "minimal", "minimalista" -> dev.relaylyrics.client.music.WorldLyricsExperience.Style.MINIMAL;
                default -> dev.relaylyrics.client.music.WorldLyricsExperience.Style.SPICY;
            };
            case "reveal", "entrance" -> {
                var mode = val.asString().strip().toLowerCase(Locale.ROOT);
                sceneBuilder.studioReveal = dev.relaylyrics.client.studio.StudioReveal.fromScript(mode);
                sceneBuilder.reveal = switch (mode) {
                    case "word", "word_by_word", "palavra" -> dev.relaylyrics.client.music.WorldLyricsPresentation.Reveal.WORD_BY_WORD;
                    case "whole_line", "whole_phrase" -> dev.relaylyrics.client.music.WorldLyricsPresentation.Reveal.WHOLE_LINE;
                    case "line", "reading_line", "frase" -> dev.relaylyrics.client.music.WorldLyricsPresentation.Reveal.READING_LINE;
                    default -> dev.relaylyrics.client.music.WorldLyricsPresentation.Reveal.PHRASE_AND_WORD;
                };
            }
            case "sung_only" -> sceneBuilder.sungOnly = val.isTruthy();
            case "intensity" -> sceneBuilder.intensity = switch (val.asString().strip().toLowerCase(Locale.ROOT)) {
                case "balanced", "equilibrada" -> dev.relaylyrics.client.music.WorldLyricsPresentation.Intensity.BALANCED;
                case "expressive", "expressiva", "intense" -> dev.relaylyrics.client.music.WorldLyricsPresentation.Intensity.EXPRESSIVE;
                default -> dev.relaylyrics.client.music.WorldLyricsPresentation.Intensity.DISCREET;
            };
            case "world_size", "size" -> {
                double s = val.asNumber(line, col);
                sceneBuilder.worldSize = Math.clamp(s > 10.0 ? s / 100.0 : s, 0.2, 4.0);
            }
            case "reposition", "auto_reposition" -> sceneBuilder.reposition = val.isTruthy();
            case "cinematic" -> sceneBuilder.cinematic = val.isTruthy();
            case "luminance", "light_intensity" -> sceneBuilder.luminance = (int) Math.clamp(Math.round(val.asNumber(line, col)), 0, 15);
            case "terrain_light", "dynamic_light" -> sceneBuilder.terrainLight = val.isTruthy();
            case "quality" -> sceneBuilder.quality = switch (val.asString().strip().toLowerCase(Locale.ROOT)) {
                case "low", "baixa" -> dev.relaylyrics.client.music.WorldLyricsDirector.Quality.LOW;
                case "high", "alta" -> dev.relaylyrics.client.music.WorldLyricsDirector.Quality.HIGH;
                default -> dev.relaylyrics.client.music.WorldLyricsDirector.Quality.MEDIUM;
            };
            case "font", "font_family" -> sceneBuilder.fontFamily = val.asString().strip();
            case "text_case" -> sceneBuilder.textCase = val.asString().strip().toLowerCase(Locale.ROOT);
            case "uppercase" -> sceneBuilder.textCase = val.isTruthy() ? "upper" : "none";
            case "lowercase" -> sceneBuilder.textCase = val.isTruthy() ? "lower" : "none";
            case "depth", "extrude_depth" -> sceneBuilder.extrudeDepth = Math.clamp(val.asNumber(line, col), 0.0, 1.0);
            case "color", "face_color" -> sceneBuilder.faceColor = ScriptValue.parseColor(val, line, col);
            case "side_color" -> sceneBuilder.sideColor = ScriptValue.parseColor(val, line, col);
            case "outline" -> sceneBuilder.outline = val.isTruthy();
            case "outline_color" -> sceneBuilder.outlineColor = ScriptValue.parseColor(val, line, col);
            case "outline_width" -> sceneBuilder.outlineWidth = Math.clamp(val.asNumber(line, col), 0.1, 6.0);
            case "animation_strength", "animation_intensity" -> {
                double s = val.asNumber(line, col);
                sceneBuilder.animationStrength = Math.clamp(s > 10.0 ? s / 100.0 : s, 0.0, 3.0);
            }
            case "transition_speed", "animation_speed" -> {
                double s = val.asNumber(line, col);
                sceneBuilder.transitionSpeed = Math.clamp(s > 10.0 ? s / 100.0 : s, 0.2, 3.0);
            }
            case "ambient_light", "side_light", "world_light" -> sceneBuilder.ambientLight = val.isTruthy();
            case "shadow" -> sceneBuilder.shadow = val.isTruthy();
            case "shadow_color" -> sceneBuilder.shadowColor = ScriptValue.parseColor(val, line, col);
            case "shadow_offset_x" -> sceneBuilder.shadowOffsetX = Math.clamp(val.asNumber(line, col), -8.0, 8.0);
            case "shadow_offset_y" -> sceneBuilder.shadowOffsetY = Math.clamp(val.asNumber(line, col), -8.0, 8.0);
            case "shadow_offset" -> {
                double[] vec = parseVec3(val, 0.0, line, col);
                sceneBuilder.shadowOffsetX = Math.clamp(vec[0], -8.0, 8.0);
                sceneBuilder.shadowOffsetY = Math.clamp(vec[1], -8.0, 8.0);
            }
            default -> throw new LyricaScriptException(
                    LyricaScriptException.Kind.RUNTIME, line, col,
                    "Propriedade '" + prop + "' não pode ser modificada em 'scene'");
        }
    }

    private static String normalizeRenderMode(String raw) {
        if (raw == null) return "3d";
        return switch (raw.strip().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_')) {
            case "2d_fixed", "2dfixed", "fixed_2d", "fixed", "hud" -> "2d_fixed";
            case "2d", "flat" -> "2d";
            default -> "3d";
        };
    }

    private static double[] parseVec3(ScriptValue val, double defaultZ, int line, int col) {
        if (val instanceof ScriptValue.Vec3Val v) {
            return new double[]{ v.x(), v.y(), v.z() };
        }
        if (val instanceof ScriptValue.ListVal list) {
            if (list.elements().size() == 2) {
                return new double[]{
                        list.elements().get(0).asNumber(line, col),
                        list.elements().get(1).asNumber(line, col),
                        defaultZ
                };
            }
            if (list.elements().size() == 3) {
                return new double[]{
                        list.elements().get(0).asNumber(line, col),
                        list.elements().get(1).asNumber(line, col),
                        list.elements().get(2).asNumber(line, col)
                };
            }
        }
        throw new LyricaScriptException(
                LyricaScriptException.Kind.RUNTIME, line, col,
                "Esperado vec(x, y, z) ou lista [x, y], encontrado " + val.typeName());
    }

    private ScriptValue eval(ScriptAst.Expr expr, Scope scope) {
        sandbox.step(expr.line(), expr.column());
        return switch (expr) {
            case ScriptAst.LiteralExpr lit -> lit.value();
            case ScriptAst.VarExpr var -> resolveVar(var, scope);
            case ScriptAst.ListExpr listExpr -> {
                sandbox.checkListSize(listExpr.elements().size(), listExpr.line(), listExpr.column());
                List<ScriptValue> items = new ArrayList<>(listExpr.elements().size());
                for (ScriptAst.Expr el : listExpr.elements()) {
                    items.add(eval(el, scope));
                }
                yield new ScriptValue.ListVal(items);
            }
            case ScriptAst.IndexExpr idxExpr -> evalIndex(idxExpr, scope);
            case ScriptAst.PropExpr propExpr -> evalProperty(propExpr, scope);
            case ScriptAst.UnaryExpr unary -> evalUnary(unary, scope);
            case ScriptAst.BinaryExpr bin -> evalBinary(bin, scope);
            case ScriptAst.CallExpr call -> evalCall(call, scope);
            case ScriptAst.MethodCallExpr mcall -> evalMethodCall(mcall, scope);
        };
    }

    private ScriptValue resolveVar(ScriptAst.VarExpr var, Scope scope) {
        ScriptValue found = scope.get(var.name());
        if (found != null) return found;
        return switch (var.name()) {
            case "word" -> new ScriptValue.WordRefVal(currentIndex);
            case "previous" -> currentIndex > 0
                    ? new ScriptValue.WordRefVal(currentIndex - 1)
                    : ScriptValue.WordRefVal.EMPTY;
            case "next" -> currentIndex + 1 < states.size()
                    ? new ScriptValue.WordRefVal(currentIndex + 1)
                    : ScriptValue.WordRefVal.EMPTY;
            case "words" -> allWordsList();
            case "index" -> new ScriptValue.Num(currentIndex);
            case "total" -> new ScriptValue.Num(states.size());
            case "time" -> new ScriptValue.Num(phrase.songTimeMillis() / 1000.0);
            case "delta_time" -> new ScriptValue.Num(0.0);
            case "age" -> {
                WordLayoutState cur = self();
                yield new ScriptValue.Num(Math.max(0.0, (phrase.songTimeMillis() - cur.startMillis) / 1000.0));
            }
            case "progress" -> {
                WordLayoutState cur = self();
                long dur = Math.max(1L, cur.endMillis - cur.startMillis);
                yield new ScriptValue.Num(Math.clamp((phrase.songTimeMillis() - cur.startMillis) / (double) dur, 0.0, 1.0));
            }
            case "base_value", "value" -> new ScriptValue.Num(0.0);
            case "beat_available" -> ScriptValue.Bool.of(phrase != null && phrase.music().hasBeat());
            case "audio_available" -> ScriptValue.Bool.of(phrase != null && phrase.music().hasAudio());
            case "line", "phrase", "group", "char", "previous_line", "next_line", "song", "world", "player", "camera" -> throw new LyricaScriptException(
                    LyricaScriptException.Kind.RUNTIME, var.line(), var.column(),
                    "Contexto '" + var.name() + "' deve ser acessado via propriedade ou método (ex: " + var.name() + ".light)");
            default -> throw new LyricaScriptException(
                    LyricaScriptException.Kind.RUNTIME, var.line(), var.column(),
                    "Variável não definida: '" + var.name() + "'");
        };
    }

    private ScriptValue.ListVal allWordsList() {
        List<ScriptValue> refs = new ArrayList<>(states.size());
        for (int i = 0; i < states.size(); i++) {
            refs.add(new ScriptValue.WordRefVal(i));
        }
        return new ScriptValue.ListVal(refs);
    }

    private ScriptValue evalIndex(ScriptAst.IndexExpr expr, Scope scope) {
        ScriptValue target = eval(expr.target(), scope);
        int rawIndex = (int) Math.floor(eval(expr.index(), scope).asNumber(expr.line(), expr.column()));
        if (target instanceof ScriptValue.ListVal list) {
            int size = list.elements().size();
            int index = rawIndex < 0 ? size + rawIndex : rawIndex;
            if (index < 0 || index >= size) {
                throw new LyricaScriptException(
                        LyricaScriptException.Kind.RUNTIME, expr.line(), expr.column(),
                        "Índice " + rawIndex + " fora dos limites da lista (tamanho " + size + ")");
            }
            return list.elements().get(index);
        }
        if (target instanceof ScriptValue.Str str) {
            String s = str.value();
            int size = s.length();
            int index = rawIndex < 0 ? size + rawIndex : rawIndex;
            if (index < 0 || index >= size) {
                throw new LyricaScriptException(
                        LyricaScriptException.Kind.RUNTIME, expr.line(), expr.column(),
                        "Índice " + rawIndex + " fora dos limites do texto (tamanho " + size + ")");
            }
            return new ScriptValue.Str(String.valueOf(s.charAt(index)));
        }
        if (target instanceof ScriptValue.Vec3Val vec) {
            int index = rawIndex < 0 ? 3 + rawIndex : rawIndex;
            return switch (index) {
                case 0 -> new ScriptValue.Num(vec.x());
                case 1 -> new ScriptValue.Num(vec.y());
                case 2 -> new ScriptValue.Num(vec.z());
                default -> throw new LyricaScriptException(
                        LyricaScriptException.Kind.RUNTIME, expr.line(), expr.column(),
                        "Índice de vetor fora dos limites: " + rawIndex);
            };
        }
        throw new LyricaScriptException(
                LyricaScriptException.Kind.RUNTIME, expr.line(), expr.column(),
                "Indexação não suportada para tipo " + target.typeName());
    }

    private ScriptValue evalProperty(ScriptAst.PropExpr expr, Scope scope) {
        if (expr.target() instanceof ScriptAst.VarExpr var) {
            if ("line".equals(var.name()) || "phrase".equals(var.name())) return readLineProperty(expr.property(), expr.line(), expr.column());
            if ("group".equals(var.name())) return readGroupProperty(expr.property(), expr.line(), expr.column());
            if ("char".equals(var.name())) return readActiveCharProperty(expr.property(), expr.line(), expr.column());
            if ("previous_line".equals(var.name()) || "next_line".equals(var.name())) {
                return readAdjacentLineProperty(expr.property());
            }
            if ("song".equals(var.name())) return readSongProperty(expr.property(), expr.line(), expr.column());
            if ("world".equals(var.name())) return readWorldProperty(expr.property(), expr.line(), expr.column());
            if ("player".equals(var.name())) return readPlayerProperty(expr.property(), expr.line(), expr.column());
            if ("camera".equals(var.name())) return readCameraProperty(expr.property(), expr.line(), expr.column());
        }
        ScriptValue target = eval(expr.target(), scope);
        if (target instanceof ScriptValue.WordRefVal ref) {
            return readWordRefProperty(ref, expr.property(), expr.line(), expr.column());
        }
        if (target instanceof ScriptValue.BlockVal blockVal) {
            return readBlockProperty(blockVal.block(), expr.property(), expr.line(), expr.column());
        }
        if (target instanceof ScriptValue.SurfaceVal surfVal) {
            return readSurfaceProperty(surfVal, expr.property(), expr.line(), expr.column());
        }
        if (target instanceof ScriptValue.SyncNodeVal sn) {
            return readSyncNodeProperty(sn, expr.property(), expr.line(), expr.column());
        }
        if (target instanceof ScriptValue.Vec3Val vec) {
            return switch (expr.property()) {
                case "x" -> new ScriptValue.Num(vec.x());
                case "y" -> new ScriptValue.Num(vec.y());
                case "z" -> new ScriptValue.Num(vec.z());
                default -> throw unknownProp("vec3", expr.property(), expr.line(), expr.column());
            };
        }
        if (target instanceof ScriptValue.BoundsVal bVal) {
            WordBounds b = bVal.bounds();
            return switch (expr.property()) {
                case "min_x" -> new ScriptValue.Num(b.minX());
                case "max_x" -> new ScriptValue.Num(b.maxX());
                case "min_y" -> new ScriptValue.Num(b.minY());
                case "max_y" -> new ScriptValue.Num(b.maxY());
                case "min_z" -> new ScriptValue.Num(b.minZ());
                case "max_z" -> new ScriptValue.Num(b.maxZ());
                case "width" -> new ScriptValue.Num(b.width());
                case "height" -> new ScriptValue.Num(b.height());
                case "depth" -> new ScriptValue.Num(b.depth());
                case "center_x" -> new ScriptValue.Num(b.centerX());
                case "center_y" -> new ScriptValue.Num(b.centerY());
                case "center_z" -> new ScriptValue.Num(b.centerZ());
                default -> throw unknownProp("bounds", expr.property(), expr.line(), expr.column());
            };
        }
        if ("length".equals(expr.property())) {
            if (target instanceof ScriptValue.Str s) return new ScriptValue.Num(s.value().length());
            if (target instanceof ScriptValue.ListVal l) return new ScriptValue.Num(l.elements().size());
        }
        throw new LyricaScriptException(
                LyricaScriptException.Kind.RUNTIME, expr.line(), expr.column(),
                "Propriedade '" + expr.property() + "' desconhecida em " + target.typeName());
    }

    private void assignDirective(
            dev.relaylyrics.client.studio.sync.SyncDirectives.ElementDirective dir,
            String prop,
            ScriptValue val,
            int line,
            int col) {
        switch (prop) {
            case "animation" -> dir.animation = val.asString();
            case "direction" -> dir.direction = val.asString();
            case "delay" -> dir.delaySec = Math.clamp(val.asNumber(line, col), 0.0, 5.0);
            case "stagger" -> dir.staggerSec = Math.clamp(val.asNumber(line, col), 0.0, 2.0);
            case "fill_style" -> dir.fillStyle = val.asString();
            case "distribute" -> dir.distributeMode = val.asString();
            case "spread" -> dir.distributeSpread = val.asNumber(line, col);
            case "group" -> dir.groupName = val.asString();
            case "x", "position.x", "offset_x" -> dir.offsetX = val.asNumber(line, col);
            case "y", "position.y", "offset_y" -> dir.offsetY = val.asNumber(line, col);
            case "z", "position.z", "offset_z" -> dir.offsetZ = val.asNumber(line, col);
            case "scale" -> dir.scale = val.asNumber(line, col);
            case "rotation", "rotation.z" -> dir.rotationZ = val.asNumber(line, col);
            case "opacity", "alpha" -> dir.opacity = Math.clamp(val.asNumber(line, col), 0.0, 1.0);
            case "color" -> dir.color = ScriptValue.parseColor(val, line, col);
            case "glow", "emissive" -> dir.glow = val instanceof ScriptValue.Bool b ? (b.value() ? 1.0 : 0.0) : val.asNumber(line, col);
            default -> throw unknownProp("sync_element", prop, line, col);
        }
    }

    private ScriptValue readSyncNodeProperty(ScriptValue.SyncNodeVal sn, String prop, int line, int col) {
        var timing = new dev.relaylyrics.client.studio.sync.SyncHierarchy.TimingInfo(sn.startMillis(), sn.endMillis(), sn.realTiming());
        return switch (prop) {
            case "text" -> new ScriptValue.Str(sn.text());
            case "index" -> new ScriptValue.Num(sn.nodeIndex());
            case "word_index" -> new ScriptValue.Num(sn.wordIndex());
            case "start" -> new ScriptValue.Num(sn.startMillis());
            case "end" -> new ScriptValue.Num(sn.endMillis());
            case "duration" -> new ScriptValue.Num(timing.durationMillis());
            case "progress" -> new ScriptValue.Num(timing.progress(phrase.songTimeMillis()));
            case "state" -> new ScriptValue.Str(timing.state(phrase.songTimeMillis()).id());
            case "has_real_timing" -> ScriptValue.Bool.of(timing.realTiming());
            case "is_estimated" -> ScriptValue.Bool.of(timing.isEstimated());
            default -> throw unknownProp(sn.kind(), prop, line, col);
        };
    }

    private dev.relaylyrics.client.studio.sync.SyncHierarchy.WordNode wordSyncNode(int wordIndex) {
        if (syncLine != null && wordIndex >= 0 && wordIndex < syncLine.words().size()) {
            return syncLine.words().get(wordIndex);
        }
        return new dev.relaylyrics.client.studio.sync.SyncHierarchy.WordNode(
                wordIndex, "", new dev.relaylyrics.client.studio.sync.SyncHierarchy.TimingInfo(0, 0, false), List.of(), List.of());
    }

    private ScriptValue.ListVal wordCharactersList(int wordIndex) {
        var wn = wordSyncNode(wordIndex);
        List<ScriptValue> out = new ArrayList<>(wn.characters().size());
        for (var ch : wn.characters()) {
            out.add(new ScriptValue.SyncNodeVal(
                    "character", ch.wordIndex(), ch.index(), ch.text(),
                    ch.timing().startMillis(), ch.timing().endMillis(), ch.timing().realTiming()));
        }
        return new ScriptValue.ListVal(out);
    }

    private ScriptValue.ListVal wordSegmentsList(int wordIndex) {
        var wn = wordSyncNode(wordIndex);
        List<ScriptValue> out = new ArrayList<>(wn.segments().size());
        for (var seg : wn.segments()) {
            out.add(new ScriptValue.SyncNodeVal(
                    "segment", seg.wordIndex(), seg.index(), seg.text(),
                    seg.timing().startMillis(), seg.timing().endMillis(), seg.timing().realTiming()));
        }
        return new ScriptValue.ListVal(out);
    }

    private static ScriptValue.ListVal chunkList(List<ScriptValue> items, int groupSize) {
        List<ScriptValue> groups = new ArrayList<>();
        for (int i = 0; i < items.size(); i += groupSize) {
            groups.add(new ScriptValue.ListVal(items.subList(i, Math.min(items.size(), i + groupSize))));
        }
        return new ScriptValue.ListVal(groups);
    }

    private ScriptValue readGroupProperty(String prop, int line, int col) {
        WordLayoutState cur = self();
        return switch (prop) {
            case "index" -> new ScriptValue.Num(cur.groupIndex);
            case "name" -> new ScriptValue.Str(cur.group);
            case "words" -> allWordsList();
            case "size", "word_count" -> new ScriptValue.Num(states.size());
            default -> throw unknownProp("group", prop, line, col);
        };
    }

    private ScriptValue readActiveCharProperty(String prop, int line, int col) {
        var chars = wordSyncNode(currentIndex).characters();
        if (chars.isEmpty()) return ScriptValue.NoneVal.NONE;
        return switch (prop) {
            case "count", "length" -> new ScriptValue.Num(chars.size());
            case "text" -> new ScriptValue.Str(chars.get(0).text());
            case "index" -> new ScriptValue.Num(0);
            default -> throw unknownProp("char", prop, line, col);
        };
    }

    private ScriptValue readAdjacentLineProperty(String prop) {
        return switch (prop) {
            case "exists" -> ScriptValue.Bool.FALSE;
            case "text" -> new ScriptValue.Str("");
            case "start", "end", "duration", "word_count" -> new ScriptValue.Num(0);
            default -> ScriptValue.NoneVal.NONE;
        };
    }

    private ScriptValue readWordRefProperty(ScriptValue.WordRefVal ref, String prop, int line, int col) {
        if (!ref.exists() || ref.wordIndex() >= states.size()) {
            return switch (prop) {
                case "exists", "rtl", "bold", "italic", "underline", "strikethrough", "obfuscated" -> ScriptValue.Bool.FALSE;
                case "text", "anchor", "align", "group" -> new ScriptValue.Str("");
                case "length", "start", "end", "duration", "progress", "x", "y", "z", "scale",
                     "width", "height", "base_width", "base_height", "rot_x", "rot_y", "rot_z",
                     "spacing", "priority", "opacity" -> new ScriptValue.Num(0);
                case "index", "word_index", "group_index" -> new ScriptValue.Num(-1);
                case "position", "rotation" -> new ScriptValue.Vec3Val(0, 0, 0);
                case "bounds" -> new ScriptValue.BoundsVal(WordBounds.EMPTY);
                case "color" -> ScriptValue.NoneVal.NONE;
                default -> throw unknownProp("word", prop, line, col);
            };
        }
        WordLayoutState w = states.get(ref.wordIndex());
        return switch (prop) {
            case "exists" -> ScriptValue.Bool.TRUE;
            case "landing_lift", "landing_impact", "landing_squash" -> {
                var g=phrase.line()==null?StudioContext.GroundContext.EMPTY:phrase.line().ground();
                var sample=g.wordMotion(phrase.songTimeMillis(),w.startMillis,w.endMillis);
                yield new ScriptValue.Num(switch(prop) {
                    case "landing_lift" -> sample.lift();
                    case "landing_impact" -> sample.impact();
                    default -> 1-sample.scaleY();
                });
            }
            case "text" -> new ScriptValue.Str(w.text);
            case "length" -> new ScriptValue.Num(w.text.length());
            case "index" -> new ScriptValue.Num(w.index);
            case "word_index" -> new ScriptValue.Num(w.wordIndex);
            case "group_index" -> new ScriptValue.Num(w.groupIndex);
            case "start" -> new ScriptValue.Num(w.startMillis);
            case "end" -> new ScriptValue.Num(w.endMillis);
            case "duration" -> new ScriptValue.Num(Math.max(0L, w.endMillis - w.startMillis));
            case "progress" -> {
                long dur = Math.max(0L, w.endMillis - w.startMillis);
                double p = dur <= 0 ? (phrase.songTimeMillis() >= w.startMillis ? 1.0 : 0.0)
                        : Math.clamp((phrase.songTimeMillis() - w.startMillis) / (double) dur, 0.0, 1.0);
                yield new ScriptValue.Num(p);
            }
            case "x" -> new ScriptValue.Num(w.x);
            case "y" -> new ScriptValue.Num(w.y);
            case "z" -> new ScriptValue.Num(w.z);
            case "position" -> new ScriptValue.Vec3Val(w.x, w.y, w.z);
            case "scale" -> new ScriptValue.Num(w.scale);
            case "width" -> new ScriptValue.Num(w.bounds().width());
            case "height" -> new ScriptValue.Num(w.bounds().height());
            case "base_width" -> new ScriptValue.Num(w.baseWidth);
            case "base_height" -> new ScriptValue.Num(w.baseHeight);
            case "bounds" -> new ScriptValue.BoundsVal(w.bounds());
            case "rot_x", "rotation_x" -> new ScriptValue.Num(w.rotX);
            case "rot_y", "rotation_y" -> new ScriptValue.Num(w.rotY);
            case "rot_z", "rotation_z" -> new ScriptValue.Num(w.rotZ);
            case "rotation" -> new ScriptValue.Vec3Val(w.rotX, w.rotY, w.rotZ);
            case "scale_factor" -> new ScriptValue.Num(w.scaleMultiplier());
            case "font_size" -> new ScriptValue.Num(w.scale);
            case "scale_x" -> new ScriptValue.Num(w.scaleX != null ? w.scaleX : 1.0);
            case "scale_y" -> new ScriptValue.Num(w.scaleY != null ? w.scaleY : 1.0);
            case "scale_z" -> new ScriptValue.Num(w.scaleZ != null ? w.scaleZ : 1.0);
            case "spacing" -> new ScriptValue.Num(w.spacing);
            case "char_spacing", "letter_spacing", "tracking" -> new ScriptValue.Num(w.charSpacing != null ? w.charSpacing : 0.0);
            case "anchor" -> new ScriptValue.Str(w.anchor);
            case "anchor_x" -> new ScriptValue.Num(w.anchorX != null ? w.anchorX : 0.0);
            case "anchor_y" -> new ScriptValue.Num(w.anchorY != null ? w.anchorY : 0.0);
            case "skew_x" -> new ScriptValue.Num(w.skewX != null ? w.skewX : 0.0);
            case "skew_y" -> new ScriptValue.Num(w.skewY != null ? w.skewY : 0.0);
            case "age" -> new ScriptValue.Num(Math.max(0.0, (phrase.songTimeMillis() - w.startMillis) / 1000.0));
            case "align" -> new ScriptValue.Str(w.align);
            case "group" -> new ScriptValue.Str(w.group);
            case "priority" -> new ScriptValue.Num(w.priority);
            case "avoid_overlap" -> ScriptValue.Bool.of(w.avoidOverlap);
            case "rtl" -> ScriptValue.Bool.of(w.rtl);
            case "color" -> w.faceColor != null
                    ? new ScriptValue.Str(String.format("#%06X", w.faceColor))
                    : ScriptValue.NoneVal.NONE;
            case "opacity" -> new ScriptValue.Num(w.opacity != null ? w.opacity : 1.0);
            case "bold" -> ScriptValue.Bool.of(Boolean.TRUE.equals(w.bold));
            case "italic" -> ScriptValue.Bool.of(Boolean.TRUE.equals(w.italic));
            case "underline" -> ScriptValue.Bool.of(Boolean.TRUE.equals(w.underline));
            case "strikethrough" -> ScriptValue.Bool.of(Boolean.TRUE.equals(w.strikethrough));
            case "obfuscated" -> ScriptValue.Bool.of(Boolean.TRUE.equals(w.obfuscated));
            case "glow" -> ScriptValue.Bool.of(w.emissive != null && w.emissive >= 0.5);
            case "emissive" -> new ScriptValue.Num(w.emissive != null ? w.emissive : 0.0);
            case "ambient_light" -> new ScriptValue.Num(w.ambientLight != null ? w.ambientLight : 1.0);
            case "light_blend" -> new ScriptValue.Num(w.lightBlend != null ? w.lightBlend : 0.0);
            case "characters" -> wordCharactersList(w.index);
            case "segments" -> wordSegmentsList(w.index);
            case "sync_type" -> new ScriptValue.Str(syncLine.syncType().id());
            case "state" -> new ScriptValue.Str(wordSyncNode(w.index).timing().state(phrase.songTimeMillis()).id());
            case "has_real_timing" -> ScriptValue.Bool.of(wordSyncNode(w.index).timing().realTiming());
            case "is_estimated" -> ScriptValue.Bool.of(wordSyncNode(w.index).timing().isEstimated());
            case "fill_progress" -> new ScriptValue.Num(wordSyncNode(w.index).timing().progress(phrase.songTimeMillis()));
            case "animation" -> new ScriptValue.Str(syncDirectives.word(w.index).animation);
            case "direction" -> new ScriptValue.Str(syncDirectives.word(w.index).direction);
            case "delay" -> new ScriptValue.Num(syncDirectives.word(w.index).delaySec);
            case "stagger" -> new ScriptValue.Num(syncDirectives.word(w.index).staggerSec);
            default -> throw unknownProp("word", prop, line, col);
        };
    }

    private ScriptValue readLineProperty(String prop, int line, int col) {
        var l = phrase.line();
        if (l == null) return ScriptValue.NoneVal.NONE;
        return switch (prop) {
            case "id" -> new ScriptValue.Str(l.cueId() == null ? "" : l.cueId());
            case "text" -> new ScriptValue.Str(l.text() == null ? "" : l.text());
            case "length" -> new ScriptValue.Num(l.text() == null ? 0 : l.text().length());
            case "start" -> new ScriptValue.Num(l.startMillis());
            case "end" -> new ScriptValue.Num(l.endMillis());
            case "duration" -> new ScriptValue.Num(l.durationMillis());
            case "time" -> new ScriptValue.Num(l.songTimeMillis());
            case "progress" -> new ScriptValue.Num(l.progress());
            case "words" -> allWordsList();
            case "word_count", "token_count" -> new ScriptValue.Num(states.size());
            case "distance" -> new ScriptValue.Num(l.distance());
            case "backing" -> ScriptValue.Bool.of(l.backing());
            case "open_sky" -> ScriptValue.Bool.of(l.openSky());
            case "ground_available" -> ScriptValue.Bool.of(l.ground().available());
            case "ground_supported" -> ScriptValue.Bool.of(l.ground().supported());
            case "ground_height" -> new ScriptValue.Num(l.ground().height());
            case "ground_clearance" -> new ScriptValue.Num(l.ground().clearance());
            case "ground_transitioning" -> ScriptValue.Bool.of(l.ground().transitioning());
            case "player_flying" -> ScriptValue.Bool.of(l.ground().flying());
            case "player_on_ground" -> ScriptValue.Bool.of(l.ground().onGround());
            case "sky_mode" -> ScriptValue.Bool.of(l.ground().skyMode());
            case "cinematic" -> ScriptValue.Bool.of(l.cinematic());
            case "sync_type" -> new ScriptValue.Str(syncLine.syncType().id());
            case "state" -> new ScriptValue.Str(syncLine.timing().state(phrase.songTimeMillis()).id());
            case "has_real_timing" -> ScriptValue.Bool.of(syncLine.timing().realTiming());
            case "is_estimated" -> ScriptValue.Bool.of(syncLine.timing().isEstimated());
            case "animation" -> new ScriptValue.Str(syncDirectives.line.animation);
            case "direction" -> new ScriptValue.Str(syncDirectives.line.direction);
            default -> throw unknownProp("line", prop, line, col);
        };
    }

    private ScriptValue readSongProperty(String prop, int line, int col) {
        var s = phrase.song();
        String effectiveSync = !"none".equals(s.syncType()) && !"line".equals(s.syncType())
                ? s.syncType() : syncLine.syncType().id();
        return switch (prop) {
            case "track" -> new ScriptValue.Str(s.trackKey());
            case "title" -> new ScriptValue.Str(s.title());
            case "artist" -> new ScriptValue.Str(s.artist());
            case "album" -> new ScriptValue.Str(s.album());
            case "time" -> new ScriptValue.Num(s.songTimeMillis());
            case "duration" -> new ScriptValue.Num(s.durationMillis());
            case "playing" -> ScriptValue.Bool.of(s.playing());
            case "progress" -> new ScriptValue.Num(s.progress());
            case "sync_type" -> new ScriptValue.Str(effectiveSync);
            case "has_word_sync" -> ScriptValue.Bool.of("word".equals(effectiveSync) || "syllable".equals(effectiveSync) || "segment".equals(effectiveSync));
            case "has_syllable_sync" -> ScriptValue.Bool.of("syllable".equals(effectiveSync));
            case "has_line_sync" -> ScriptValue.Bool.of(!"none".equals(effectiveSync));
            case "has_beat" -> ScriptValue.Bool.of(phrase != null && phrase.music().hasBeat());
            case "has_bpm" -> ScriptValue.Bool.of(phrase != null && phrase.music().hasBpm());
            case "has_audio" -> ScriptValue.Bool.of(phrase != null && phrase.music().hasAudio());
            default -> throw unknownProp("song", prop, line, col);
        };
    }

    private ScriptValue readWorldProperty(String prop, int line, int col) {
        var env = worldSession.view().environment();
        return switch (prop) {
            case "time", "day_time" -> new ScriptValue.Num(env.dayTime());
            case "total_time" -> new ScriptValue.Num(env.totalTime());
            case "is_day" -> ScriptValue.Bool.of(env.isDay());
            case "is_night" -> ScriptValue.Bool.of(env.isNight());
            case "raining", "is_raining" -> ScriptValue.Bool.of(env.raining());
            case "thundering", "is_thundering" -> ScriptValue.Bool.of(env.thundering());
            case "weather" -> new ScriptValue.Str(env.weather());
            case "biome" -> new ScriptValue.Str(env.biome());
            case "light" -> new ScriptValue.Num(env.light());
            case "sky_light" -> new ScriptValue.Num(env.skyLight());
            case "block_light" -> new ScriptValue.Num(env.blockLight());
            case "dimension" -> new ScriptValue.Str(env.dimension());
            default -> throw unknownProp("world", prop, line, col);
        };
    }

    private ScriptValue readPlayerProperty(String prop, int line, int col) {
        var p = worldSession.view().player();
        return switch (prop) {
            case "position" -> new ScriptValue.Vec3Val(p.x(), p.y(), p.z());
            case "x" -> new ScriptValue.Num(p.x());
            case "y" -> new ScriptValue.Num(p.y());
            case "z" -> new ScriptValue.Num(p.z());
            case "velocity" -> new ScriptValue.Vec3Val(p.vx(), p.vy(), p.vz());
            case "vx" -> new ScriptValue.Num(p.vx());
            case "vy" -> new ScriptValue.Num(p.vy());
            case "vz" -> new ScriptValue.Num(p.vz());
            case "speed" -> new ScriptValue.Num(p.speed());
            case "yaw" -> new ScriptValue.Num(p.yaw());
            case "pitch" -> new ScriptValue.Num(p.pitch());
            case "on_ground" -> ScriptValue.Bool.of(p.onGround());
            case "sneaking" -> ScriptValue.Bool.of(p.sneaking());
            case "sprinting" -> ScriptValue.Bool.of(p.sprinting());
            case "swimming" -> ScriptValue.Bool.of(p.swimming());
            case "flying" -> ScriptValue.Bool.of(p.flying());
            default -> throw unknownProp("player", prop, line, col);
        };
    }

    private ScriptValue readCameraProperty(String prop, int line, int col) {
        var c = worldSession.view().camera();
        return switch (prop) {
            case "position" -> new ScriptValue.Vec3Val(c.x(), c.y(), c.z());
            case "x" -> new ScriptValue.Num(c.x());
            case "y" -> new ScriptValue.Num(c.y());
            case "z" -> new ScriptValue.Num(c.z());
            case "direction" -> new ScriptValue.Vec3Val(c.dirX(), c.dirY(), c.dirZ());
            case "dir_x" -> new ScriptValue.Num(c.dirX());
            case "dir_y" -> new ScriptValue.Num(c.dirY());
            case "dir_z" -> new ScriptValue.Num(c.dirZ());
            case "yaw" -> new ScriptValue.Num(c.yaw());
            case "pitch" -> new ScriptValue.Num(c.pitch());
            default -> throw unknownProp("camera", prop, line, col);
        };
    }

    private static ScriptValue readBlockProperty(StudioWorldModels.BlockSnapshot b, String prop, int line, int col) {
        return switch (prop) {
            case "id" -> new ScriptValue.Str(b.id());
            case "loaded" -> ScriptValue.Bool.of(b.loaded());
            case "is_air", "air" -> ScriptValue.Bool.of(b.air());
            case "has_collision", "solid" -> ScriptValue.Bool.of(b.hasCollision());
            case "is_transparent", "transparent" -> ScriptValue.Bool.of(b.transparent());
            case "is_fluid", "fluid" -> ScriptValue.Bool.of(b.fluid());
            case "is_water" -> ScriptValue.Bool.of("water".equals(b.fluidType()));
            case "is_lava" -> ScriptValue.Bool.of("lava".equals(b.fluidType()));
            case "fluid_type" -> new ScriptValue.Str(b.fluidType());
            case "collision_shape" -> new ScriptValue.Str(b.collisionShape());
            case "light" -> new ScriptValue.Num(b.light());
            case "sky_light" -> new ScriptValue.Num(b.skyLight());
            case "block_light" -> new ScriptValue.Num(b.blockLight());
            case "biome" -> new ScriptValue.Str(b.biome());
            case "state_string" -> new ScriptValue.Str(b.stateString());
            default -> throw unknownProp("block", prop, line, col);
        };
    }

    private static ScriptValue readSurfaceProperty(ScriptValue.SurfaceVal s, String prop, int line, int col) {
        var h = s.hit();
        return switch (prop) {
            case "exists" -> ScriptValue.Bool.of(h.exists());
            case "position" -> new ScriptValue.Vec3Val(s.localX(), s.localY(), s.localZ());
            case "normal" -> new ScriptValue.Vec3Val(h.nx(), h.ny(), h.nz());
            case "distance" -> new ScriptValue.Num(h.distance());
            case "face" -> new ScriptValue.Str(h.face());
            case "block" -> new ScriptValue.BlockVal(h.block());
            default -> throw unknownProp("surface", prop, line, col);
        };
    }

    private static LyricaScriptException unknownProp(String target, String prop, int line, int col) {
        return new LyricaScriptException(
                LyricaScriptException.Kind.RUNTIME, line, col,
                "Propriedade '" + prop + "' desconhecida em '" + target + "'");
    }

    private ScriptValue evalUnary(ScriptAst.UnaryExpr expr, Scope scope) {
        ScriptValue operand = eval(expr.operand(), scope);
        return switch (expr.op()) {
            case NOT -> ScriptValue.Bool.of(!operand.isTruthy());
            case NEG -> {
                if (operand instanceof ScriptValue.Vec3Val v) {
                    yield new ScriptValue.Vec3Val(-v.x(), -v.y(), -v.z());
                }
                yield new ScriptValue.Num(-operand.asNumber(expr.line(), expr.column()));
            }
            case POS -> operand instanceof ScriptValue.Vec3Val v
                    ? v : new ScriptValue.Num(operand.asNumber(expr.line(), expr.column()));
        };
    }

    private ScriptValue evalBinary(ScriptAst.BinaryExpr expr, Scope scope) {
        if (expr.op() == ScriptAst.BinaryOp.AND) {
            ScriptValue left = eval(expr.left(), scope);
            return left.isTruthy() ? eval(expr.right(), scope) : left;
        }
        if (expr.op() == ScriptAst.BinaryOp.OR) {
            ScriptValue left = eval(expr.left(), scope);
            return left.isTruthy() ? left : eval(expr.right(), scope);
        }

        ScriptValue left = eval(expr.left(), scope);
        ScriptValue right = eval(expr.right(), scope);
        int line = expr.line();
        int col = expr.column();

        if (left instanceof ScriptValue.Vec3Val va && right instanceof ScriptValue.Vec3Val vb) {
            if (expr.op() == ScriptAst.BinaryOp.ADD) {
                return new ScriptValue.Vec3Val(va.x() + vb.x(), va.y() + vb.y(), va.z() + vb.z());
            }
            if (expr.op() == ScriptAst.BinaryOp.SUB) {
                return new ScriptValue.Vec3Val(va.x() - vb.x(), va.y() - vb.y(), va.z() - vb.z());
            }
        }
        if (expr.op() == ScriptAst.BinaryOp.MUL && left instanceof ScriptValue.Vec3Val v && right instanceof ScriptValue.Num n) {
            return new ScriptValue.Vec3Val(v.x() * n.value(), v.y() * n.value(), v.z() * n.value());
        }
        if (expr.op() == ScriptAst.BinaryOp.MUL && left instanceof ScriptValue.Num n && right instanceof ScriptValue.Vec3Val v) {
            return new ScriptValue.Vec3Val(v.x() * n.value(), v.y() * n.value(), v.z() * n.value());
        }

        return switch (expr.op()) {
            case ADD -> {
                if (left instanceof ScriptValue.Str || right instanceof ScriptValue.Str) {
                    String combined = left.asString() + right.asString();
                    sandbox.checkStringLength(combined.length(), line, col);
                    yield new ScriptValue.Str(combined);
                }
                yield new ScriptValue.Num(left.asNumber(line, col) + right.asNumber(line, col));
            }
            case SUB -> new ScriptValue.Num(left.asNumber(line, col) - right.asNumber(line, col));
            case MUL -> new ScriptValue.Num(left.asNumber(line, col) * right.asNumber(line, col));
            case DIV -> {
                double divisor = right.asNumber(line, col);
                if (divisor == 0.0) {
                    throw new LyricaScriptException(LyricaScriptException.Kind.RUNTIME, line, col, "Divisão por zero");
                }
                yield new ScriptValue.Num(left.asNumber(line, col) / divisor);
            }
            case MOD -> {
                double divisor = right.asNumber(line, col);
                if (divisor == 0.0) {
                    throw new LyricaScriptException(LyricaScriptException.Kind.RUNTIME, line, col, "Módulo por zero");
                }
                yield new ScriptValue.Num(left.asNumber(line, col) % divisor);
            }
            case EQ -> ScriptValue.Bool.of(ScriptValue.equalsValue(left, right));
            case NEQ -> ScriptValue.Bool.of(!ScriptValue.equalsValue(left, right));
            case LT -> ScriptValue.Bool.of(compare(left, right, line, col) < 0);
            case LTE -> ScriptValue.Bool.of(compare(left, right, line, col) <= 0);
            case GT -> ScriptValue.Bool.of(compare(left, right, line, col) > 0);
            case GTE -> ScriptValue.Bool.of(compare(left, right, line, col) >= 0);
            default -> throw new IllegalStateException();
        };
    }

    private static int compare(ScriptValue left, ScriptValue right, int line, int col) {
        if (left instanceof ScriptValue.Str sa && right instanceof ScriptValue.Str sb) {
            return sa.value().compareTo(sb.value());
        }
        return Double.compare(left.asNumber(line, col), right.asNumber(line, col));
    }

    private ScriptValue evalCall(ScriptAst.CallExpr call, Scope scope) {
        int line = call.line();
        int col = call.column();
        List<ScriptValue> args = new ArrayList<>(call.args().size());
        for (ScriptAst.Expr argExpr : call.args()) {
            args.add(eval(argExpr, scope));
        }
        Map<String, ScriptValue> named = evalNamedArgs(call.namedArgs(), scope);

        ScriptAst.DefStmt userDef = script.functions().get(call.name());
        if (userDef != null) {
            if (args.size() != userDef.params().size()) {
                throw new LyricaScriptException(
                        LyricaScriptException.Kind.RUNTIME, line, col,
                        "Função '" + call.name() + "' espera " + userDef.params().size()
                                + " argumento(s), recebeu " + args.size());
            }
            sandbox.enterCall(line, col);
            Scope fnScope = new Scope(scope);
            for (int i = 0; i < userDef.params().size(); i++) {
                fnScope.setVar(userDef.params().get(i), args.get(i), sandbox, line, col);
            }
            try {
                execBlock(userDef.body(), fnScope);
                return ScriptValue.NoneVal.NONE;
            } catch (ReturnSignal ret) {
                return ret.value;
            } finally {
                sandbox.exitCall();
            }
        }

        return evalBuiltin(call.name(), args, named, line, col);
    }

    private Map<String, ScriptValue> evalNamedArgs(Map<String, ScriptAst.Expr> rawNamed, Scope scope) {
        if (rawNamed == null || rawNamed.isEmpty()) return Map.of();
        Map<String, ScriptValue> out = new HashMap<>(rawNamed.size());
        for (var entry : rawNamed.entrySet()) {
            out.put(entry.getKey(), eval(entry.getValue(), scope));
        }
        return out;
    }

    private ScriptValue evalMethodCall(ScriptAst.MethodCallExpr call, Scope scope) {
        int line = call.line();
        int col = call.column();
        List<ScriptValue> args = new ArrayList<>(call.args().size());
        for (ScriptAst.Expr argExpr : call.args()) {
            args.add(eval(argExpr, scope));
        }
        Map<String, ScriptValue> named = evalNamedArgs(call.namedArgs(), scope);

        if (call.target() instanceof ScriptAst.VarExpr var && "world".equals(var.name())) {
            return evalWorldFunction(call.method(), args, named, line, col);
        }
        ScriptValue target = eval(call.target(), scope);
        if (target instanceof ScriptValue.BlockVal blockVal) {
            return switch (call.method()) {
                case "state" -> {
                    if (args.size() != 1) throw argCount("block.state", "1", args.size(), line, col);
                    yield new ScriptValue.Str(blockVal.block().state(args.get(0).asString()));
                }
                case "has_state" -> {
                    if (args.isEmpty() || args.size() > 2) throw argCount("block.has_state", "1 ou 2", args.size(), line, col);
                    String expected = args.size() == 2 ? args.get(1).asString() : null;
                    yield ScriptValue.Bool.of(blockVal.block().hasState(args.get(0).asString(), expected));
                }
                default -> throw new LyricaScriptException(
                        LyricaScriptException.Kind.RUNTIME, line, col,
                        "Método '" + call.method() + "' desconhecido em block");
            };
        }
        throw new LyricaScriptException(
                LyricaScriptException.Kind.RUNTIME, line, col,
                "Método '" + call.method() + "' não suportado para tipo " + target.typeName());
    }

    private ScriptValue evalBuiltin(String name, List<ScriptValue> args, Map<String, ScriptValue> named, int line, int col) {
        return switch (name) {
            case "random" -> {
                if (args.isEmpty()) yield new ScriptValue.Num(sandbox.rng().nextDouble());
                if (args.size() == 1) {
                    double max = args.get(0).asNumber(line, col);
                    yield new ScriptValue.Num(sandbox.rng().nextDouble() * max);
                }
                if (args.size() == 2) {
                    double a = args.get(0).asNumber(line, col);
                    double b = args.get(1).asNumber(line, col);
                    double lo = Math.min(a, b);
                    double hi = Math.max(a, b);
                    yield new ScriptValue.Num(lo + sandbox.rng().nextDouble() * (hi - lo));
                }
                throw argCount(name, "0 a 2", args.size(), line, col);
            }
            case "choose" -> {
                if (args.isEmpty()) throw argCount(name, "ao menos 1", 0, line, col);
                List<ScriptValue> pool = args.size() == 1 && args.get(0) instanceof ScriptValue.ListVal list
                        ? list.elements() : args;
                if (pool.isEmpty()) {
                    throw new LyricaScriptException(
                            LyricaScriptException.Kind.RUNTIME, line, col,
                            "choose() não pode escolher de uma lista vazia");
                }
                yield pool.get(sandbox.rng().nextInt(pool.size()));
            }
            case "min" -> new ScriptValue.Num(extreme(args, true, line, col));
            case "max" -> new ScriptValue.Num(extreme(args, false, line, col));
            case "clamp" -> {
                if (args.size() != 3) throw argCount(name, "3", args.size(), line, col);
                double v = args.get(0).asNumber(line, col);
                double a = args.get(1).asNumber(line, col);
                double b = args.get(2).asNumber(line, col);
                yield new ScriptValue.Num(Math.clamp(v, Math.min(a, b), Math.max(a, b)));
            }
            case "lerp" -> {
                if (args.size() != 3) throw argCount(name, "3", args.size(), line, col);
                double a = args.get(0).asNumber(line, col);
                double b = args.get(1).asNumber(line, col);
                double t = args.get(2).asNumber(line, col);
                yield new ScriptValue.Num(a + (b - a) * t);
            }
            case "abs" -> {
                if (args.size() != 1) throw argCount(name, "1", args.size(), line, col);
                yield new ScriptValue.Num(Math.abs(args.get(0).asNumber(line, col)));
            }
            case "floor" -> {
                if (args.size() != 1) throw argCount(name, "1", args.size(), line, col);
                yield new ScriptValue.Num(Math.floor(args.get(0).asNumber(line, col)));
            }
            case "ceil" -> {
                if (args.size() != 1) throw argCount(name, "1", args.size(), line, col);
                yield new ScriptValue.Num(Math.ceil(args.get(0).asNumber(line, col)));
            }
            case "sin" -> {
                if (args.size() != 1) throw argCount(name, "1", args.size(), line, col);
                yield new ScriptValue.Num(Math.sin(args.get(0).asNumber(line, col)));
            }
            case "cos" -> {
                if (args.size() != 1) throw argCount(name, "1", args.size(), line, col);
                yield new ScriptValue.Num(Math.cos(args.get(0).asNumber(line, col)));
            }
            case "sqrt" -> {
                if (args.size() != 1) throw argCount(name, "1", args.size(), line, col);
                double v = args.get(0).asNumber(line, col);
                if (v < 0.0) {
                    throw new LyricaScriptException(LyricaScriptException.Kind.RUNTIME, line, col, "sqrt() de número negativo");
                }
                yield new ScriptValue.Num(Math.sqrt(v));
            }
            case "contains" -> {
                if (args.size() != 2) throw argCount(name, "2", args.size(), line, col);
                if (args.get(0) instanceof ScriptValue.ListVal list) {
                    boolean found = false;
                    for (ScriptValue item : list.elements()) {
                        if (ScriptValue.equalsValue(item, args.get(1))) { found = true; break; }
                    }
                    yield ScriptValue.Bool.of(found);
                }
                yield ScriptValue.Bool.of(args.get(0).asString().contains(args.get(1).asString()));
            }
            case "starts_with" -> {
                if (args.size() != 2) throw argCount(name, "2", args.size(), line, col);
                yield ScriptValue.Bool.of(args.get(0).asString().startsWith(args.get(1).asString()));
            }
            case "ends_with" -> {
                if (args.size() != 2) throw argCount(name, "2", args.size(), line, col);
                yield ScriptValue.Bool.of(args.get(0).asString().endsWith(args.get(1).asString()));
            }
            case "lower" -> {
                if (args.size() != 1) throw argCount(name, "1", args.size(), line, col);
                yield new ScriptValue.Str(args.get(0).asString().toLowerCase(Locale.ROOT));
            }
            case "upper" -> {
                if (args.size() != 1) throw argCount(name, "1", args.size(), line, col);
                yield new ScriptValue.Str(args.get(0).asString().toUpperCase(Locale.ROOT));
            }
            case "round" -> {
                if (args.size() == 1) {
                    yield new ScriptValue.Num(Math.round(args.get(0).asNumber(line, col)));
                }
                if (args.size() == 2) {
                    double v = args.get(0).asNumber(line, col);
                    int decimals = Math.clamp((int) Math.round(args.get(1).asNumber(line, col)), 0, 6);
                    double factor = Math.pow(10.0, decimals);
                    yield new ScriptValue.Num(Math.round(v * factor) / factor);
                }
                throw argCount(name, "1 ou 2", args.size(), line, col);
            }
            case "length" -> {
                if (args.size() != 1) throw argCount(name, "1", args.size(), line, col);
                ScriptValue target = args.get(0);
                yield switch (target) {
                    case ScriptValue.Str s -> new ScriptValue.Num(s.value().length());
                    case ScriptValue.ListVal l -> new ScriptValue.Num(l.elements().size());
                    case ScriptValue.NoneVal ignored -> new ScriptValue.Num(0);
                    default -> throw new LyricaScriptException(
                            LyricaScriptException.Kind.RUNTIME, line, col,
                            "length() não suporta tipo " + target.typeName());
                };
            }
            case "vec" -> {
                if (args.size() < 2 || args.size() > 3) throw argCount(name, "2 ou 3", args.size(), line, col);
                double x = args.get(0).asNumber(line, col);
                double y = args.get(1).asNumber(line, col);
                double z = args.size() == 3 ? args.get(2).asNumber(line, col) : 0.0;
                yield new ScriptValue.Vec3Val(x, y, z);
            }
            case "above", "below", "behind", "in_front" -> {
                if (args.isEmpty() || args.size() > 2) throw argCount(name, "1 ou 2", args.size(), line, col);
                WordLayoutState target = requireWordTarget(args.get(0), line, col);
                if (target == null) yield currentPosVec();
                double gap = args.size() == 2 ? args.get(1).asNumber(line, col) : Double.NaN;
                yield toVec(PhraseCompositionSolver.computeRelative(self(), target, name, null, gap));
            }
            case "beside" -> {
                if (args.isEmpty() || args.size() > 3) throw argCount(name, "1 a 3", args.size(), line, col);
                WordLayoutState target = requireWordTarget(args.get(0), line, col);
                if (target == null) yield currentPosVec();
                String side = args.size() >= 2 ? args.get(1).asString() : "right";
                double gap = args.size() == 3 ? args.get(2).asNumber(line, col) : Double.NaN;
                yield toVec(PhraseCompositionSolver.computeRelative(self(), target, "beside", side, gap));
            }
            case "center" -> {
                if (args.isEmpty()) yield new ScriptValue.Vec3Val(0, 0, 0);
                if (args.size() == 1) {
                    WordLayoutState target = requireWordTarget(args.get(0), line, col);
                    if (target == null) yield currentPosVec();
                    yield toVec(PhraseCompositionSolver.computeRelative(self(), target, "center", null, 0.0));
                }
                throw argCount(name, "0 ou 1", args.size(), line, col);
            }
            case "align_edges" -> {
                if (args.size() > 3) throw argCount(name, "0 a 3", args.size(), line, col);
                WordLayoutState target = args.isEmpty() ? (currentIndex > 0 ? states.get(currentIndex - 1) : null)
                        : requireWordTarget(args.get(0), line, col);
                if (target == null) yield currentPosVec();
                String edge = args.size() >= 2 ? args.get(1).asString() : "left";
                double gap = args.size() == 3 ? args.get(2).asNumber(line, col) : Double.NaN;
                var pos = PhraseCompositionSolver.computeRelative(self(), target, "align_edges", edge, gap);
                if (args.isEmpty() && pass == PhraseCompositionSolver.Pass.POSITIONING) {
                    self().trySetPosition(pos[0], pos[1], pos[2], self().priority);
                }
                yield toVec(pos);
            }
            case "group" -> {
                if (args.isEmpty() || args.size() > 2) throw argCount(name, "1 ou 2", args.size(), line, col);
                if (args.getFirst() instanceof ScriptValue.ListVal list) {
                    var indices = wordSelection(list, line, col);
                    String groupName = args.size() == 2 ? args.get(1).asString() : "group-" + indices.hashCode();
                    if (indices.contains(currentIndex)) self().group = groupName;
                    yield list;
                }
                self().group = args.getFirst().asString();
                yield args.getFirst();
            }
            case "group_transform" -> {
                if (!(args.size() >= 2 && args.size() <= 3 && args.getFirst() instanceof ScriptValue.ListVal list)) {
                    throw argCount(name, "lista, vetor e escala opcional", args.size(), line, col);
                }
                var indices = wordSelection(list, line, col);
                if (pass == PhraseCompositionSolver.Pass.POSITIONING && indices.contains(currentIndex)) {
                    var offset = parseVec3(args.get(1), 0, line, col);
                    double scale = args.size() == 3 ? Math.clamp(args.get(2).asNumber(line, col), .25, 2.5) : 1;
                    self().groupTransform = new StudioPhraseLayout.Transform(indices, offset[0], offset[1], offset[2], scale);
                }
                yield ScriptValue.NoneVal.NONE;
            }
            case "stack", "vertical", "column" -> {
                if (args.isEmpty() || args.size() > 3) throw argCount(name, "1 a 3", args.size(), line, col);
                WordLayoutState target = requireWordTarget(args.get(0), line, col);
                if (target == null) yield currentPosVec();
                String dir = args.size() >= 2 && args.get(1) instanceof ScriptValue.Str s ? s.value() : "down";
                double gap = args.size() == 3 ? args.get(2).asNumber(line, col)
                        : (args.size() == 2 && args.get(1) instanceof ScriptValue.Num n ? n.value() : Double.NaN);
                yield toVec(PhraseCompositionSolver.computeStack(self(), target, states, dir, gap));
            }
            case "horizontal", "row" -> {
                if (args.isEmpty() || args.size() > 2) throw argCount(name, "1 ou 2", args.size(), line, col);
                WordLayoutState target = requireWordTarget(args.get(0), line, col);
                if (target == null) yield currentPosVec();
                double gap = args.size() == 2 ? args.get(1).asNumber(line, col) : Double.NaN;
                yield toVec(PhraseCompositionSolver.computeRelative(self(), target, "beside", "right", gap));
            }
            case "small_block" -> {
                if (args.isEmpty() || args.size() > 3) throw argCount(name, "1 a 3", args.size(), line, col);
                WordLayoutState target = requireWordTarget(args.get(0), line, col);
                if (target == null) yield currentPosVec();
                double maxWidth = args.size() >= 2 ? args.get(1).asNumber(line, col) : 4.5;
                double gap = args.size() == 3 ? args.get(2).asNumber(line, col) : Double.NaN;
                yield toVec(PhraseCompositionSolver.computeSmallBlock(self(), target, states, maxWidth, gap));
            }
            case "around", "distribute_around" -> {
                if (args.isEmpty() || args.size() > 3) throw argCount(name, "1 a 3", args.size(), line, col);
                WordLayoutState target = requireWordTarget(args.get(0), line, col);
                if (target == null) yield currentPosVec();
                String slot = args.size() >= 2 && args.get(1) instanceof ScriptValue.Str s ? s.value() : "";
                double gap = args.size() == 3 ? args.get(2).asNumber(line, col)
                        : (args.size() == 2 && args.get(1) instanceof ScriptValue.Num n ? n.value() : Double.NaN);
                yield toVec(PhraseCompositionSolver.computeAround(self(), target, states, slot, gap));
            }
            case "fill_space" -> {
                WordLayoutState target = null;
                double gap = Double.NaN;
                if (!args.isEmpty() && args.get(0) instanceof ScriptValue.WordRefVal) {
                    target = requireWordTarget(args.get(0), line, col);
                    if (args.size() >= 2) gap = args.get(1).asNumber(line, col);
                } else if (!args.isEmpty()) {
                    gap = args.get(0).asNumber(line, col);
                }
                if (pass == PhraseCompositionSolver.Pass.SIZING) yield currentPosVec();
                yield toVec(PhraseCompositionSolver.computeFillSpace(self(), target, states, gap));
            }
            case "avoid_overlap" -> {
                var option = args.isEmpty() ? ScriptValue.Bool.TRUE : args.getFirst();
                boolean enabled = option instanceof ScriptValue.Num || option.isTruthy();
                self().avoidOverlap = enabled;
                if (option instanceof ScriptValue.Num number) self().overlapGap = Math.clamp(number.value(), 0, 2);
                yield ScriptValue.Bool.of(enabled);
            }
            case "random_valid_position" -> {
                if (args.isEmpty() || args.size() > 3) throw argCount(name, "1 a 3", args.size(), line, col);
                WordLayoutState target = requireWordTarget(args.get(0), line, col);
                if (target == null) yield currentPosVec();
                List<String> candidates = null;
                if (args.size() >= 2 && args.get(1) instanceof ScriptValue.ListVal list) {
                    candidates = new ArrayList<>(list.elements().size());
                    for (ScriptValue el : list.elements()) candidates.add(el.asString());
                }
                double gap = args.size() == 3 ? args.get(2).asNumber(line, col)
                        : (args.size() == 2 && args.get(1) instanceof ScriptValue.Num n ? n.value() : Double.NaN);
                yield toVec(PhraseCompositionSolver.computeRandomValidPosition(
                        self(), target, states, candidates, gap, sandbox.rng()));
            }
            case "block_at", "light_at", "sky_light_at", "block_light_at", "biome_at",
                 "is_empty", "find_empty_space", "find_matching_space", "find_surface",
                 "align_to_wall", "snap_to_block", "avoid_collision", "face_player",
                 "face_camera", "is_visible" -> evalWorldFunction(name, args, named, line, col);
            case "transition", "emit" -> ScriptValue.NoneVal.NONE;
            case "has_beat" -> ScriptValue.Bool.of(phrase != null && phrase.music().hasBeat());
            case "has_bpm" -> ScriptValue.Bool.of(phrase != null && phrase.music().hasBpm());
            case "has_audio" -> ScriptValue.Bool.of(phrase != null && phrase.music().hasAudio());
            case "beat" -> {
                double fb = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                yield new ScriptValue.Num(phrase != null && phrase.music().hasBeat() ? phrase.music().beat() : fb);
            }
            case "beat_phase" -> {
                double fb = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                yield new ScriptValue.Num(phrase != null && phrase.music().hasBeat() ? phrase.music().beatPhase() : fb);
            }
            case "bpm" -> {
                double fb = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                yield new ScriptValue.Num(phrase != null && phrase.music().hasBpm() ? phrase.music().bpm() : fb);
            }
            case "audio_intensity" -> {
                double fb = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                yield new ScriptValue.Num(phrase != null && phrase.music().hasAudio() ? phrase.music().audioIntensity() : fb);
            }
            case "bass" -> {
                double fb = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                yield new ScriptValue.Num(phrase != null && phrase.music().hasAudio() ? phrase.music().bass() : fb);
            }
            case "mid" -> {
                double fb = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                yield new ScriptValue.Num(phrase != null && phrase.music().hasAudio() ? phrase.music().mid() : fb);
            }
            case "treble" -> {
                double fb = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                yield new ScriptValue.Num(phrase != null && phrase.music().hasAudio() ? phrase.music().treble() : fb);
            }
            case "smooth_audio" -> {
                double fb = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0;
                double raw = phrase != null && phrase.music().hasAudio() ? phrase.music().audioIntensity() : fb;
                double attack = args.size() >= 2 ? args.get(1).asNumber(line, col) : 0.5;
                yield new ScriptValue.Num(Math.clamp(raw * attack + fb * (1.0 - attack), 0.0, 1.0));
            }
            case "split_characters" -> {
                if (!args.isEmpty() && args.get(0) instanceof ScriptValue.WordRefVal wr && wr.exists()) {
                    yield wordCharactersList(wr.wordIndex());
                }
                if (!args.isEmpty() && args.get(0) instanceof ScriptValue.Str s) {
                    var clusters = dev.relaylyrics.client.studio.sync.UnicodeGraphemes.split(s.value());
                    List<ScriptValue> out = new ArrayList<>(clusters.size());
                    for (String cl : clusters) out.add(new ScriptValue.Str(cl));
                    yield new ScriptValue.ListVal(out);
                }
                yield wordCharactersList(currentIndex);
            }
            case "group_words" -> {
                int groupSize = args.size() >= 2 ? Math.max(1, (int) Math.round(args.get(1).asNumber(line, col))) : 2;
                List<ScriptValue> src = (!args.isEmpty() && args.get(0) instanceof ScriptValue.ListVal lv)
                        ? lv.elements() : allWordsList().elements();
                yield chunkList(src, groupSize);
            }
            case "group_characters" -> {
                int groupSize = args.size() >= 2 ? Math.max(1, (int) Math.round(args.get(1).asNumber(line, col))) : 2;
                int wIdx = (!args.isEmpty() && args.get(0) instanceof ScriptValue.WordRefVal wr && wr.exists())
                        ? wr.wordIndex() : currentIndex;
                yield chunkList(wordCharactersList(wIdx).elements(), groupSize);
            }
            case "distribute_characters" -> {
                String mode = args.size() >= 2 ? args.get(1).asString() : "arc";
                double spread = args.size() >= 3 ? args.get(2).asNumber(line, col) : 1.2;
                int wIdx = (!args.isEmpty() && args.get(0) instanceof ScriptValue.WordRefVal wr && wr.exists())
                        ? wr.wordIndex() : currentIndex;
                var wn = wordSyncNode(wIdx);
                for (int ci = 0; ci < wn.characters().size(); ci++) {
                    var cd = syncDirectives.character(wIdx, ci);
                    cd.distributeMode = mode;
                    cd.distributeSpread = spread;
                }
                yield ScriptValue.NoneVal.NONE;
            }
            case "fill_progress" -> {
                int wIdx = (!args.isEmpty() && args.get(0) instanceof ScriptValue.WordRefVal wr && wr.exists())
                        ? wr.wordIndex() : currentIndex;
                yield new ScriptValue.Num(wordSyncNode(wIdx).timing().progress(phrase.songTimeMillis()));
            }
            case "beat_index" -> new ScriptValue.Num(phrase != null && phrase.music().hasBeat() ? phrase.music().beatIndex() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "bar_index" -> new ScriptValue.Num(phrase != null && phrase.music().hasBeat() ? phrase.music().barIndex() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "is_downbeat" -> ScriptValue.Bool.of(phrase != null && phrase.music().hasBeat() && phrase.music().downbeat());
            case "next_beat" -> new ScriptValue.Num(phrase != null && phrase.music().hasBeat() ? phrase.music().nextBeatSec() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "prev_beat" -> new ScriptValue.Num(phrase != null && phrase.music().hasBeat() ? phrase.music().prevBeatSec() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "onset" -> new ScriptValue.Num(phrase != null && phrase.music().hasAudio() ? phrase.music().onset() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "vocal_intensity" -> new ScriptValue.Num(phrase != null && phrase.music().hasAudio() ? phrase.music().vocalIntensity() : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 0.0));
            case "music_section" -> new ScriptValue.Str(phrase != null && phrase.music().hasSection() ? phrase.music().section() : (!args.isEmpty() ? args.get(0).asString() : "unknown"));
            case "has_section" -> ScriptValue.Bool.of(phrase != null && phrase.music().hasSection());
            case "measure_text" -> {
                if (args.isEmpty() || args.getFirst() instanceof ScriptValue.WordRefVal) {
                    var word = args.isEmpty() ? self() : requireWordTarget(args.getFirst(), line, col);
                    if (word == null) yield new ScriptValue.Vec3Val(0, 0, 0);
                    var bounds = word.bounds();
                    yield new ScriptValue.Vec3Val(bounds.width(), bounds.height(), bounds.minY());
                }
                var word = self();
                double scale = args.size() >= 2 ? args.get(1).asNumber(line, col) : word.scaleMultiplier();
                var m = dev.relaylyrics.client.studio.typography.TypographyMetrics.measure(
                        args.getFirst().asString(), scale, word.charSpacing != null ? word.charSpacing : 0, word.fontFamily);
                yield new ScriptValue.Vec3Val(m.width(), m.height(), m.baseline());
            }
            case "fit_width", "fit_height" -> {
                boolean width = name.equals("fit_width");
                var bounds = self().bounds();
                double current = width ? bounds.width() : bounds.height();
                if (!args.isEmpty() && args.getFirst() instanceof ScriptValue.WordRefVal) {
                    var target = requireWordTarget(args.getFirst(), line, col);
                    if (target != null && current > 1e-6) {
                        var desired = target.bounds();
                        self().resize((width ? desired.width() : desired.height()) / current);
                    }
                } else {
                    double limit = args.isEmpty() ? (width ? 8 : 2) : args.getFirst().asNumber(line, col);
                    if (limit > 0 && current > limit) self().resize(limit / current);
                }
                yield ScriptValue.NoneVal.NONE;
            }
            case "fit_box" -> {
                double maxW = args.isEmpty() ? 8 : args.getFirst().asNumber(line, col);
                double maxH = args.size() < 2 ? 2 : args.get(1).asNumber(line, col);
                var bounds = self().bounds();
                double factor = Math.min(1, Math.min(maxW / Math.max(.001, bounds.width()),
                        maxH / Math.max(.001, bounds.height())));
                if (factor > 0 && factor < 1) self().resize(factor);
                yield ScriptValue.NoneVal.NONE;
            }
            case "align_baseline" -> {
                double targetY = args.isEmpty() ? 0 : args.getFirst().asNumber(line, col);
                if (pass == PhraseCompositionSolver.Pass.POSITIONING)
                    self().trySetPosition(self().x, self().y + targetY - self().bounds().minY(), self().z, self().priority);
                yield ScriptValue.NoneVal.NONE;
            }
            case "pack", "grid", "justify", "auto_layout" -> {
                if (!args.isEmpty() && args.getFirst() instanceof ScriptValue.Str legacyMode) {
                    self().layoutMode = legacyMode.value();
                    yield ScriptValue.NoneVal.NONE;
                }
                sceneBuilder.compose = true;
                int start = !args.isEmpty() && args.getFirst() instanceof ScriptValue.ListVal ? 1 : 0;
                var selection = start == 1 ? wordSelection((ScriptValue.ListVal) args.getFirst(), line, col)
                        : java.util.stream.IntStream.range(0, states.size()).boxed().toList();
                int widthIndex = name.equals("grid") ? start + 1 : start;
                int columns = name.equals("grid") && args.size() > start
                        ? Math.clamp((int) args.get(start).asNumber(line, col), 1, 12) : 3;
                double width = Math.clamp(optionNumber(args, named, "width", widthIndex, 7.5, line, col), 1.0, 18.0);
                double height = Math.clamp(optionNumber(args, named, "height",
                        name.equals("auto_layout") ? widthIndex + 1 : args.size(), 4.5, line, col), .5, 12.0);
                int gapIndex = widthIndex + (name.equals("auto_layout") ? 2 : 1);
                double gap = Math.clamp(optionNumber(args, named, "gap", gapIndex, .12, line, col), 0.0, 1.0);
                int rows = named.containsKey("rows")
                        ? Math.clamp((int) named.get("rows").asNumber(line, col), 1, 8) : 0;
                String align = named.containsKey("align") ? named.get("align").asString() : "center";
                if (pass == PhraseCompositionSolver.Pass.POSITIONING && selection.contains(currentIndex)) {
                    self().phraseLayout = new StudioPhraseLayout.Plan(name, selection, width, height, gap, columns, rows, align);
                }
                yield ScriptValue.NoneVal.NONE;
            }
            case "compose" -> {
                sceneBuilder.compose = true;
                int start = !args.isEmpty() && args.getFirst() instanceof ScriptValue.ListVal ? 1 : 0;
                var selection = start == 1 ? wordSelection((ScriptValue.ListVal) args.getFirst(), line, col)
                        : java.util.stream.IntStream.range(0, states.size()).boxed().toList();
                String style = named.containsKey("style") ? named.get("style").asString()
                        : (args.size() > start && args.get(start) instanceof ScriptValue.Str s ? s.value() : "kinetic");
                double density = optionNumber(args, named, "density", start + 1, 0.85, line, col);
                int heroWords = named.containsKey("hero_words")
                        ? Math.clamp((int) Math.round(named.get("hero_words").asNumber(line, col)), 0, 8) : 1;
                double negativeSpace = named.containsKey("negative_space")
                        ? named.get("negative_space").asNumber(line, col) : 0.25;
                boolean preserveOrder = !named.containsKey("preserve_order") || named.get("preserve_order").isTruthy();
                double balance = named.containsKey("balance")
                        ? named.get("balance").asNumber(line, col) : 0.8;
                boolean allowRotation = named.containsKey("allow_rotation") && named.get("allow_rotation").isTruthy();
                double width = Math.clamp(optionNumber(args, named, "width", args.size(), 7.5, line, col), 1.0, 18.0);
                double height = Math.clamp(optionNumber(args, named, "height", args.size(), 4.5, line, col), 0.5, 12.0);
                double gap = Math.clamp(optionNumber(args, named, "gap", args.size(), 0.14, line, col), 0.0, 1.0);
                int rows = named.containsKey("rows")
                        ? Math.clamp((int) named.get("rows").asNumber(line, col), 1, 8) : 0;
                String align = named.containsKey("align") ? named.get("align").asString() : "center";
                var opts = new StudioPhraseLayout.ComposeOptions(
                        style, density, heroWords, negativeSpace, preserveOrder, balance, allowRotation);
                if (pass == PhraseCompositionSolver.Pass.POSITIONING && selection.contains(currentIndex)) {
                    self().phraseLayout = new StudioPhraseLayout.Plan(
                            "compose", selection, width, height, gap, 1, rows, align, opts);
                }
                yield ScriptValue.NoneVal.NONE;
            }
            case "add_background" -> {
                int bgCol = !args.isEmpty() ? ScriptValue.parseColor(args.get(0), line, col) : 0x000000;
                double pad = args.size() >= 2 ? args.get(1).asNumber(line, col) : 0.15;
                double rad = args.size() >= 3 ? args.get(2).asNumber(line, col) : 0.08;
                var bg = new dev.relaylyrics.client.studio.graphics.GraphicElements.BackgroundSpec(
                        bgCol, 0.85, pad, pad * 0.6, rad, 0, 0.0, 0.0, 0.0, "");
                var baseVis = self().visuals == null ? dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals.EMPTY : self().visuals;
                self().visuals = baseVis.merge(new dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals(
                        bg, null, null, null, null, null, 0.0));
                yield ScriptValue.NoneVal.NONE;
            }
            case "add_shape" -> {
                var kind = dev.relaylyrics.client.studio.graphics.GraphicElements.ShapeKind.parse(!args.isEmpty() ? args.get(0).asString() : "rect");
                int sc = args.size() >= 2 ? ScriptValue.parseColor(args.get(1), line, col) : 0xFFFFFF;
                double w = args.size() >= 3 ? args.get(2).asNumber(line, col) : 0.5;
                double h = args.size() >= 4 ? args.get(3).asNumber(line, col) : 0.5;
                var baseVis = self().visuals == null ? dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals.EMPTY : self().visuals;
                var shapes = new ArrayList<>(baseVis.shapes());
                shapes.add(new dev.relaylyrics.client.studio.graphics.GraphicElements.ShapeLayer(
                        kind, 0.0, 0.0, w, h, 4, sc, 1.0, 0, 0.0, 0.0));
                self().visuals = baseVis.merge(new dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals(
                        null, shapes, null, null, null, null, 0.0));
                yield ScriptValue.NoneVal.NONE;
            }
            case "set_mask" -> {
                var shape = dev.relaylyrics.client.studio.graphics.GraphicElements.ShapeKind.parse(!args.isEmpty() ? args.get(0).asString() : "rect");
                double prog = args.size() >= 2 ? args.get(1).asNumber(line, col) : 1.0;
                boolean inv = args.size() >= 3 && args.get(2).isTruthy();
                var mask = new dev.relaylyrics.client.studio.graphics.GraphicElements.MaskSpec(shape, prog, 0.0, inv);
                var baseVis = self().visuals == null ? dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals.EMPTY : self().visuals;
                self().visuals = baseVis.merge(new dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals(
                        null, null, mask, null, null, null, 0.0));
                yield ScriptValue.NoneVal.NONE;
            }
            case "add_duplicator" -> {
                int cnt = !args.isEmpty() ? (int) Math.round(args.get(0).asNumber(line, col)) : 3;
                double dx = args.size() >= 2 ? args.get(1).asNumber(line, col) : 0.12;
                double dy = args.size() >= 3 ? args.get(2).asNumber(line, col) : -0.12;
                double dz = args.size() >= 4 ? args.get(3).asNumber(line, col) : -0.05;
                var dup = new dev.relaylyrics.client.studio.graphics.GraphicElements.DuplicatorSpec(cnt, dx, dy, dz, 0.95, 0.65);
                var baseVis = self().visuals == null ? dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals.EMPTY : self().visuals;
                self().visuals = baseVis.merge(new dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals(
                        null, null, null, dup, null, null, 0.0));
                yield ScriptValue.NoneVal.NONE;
            }
            case "add_trail" -> {
                int steps = !args.isEmpty() ? (int) Math.round(args.get(0).asNumber(line, col)) : 4;
                double decay = args.size() >= 2 ? args.get(1).asNumber(line, col) : 0.55;
                var trail = new dev.relaylyrics.client.studio.graphics.GraphicElements.TrailSpec(steps, 0.0, 0.0, 0.0, decay, true);
                var baseVis = self().visuals == null ? dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals.EMPTY : self().visuals;
                self().visuals = baseVis.merge(new dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals(
                        null, null, null, null, trail, null, 0.0));
                yield ScriptValue.NoneVal.NONE;
            }
            case "follow_path" -> {
                String pKind = !args.isEmpty() ? args.get(0).asString() : "arc";
                double amp = args.size() >= 2 ? args.get(1).asNumber(line, col) : 0.4;
                double freq = args.size() >= 3 ? args.get(2).asNumber(line, col) : 1.0;
                var tp = new dev.relaylyrics.client.studio.graphics.GraphicElements.TextPathSpec(pKind, amp, freq, 0.0);
                var baseVis = self().visuals == null ? dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals.EMPTY : self().visuals;
                self().visuals = baseVis.merge(new dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals(
                        null, null, null, null, null, tp, 0.0));
                yield ScriptValue.NoneVal.NONE;
            }
            case "set_grain" -> {
                double g = !args.isEmpty() ? args.get(0).asNumber(line, col) : 0.15;
                var baseVis = self().visuals == null ? dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals.EMPTY : self().visuals;
                self().visuals = baseVis.merge(new dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals(
                        null, null, null, null, null, null, Math.clamp(g, 0.0, 1.0)));
                yield ScriptValue.NoneVal.NONE;
            }
            default -> throw new LyricaScriptException(
                    LyricaScriptException.Kind.RUNTIME, line, col,
                    "Função não definida: '" + name + "'");
        };
    }

    private ScriptValue evalWorldFunction(
            String name, List<ScriptValue> args, Map<String, ScriptValue> named, int line, int col) {
        WordLayoutState w = self();
        return switch (name) {
            case "block_at" -> {
                double[] pos = resolveLocalPosArg(args, w, line, col);
                yield new ScriptValue.BlockVal(worldSession.blockAtLocal(pos[0], pos[1], pos[2]));
            }
            case "light_at" -> {
                double[] pos = resolveLocalPosArg(args, w, line, col);
                yield new ScriptValue.Num(worldSession.blockAtLocal(pos[0], pos[1], pos[2]).light());
            }
            case "sky_light_at" -> {
                double[] pos = resolveLocalPosArg(args, w, line, col);
                yield new ScriptValue.Num(worldSession.blockAtLocal(pos[0], pos[1], pos[2]).skyLight());
            }
            case "block_light_at" -> {
                double[] pos = resolveLocalPosArg(args, w, line, col);
                yield new ScriptValue.Num(worldSession.blockAtLocal(pos[0], pos[1], pos[2]).blockLight());
            }
            case "biome_at" -> {
                double[] pos = resolveLocalPosArg(args, w, line, col);
                yield new ScriptValue.Str(worldSession.blockAtLocal(pos[0], pos[1], pos[2]).biome());
            }
            case "is_empty" -> {
                double[] pos = resolveLocalPosArg(args, w, line, col);
                yield ScriptValue.Bool.of(worldSession.isEmptyLocal(pos[0], pos[1], pos[2]));
            }
            case "is_visible" -> {
                double[] pos = resolveLocalPosArg(args, w, line, col);
                yield ScriptValue.Bool.of(worldSession.isVisibleLocal(pos[0], pos[1], pos[2]));
            }
            case "find_empty_space" -> {
                if (pass == PhraseCompositionSolver.Pass.SIZING) yield currentPosVec();
                double radius = named.containsKey("radius") ? named.get("radius").asNumber(line, col)
                        : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 5.0);
                boolean randomPick = named.containsKey("random") && named.get("random").isTruthy();
                List<double[]> candidates = worldSession.findEmptySpacesLocal(w.x, w.y, w.z, radius, randomPick ? 8 : 1);
                if (candidates.isEmpty()) yield currentPosVec();
                double[] chosen = randomPick ? candidates.get(sandbox.rng().nextInt(candidates.size())) : candidates.get(0);
                yield new ScriptValue.Vec3Val(chosen[0], chosen[1], chosen[2]);
            }
            case "find_matching_space" -> {
                if (pass == PhraseCompositionSolver.Pass.SIZING) yield currentPosVec();
                double radius = named.containsKey("radius") ? named.get("radius").asNumber(line, col)
                        : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 5.0);
                String blockId = named.containsKey("block") ? named.get("block").asString() : null;
                String stateKey = named.containsKey("state") ? named.get("state").asString() : null;
                String stateVal = named.containsKey("value") ? named.get("value").asString() : null;
                boolean reqEmpty = !named.containsKey("empty") || named.get("empty").isTruthy();
                boolean randomPick = !named.containsKey("random") || named.get("random").isTruthy();
                List<double[]> candidates = worldSession.findMatchingPositionsLocal(
                        w.x, w.y, w.z, radius, blockId, stateKey, stateVal, reqEmpty, 12);
                if (candidates.isEmpty()) yield currentPosVec();
                double[] chosen = randomPick ? candidates.get(sandbox.rng().nextInt(candidates.size())) : candidates.get(0);
                yield new ScriptValue.Vec3Val(chosen[0], chosen[1], chosen[2]);
            }
            case "find_surface" -> {
                String dir = named.containsKey("direction") ? named.get("direction").asString()
                        : (!args.isEmpty() ? args.get(0).asString() : "forward");
                double maxDist = named.containsKey("max_distance") ? named.get("max_distance").asNumber(line, col)
                        : (args.size() >= 2 ? args.get(1).asNumber(line, col) : 10.0);
                var hit = worldSession.findSurfaceLocal(w.x, w.y, w.z, dir, maxDist);
                if (!hit.exists()) yield new ScriptValue.SurfaceVal(hit, w.x, w.y, w.z);
                double[] localPos = worldSession.frame().worldToLocal(hit.wx(), hit.wy(), hit.wz());
                yield new ScriptValue.SurfaceVal(hit, localPos[0], localPos[1], localPos[2]);
            }
            case "align_to_wall" -> {
                if (pass == PhraseCompositionSolver.Pass.SIZING) yield currentPosVec();
                String dir = named.containsKey("direction") ? named.get("direction").asString()
                        : (!args.isEmpty() ? args.get(0).asString() : "forward");
                double offset = named.containsKey("offset") ? named.get("offset").asNumber(line, col)
                        : (args.size() >= 2 ? args.get(1).asNumber(line, col) : 0.14);
                var hit = worldSession.findSurfaceLocal(w.x, w.y, w.z, dir, 12.0);
                if (!hit.exists()) yield currentPosVec();
                double safeOffset = Math.clamp(offset, 0.05, 1.5);
                double wx = hit.wx() + hit.nx() * safeOffset;
                double wy = hit.wy() + hit.ny() * safeOffset;
                double wz = hit.wz() + hit.nz() * safeOffset;
                double[] localPos = worldSession.frame().worldToLocal(wx, wy, wz);
                double[] localNormal = worldSession.frame().worldDirToLocal(hit.nx(), hit.ny(), hit.nz());
                w.rotY = Math.toDegrees(Math.atan2(localNormal[0], localNormal[2]));
                w.rotExplicit = true;
                w.x = localPos[0];
                w.y = localPos[1];
                w.z = localPos[2];
                w.positionExplicit = true;
                yield new ScriptValue.Vec3Val(localPos[0], localPos[1], localPos[2]);
            }
            case "snap_to_block" -> {
                if (pass == PhraseCompositionSolver.Pass.SIZING) yield currentPosVec();
                double[] pos = resolveLocalPosArg(args, w, line, col);
                double[] snapped = worldSession.snapToBlockLocal(pos[0], pos[1], pos[2]);
                yield new ScriptValue.Vec3Val(snapped[0], snapped[1], snapped[2]);
            }
            case "avoid_collision" -> {
                if (pass == PhraseCompositionSolver.Pass.SIZING) yield currentPosVec();
                double radius = named.containsKey("radius") ? named.get("radius").asNumber(line, col)
                        : (!args.isEmpty() ? args.get(0).asNumber(line, col) : 5.0);
                if (!worldSession.blockAtLocal(w.x, w.y, w.z).hasCollision()) {
                    yield currentPosVec();
                }
                List<double[]> candidates = worldSession.findEmptySpacesLocal(w.x, w.y, w.z, radius, 1);
                if (candidates.isEmpty()) yield currentPosVec();
                double[] chosen = candidates.get(0);
                yield new ScriptValue.Vec3Val(chosen[0], chosen[1], chosen[2]);
            }
            case "face_player" -> {
                var eye = worldSession.view().playerEye();
                double[] rot = worldSession.facePointRotation(w.x, w.y, w.z, eye[0], eye[1], eye[2]);
                w.rotX = rot[0];
                w.rotY = rot[1];
                w.rotExplicit = true;
                yield new ScriptValue.Vec3Val(w.rotX, w.rotY, w.rotZ);
            }
            case "face_camera" -> {
                var c = worldSession.view().camera();
                double[] rot = worldSession.facePointRotation(w.x, w.y, w.z, c.x(), c.y(), c.z());
                w.rotX = rot[0];
                w.rotY = rot[1];
                w.rotExplicit = true;
                yield new ScriptValue.Vec3Val(w.rotX, w.rotY, w.rotZ);
            }
            default -> throw new LyricaScriptException(
                    LyricaScriptException.Kind.RUNTIME, line, col,
                    "Função ambiental desconhecida: '" + name + "'");
        };
    }

    private static double[] resolveLocalPosArg(List<ScriptValue> args, WordLayoutState w, int line, int col) {
        if (args.isEmpty()) return new double[]{ w.x, w.y, w.z };
        if (args.size() == 1) return parseVec3(args.get(0), w.z, line, col);
        if (args.size() >= 2) {
            return new double[]{
                    args.get(0).asNumber(line, col),
                    args.get(1).asNumber(line, col),
                    args.size() >= 3 ? args.get(2).asNumber(line, col) : w.z
            };
        }
        return new double[]{ w.x, w.y, w.z };
    }

    private WordLayoutState requireWordTarget(ScriptValue value, int line, int col) {
        if (!(value instanceof ScriptValue.WordRefVal ref)) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.RUNTIME, line, col,
                    "Esperada referência de palavra (ex: previous, next, words[0]), encontrado " + value.typeName());
        }
        if (!ref.exists() || ref.wordIndex() >= states.size()) {
            return null;
        }
        if (depOut != null && ref.wordIndex() != currentIndex) {
            depOut.add(ref.wordIndex());
        }
        return states.get(ref.wordIndex());
    }

    private ScriptValue.Vec3Val currentPosVec() {
        WordLayoutState w = self();
        return new ScriptValue.Vec3Val(w.x, w.y, w.z);
    }

    private ScriptValue.Vec3Val toVec(double[] xyz) {
        if (pass == PhraseCompositionSolver.Pass.SIZING) {
            return currentPosVec();
        }
        return new ScriptValue.Vec3Val(xyz[0], xyz[1], xyz[2]);
    }

    private List<Integer> wordSelection(ScriptValue.ListVal list, int line, int col) {
        var selected = new java.util.LinkedHashSet<Integer>();
        for (var element : list.elements()) {
            if (!(element instanceof ScriptValue.WordRefVal ref))
                throw new LyricaScriptException(LyricaScriptException.Kind.RUNTIME, line, col, "Esperava uma lista de palavras");
            if (ref.exists() && ref.wordIndex() < states.size()) selected.add(ref.wordIndex());
        }
        return List.copyOf(selected);
    }

    private static double optionNumber(List<ScriptValue> args, Map<String, ScriptValue> named,
                                       String key, int index, double fallback, int line, int col) {
        var option = named.get(key);
        return option != null ? option.asNumber(line, col)
                : args.size() > index ? args.get(index).asNumber(line, col) : fallback;
    }

    private static double extreme(List<ScriptValue> args, boolean min, int line, int col) {
        if (args.isEmpty()) throw argCount(min ? "min" : "max", "ao menos 1", 0, line, col);
        List<ScriptValue> pool = args.size() == 1 && args.get(0) instanceof ScriptValue.ListVal list
                ? list.elements() : args;
        if (pool.isEmpty()) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.RUNTIME, line, col,
                    (min ? "min" : "max") + "() não aceita lista vazia");
        }
        double best = pool.get(0).asNumber(line, col);
        for (int i = 1; i < pool.size(); i++) {
            double v = pool.get(i).asNumber(line, col);
            best = min ? Math.min(best, v) : Math.max(best, v);
        }
        return best;
    }

    private static LyricaScriptException argCount(String fn, String expected, int got, int line, int col) {
        return new LyricaScriptException(
                LyricaScriptException.Kind.RUNTIME, line, col,
                "Função '" + fn + "' espera " + expected + " argumento(s), recebeu " + got);
    }
}
