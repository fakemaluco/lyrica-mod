package dev.relaylyrics.client.studio.animation;

import java.util.List;
import java.util.Locale;

/**
 * Immutable data structures for LyricaScript's After Effects–inspired Animation Engine.
 */
public final class AnimationModels {
    private AnimationModels() { }

    public enum Stage {
        ENTER,
        ACTIVE,
        IDLE,
        EXIT,
        BEAT,
        BAR,
        MUSIC_EVENT
    }

    public enum Scope {
        PHRASE,
        GROUP,
        WORD,
        CHAR;

        public static Scope parse(String raw, Scope fallback) {
            if (raw == null || raw.isBlank()) return fallback;
            return switch (raw.strip().toLowerCase(Locale.ROOT)) {
                case "phrase", "line", "frase" -> PHRASE;
                case "group", "grupo" -> GROUP;
                case "word", "palavra" -> WORD;
                case "char", "character", "letter", "letra", "caractere" -> CHAR;
                default -> fallback;
            };
        }
    }

    public enum BlendMode {
        REPLACE,
        ADDITIVE,
        MULTIPLY;

        public static BlendMode parse(String raw, BlendMode fallback) {
            if (raw == null || raw.isBlank()) return fallback;
            return switch (raw.strip().toLowerCase(Locale.ROOT)) {
                case "add", "additive" -> ADDITIVE;
                case "mul", "multiply" -> MULTIPLY;
                case "replace", "override" -> REPLACE;
                default -> fallback;
            };
        }
    }

    public enum AnimProperty {
        POSITION_X,
        POSITION_Y,
        POSITION_Z,
        SCALE,
        SCALE_X,
        SCALE_Y,
        SCALE_Z,
        ROTATION_X,
        ROTATION_Y,
        ROTATION_Z,
        OPACITY,
        COLOR,
        GLOW,
        CHAR_SPACING,
        ANCHOR_X,
        ANCHOR_Y,
        BLUR,
        BLOOM_RADIUS,
        BLOOM_INTENSITY,
        SHADOW_BLUR,
        SHADOW_OPACITY,
        SHADOW_SPREAD,
        EXTRUDE_DEPTH,
        CHROMATIC_ABERRATION;

        public static AnimProperty parse(String raw) {
            if (raw == null || raw.isBlank()) return null;
            return switch (raw.strip().toLowerCase(Locale.ROOT)) {
                case "position.x", "pos.x", "x", "offset_x" -> POSITION_X;
                case "position.y", "pos.y", "y", "offset_y" -> POSITION_Y;
                case "position.z", "pos.z", "z", "depth", "offset_z" -> POSITION_Z;
                case "scale" -> SCALE;
                case "scale.x", "scale_x" -> SCALE_X;
                case "scale.y", "scale_y" -> SCALE_Y;
                case "scale.z", "scale_z" -> SCALE_Z;
                case "rotation.x", "rot.x", "rotation_x" -> ROTATION_X;
                case "rotation.y", "rot.y", "rotation_y" -> ROTATION_Y;
                case "rotation.z", "rot.z", "rotation.angle", "rotation", "rotation_z" -> ROTATION_Z;
                case "opacity", "alpha" -> OPACITY;
                case "color", "face_color" -> COLOR;
                case "glow", "emissive" -> GLOW;
                case "char_spacing", "spacing", "tracking" -> CHAR_SPACING;
                case "anchor.x", "anchor_x" -> ANCHOR_X;
                case "anchor.y", "anchor_y" -> ANCHOR_Y;
                case "extrude_depth", "extrusion" -> EXTRUDE_DEPTH;
                case "chromatic_aberration", "rgb_split" -> CHROMATIC_ABERRATION;
                case "blur" -> BLUR;
                case "bloom_radius" -> BLOOM_RADIUS;
                case "bloom_intensity", "bloom" -> BLOOM_INTENSITY;
                case "shadow_blur" -> SHADOW_BLUR;
                case "shadow_opacity" -> SHADOW_OPACITY;
                case "shadow_spread" -> SHADOW_SPREAD;
                default -> null;
            };
        }
    }

