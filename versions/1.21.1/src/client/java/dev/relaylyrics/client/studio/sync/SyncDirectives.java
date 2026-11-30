package dev.relaylyrics.client.studio.sync;

import dev.relaylyrics.client.studio.StudioOverrides;
import dev.relaylyrics.client.studio.animation.EasingCurves;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Stores per-line, per-word, and per-character synchronization directives
 * (animation preset, direction, delay, stagger, fill style, distribution)
 * and evaluates them deterministically from songTimeMillis.
 */
public final class SyncDirectives {
    public static final SyncDirectives EMPTY = new SyncDirectives();

    public static final class ElementDirective {
        public String animation = "";
        public String direction = "up";
        public double delaySec;
        public double staggerSec;
        public String fillStyle = "";
        public String distributeMode = "";
        public double distributeSpread = 1.0;
        public String groupName = "";
        public Double offsetX;
        public Double offsetY;
        public Double offsetZ;
        public Double scale;
        public Double rotationZ;
        public Double opacity;
        public Integer color;
        public Double glow;
    }

    public final ElementDirective line = new ElementDirective();
    public final Map<Integer, ElementDirective> words = new HashMap<>();
    public final Map<Long, ElementDirective> characters = new HashMap<>();
    public final Map<Long, ElementDirective> segments = new HashMap<>();

    public ElementDirective word(int wordIndex) {
        return words.computeIfAbsent(wordIndex, k -> new ElementDirective());
    }

    public ElementDirective character(int wordIndex, int charIndex) {
        long key = (((long) wordIndex) << 32) | (charIndex & 0xFFFFFFFFL);
        return characters.computeIfAbsent(key, k -> new ElementDirective());
    }

    public ElementDirective segment(int wordIndex, int segIndex) {
        long key = (((long) wordIndex) << 32) | (segIndex & 0xFFFFFFFFL);
        return segments.computeIfAbsent(key, k -> new ElementDirective());
    }

    public boolean hasCharacterDirectives() {
        return !characters.isEmpty() || !segments.isEmpty();
    }

    public StudioOverrides.PieceOverride applyWord(
            StudioOverrides.PieceOverride base,
            SyncHierarchy.LineNode lineNode,
            SyncHierarchy.WordNode wordNode,
            long songTimeMillis) {
        StudioOverrides.PieceOverride cur = base == null ? StudioOverrides.PieceOverride.EMPTY : base;
        ElementDirective wd = words.get(wordNode.index());
        cur = applyDirective(cur, line, lineNode.timing(), wordNode.index(), lineNode.words().size(), songTimeMillis);
        if (wd != null) {
            cur = applyDirective(cur, wd, wordNode.timing(), wordNode.index(), lineNode.words().size(), songTimeMillis);
        }
        return cur.sanitize();
    }

    public StudioOverrides.PieceOverride applyCharacter(
            StudioOverrides.PieceOverride base,
            SyncHierarchy.WordNode wordNode,
            int charIndex,
            long songTimeMillis) {
        StudioOverrides.PieceOverride cur = base == null ? StudioOverrides.PieceOverride.EMPTY : base;
        if (wordNode == null || charIndex < 0 || charIndex >= wordNode.characters().size()) {
            return cur;
        }
        var ch = wordNode.characters().get(charIndex);
        ElementDirective cd = characters.get((((long) wordNode.index()) << 32) | (charIndex & 0xFFFFFFFFL));
        if (cd != null) {
            cur = applyDirective(cur, cd, ch.timing(), charIndex, wordNode.characters().size(), songTimeMillis);
        }
        return cur.sanitize();
    }

