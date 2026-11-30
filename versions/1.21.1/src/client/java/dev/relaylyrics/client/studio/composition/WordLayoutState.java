package dev.relaylyrics.client.studio.composition;

import dev.relaylyrics.client.studio.StudioContext;
import dev.relaylyrics.client.studio.StudioOverrides;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Mutable per-word layout state resolved across the sizing, dependency-ordering,
 * and overlap-resolution passes of {@link PhraseCompositionSolver}.
 */
public final class WordLayoutState {
    public static final double DEFAULT_SCALE_UNITS = 20.0;
    public static final double DEFAULT_SPACING = 0.18;

    public final int index;
    public final int tokenIndex;
    public final int wordIndex;
    public final int groupIndex;
    public final String text;
    private final int graphemes;
    public final long startMillis;
    public final long endMillis;
    public final double baseWidth;
    public final double baseHeight;
    public final double baseX;
    public final double baseY;
    public final double linePosition;
    public final boolean rtl;

    public double scale = DEFAULT_SCALE_UNITS;
    public boolean scaleExplicit;
    public double x;
    public double y;
    public double z;
    public double rotX;
    public double rotY;
    public double rotZ;
    public boolean rotExplicit;
    public double spacing = DEFAULT_SPACING;
    public String anchor = "center";
    public String align = "center";
    public String group = "";
    public int priority;
    public boolean emphasis;
    public int positionPriority = Integer.MIN_VALUE;
    public boolean positionExplicit;
    public boolean avoidOverlap = true;
    public Double overlapGap;
    public StudioPhraseLayout.Plan phraseLayout, managedLayout;
    public StudioPhraseLayout.Transform groupTransform;

    public Integer faceColor;
    public Double opacity;
    public Boolean bold;
    public Boolean italic;
    public Boolean underline;
    public Boolean strikethrough;
    public Boolean obfuscated;
    public Double emissive;
    public Double ambientLight;
    public Double lightBlend;
    public Double scaleX;
    public Double scaleY;
    public Double scaleZ;
    public Double charSpacing;
    public Double anchorX;
    public Double anchorY;
    public Double skewX;
    public Double skewY;
    public String textCase;
    public String fontFamily;
    public Integer fontWeight;
    public Boolean outline;
    public Integer outlineColor;
    public Double outlineWidth;
    public Boolean fillEnabled;
    public Boolean hollow;
    public Integer gradientEnd;
    public Boolean shadow;
    public Integer shadowColor;
    public Double shadowOffsetX;
    public Double shadowOffsetY;
    public Double shadowBlur;
    public Double shadowOpacity;
    public Double shadowSpread;
    public Double bloomRadius;
    public Double bloomIntensity;
    public Double blur;
    public String layoutMode;
    public dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals visuals;

    public final Set<Integer> dependencies = new LinkedHashSet<>();

    public WordLayoutState(StudioContext.MeasuredWord word) {
        this.index = word.index();
        this.tokenIndex = word.tokenIndex();
        this.wordIndex = word.wordIndex();
        this.groupIndex = word.groupIndex();
        this.text = word.text();
        this.graphemes = dev.relaylyrics.client.studio.sync.UnicodeGraphemes.split(text).size();
        this.startMillis = word.startMillis();
        this.endMillis = word.endMillis();
        this.baseWidth = word.baseWidth();
        this.baseHeight = word.baseHeight();
        this.baseX = word.baseX();
        this.baseY = word.baseY();
        this.x = word.baseX();
        this.y = word.baseY();
        this.linePosition = word.linePosition();
        this.rtl = word.rtl();
    }

    public double scaleMultiplier() {
        return clampScale(scale / DEFAULT_SCALE_UNITS);
    }

    static double clampScale(double scale) {
        return Math.clamp(scale, 0.1, 4.0);
    }

    public void resize(double factor) {
        double next = DEFAULT_SCALE_UNITS * clampScale(scaleMultiplier() * factor);
        if (Math.abs(next - scale) > 1e-7) {
            scale = next;
            scaleExplicit = true;
        }
    }