    public record Keyframe(
            double timeSec,
            double value,
            Integer colorValue,
            EasingCurves.EasingSpec easing,
            dev.relaylyrics.client.studio.script.ScriptAst.Expr timeExpr,
            dev.relaylyrics.client.studio.script.ScriptAst.Expr valueExpr) {
        public Keyframe {
            timeSec = Double.isFinite(timeSec) ? Math.max(0.0, timeSec) : 0.0;
            value = Double.isFinite(value) ? value : 0.0;
            easing = easing == null ? EasingCurves.EasingSpec.LINEAR : easing;
        }

        public Keyframe(double timeSec, double value, Integer colorValue, EasingCurves.EasingSpec easing) {
            this(timeSec, value, colorValue, easing, null, null);
        }
    }

    public enum StaggerOrder {
        FORWARD, REVERSE, CENTER_OUT, EDGES_IN;

        double rank(int index, int count) {
            if (count < 2) return 0;
            double center = (count - 1) / 2.0;
            int slot = Math.clamp(index, 0, count - 1);
            return switch (this) {
                case FORWARD -> slot;
                case REVERSE -> count - 1 - slot;
                case CENTER_OUT -> Math.abs(slot - center) - (count % 2 == 0 ? .5 : 0);
                case EDGES_IN -> Math.min(slot, count - 1 - slot);
            };
        }
    }

    public record AnimationTrack(
            Stage stage,
            Scope scope,
            AnimProperty property,
            List<Keyframe> keyframes,
            double delaySec,
            double staggerSec,
            double sequenceOffsetSec,
            boolean relative,
            int repeat,
            boolean yoyo,
            boolean musicRelative,
            dev.relaylyrics.client.studio.script.ScriptAst.Expr delayExpr,
            dev.relaylyrics.client.studio.script.ScriptAst.Expr staggerExpr,
            dev.relaylyrics.client.studio.script.ScriptAst.Expr conditionExpr,
            String selector,
            BlendMode blendMode,
            double anticipationSec,
            String musicEvent,
            StaggerOrder staggerOrder, boolean elementRelative) {
        public AnimationTrack {
            staggerOrder = staggerOrder == null ? StaggerOrder.FORWARD : staggerOrder;
            stage = stage == null ? Stage.ENTER : stage;
            scope = scope == null ? Scope.WORD : scope;
            keyframes = keyframes == null ? List.of() : List.copyOf(keyframes);
            delaySec = Double.isFinite(delaySec) ? Math.clamp(delaySec, -2.0, 5.0) : 0.0;
            staggerSec = Double.isFinite(staggerSec) ? Math.clamp(staggerSec, 0.0, 5.0) : 0.0;
            sequenceOffsetSec = Double.isFinite(sequenceOffsetSec) ? Math.max(0.0, sequenceOffsetSec) : 0.0;
            repeat = Math.max(-1, Math.min(repeat, 100));
            selector = selector == null ? "" : selector.strip().toLowerCase(Locale.ROOT);
            blendMode = blendMode == null ? BlendMode.REPLACE : blendMode;
            anticipationSec = Double.isFinite(anticipationSec) ? Math.clamp(anticipationSec, 0.0, 2.0) : 0.0;
            musicEvent = musicEvent == null ? "" : musicEvent.strip().toLowerCase(Locale.ROOT);
        }

        public AnimationTrack(
                Stage stage,
                Scope scope,
                AnimProperty property,
                List<Keyframe> keyframes,
                double delaySec,
                double staggerSec,
                double sequenceOffsetSec,
                boolean relative,
                int repeat,
                boolean yoyo,
                boolean musicRelative) {
            this(stage, scope, property, keyframes, delaySec, staggerSec, sequenceOffsetSec,
                    relative, repeat, yoyo, musicRelative,
                    null, null, null, "", relative ? BlendMode.ADDITIVE : BlendMode.REPLACE, 0.0, "",
                    StaggerOrder.FORWARD, false);
        }

        public double totalKeyframeSpanSec() {
            if (keyframes.isEmpty()) return 0.0;
            return keyframes.get(keyframes.size() - 1).timeSec();
        }
    }

