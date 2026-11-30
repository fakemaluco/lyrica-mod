package dev.relaylyrics.client.studio.animation;

import dev.relaylyrics.client.studio.StudioOverrides;
import dev.relaylyrics.client.studio.animation.AnimationModels.*;
import dev.relaylyrics.client.studio.script.ScriptAst;
import dev.relaylyrics.client.studio.script.ScriptValue;

import java.util.List;
import java.util.Map;

/**
 * Stateless, music-clock-driven After Effects–style animation evaluator.
 * Evaluates ENTER, ACTIVE, and EXIT keyframes deterministically from songTimeMillis,
 * completely independent of frame rate (pause, seek, and track switch safe).
 */
public final class AnimationEvaluator {
    private AnimationEvaluator() { }

    public record ElementTiming(
            long songTimeMillis,
            long lineStartMillis,
            long lineEndMillis,
            long elementStartMillis,
            long elementEndMillis,
            int elementIndex,
            int elementCount,
            double exitOverlapSec,
            dev.relaylyrics.client.studio.expression.MusicTelemetry music) {
        public ElementTiming(long songTimeMillis, long lineStartMillis, long lineEndMillis,
                             long elementStartMillis, long elementEndMillis,
                             int elementIndex, int elementCount, double exitOverlapSec) {
            this(songTimeMillis, lineStartMillis, lineEndMillis, elementStartMillis, elementEndMillis,
                    elementIndex, elementCount, exitOverlapSec,
                    dev.relaylyrics.client.studio.expression.MusicTelemetry.UNAVAILABLE);
        }
    }

    public record PreviewSample(
            double x,
            double y,
            double z,
            double scaleX,
            double scaleY,
            double rotZ,
            double opacity,
            int color,
            double glow,
            double charSpacing) {
    }

    public static StudioOverrides.PieceOverride applyToOverride(
            StudioOverrides.PieceOverride base,
            AnimationProgram program,
            Scope scope,
            ElementTiming timing) {
        return applyToOverride(base, program, scope, timing, Map.of());
    }

    public static StudioOverrides.PieceOverride applyToOverride(
            StudioOverrides.PieceOverride base,
            AnimationProgram program,
            Scope scope,
            ElementTiming timing,
            Map<String, Double> dynamicVars) {
        return applyToOverride(base, program, scope, timing, dynamicVars, property -> true);
    }

    public static boolean isPhraseTransform(AnimProperty property) {
        return switch (property) {
            case POSITION_X, POSITION_Y, POSITION_Z, SCALE, SCALE_X, SCALE_Y, SCALE_Z,
                    ROTATION_X, ROTATION_Y, ROTATION_Z, OPACITY, ANCHOR_X, ANCHOR_Y -> true;
            default -> false;
        };
    }