    public WordBounds bounds() {
        return boundsAt(scaleMultiplier(), rotZ);
    }

    WordBounds boundsAt(double multiplier, double rotationZ) {
        return WordBounds.compute(
                x, y, z,
                Math.max(.01, baseWidth + (charSpacing == null ? 0 : charSpacing * .14
                        * Math.max(0, graphemes - 1))), baseHeight,
                multiplier,
                scaleX != null ? scaleX : 1.0,
                scaleY != null ? scaleY : 1.0,
                scaleZ != null ? scaleZ : 1.0,
                rotX, rotY, rotationZ,
                skewX != null ? skewX : 0.0,
                skewY != null ? skewY : 0.0,
                anchor);
    }

    public boolean trySetPosition(double nextX, double nextY, double nextZ, int rulePriority) {
        if (positionExplicit && rulePriority < positionPriority) {
            return false;
        }
        this.x = Double.isFinite(nextX) ? Math.clamp(nextX, -24.0, 24.0) : this.x;
        this.y = Double.isFinite(nextY) ? Math.clamp(nextY, -24.0, 24.0) : this.y;
        this.z = Double.isFinite(nextZ) ? Math.clamp(nextZ, -12.0, 12.0) : this.z;
        this.positionExplicit = true;
        this.positionPriority = rulePriority;
        return true;
    }

    public StudioOverrides.PieceOverride toPieceOverride(double centerShiftX, double centerShiftY, boolean anyProceduralPos) {
        Double outScale = scaleExplicit ? scaleMultiplier() : null;
        Double outOffsetX = anyProceduralPos ? (x - centerShiftX - baseX) : null;
        Double outOffsetY = anyProceduralPos ? (y - centerShiftY - baseY) : null;
        Double outDepth = (anyProceduralPos || Math.abs(z) > 1e-4) && Math.abs(z) > 1e-4 ? z : null;
        Double outRotZ = rotExplicit ? rotZ : null;
        Double outRotX = rotExplicit && Math.abs(rotX) > 1e-4 ? rotX : null;
        Double outRotY = rotExplicit && Math.abs(rotY) > 1e-4 ? rotY : null;

        if (outScale == null && outOffsetX == null && outOffsetY == null && outDepth == null
                && outRotZ == null && outRotX == null && outRotY == null
                && faceColor == null && opacity == null
                && bold == null && italic == null && underline == null
                && strikethrough == null && obfuscated == null
                && emissive == null && ambientLight == null && lightBlend == null
                && scaleX == null && scaleY == null && scaleZ == null
                && charSpacing == null && anchorX == null && anchorY == null
                && skewX == null && skewY == null && textCase == null
                && fontFamily == null && fontWeight == null
                && outline == null && outlineColor == null && outlineWidth == null
                && fillEnabled == null && hollow == null && gradientEnd == null
                && shadow == null && shadowColor == null && shadowOffsetX == null && shadowOffsetY == null
                && shadowBlur == null && shadowOpacity == null && shadowSpread == null
                && bloomRadius == null && bloomIntensity == null && blur == null
                && layoutMode == null && (visuals == null || visuals.isEmpty())) {
            return StudioOverrides.PieceOverride.EMPTY;
        }

        return new StudioOverrides.PieceOverride(
                opacity, outScale,
                outOffsetX, outOffsetY, outDepth,
                outRotZ, outRotX, outRotY,
                faceColor, null, null, outline, outlineColor,
                bold, italic, underline, strikethrough, obfuscated,
                emissive, ambientLight, lightBlend,
                scaleX, scaleY, scaleZ, charSpacing, anchorX, anchorY,
                skewX, skewY, textCase, fontFamily, fontWeight, outlineWidth,
                fillEnabled, hollow, gradientEnd, shadow, shadowColor, shadowOffsetX, shadowOffsetY,
                layoutMode, visuals,
                shadowBlur, shadowOpacity, shadowSpread, bloomRadius, bloomIntensity, blur).sanitize();
    }
}