    public record SpringTrack(
            Stage stage,
            Scope scope,
            AnimProperty property,
            double targetValue,
            double stiffness,
            double damping,
            double mass,
            double initialVelocity,
            double delaySec,
            double staggerSec,
            BlendMode blendMode,
            String musicEvent) {
        public SpringTrack {
            stage = stage == null ? Stage.ENTER : stage;
            scope = scope == null ? Scope.WORD : scope;
            targetValue = Double.isFinite(targetValue) ? targetValue : 0.0;
            stiffness = Double.isFinite(stiffness) ? Math.clamp(stiffness, 1.0, 2000.0) : 180.0;
            damping = Double.isFinite(damping) ? Math.clamp(damping, 0.5, 200.0) : 22.0;
            mass = Double.isFinite(mass) ? Math.clamp(mass, 0.1, 20.0) : 1.0;
            initialVelocity = Double.isFinite(initialVelocity) ? initialVelocity : 0.0;
            delaySec = Double.isFinite(delaySec) ? Math.clamp(delaySec, -2.0, 5.0) : 0.0;
            staggerSec = Double.isFinite(staggerSec) ? Math.clamp(staggerSec, 0.0, 5.0) : 0.0;
            blendMode = blendMode == null ? BlendMode.REPLACE : blendMode;
            musicEvent = musicEvent == null ? "" : musicEvent.strip().toLowerCase(Locale.ROOT);
        }
    }

    public record TransitionSpec(
            String style,
            double durationSec,
            boolean preserveMatchingWords) {
        public static final TransitionSpec DEFAULT = new TransitionSpec("crossfade", 0.0, false);

        public TransitionSpec {
            style = style == null || style.isBlank() ? "crossfade" : style.strip().toLowerCase(Locale.ROOT);
            durationSec = Double.isFinite(durationSec) ? Math.clamp(durationSec, 0.0, 3.0) : 0.0;
        }
    }

    public record AnimationProgram(
            List<AnimationTrack> tracks,
            double transitionOverlapSec,
            boolean hasCharScope,
            boolean hasExitStage,
            List<SpringTrack> springTracks,
            TransitionSpec transitionSpec) {
        public static final AnimationProgram EMPTY = new AnimationProgram(
                List.of(), 0.0, false, false, List.of(), TransitionSpec.DEFAULT);

        public AnimationProgram {
            tracks = tracks == null ? List.of() : List.copyOf(tracks);
            transitionOverlapSec = Double.isFinite(transitionOverlapSec)
                    ? Math.clamp(transitionOverlapSec, 0.0, 3.0) : 0.0;
            springTracks = springTracks == null ? List.of() : List.copyOf(springTracks);
            transitionSpec = transitionSpec == null ? TransitionSpec.DEFAULT : transitionSpec;
        }

        public AnimationProgram(
                List<AnimationTrack> tracks,
                double transitionOverlapSec,
                boolean hasCharScope,
                boolean hasExitStage) {
            this(tracks, transitionOverlapSec, hasCharScope, hasExitStage, List.of(), TransitionSpec.DEFAULT);
        }

        /** Bounded lifetime for a real cue, including the final staggered element. */
        public long exitTailMillis(int wordCount, int charCount, long lineDurationMillis) {
            double end = 0;
            for (var track : tracks) {
                if (track.stage() != Stage.EXIT || track.keyframes().isEmpty()) continue;
                int count = track.scope() == Scope.PHRASE ? 1 : track.scope() == Scope.CHAR ? charCount : wordCount;
                double rank = Math.max(0, count - 1);
                double span = track.totalKeyframeSpanSec();
                if (track.musicRelative()) span *= Math.max(.25, transitionOverlapSec);
                else if (track.elementRelative()) span *= Math.max(.001, lineDurationMillis / 1000.0);
                double duration = span * (track.repeat() < 0 ? 1 : track.repeat() + 1);
                double delay = track.delayExpr() == null ? track.delaySec() : 5.0;
                double stagger = track.staggerExpr() == null ? track.staggerSec() * rank : (rank > 0 ? 5.0 : 0.0);
                if (track.keyframes().stream().anyMatch(k -> k.timeExpr() != null)) duration = Math.max(duration, 3.0);
                end = Math.max(end, Math.max(.15, delay + track.sequenceOffsetSec() + stagger
                        - track.anticipationSec() + duration));
            }
            for (var spring : springTracks) if (spring.stage() == Stage.EXIT) {
                int count = spring.scope() == Scope.PHRASE ? 1 : spring.scope() == Scope.CHAR ? charCount : wordCount;
                end = Math.max(end, spring.delaySec() + spring.staggerSec() * Math.max(0, count - 1) + .8);
            }
            if (end <= 0 && !hasExitStage) return 0;
            return Math.round(Math.clamp(Math.max(end, transitionOverlapSec), .15, 5.75) * 1000);
        }

        public boolean isEmpty() {
            return tracks.isEmpty() && springTracks.isEmpty();
        }
    }
}