    public static StudioOverrides.PieceOverride applyToOverride(
            StudioOverrides.PieceOverride base, AnimationProgram program, Scope scope,
            ElementTiming timing, Map<String, Double> dynamicVars,
            java.util.function.Predicate<AnimProperty> properties) {
        if (program == null || program.isEmpty() || timing == null) {
            return base == null ? StudioOverrides.PieceOverride.EMPTY : base;
        }
        StudioOverrides.PieceOverride b = base == null ? StudioOverrides.PieceOverride.EMPTY : base;

        double offsetX = b.offsetX() != null ? b.offsetX() : 0.0;
        double offsetY = b.offsetY() != null ? b.offsetY() : 0.0;
        double offsetZ = b.offsetDepth() != null ? b.offsetDepth() : 0.0;
        double scale = b.scaleMultiplier() != null ? b.scaleMultiplier() : 1.0;
        Double scaleX = b.scaleX();
        Double scaleY = b.scaleY();
        Double scaleZ = b.scaleZ();
        double rotX = b.rotationX() != null ? b.rotationX() : 0.0;
        double rotY = b.rotationY() != null ? b.rotationY() : 0.0;
        double rotZ = b.rotationDegrees() != null ? b.rotationDegrees() : 0.0;
        double opacity = b.alphaMultiplier() != null ? b.alphaMultiplier() : 1.0;
        Integer color = b.faceColor();
        Double glow = b.emissive();
        Double charSpacing = b.charSpacing();
        Double anchorX = b.anchorX();
        Double anchorY = b.anchorY();
        Double shadowBlur = b.shadowBlur();
        Double shadowOpacity = b.shadowOpacity();
        Double shadowSpread = b.shadowSpread();
        Double bloomRadius = b.bloomRadius();
        Double bloomIntensity = b.bloomIntensity();
        Double blur = b.blur();

        boolean touchedX = b.offsetX() != null;
        boolean touchedY = b.offsetY() != null;
        boolean touchedZ = b.offsetDepth() != null;
        boolean touchedScale = b.scaleMultiplier() != null;
        boolean touchedRotX = b.rotationX() != null;
        boolean touchedRotY = b.rotationY() != null;
        boolean touchedRotZ = b.rotationDegrees() != null;
        boolean touchedOpacity = b.alphaMultiplier() != null;

        for (AnimationTrack track : program.tracks()) {
            if (track.scope() != scope || !properties.test(track.property())) continue;
            if (!matchesSelector(track.selector(), timing)) continue;
            if (track.conditionExpr() != null && !evalCondition(track.conditionExpr(), timing, dynamicVars)) continue;
            if (!isStageActive(track, timing)) continue;

            double elapsedSec = stageElapsedSec(track.stage(), track, timing, dynamicVars);
            if (elapsedSec < 0.0) {
                if (track.stage() != Stage.ENTER || track.keyframes().isEmpty()) continue;
                elapsedSec = 0.0;
            }
            SampledValue sampled = sampleTrack(track, elapsedSec, timing, dynamicVars);
            if (sampled == null) continue;

            double stageWeight = track.stage() == Stage.IDLE ? idleFadeWeight(timing) : 1.0;
            if (stageWeight <= 1e-4) continue;

            BlendMode mode = track.blendMode() != null ? track.blendMode()
                    : (track.relative() ? BlendMode.ADDITIVE : BlendMode.REPLACE);
            double val = sampled.num;

            switch (track.property()) {
                case POSITION_X -> { offsetX = blendWeighted(offsetX, val, mode, stageWeight); touchedX = true; }
                case POSITION_Y -> { offsetY = blendWeighted(offsetY, val, mode, stageWeight); touchedY = true; }
                case POSITION_Z -> { offsetZ = blendWeighted(offsetZ, val, mode, stageWeight); touchedZ = true; }
                case SCALE -> {
                    if (mode == BlendMode.ADDITIVE) scale = scale + val * stageWeight;
                    else if (mode == BlendMode.MULTIPLY) scale = scale * (1.0 + (sampled.num - 1.0) * stageWeight);
                    else scale = scale + (sampled.num - scale) * stageWeight;
                    touchedScale = true;
                }
                case SCALE_X -> scaleX = blendWeighted(scaleX != null ? scaleX : 1.0, val, mode, stageWeight);
                case SCALE_Y -> scaleY = blendWeighted(scaleY != null ? scaleY : 1.0, val, mode, stageWeight);
                case SCALE_Z -> scaleZ = blendWeighted(scaleZ != null ? scaleZ : 1.0, val, mode, stageWeight);
                case ROTATION_X -> { rotX = blendWeighted(rotX, val, mode, stageWeight); touchedRotX = true; }
                case ROTATION_Y -> { rotY = blendWeighted(rotY, val, mode, stageWeight); touchedRotY = true; }
                case ROTATION_Z -> { rotZ = blendWeighted(rotZ, val, mode, stageWeight); touchedRotZ = true; }
                case OPACITY -> {
                    if (mode == BlendMode.ADDITIVE) opacity = opacity + val * stageWeight;
                    else if (mode == BlendMode.MULTIPLY) opacity = opacity * (1.0 + (sampled.num - 1.0) * stageWeight);
                    else opacity = opacity + (sampled.num - opacity) * stageWeight;
                    touchedOpacity = true;
                }
                case COLOR -> { if (sampled.color != null) color = sampled.color; }
                case GLOW -> glow = blendWeighted(glow != null ? glow : 0.0, val, mode, stageWeight);
                case CHAR_SPACING -> charSpacing = blendWeighted(charSpacing != null ? charSpacing : 0.0, val, mode, stageWeight);
                case ANCHOR_X -> anchorX = blendWeighted(anchorX != null ? anchorX : 0.0, val, mode, stageWeight);
                case ANCHOR_Y -> anchorY = blendWeighted(anchorY != null ? anchorY : 0.0, val, mode, stageWeight);
                case BLUR -> blur = blendWeighted(blur != null ? blur : 0.0, val, mode, stageWeight);
                case BLOOM_RADIUS -> bloomRadius = blendWeighted(bloomRadius != null ? bloomRadius : 0.25, val, mode, stageWeight);
                case BLOOM_INTENSITY -> bloomIntensity = blendWeighted(bloomIntensity != null ? bloomIntensity : 0.0, val, mode, stageWeight);
                case SHADOW_BLUR -> shadowBlur = blendWeighted(shadowBlur != null ? shadowBlur : 0.0, val, mode, stageWeight);
                case SHADOW_OPACITY -> shadowOpacity = blendWeighted(shadowOpacity != null ? shadowOpacity : 0.45, val, mode, stageWeight);
                case EXTRUDE_DEPTH, CHROMATIC_ABERRATION -> { }
                case SHADOW_SPREAD -> shadowSpread = blendWeighted(shadowSpread != null ? shadowSpread : 0.0, val, mode, stageWeight);
            }
        }

        return new StudioOverrides.PieceOverride(
                touchedOpacity ? opacity : null,
                touchedScale ? scale : null,
                touchedX ? offsetX : null,
                touchedY ? offsetY : null,
                touchedZ ? offsetZ : null,
                touchedRotZ ? rotZ : null,
                touchedRotX ? rotX : null,
                touchedRotY ? rotY : null,
                color,
                b.sideColor(),
                b.volumetric(),
                b.outline(),
                b.outlineColor(),
                b.bold(),
                b.italic(),
                b.underline(),
                b.strikethrough(),
                b.obfuscated(),
                glow,
                b.ambientLight(),
                b.lightBlend(),
                scaleX,
                scaleY,
                scaleZ,
                charSpacing,
                anchorX,
                anchorY,
                b.skewX(), b.skewY(), b.textCase(), b.fontFamily(), b.fontWeight(), b.outlineWidth(),
                b.fillEnabled(), b.hollow(), b.gradientEnd(), b.shadow(), b.shadowColor(), b.shadowOffsetX(), b.shadowOffsetY(),
                b.layoutMode(), b.visuals(),
                shadowBlur, shadowOpacity, shadowSpread, bloomRadius, bloomIntensity, blur
        ).sanitize();
    }

