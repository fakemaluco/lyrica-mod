package dev.relaylyrics.client.studio.particles;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Immutable emitter specification compiled from LyricaScript {@code particles("name"):} blocks
 * or inline {@code emit(...)} calls inside stage blocks.
 */
public record ParticleSpec(
        String name,
        String particle,
        Scope scope,
        String matchPattern,
        Trigger trigger,
        Mode mode,
        Origin origin,
        int count,
        double rate,
        Integer colorRgb,
        boolean inheritColor,
        double sizeStart,
        double sizeEnd,
        double lifetimeMin,
        double lifetimeMax,
        double speedMin,
        double speedMax,
        double dirX,
        double dirY,
        double dirZ,
        double spread,
        double gravity,
        double rotStart,
        double rotEnd,
        double fadeIn,
        double fadeOut,
        String musicBand,
        double musicThreshold,
        long seed,
        int targetWordIndex,
        double amplitude,
        double frequency,
        double drag,
        boolean scaleWithWord,
        boolean alwaysVisible,
        Boolean seeThrough,
        boolean fullbright,
        boolean beatOnly,
        int beatDivisor) {

    public ParticleSpec(
            String name, String particle, Scope scope, String matchPattern,
            Trigger trigger, Mode mode, Origin origin, int count, double rate,
            Integer colorRgb, boolean inheritColor, double sizeStart, double sizeEnd,
            double lifetimeMin, double lifetimeMax, double speedMin, double speedMax,
            double dirX, double dirY, double dirZ, double spread, double gravity,
            double rotStart, double rotEnd, double fadeIn, double fadeOut,
            String musicBand, double musicThreshold, long seed) {
        this(name, particle, scope, matchPattern, trigger, mode, origin, count, rate,
                colorRgb, inheritColor, sizeStart, sizeEnd, lifetimeMin, lifetimeMax,
                speedMin, speedMax, dirX, dirY, dirZ, spread, gravity, rotStart, rotEnd,
                fadeIn, fadeOut, musicBand, musicThreshold, seed,
                -1, 0.0, 3.5, 0.0, true, true, null, true, false, 1);
    }

    public enum Scope { PHRASE, WORD, CHAR, EMPHASIS, SUNG, FIRST, LAST, MATCH, INDEX }

    public enum Trigger {
        ON_ENTER, ON_EXIT, ON_IDLE, ON_BEAT, ON_KICK, ON_SNARE, ON_VOCAL_PEAK,
        ON_DROP, ON_SUNG, ON_EMPHASIS, ON_GROUND_IMPACT, ON_CHAR_ENTER, ON_CHAR_EXIT,
        ON_THRESHOLD, CONTINUOUS, ON_PHRASE_START, ON_PHRASE_END
    }

    public enum Mode { BURST, CONTINUOUS }

    public enum Origin { CENTER, EDGES, BOUNDS, SURFACE, OUTLINE }

    public static final ParticleSpec DEFAULT = new ParticleSpec(
            "default", "end_rod", Scope.WORD, "", Trigger.ON_ENTER, Mode.BURST, Origin.CENTER,
            10, 12.0, null, true, 0.16, 0.03, 0.45, 0.95, 0.4, 1.4,
            0.0, 1.0, 0.0, 0.45, -0.35, 0.0, 0.0, 0.08, 0.30,
            "bass", 0.65, 1337L,
            -1, 0.0, 3.5, 0.0, true, true, null, true, false, 1);

    public boolean isCustomSprite() {
        return particle != null && particle.startsWith("sprite:");
    }

    public boolean isProceduralShape() {
        if (particle == null) return false;
        return switch (particle.strip().toLowerCase(Locale.ROOT)) {
            case "sparkle", "star_4pt", "diamond", "glow_dot", "ring", "cross" -> true;
            default -> false;
        };
    }

    public String spriteAssetId() {
        return isCustomSprite() ? particle.substring("sprite:".length()) : "";
    }

    public boolean matchesWord(String wordText, boolean emphasis, boolean sung, boolean first, boolean last) {
        return matchesWord(wordText, -1, emphasis, sung, first, last);
    }

    public boolean matchesWord(String wordText, int wordIndex, boolean emphasis, boolean sung, boolean first, boolean last) {
        return switch (scope) {
            case PHRASE, WORD, CHAR -> true;
            case EMPHASIS -> emphasis;
            case SUNG -> sung;
            case FIRST -> first;
            case LAST -> last;
            case INDEX -> targetWordIndex < 0 ? first : (wordIndex >= 0 ? wordIndex == targetWordIndex : first);
            case MATCH -> {
                if (wordText == null || matchPattern == null || matchPattern.isBlank()) yield false;
                try {
                    yield Pattern.compile(matchPattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                            .matcher(wordText).find();
                } catch (RuntimeException ignored) {
                    yield wordText.toLowerCase(Locale.ROOT).contains(matchPattern.toLowerCase(Locale.ROOT));
                }
            }
        };
    }

    public static Scope parseScope(String value) {
        if (value == null || value.isBlank()) return Scope.WORD;
        String norm = value.strip().toLowerCase(Locale.ROOT);
        if (norm.startsWith("match(") && norm.endsWith(")")) return Scope.MATCH;
        if ((norm.startsWith("word(") || norm.startsWith("index(")) && norm.endsWith(")")) return Scope.INDEX;
        return switch (norm) {
            case "phrase", "line" -> Scope.PHRASE;
            case "char", "character", "letter" -> Scope.CHAR;
            case "emphasis", "hero" -> Scope.EMPHASIS;
            case "sung", "active" -> Scope.SUNG;
            case "first" -> Scope.FIRST;
            case "last" -> Scope.LAST;
            case "match" -> Scope.MATCH;
            case "index", "single" -> Scope.INDEX;
            default -> Scope.WORD;
        };
    }

    public static Trigger parseTrigger(String value) {
        if (value == null || value.isBlank()) return Trigger.ON_ENTER;
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "on_exit", "exit" -> Trigger.ON_EXIT;
            case "on_idle", "idle" -> Trigger.ON_IDLE;
            case "on_beat", "beat", "on_bpm_beat", "bpm_beat" -> Trigger.ON_BEAT;
            case "on_kick", "kick" -> Trigger.ON_KICK;
            case "on_snare", "snare" -> Trigger.ON_SNARE;
            case "on_vocal_peak", "vocal_peak" -> Trigger.ON_VOCAL_PEAK;
            case "on_drop", "drop" -> Trigger.ON_DROP;
            case "on_sung", "sung" -> Trigger.ON_SUNG;
            case "on_emphasis", "emphasis" -> Trigger.ON_EMPHASIS;
            case "on_ground_impact", "ground_impact", "impact" -> Trigger.ON_GROUND_IMPACT;
            case "on_char_enter", "char_enter" -> Trigger.ON_CHAR_ENTER;
            case "on_char_exit", "char_exit" -> Trigger.ON_CHAR_EXIT;
            case "on_threshold", "threshold" -> Trigger.ON_THRESHOLD;
            case "on_phrase_start", "phrase_start", "on_line_enter" -> Trigger.ON_PHRASE_START;
            case "on_phrase_end", "phrase_end", "on_line_exit" -> Trigger.ON_PHRASE_END;
            case "continuous", "always" -> Trigger.CONTINUOUS;
            default -> Trigger.ON_ENTER;
        };
    }

    public static Origin parseOrigin(String value) {
        if (value == null || value.isBlank()) return Origin.CENTER;
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "edges", "edge" -> Origin.EDGES;
            case "bounds", "box" -> Origin.BOUNDS;
            case "surface", "fill" -> Origin.SURFACE;
            case "outline", "contour" -> Origin.OUTLINE;
            default -> Origin.CENTER;
        };
    }

    public static Mode parseMode(String value) {
        if (value == null || value.isBlank()) return Mode.BURST;
        return "continuous".equalsIgnoreCase(value.strip()) ? Mode.CONTINUOUS : Mode.BURST;
    }
}