    private static StudioOverrides.PieceOverride applyDirective(
            StudioOverrides.PieceOverride cur,
            ElementDirective dir,
            SyncHierarchy.TimingInfo timing,
            int index,
            int total,
            long songTimeMillis) {
        if (dir == null) return cur;
        double ox = cur.offsetX() != null ? cur.offsetX() : 0.0;
        double oy = cur.offsetY() != null ? cur.offsetY() : 0.0;
        double oz = cur.offsetDepth() != null ? cur.offsetDepth() : 0.0;
        double sc = cur.scaleMultiplier() != null ? cur.scaleMultiplier() : 1.0;
        double rz = cur.rotationDegrees() != null ? cur.rotationDegrees() : 0.0;
        double op = cur.alphaMultiplier() != null ? cur.alphaMultiplier() : 1.0;
        Integer col = cur.faceColor();
        Double glow = cur.emissive();
        boolean touchedX = cur.offsetX() != null, touchedY = cur.offsetY() != null, touchedZ = cur.offsetDepth() != null;
        boolean touchedSc = cur.scaleMultiplier() != null, touchedRz = cur.rotationDegrees() != null, touchedOp = cur.alphaMultiplier() != null;

        if (dir.offsetX != null) { ox += dir.offsetX; touchedX = true; }
        if (dir.offsetY != null) { oy += dir.offsetY; touchedY = true; }
        if (dir.offsetZ != null) { oz += dir.offsetZ; touchedZ = true; }
        if (dir.scale != null) { sc *= dir.scale; touchedSc = true; }
        if (dir.rotationZ != null) { rz += dir.rotationZ; touchedRz = true; }
        if (dir.opacity != null) { op *= dir.opacity; touchedOp = true; }
        if (dir.color != null) col = dir.color;
        if (dir.glow != null) glow = dir.glow;

        if (!dir.distributeMode.isEmpty() && total > 1) {
            double norm = (index / (double) (total - 1)) - 0.5;
            switch (dir.distributeMode.toLowerCase(Locale.ROOT)) {
                case "arc" -> {
                    ox += norm * dir.distributeSpread;
                    oy += (0.25 - norm * norm) * dir.distributeSpread * 0.8;
                    touchedX = true; touchedY = true;
                }
                case "circle" -> {
                    double angle = (index / (double) total) * Math.PI * 2.0;
                    ox += Math.cos(angle) * dir.distributeSpread * 0.5;
                    oy += Math.sin(angle) * dir.distributeSpread * 0.5;
                    touchedX = true; touchedY = true;
                }
                case "vertical" -> { oy += norm * dir.distributeSpread; touchedY = true; }
                default -> { ox += norm * dir.distributeSpread; touchedX = true; }
            }
        }

        if (!dir.animation.isEmpty()) {
            double totalDelayMs = (dir.delaySec + dir.staggerSec * Math.max(0, index)) * 1000.0;
            double durMs = Math.max(220.0, timing.durationMillis());
            double elapsedMs = songTimeMillis - timing.startMillis() - totalDelayMs;
            double rawT = Math.clamp(elapsedMs / Math.min(durMs, 420.0), 0.0, 1.0);
            double activeT = Math.clamp(elapsedMs / durMs, 0.0, 1.0);
            double sign = switch (dir.direction.toLowerCase(Locale.ROOT)) {
                case "down", "baixo" -> -1.0;
                case "left", "esquerda" -> -1.0;
                default -> 1.0;
            };
            double eased = EasingCurves.EasingSpec.named("easeOutBack", 1.70158).sample(rawT);
            switch (dir.animation.toLowerCase(Locale.ROOT)) {
                case "rise" -> { oy += sign * 0.45 * Math.sin(activeT * Math.PI); touchedY = true; }
                case "drop" -> { oy -= 0.45 * Math.sin(activeT * Math.PI); touchedY = true; }
                case "spin" -> { rz += sign * 360.0 * EasingCurves.EasingSpec.named("easeOutCubic", 1.7).sample(rawT); touchedRz = true; }
                case "split" -> { ox += (index - (total - 1) * 0.5) * 0.35 * Math.sin(activeT * Math.PI); touchedX = true; }
                case "group" -> { ox *= 0.65; touchedX = true; }
                case "scale_in" -> { sc *= Math.max(0.1, eased); touchedSc = true; }
                case "scale_out" -> { sc *= Math.max(0.1, 1.4 - 0.4 * eased); touchedSc = true; }
                case "fade_in" -> { op *= rawT; touchedOp = true; }
                case "wave" -> { oy += sign * 0.35 * Math.sin(activeT * Math.PI * 2.0 + index * 0.6); touchedY = true; }
                default -> { }
            }
        }

        return new StudioOverrides.PieceOverride(
                touchedOp ? op : null, touchedSc ? sc : null,
                touchedX ? ox : null, touchedY ? oy : null, touchedZ ? oz : null,
                touchedRz ? rz : null, cur.rotationX(), cur.rotationY(),
                col, cur.sideColor(), cur.volumetric(), cur.outline(), cur.outlineColor(),
                cur.bold(), cur.italic(), cur.underline(), cur.strikethrough(), cur.obfuscated(),
                glow, cur.ambientLight(), cur.lightBlend(),
                cur.scaleX(), cur.scaleY(), cur.scaleZ(),
                cur.charSpacing(), cur.anchorX(), cur.anchorY(),
                cur.skewX(), cur.skewY(), cur.textCase(), cur.fontFamily(), cur.fontWeight(), cur.outlineWidth(),
                cur.fillEnabled(), cur.hollow(), cur.gradientEnd(), cur.shadow(), cur.shadowColor(), cur.shadowOffsetX(), cur.shadowOffsetY(),
                cur.layoutMode(), cur.visuals());
    }
}