    public static PreviewSample samplePreview(
            AnimationProgram program,
            double timeSec,
            double totalDurationSec,
            int wordIndex,
            int wordCount) {
        double dur = Math.max(0.5, totalDurationSec);
        long totalMs = Math.round(dur * 1000.0);
        long songMs = Math.round(Math.clamp(timeSec, 0.0, dur) * 1000.0);
        long exitLeadMs = Math.round(Math.min(dur * 0.3, Math.max(0.35, program != null ? program.transitionOverlapSec() : 0.35)) * 1000.0);
        long lineEndMs = Math.max(200L, totalMs - exitLeadMs);
        ElementTiming timing = new ElementTiming(
                songMs, 0L, lineEndMs, 0L, lineEndMs, wordIndex, Math.max(1, wordCount),
                exitLeadMs / 1000.0);
        StudioOverrides.PieceOverride ov = applyToOverride(StudioOverrides.PieceOverride.EMPTY, program, Scope.WORD, timing);
        double baseScale = ov.scaleMultiplier() != null ? ov.scaleMultiplier() : 1.0;
        double sx = baseScale * (ov.scaleX() != null ? ov.scaleX() : 1.0);
        double sy = baseScale * (ov.scaleY() != null ? ov.scaleY() : 1.0);
        return new PreviewSample(
                ov.offsetX() != null ? ov.offsetX() : 0.0,
                ov.offsetY() != null ? ov.offsetY() : 0.0,
                ov.offsetDepth() != null ? ov.offsetDepth() : 0.0,
                sx, sy,
                ov.rotationDegrees() != null ? ov.rotationDegrees() : 0.0,
                ov.alphaMultiplier() != null ? ov.alphaMultiplier() : 1.0,
                ov.faceColor() != null ? ov.faceColor() : 0xFFFFFF,
                ov.emissive() != null ? ov.emissive() : 0.0,
                ov.charSpacing() != null ? ov.charSpacing() : 0.0);
    }

    private static double blendNum(double current, double sampled, BlendMode mode) {
        return switch (mode) {
            case ADDITIVE -> current + sampled;
            case MULTIPLY -> current * sampled;
            case REPLACE -> sampled;
        };
    }

    private static double blendScale(Double current, double sampled, BlendMode mode) {
        double cur = current != null ? current : 1.0;
        return switch (mode) {
            case ADDITIVE -> cur + sampled;
            case MULTIPLY -> cur * sampled;
            case REPLACE -> sampled;
        };
    }

    private static boolean matchesSelector(String selector, ElementTiming timing) {
        if (selector == null || selector.isEmpty() || "all".equals(selector)) return true;
        return switch (selector) {
            case "odd" -> (timing.elementIndex() % 2) == 1;
            case "even" -> (timing.elementIndex() % 2) == 0;
            case "first" -> timing.elementIndex() == 0;
            case "last" -> timing.elementIndex() == Math.max(0, timing.elementCount() - 1);
            default -> {
                if (selector.startsWith("index:")) {
                    try {
                        yield timing.elementIndex() == Integer.parseInt(selector.substring(6).trim());
                    } catch (NumberFormatException ignored) {
                        yield false;
                    }
                }
                yield true;
            }
        };
    }

    private static double blendWeighted(double current, double sampled, BlendMode mode, double weight) {
        if (weight >= 0.9999) return blendNum(current, sampled, mode);
        double target = blendNum(current, sampled, mode);
        return current + (target - current) * weight;
    }

    public static double phraseEffect(AnimationProgram program, AnimProperty property,
                                      ElementTiming timing, Map<String, Double> vars, double base) {
        double value = base;
        for (var track : program.tracks()) {
            if (track.scope() != Scope.PHRASE || track.property() != property || !isStageActive(track, timing)
                    || !matchesSelector(track.selector(), timing)
                    || (track.conditionExpr() != null && !evalCondition(track.conditionExpr(), timing, vars))) continue;
            double elapsed = stageElapsedSec(track.stage(), track, timing, vars);
            if (elapsed < 0 && track.stage() != Stage.ENTER) continue;
            var sample = sampleTrack(track, elapsed, timing, vars);
            if (sample == null || !Double.isFinite(sample.num())) continue;
            var blend = track.blendMode() != null ? track.blendMode()
                    : track.relative() ? BlendMode.ADDITIVE : BlendMode.REPLACE;
            value = blendWeighted(value, sample.num(), blend, track.stage() == Stage.IDLE ? idleFadeWeight(timing) : 1);
        }
        return value;
    }

    private static double idleFadeWeight(ElementTiming timing) {
        long t = timing.songTimeMillis();
        long fadeStart = timing.lineEndMillis();
        long fadeSpan = Math.max(150L, Math.round(timing.exitOverlapSec() * 1000.0));
        if (t <= fadeStart) return 1.0;
        double u = Math.clamp((t - fadeStart) / (double) fadeSpan, 0.0, 1.0);
        double smooth = u * u * (3.0 - 2.0 * u);
        return 1.0 - smooth;
    }

    public static StudioOverrides.PieceOverride applySpringsToOverride(
            StudioOverrides.PieceOverride base,
            AnimationProgram program,
            Scope scope,
            ElementTiming timing,
            SpringPhysicsEngine springs,
            double dtSec,
            String keyPrefix) {
        if (program == null || program.springTracks().isEmpty() || springs == null || timing == null) {
            return base == null ? StudioOverrides.PieceOverride.EMPTY : base;
        }
        StudioOverrides.PieceOverride b = base == null ? StudioOverrides.PieceOverride.EMPTY : base;
        double offsetX = b.offsetX() != null ? b.offsetX() : 0.0;
        double offsetY = b.offsetY() != null ? b.offsetY() : 0.0;
        double offsetZ = b.offsetDepth() != null ? b.offsetDepth() : 0.0;
        double scale = b.scaleMultiplier() != null ? b.scaleMultiplier() : 1.0;
        double rotX = b.rotationX() != null ? b.rotationX() : 0.0;
        double rotY = b.rotationY() != null ? b.rotationY() : 0.0;
        double rotZ = b.rotationDegrees() != null ? b.rotationDegrees() : 0.0;
        double opacity = b.alphaMultiplier() != null ? b.alphaMultiplier() : 1.0;
        Double glow = b.emissive();
        Double blur = b.blur();
        boolean touchedX = b.offsetX() != null, touchedY = b.offsetY() != null, touchedZ = b.offsetDepth() != null;
        boolean touchedScale = b.scaleMultiplier() != null;
        boolean touchedRotX = b.rotationX() != null, touchedRotY = b.rotationY() != null, touchedRotZ = b.rotationDegrees() != null;
        boolean touchedOpacity = b.alphaMultiplier() != null;

        for (int idx = 0; idx < program.springTracks().size(); idx++) {
            SpringTrack sp = program.springTracks().get(idx);
            if (sp.scope() != scope) continue;
            if (!isSpringStageActive(sp, timing)) continue;
            String key = keyPrefix + ":" + idx + ":" + sp.property().name();
            double initial = switch (sp.property()) {
                case SCALE -> 0.5;
                case OPACITY -> 0.0;
                default -> 0.0;
            };
            double val = springs.step(key, sp.targetValue(), sp.stiffness(), sp.damping(), sp.mass(),
                    sp.initialVelocity(), dtSec, initial);
            BlendMode mode = sp.blendMode();
            switch (sp.property()) {
                case POSITION_X -> { offsetX = blendNum(offsetX, val, mode); touchedX = true; }
                case POSITION_Y -> { offsetY = blendNum(offsetY, val, mode); touchedY = true; }
                case POSITION_Z -> { offsetZ = blendNum(offsetZ, val, mode); touchedZ = true; }
                case SCALE -> { scale = mode == BlendMode.ADDITIVE ? scale + val : val; touchedScale = true; }
                case ROTATION_X -> { rotX = blendNum(rotX, val, mode); touchedRotX = true; }
                case ROTATION_Y -> { rotY = blendNum(rotY, val, mode); touchedRotY = true; }
                case ROTATION_Z -> { rotZ = blendNum(rotZ, val, mode); touchedRotZ = true; }
                case OPACITY -> { opacity = mode == BlendMode.ADDITIVE ? opacity + val : val; touchedOpacity = true; }
                case GLOW -> glow = blendNum(glow != null ? glow : 0.0, val, mode);
                case BLUR -> blur = blendNum(blur != null ? blur : 0.0, val, mode);
                default -> { }
            }
        }
        return new StudioOverrides.PieceOverride(
                touchedOpacity ? opacity : null,
                touchedScale ? scale : null,
                touchedX ? offsetX : null,
                touchedY ? offsetY : null,
                touchedZ ? offsetZ : null,
                touchedRotZ ? rotZ : null,
                touchedRotX ? rotX : null,
                touchedRotY ? rotY : null,
                b.faceColor(), b.sideColor(), b.volumetric(), b.outline(), b.outlineColor(),
                b.bold(), b.italic(), b.underline(), b.strikethrough(), b.obfuscated(),
                glow, b.ambientLight(), b.lightBlend(),
                b.scaleX(), b.scaleY(), b.scaleZ(), b.charSpacing(), b.anchorX(), b.anchorY(),
                b.skewX(), b.skewY(), b.textCase(), b.fontFamily(), b.fontWeight(), b.outlineWidth(),
                b.fillEnabled(), b.hollow(), b.gradientEnd(), b.shadow(), b.shadowColor(), b.shadowOffsetX(), b.shadowOffsetY(),
                b.layoutMode(), b.visuals(),
                b.shadowBlur(), b.shadowOpacity(), b.shadowSpread(), b.bloomRadius(), b.bloomIntensity(), blur
        ).sanitize();
    }

    private static boolean isSpringStageActive(SpringTrack sp, ElementTiming timing) {
        long t = timing.songTimeMillis();
        return switch (sp.stage()) {
            case ENTER -> t >= timing.elementStartMillis() - 120L;
            case ACTIVE, IDLE -> t >= timing.lineStartMillis() && t <= timing.lineEndMillis();
            case EXIT -> t >= timing.lineEndMillis();
            case BEAT, BAR -> timing.music() != null && timing.music().hasBpm() && t >= timing.lineStartMillis();
            case MUSIC_EVENT -> isMusicEventTriggered(sp.musicEvent(), timing.music());
        };
    }

    private static boolean isMusicEventTriggered(String event, dev.relaylyrics.client.studio.expression.MusicTelemetry music) {
        if (music == null || !music.audioAvailable() || event == null || event.isEmpty()) return false;
        return switch (event) {
            case "kick" -> music.kick() >= 0.45;
            case "snare" -> music.snare() >= 0.45;
            case "vocal_peak" -> music.vocalPeak() >= 0.5;
            case "vocal_hold" -> music.vocalHoldSec() >= 0.25;
            case "silence" -> music.silence();
            case "drop" -> music.drop();
            case "section_change" -> music.sectionChanged();
            default -> false;
        };
    }

    private static boolean isStageActive(AnimationTrack track, ElementTiming timing) {
        long t = timing.songTimeMillis();
        long anticipationMs = Math.round(track.anticipationSec() * 1000.0);
        long negDelayMs = track.delaySec() < 0.0 ? Math.round(-track.delaySec() * 1000.0) : 0L;
        return switch (track.stage()) {
            case ENTER -> t >= timing.lineStartMillis() - Math.max(150L, anticipationMs + negDelayMs);
            case ACTIVE -> t >= timing.lineStartMillis() - anticipationMs
                    && t <= timing.lineEndMillis() + Math.round(timing.exitOverlapSec() * 1000.0);
            case IDLE -> t >= timing.lineStartMillis()
                    && t <= timing.lineEndMillis() + Math.max(150L, Math.round(timing.exitOverlapSec() * 1000.0));
            case EXIT -> t >= timing.lineEndMillis();
            case BEAT, BAR -> timing.music() != null && timing.music().hasBpm()
                    && t >= timing.lineStartMillis() && t < timing.lineEndMillis();
            case MUSIC_EVENT -> isMusicEventTriggered(track.musicEvent(), timing.music());
        };
    }

    private static double stageElapsedSec(Stage stage, AnimationTrack track, ElementTiming timing, Map<String, Double> vars) {
        long baseStartMs = switch (stage) {
            case ENTER -> track.scope() == Scope.PHRASE ? timing.lineStartMillis() : timing.elementStartMillis();
            case ACTIVE, IDLE -> timing.lineStartMillis();
            case EXIT -> timing.lineEndMillis();
            case BEAT -> timing.songTimeMillis() - Math.round(timing.music().prevBeatSec() * 1000.0);
            case BAR -> timing.songTimeMillis() - Math.round((timing.music().prevBeatSec()
                    + Math.floorMod(timing.music().beatIndex(), 4) * (60.0 / timing.music().bpm())) * 1000.0);
            case MUSIC_EVENT -> timing.lineStartMillis();
        };
        if (stage == Stage.ENTER && track.scope() != Scope.PHRASE && baseStartMs < timing.lineStartMillis()) {
            baseStartMs = timing.lineStartMillis();
        }
        double staggerVal = track.staggerExpr() != null ? Math.max(0.0, evalNumExpr(track.staggerExpr(), timing, vars)) : track.staggerSec();
        double delayVal = track.delayExpr() != null ? Math.clamp(evalNumExpr(track.delayExpr(), timing, vars), -2.0, 5.0) : track.delaySec();
        double rank = track.staggerOrder().rank(timing.elementIndex(), timing.elementCount());
        double staggerDelay = staggerVal * rank;
        // Absolute-time entrances share a finite budget. Preserve authored normalized timing.
        if (stage == Stage.ENTER && !track.elementRelative() && !track.musicRelative()
                && track.repeat() == 0 && track.scope() != Scope.PHRASE) {
            double available = Math.max(.06, (timing.lineEndMillis() - timing.lineStartMillis()) / 1000.0);
            double maxRank = switch (track.staggerOrder()) {
                case CENTER_OUT, EDGES_IN -> Math.floor(Math.max(0, timing.elementCount() - 1) / 2.0);
                default -> Math.max(0, timing.elementCount() - 1);
            };
            double budget = Math.min(.45, available * .35);
            double totalStagger = staggerVal * maxRank;
            if (totalStagger > budget && totalStagger > 0) staggerDelay *= budget / totalStagger;
        }
        double totalDelay = delayVal + track.sequenceOffsetSec() + staggerDelay - track.anticipationSec();

        if (track.elementRelative()) {
            long span = track.scope() == Scope.PHRASE ? timing.lineEndMillis() - timing.lineStartMillis()
                    : timing.elementEndMillis() - timing.elementStartMillis();
            return (timing.songTimeMillis() - baseStartMs) / (double) Math.max(1, span) - totalDelay;
        }
        if (track.musicRelative()) {
            long spanMs = switch (stage) {
                case ENTER, ACTIVE, IDLE, MUSIC_EVENT -> Math.max(1L, timing.lineEndMillis() - timing.lineStartMillis());
                case EXIT -> Math.max(100L, Math.round(Math.max(0.25, timing.exitOverlapSec()) * 1000.0));
                case BEAT -> Math.round(60_000.0 / timing.music().bpm());
                case BAR -> Math.round(240_000.0 / timing.music().bpm());
            };
            double norm = (timing.songTimeMillis() - baseStartMs) / (double) spanMs;
            return norm - totalDelay;
        }
        double rawSec = (timing.songTimeMillis() - baseStartMs) / 1000.0;
        double elapsed = rawSec - totalDelay;
        if (stage == Stage.ENTER && track.repeat() == 0 && track.totalKeyframeSpanSec() > 0
                && track.keyframes().stream().noneMatch(k -> k.timeExpr() != null)) {
            double available = Math.max(.06, (timing.lineEndMillis() - baseStartMs) / 1000.0 - totalDelay);
            double span = track.totalKeyframeSpanSec();
            if (available < span && elapsed > 0) elapsed *= span / available;
        }
        return elapsed;
    }

    private record SampledValue(double num, Integer color) { }

    private static SampledValue sampleTrack(
            AnimationTrack track,
            double elapsedSec,
            ElementTiming timing,
            Map<String, Double> vars) {
        List<Keyframe> kfs = track.keyframes();
        if (kfs.isEmpty()) return null;
        if (kfs.size() == 1) {
            Keyframe k = kfs.get(0);
            double v = k.valueExpr() != null ? evalNumExpr(k.valueExpr(), timing, vars) : k.value();
            return new SampledValue(v, k.colorValue());
        }
        Keyframe lastRaw = kfs.get(kfs.size() - 1);
        double duration = lastRaw.timeExpr() != null ? Math.max(0.0, evalNumExpr(lastRaw.timeExpr(), timing, vars)) : track.totalKeyframeSpanSec();
        if (duration <= 1e-6) {
            double v = lastRaw.valueExpr() != null ? evalNumExpr(lastRaw.valueExpr(), timing, vars) : lastRaw.value();
            return new SampledValue(v, lastRaw.colorValue());
        }

        double t = Math.max(0.0, elapsedSec);
        int repeat = track.repeat();
        if (repeat == 0) {
            t = Math.min(t, duration);
        } else {
            double maxTime = repeat < 0 ? Double.POSITIVE_INFINITY : duration * (repeat + 1);
            if (t >= maxTime) {
                boolean endReversed = track.yoyo() && (repeat % 2 == 1);
                Keyframe endKf = endReversed ? kfs.get(0) : lastRaw;
                double v = endKf.valueExpr() != null ? evalNumExpr(endKf.valueExpr(), timing, vars) : endKf.value();
                return new SampledValue(v, endKf.colorValue());
            }
            int cycle = (int) Math.floor(t / duration);
            double local = t - cycle * duration;
            if (track.yoyo() && (cycle % 2 == 1)) {
                local = duration - local;
            }
            t = Math.clamp(local, 0.0, duration);
        }

        for (int i = 1; i < kfs.size(); i++) {
            Keyframe prev = kfs.get(i - 1);
            Keyframe curr = kfs.get(i);
            double prevT = prev.timeExpr() != null ? Math.max(0.0, evalNumExpr(prev.timeExpr(), timing, vars)) : prev.timeSec();
            double currT = curr.timeExpr() != null ? Math.max(prevT, evalNumExpr(curr.timeExpr(), timing, vars)) : curr.timeSec();
            if (t <= currT || i == kfs.size() - 1) {
                double segSpan = currT - prevT;
                double localT = segSpan <= 1e-9 ? 1.0 : Math.clamp((t - prevT) / segSpan, 0.0, 1.0);
                double easedT = curr.easing().sample(localT);
                if (track.property() == AnimProperty.COLOR && prev.colorValue() != null && curr.colorValue() != null) {
                    return new SampledValue(0.0, lerpColor(prev.colorValue(), curr.colorValue(), easedT));
                }
                double prevV = prev.valueExpr() != null ? evalNumExpr(prev.valueExpr(), timing, vars) : prev.value();
                double currV = curr.valueExpr() != null ? evalNumExpr(curr.valueExpr(), timing, vars) : curr.value();
                double val = prevV + (currV - prevV) * easedT;
                return new SampledValue(val, curr.colorValue());
            }
        }
        double v = lastRaw.valueExpr() != null ? evalNumExpr(lastRaw.valueExpr(), timing, vars) : lastRaw.value();
        return new SampledValue(v, lastRaw.colorValue());
    }

    private static boolean evalCondition(ScriptAst.Expr expr, ElementTiming timing, Map<String, Double> vars) {
        return Math.abs(evalNumExpr(expr, timing, vars)) > 1e-9;
    }

    private static double evalNumExpr(ScriptAst.Expr expr, ElementTiming timing, Map<String, Double> vars) {
        if (expr == null) return 0.0;
        return switch (expr) {
            case ScriptAst.LiteralExpr lit -> lit.value() instanceof ScriptValue.Bool b ? (b.value() ? 1.0 : 0.0)
                    : (lit.value() instanceof ScriptValue.Num n ? n.value() : 0.0);
            case ScriptAst.VarExpr v -> switch (v.name()) {
                case "index" -> timing.elementIndex();
                case "total" -> timing.elementCount();
                case "time" -> timing.songTimeMillis() / 1000.0;
                default -> vars != null ? vars.getOrDefault(v.name(), 0.0) : 0.0;
            };
            case ScriptAst.CallExpr call -> evaluateAudioCall(call, timing, vars);
            case ScriptAst.UnaryExpr u -> {
                double val = evalNumExpr(u.operand(), timing, vars);
                yield switch (u.op()) {
                    case NEG -> -val;
                    case POS -> val;
                    case NOT -> Math.abs(val) < 1e-9 ? 1.0 : 0.0;
                };
            }
            case ScriptAst.BinaryExpr b -> {
                double l = evalNumExpr(b.left(), timing, vars);
                double r = evalNumExpr(b.right(), timing, vars);
                yield switch (b.op()) {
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
            default -> 0.0;
        };
    }

    private static double evaluateAudioCall(ScriptAst.CallExpr call, ElementTiming timing,
                                            Map<String, Double> vars) {
        var music = timing.music();
        double first = call.args().isEmpty() ? 0 : evalNumExpr(call.args().getFirst(), timing, vars);
        return switch (call.name()) {
            case "beat" -> music.hasBeat() ? music.beat() : first;
            case "bass" -> music.hasAudio() ? music.bass() : first;
            case "mid" -> music.hasAudio() ? music.mid() : first;
            case "treble" -> music.hasAudio() ? music.treble() : first;
            case "frequency_split" -> music.hasAudio() && call.args().size() == 3
                    ? first * music.bass() + evalNumExpr(call.args().get(1), timing, vars) * music.mid()
                    + evalNumExpr(call.args().get(2), timing, vars) * music.treble() : 0;
            case "beat_accumulator" -> first * beatsInPhrase(timing);
            default -> 0;
        };
    }

    private static double beatsInPhrase(ElementTiming timing) {
        var music = timing.music();
        if (!music.hasBeat() || !music.hasBpm()) return 0;
        double period = 60_000 / music.bpm();
        double latest = timing.songTimeMillis() - music.prevBeatSec() * 1000;
        if (latest >= timing.lineEndMillis()) {
            latest -= (Math.floor((latest - timing.lineEndMillis()) / period) + 1) * period;
        }
        return latest < timing.lineStartMillis() ? 0 : 1 + Math.floor((latest - timing.lineStartMillis()) / period);
    }

    public static int lerpColor(int c1, int c2, double t) {
        double u = Math.clamp(t, 0.0, 1.0);
        int r1 = (c1 >> 16) & 255, g1 = (c1 >> 8) & 255, b1 = c1 & 255;
        int r2 = (c2 >> 16) & 255, g2 = (c2 >> 8) & 255, b2 = c2 & 255;
        int r = Math.clamp((int) Math.round(r1 + (r2 - r1) * u), 0, 255);
        int g = Math.clamp((int) Math.round(g1 + (g2 - g1) * u), 0, 255);
        int b = Math.clamp((int) Math.round(b1 + (b2 - b1) * u), 0, 255);
        return (r << 16) | (g << 8) | b;
    }
}
