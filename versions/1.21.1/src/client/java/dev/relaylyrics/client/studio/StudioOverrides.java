package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsPlan;
import dev.relaylyrics.client.music.WorldLyricsPresentation;

import java.util.List;

/**
 * Sparse, property-level overrides produced by Lyrica Studio rules.
 * Any null field leaves the original 3D lyrics engine value untouched.
 */
public final class StudioOverrides {
    private StudioOverrides() { }

    public record SceneSettings(
            String renderMode,
            Boolean spawnNear,
            Double distanceMin,
            Double distanceMax,
            dev.relaylyrics.client.music.WorldLyricsSpace.Position position,
            dev.relaylyrics.client.music.WorldLyricsExperience.Style style,
            dev.relaylyrics.client.music.WorldLyricsPresentation.Reveal reveal,
            Boolean sungOnly,
            dev.relaylyrics.client.music.WorldLyricsPresentation.Intensity intensity,
            Double worldSize,
            Boolean reposition,
            Boolean cinematic,
            Integer luminance,
            Boolean terrainLight,
            dev.relaylyrics.client.music.WorldLyricsDirector.Quality quality,
            String fontFamily,
            String textCase,
            Double extrudeDepth,
            Integer faceColor,
            Integer sideColor,
            Boolean outline,
            Integer outlineColor,
            Double outlineWidth,
            Double animationStrength,
            Double transitionSpeed,
            Boolean ambientLight,
            Boolean shadow,
            Integer shadowColor,
            Double shadowOffsetX,
            Double shadowOffsetY,
            Boolean seeThrough,
            StudioPlayerMotion playerMotion, Boolean compose, StudioReveal studioReveal, Boolean billboard, Boolean bevel,
            Double wiggleAmplitude, Double wiggleFrequency,
            StudioWorldPlacement.Grouping grouping, StudioWorldPlacement.Ground ground,
            Double groundTilt, Double groundOffset, StudioGroundPhysics.Settings groundPhysics) {
        public SceneSettings(String renderMode,
            Boolean spawnNear,
            Double distanceMin,
            Double distanceMax,
            dev.relaylyrics.client.music.WorldLyricsSpace.Position position,
            dev.relaylyrics.client.music.WorldLyricsExperience.Style style,
            dev.relaylyrics.client.music.WorldLyricsPresentation.Reveal reveal,
            Boolean sungOnly,
            dev.relaylyrics.client.music.WorldLyricsPresentation.Intensity intensity,
            Double worldSize,
            Boolean reposition,
            Boolean cinematic,
            Integer luminance,
            Boolean terrainLight,
            dev.relaylyrics.client.music.WorldLyricsDirector.Quality quality,
            String fontFamily,
            String textCase,
            Double extrudeDepth,
            Integer faceColor,
            Integer sideColor,
            Boolean outline,
            Integer outlineColor,
            Double outlineWidth,
            Double animationStrength,
            Double transitionSpeed,
            Boolean ambientLight,
            Boolean shadow,
            Integer shadowColor,
            Double shadowOffsetX,
            Double shadowOffsetY,
            Boolean seeThrough,
            StudioPlayerMotion playerMotion, Boolean compose, StudioReveal studioReveal, Boolean billboard, Boolean bevel,
            Double wiggleAmplitude, Double wiggleFrequency) {
            this(renderMode, spawnNear, distanceMin, distanceMax, position, style, reveal, sungOnly, intensity, worldSize, reposition, cinematic, luminance, terrainLight, quality, fontFamily, textCase, extrudeDepth, faceColor, sideColor, outline, outlineColor, outlineWidth, animationStrength, transitionSpeed, ambientLight, shadow, shadowColor, shadowOffsetX, shadowOffsetY, seeThrough, playerMotion, compose, studioReveal, billboard, bevel, wiggleAmplitude, wiggleFrequency, null, null, null, null, null);
        }
        public static final SceneSettings EMPTY = new SceneSettings(
                null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);

        public boolean isEmpty() {
            return renderMode == null && spawnNear == null && distanceMin == null && distanceMax == null
                    && position == null && style == null && reveal == null && sungOnly == null
                    && intensity == null && worldSize == null && reposition == null && cinematic == null
                    && luminance == null && terrainLight == null && quality == null && fontFamily == null
                    && textCase == null && extrudeDepth == null && faceColor == null && sideColor == null
                    && outline == null && outlineColor == null && outlineWidth == null
                    && animationStrength == null && transitionSpeed == null && ambientLight == null
                    && shadow == null && shadowColor == null && shadowOffsetX == null && shadowOffsetY == null && seeThrough == null && playerMotion == null && compose == null && studioReveal == null
                    && billboard == null && bevel == null && wiggleAmplitude == null && wiggleFrequency == null
                    && grouping == null && ground == null && groundTilt == null && groundOffset == null
                    && groundPhysics == null;
        }

        public SceneSettings merge(SceneSettings next) {
            if (next == null || next.isEmpty()) return this;
            if (this.isEmpty()) return next;
            return new SceneSettings(
                    next.renderMode != null ? next.renderMode : this.renderMode,
                    next.spawnNear != null ? next.spawnNear : this.spawnNear,
                    next.distanceMin != null ? next.distanceMin : this.distanceMin,
                    next.distanceMax != null ? next.distanceMax : this.distanceMax,
                    next.position != null ? next.position : this.position,
                    next.style != null ? next.style : this.style,
                    next.reveal != null ? next.reveal : this.reveal,
                    next.sungOnly != null ? next.sungOnly : this.sungOnly,
                    next.intensity != null ? next.intensity : this.intensity,
                    next.worldSize != null ? next.worldSize : this.worldSize,
                    next.reposition != null ? next.reposition : this.reposition,
                    next.cinematic != null ? next.cinematic : this.cinematic,
                    next.luminance != null ? next.luminance : this.luminance,
                    next.terrainLight != null ? next.terrainLight : this.terrainLight,
                    next.quality != null ? next.quality : this.quality,
                    next.fontFamily != null ? next.fontFamily : this.fontFamily,
                    next.textCase != null ? next.textCase : this.textCase,
                    next.extrudeDepth != null ? next.extrudeDepth : this.extrudeDepth,
                    next.faceColor != null ? next.faceColor : this.faceColor,
                    next.sideColor != null ? next.sideColor : this.sideColor,
                    next.outline != null ? next.outline : this.outline,
                    next.outlineColor != null ? next.outlineColor : this.outlineColor,
                    next.outlineWidth != null ? next.outlineWidth : this.outlineWidth,
                    next.animationStrength != null ? next.animationStrength : this.animationStrength,
                    next.transitionSpeed != null ? next.transitionSpeed : this.transitionSpeed,
                    next.ambientLight != null ? next.ambientLight : this.ambientLight,
                    next.shadow != null ? next.shadow : this.shadow,
                    next.shadowColor != null ? next.shadowColor : this.shadowColor,
                    next.shadowOffsetX != null ? next.shadowOffsetX : this.shadowOffsetX,
                    next.shadowOffsetY != null ? next.shadowOffsetY : this.shadowOffsetY,
                    next.seeThrough != null ? next.seeThrough : this.seeThrough,
                    playerMotion == null ? next.playerMotion : playerMotion.merge(next.playerMotion),
                    next.compose != null ? next.compose : this.compose,
                    next.studioReveal != null ? next.studioReveal : this.studioReveal,
                    next.billboard != null ? next.billboard : this.billboard,
                    next.bevel != null ? next.bevel : this.bevel,
                    next.wiggleAmplitude != null ? next.wiggleAmplitude : this.wiggleAmplitude,
                    next.wiggleFrequency != null ? next.wiggleFrequency : this.wiggleFrequency,
                    next.grouping != null ? next.grouping : this.grouping,
                    next.ground != null ? next.ground : next.position != null ? null : this.ground,
                    next.groundTilt != null ? next.groundTilt : this.groundTilt,
                    next.groundOffset != null ? next.groundOffset : this.groundOffset,
                    groundPhysics == null ? next.groundPhysics : groundPhysics.merge(next.groundPhysics));
        }

        public SceneSettings sanitize() {
            if (isEmpty()) return EMPTY;
            return new SceneSettings(
                    renderMode, spawnNear,
                    finiteClamp(distanceMin, 1.5, 256.0),
                    finiteClamp(distanceMax, 2.0, 256.0),
                    position, style, reveal, sungOnly, intensity,
                    finiteClamp(worldSize, 0.2, 4.0),
                    reposition, cinematic,
                    luminance == null ? null : Math.clamp(luminance, 0, 15),
                    terrainLight, quality, fontFamily, textCase,
                    finiteClamp(extrudeDepth, 0.0, 1.0),
                    faceColor == null ? null : faceColor & 0xFFFFFF,
                    sideColor == null ? null : sideColor & 0xFFFFFF,
                    outline,
                    outlineColor == null ? null : outlineColor & 0xFFFFFF,
                    finiteClamp(outlineWidth, 0.1, 6.0),
                    finiteClamp(animationStrength, 0.0, 3.0),
                    finiteClamp(transitionSpeed, 0.2, 3.0),
                    ambientLight, shadow,
                    shadowColor == null ? null : shadowColor & 0xFFFFFF,
                    finiteClamp(shadowOffsetX, -8.0, 8.0),
                    finiteClamp(shadowOffsetY, -8.0, 8.0), seeThrough, playerMotion, compose, studioReveal, billboard, bevel,
                    finiteClamp(wiggleAmplitude, 0.0, .45), finiteClamp(wiggleFrequency, .05, 8.0), grouping, ground,
                    finiteClamp(groundTilt, 0, 90), finiteClamp(groundOffset, .04, 2.0),
                    groundPhysics == null ? null : groundPhysics.sanitize());
        }

        private static Double finiteClamp(Double value, double min, double max) {
            return value == null || !Double.isFinite(value) ? null : Math.clamp(value, min, max);
        }
    }

    public record CueOverride(
            WorldLyricsPresentation.Composition composition,
            WorldLyricsPresentation.Region region,
            WorldLyricsPresentation.Entrance entrance,
            Boolean volumetric,
            Long holdMillis,
            Double distance,
            WorldLyricsPresentation.SongFont font,
            Integer color,
            SceneSettings scene) {
        public static final CueOverride EMPTY = new CueOverride(null, null, null, null, null, null, null, null, SceneSettings.EMPTY);

        public CueOverride(
                WorldLyricsPresentation.Composition composition,
                WorldLyricsPresentation.Region region,
                WorldLyricsPresentation.Entrance entrance,
                Boolean volumetric,
                Long holdMillis,
                Double distance,
                WorldLyricsPresentation.SongFont font,
                Integer color) {
            this(composition, region, entrance, volumetric, holdMillis, distance, font, color, SceneSettings.EMPTY);
        }

        public CueOverride {
            scene = scene == null ? SceneSettings.EMPTY : scene;
        }

        public boolean isEmpty() {
            return composition == null && region == null && entrance == null
                    && volumetric == null && holdMillis == null && distance == null
                    && font == null && color == null && scene.isEmpty();
        }

        public CueOverride merge(CueOverride next) {
            if (next == null || next.isEmpty()) return this;
            if (this.isEmpty()) return next;
            return new CueOverride(
                    next.composition != null ? next.composition : this.composition,
                    next.region != null ? next.region : this.region,
                    next.entrance != null ? next.entrance : this.entrance,
                    next.volumetric != null ? next.volumetric : this.volumetric,
                    next.holdMillis != null ? next.holdMillis : this.holdMillis,
                    next.distance != null ? next.distance : this.distance,
                    next.font != null ? next.font : this.font,
                    next.color != null ? next.color : this.color,
                    this.scene.merge(next.scene));
        }

        public CueOverride sanitize() {
            if (isEmpty()) return EMPTY;
            Long safeHold = holdMillis == null ? null : Math.clamp(holdMillis, 0L, WorldLyricsPresentation.MAX_HOLD_MILLIS);
            Double safeDistance = distance == null || !Double.isFinite(distance) || distance <= 0
                    ? null : Math.clamp(distance, 1.5, 256.0);
            Integer safeColor = color == null ? null : (color == -1 ? -1 : color & 0xFFFFFF);
            return new CueOverride(composition, region, entrance, volumetric, safeHold, safeDistance, font, safeColor, scene.sanitize());
        }

        /** Applies only non-null fields onto the original cue without disturbing untouched properties. */
        public WorldLyricsPresentation.Cue applyTo(WorldLyricsPresentation.Cue base) {
            if (base == null || isEmpty()) return base;
            var nextComp = composition != null ? composition : base.composition();
            var nextRegion = region != null ? region : base.region();
            var nextEntrance = entrance != null ? entrance : base.entrance();
            boolean nextVolumetric = volumetric != null ? volumetric : base.volumetric();
            long nextHold = holdMillis != null ? Math.clamp(holdMillis, 0L, WorldLyricsPresentation.MAX_HOLD_MILLIS) : base.holdMillis();
            var baseLook = base.look() == null ? WorldLyricsPresentation.Look.DEFAULT : base.look();
            var nextLook = (font == null && color == null) ? baseLook
                    : new WorldLyricsPresentation.Look(
                            color != null ? (color == -1 ? -1 : color & 0xFFFFFF) : baseLook.color(),
                            font != null ? font : baseLook.font());
            List<Integer> nextGroups = base.groupEnds();
            List<WorldLyricsPresentation.Accent> nextAccents = base.accents();
            if (nextComp != base.composition()) {
                int newSize = (nextComp == WorldLyricsPresentation.Composition.WORD_BY_WORD
                        ? WorldLyricsPlan.wordTokens(base.source().line(), false)
                        : WorldLyricsPlan.tokens(base.source().line(), false)).size();
                nextGroups = newSize == 0 ? List.of() : List.of(newSize);
                nextAccents = nextAccents.stream().filter(a -> a.tokenIndex() < newSize).toList();
            }
            return new WorldLyricsPresentation.Cue(
                    base.id(), base.source(), nextComp, nextRegion, nextEntrance,
                    nextVolumetric, nextHold, nextAccents, nextGroups, nextLook);
        }
    }

    public record PieceOverride(
            Double alphaMultiplier,
            Double scaleMultiplier,
            Double offsetX,
            Double offsetY,
            Double offsetDepth,
            Double rotationDegrees,
            Double rotationX,
            Double rotationY,
            Integer faceColor,
            Integer sideColor,
            Boolean volumetric,
            Boolean outline,
            Integer outlineColor,
            Boolean bold,
            Boolean italic,
            Boolean underline,
            Boolean strikethrough,
            Boolean obfuscated,
            Double emissive,
            Double ambientLight,
            Double lightBlend,
            Double scaleX,
            Double scaleY,
            Double scaleZ,
            Double charSpacing,
            Double anchorX,
            Double anchorY,
            Double skewX,
            Double skewY,
            String textCase,
            String fontFamily,
            Integer fontWeight,
            Double outlineWidth,
            Boolean fillEnabled,
            Boolean hollow,
            Integer gradientEnd,
            Boolean shadow,
            Integer shadowColor,
            Double shadowOffsetX,
            Double shadowOffsetY,
            String layoutMode,
            dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals visuals,
            Double shadowBlur,
            Double shadowOpacity,
            Double shadowSpread,
            Double bloomRadius,
            Double bloomIntensity,
            Double blur) {
        public static final PieceOverride EMPTY = new PieceOverride(
                null, null, null, null, null, null, null, null,
                null, null, null, null, null,
                null, null, null, null, null,
                null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null, null);

        public PieceOverride(
                Double alphaMultiplier,
                Double scaleMultiplier,
                Double offsetX,
                Double offsetY,
                Double offsetDepth,
                Double rotationDegrees,
                Double rotationX,
                Double rotationY,
                Integer faceColor,
                Integer sideColor,
                Boolean volumetric,
                Boolean outline,
                Integer outlineColor,
                Boolean bold,
                Boolean italic,
                Boolean underline,
                Boolean strikethrough,
                Boolean obfuscated,
                Double emissive,
                Double ambientLight,
                Double lightBlend,
                Double scaleX,
                Double scaleY,
                Double scaleZ,
                Double charSpacing,
                Double anchorX,
                Double anchorY,
                Double skewX,
                Double skewY,
                String textCase,
                String fontFamily,
                Integer fontWeight,
                Double outlineWidth,
                Boolean fillEnabled,
                Boolean hollow,
                Integer gradientEnd,
                Boolean shadow,
                Integer shadowColor,
                Double shadowOffsetX,
                Double shadowOffsetY,
                String layoutMode,
                dev.relaylyrics.client.studio.graphics.GraphicElements.ElementVisuals visuals) {
            this(alphaMultiplier, scaleMultiplier, offsetX, offsetY, offsetDepth, rotationDegrees,
                    rotationX, rotationY, faceColor, sideColor, volumetric, outline, outlineColor,
                    bold, italic, underline, strikethrough, obfuscated, emissive, ambientLight, lightBlend,
                    scaleX, scaleY, scaleZ, charSpacing, anchorX, anchorY, skewX, skewY, textCase,
                    fontFamily, fontWeight, outlineWidth, fillEnabled, hollow, gradientEnd, shadow,
                    shadowColor, shadowOffsetX, shadowOffsetY, layoutMode, visuals,
                    null, null, null, null, null, null);
        }

        public PieceOverride(
                Double alphaMultiplier,
                Double scaleMultiplier,
                Double offsetX,
                Double offsetY,
                Double offsetDepth,
                Double rotationDegrees,
                Double rotationX,
                Double rotationY,
                Integer faceColor,
                Integer sideColor,
                Boolean volumetric,
                Boolean outline,
                Integer outlineColor,
                Boolean bold,
                Boolean italic,
                Boolean underline,
                Boolean strikethrough,
                Boolean obfuscated,
                Double emissive,
                Double ambientLight,
                Double lightBlend,
                Double scaleX,
                Double scaleY,
                Double scaleZ,
                Double charSpacing,
                Double anchorX,
                Double anchorY) {
            this(alphaMultiplier, scaleMultiplier, offsetX, offsetY, offsetDepth, rotationDegrees,
                    rotationX, rotationY, faceColor, sideColor, volumetric, outline, outlineColor,
                    bold, italic, underline, strikethrough, obfuscated,
                    emissive, ambientLight, lightBlend,
                    scaleX, scaleY, scaleZ, charSpacing, anchorX, anchorY,
                    null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null);
        }

        public PieceOverride(
                Double alphaMultiplier,
                Double scaleMultiplier,
                Double offsetX,
                Double offsetY,
                Double offsetDepth,
                Double rotationDegrees,
                Double rotationX,
                Double rotationY,
                Integer faceColor,
                Integer sideColor,
                Boolean volumetric,
                Boolean outline,
                Integer outlineColor,
                Boolean bold,
                Boolean italic,
                Boolean underline,
                Boolean strikethrough,
                Boolean obfuscated,
                Double emissive,
                Double ambientLight,
                Double lightBlend) {
            this(alphaMultiplier, scaleMultiplier, offsetX, offsetY, offsetDepth, rotationDegrees,
                    rotationX, rotationY, faceColor, sideColor, volumetric, outline, outlineColor,
                    bold, italic, underline, strikethrough, obfuscated,
                    emissive, ambientLight, lightBlend,
                    null, null, null, null, null, null);
        }

        public PieceOverride(
                Double alphaMultiplier,
                Double scaleMultiplier,
                Double offsetX,
                Double offsetY,
                Double offsetDepth,
                Double rotationDegrees,
                Integer faceColor,
                Integer sideColor,
                Boolean volumetric,
                Boolean outline,
                Integer outlineColor) {
            this(alphaMultiplier, scaleMultiplier, offsetX, offsetY, offsetDepth, rotationDegrees,
                    null, null, faceColor, sideColor, volumetric, outline, outlineColor,
                    null, null, null, null, null,
                    null, null, null,
                    null, null, null, null, null, null);
        }

        public PieceOverride(
                Double alphaMultiplier,
                Double scaleMultiplier,
                Double offsetX,
                Double offsetY,
                Double offsetDepth,
                Double rotationDegrees,
                Integer faceColor,
                Integer sideColor,
                Boolean volumetric,
                Boolean outline,
                Integer outlineColor,
                Boolean bold,
                Boolean italic,
                Boolean underline,
                Boolean strikethrough,
                Boolean obfuscated) {
            this(alphaMultiplier, scaleMultiplier, offsetX, offsetY, offsetDepth, rotationDegrees,
                    null, null, faceColor, sideColor, volumetric, outline, outlineColor,
                    bold, italic, underline, strikethrough, obfuscated,
                    null, null, null,
                    null, null, null, null, null, null);
        }

        public PieceOverride(
                Double alphaMultiplier,
                Double scaleMultiplier,
                Double offsetX,
                Double offsetY,
                Double offsetDepth,
                Double rotationDegrees,
                Double rotationX,
                Double rotationY,
                Integer faceColor,
                Integer sideColor,
                Boolean volumetric,
                Boolean outline,
                Integer outlineColor,
                Boolean bold,
                Boolean italic,
                Boolean underline,
                Boolean strikethrough,
                Boolean obfuscated) {
            this(alphaMultiplier, scaleMultiplier, offsetX, offsetY, offsetDepth, rotationDegrees,
                    rotationX, rotationY, faceColor, sideColor, volumetric, outline, outlineColor,
                    bold, italic, underline, strikethrough, obfuscated,
                    null, null, null,
                    null, null, null, null, null, null);
        }

        public boolean isEmpty() {
            return alphaMultiplier == null && scaleMultiplier == null
                    && offsetX == null && offsetY == null && offsetDepth == null
                    && rotationDegrees == null && rotationX == null && rotationY == null
                    && faceColor == null && sideColor == null
                    && volumetric == null && outline == null && outlineColor == null
                    && emissive == null && ambientLight == null && lightBlend == null
                    && scaleX == null && scaleY == null && scaleZ == null
                    && charSpacing == null && anchorX == null && anchorY == null
                    && skewX == null && skewY == null && textCase == null
                    && fontFamily == null && fontWeight == null && outlineWidth == null
                    && fillEnabled == null && hollow == null && gradientEnd == null
                    && shadow == null && shadowColor == null && shadowOffsetX == null
                    && shadowOffsetY == null && layoutMode == null
                    && shadowBlur == null && shadowOpacity == null && shadowSpread == null
                    && bloomRadius == null && bloomIntensity == null && blur == null
                    && (visuals == null || visuals.isEmpty())
                    && !hasTextStyle();
        }

        public boolean hasTextStyle() {
            return bold != null || italic != null || underline != null
                    || strikethrough != null || obfuscated != null || textCase != null || fontFamily != null;
        }

        public PieceOverride merge(PieceOverride next) {
            if (next == null || next.isEmpty()) return this;
            if (this.isEmpty()) return next;
            return new PieceOverride(
                    next.alphaMultiplier != null ? next.alphaMultiplier : this.alphaMultiplier,
                    next.scaleMultiplier != null ? next.scaleMultiplier : this.scaleMultiplier,
                    next.offsetX != null ? next.offsetX : this.offsetX,
                    next.offsetY != null ? next.offsetY : this.offsetY,
                    next.offsetDepth != null ? next.offsetDepth : this.offsetDepth,
                    next.rotationDegrees != null ? next.rotationDegrees : this.rotationDegrees,
                    next.rotationX != null ? next.rotationX : this.rotationX,
                    next.rotationY != null ? next.rotationY : this.rotationY,
                    next.faceColor != null ? next.faceColor : this.faceColor,
                    next.sideColor != null ? next.sideColor : this.sideColor,
                    next.volumetric != null ? next.volumetric : this.volumetric,
                    next.outline != null ? next.outline : this.outline,
                    next.outlineColor != null ? next.outlineColor : this.outlineColor,
                    next.bold != null ? next.bold : this.bold,
                    next.italic != null ? next.italic : this.italic,
                    next.underline != null ? next.underline : this.underline,
                    next.strikethrough != null ? next.strikethrough : this.strikethrough,
                    next.obfuscated != null ? next.obfuscated : this.obfuscated,
                    next.emissive != null ? next.emissive : this.emissive,
                    next.ambientLight != null ? next.ambientLight : this.ambientLight,
                    next.lightBlend != null ? next.lightBlend : this.lightBlend,
                    next.scaleX != null ? next.scaleX : this.scaleX,
                    next.scaleY != null ? next.scaleY : this.scaleY,
                    next.scaleZ != null ? next.scaleZ : this.scaleZ,
                    next.charSpacing != null ? next.charSpacing : this.charSpacing,
                    next.anchorX != null ? next.anchorX : this.anchorX,
                    next.anchorY != null ? next.anchorY : this.anchorY,
                    next.skewX != null ? next.skewX : this.skewX,
                    next.skewY != null ? next.skewY : this.skewY,
                    next.textCase != null ? next.textCase : this.textCase,
                    next.fontFamily != null ? next.fontFamily : this.fontFamily,
                    next.fontWeight != null ? next.fontWeight : this.fontWeight,
                    next.outlineWidth != null ? next.outlineWidth : this.outlineWidth,
                    next.fillEnabled != null ? next.fillEnabled : this.fillEnabled,
                    next.hollow != null ? next.hollow : this.hollow,
                    next.gradientEnd != null ? next.gradientEnd : this.gradientEnd,
                    next.shadow != null ? next.shadow : this.shadow,
                    next.shadowColor != null ? next.shadowColor : this.shadowColor,
                    next.shadowOffsetX != null ? next.shadowOffsetX : this.shadowOffsetX,
                    next.shadowOffsetY != null ? next.shadowOffsetY : this.shadowOffsetY,
                    next.layoutMode != null ? next.layoutMode : this.layoutMode,
                    this.visuals != null ? this.visuals.merge(next.visuals) : next.visuals,
                    next.shadowBlur != null ? next.shadowBlur : this.shadowBlur,
                    next.shadowOpacity != null ? next.shadowOpacity : this.shadowOpacity,
                    next.shadowSpread != null ? next.shadowSpread : this.shadowSpread,
                    next.bloomRadius != null ? next.bloomRadius : this.bloomRadius,
                    next.bloomIntensity != null ? next.bloomIntensity : this.bloomIntensity,
                    next.blur != null ? next.blur : this.blur);
        }

        public PieceOverride sanitize() {
            if (isEmpty()) return EMPTY;
            Double safeAlpha = finiteClamp(alphaMultiplier, 0.0, 1.0);
            Double safeScale = finiteClamp(scaleMultiplier, 0.1, 4.0);
            Double safeX = finiteClamp(offsetX, -24.0, 24.0);
            Double safeY = finiteClamp(offsetY, -24.0, 24.0);
            Double safeDepth = finiteClamp(offsetDepth, -12.0, 12.0);
            Double safeRot = finiteClamp(rotationDegrees, -360.0, 360.0);
            Double safeRotX = finiteClamp(rotationX, -360.0, 360.0);
            Double safeRotY = finiteClamp(rotationY, -360.0, 360.0);
            Integer safeFace = faceColor == null ? null : faceColor & 0xFFFFFF;
            Integer safeSide = sideColor == null ? null : sideColor & 0xFFFFFF;
            Integer safeOutlineColor = outlineColor == null ? null : outlineColor & 0xFFFFFF;
            Double safeEmissive = finiteClamp(emissive, 0.0, 1.0);
            Double safeAmbient = finiteClamp(ambientLight, 0.0, 1.0);
            Double safeLightBlend = finiteClamp(lightBlend, 0.0, 1.0);
            Double safeScaleX = finiteClamp(scaleX, 0.05, 6.0);
            Double safeScaleY = finiteClamp(scaleY, 0.05, 6.0);
            Double safeScaleZ = finiteClamp(scaleZ, 0.05, 6.0);
            Double safeCharSpacing = finiteClamp(charSpacing, -4.0, 8.0);
            Double safeAnchorX = finiteClamp(anchorX, -2.0, 2.0);
            Double safeAnchorY = finiteClamp(anchorY, -2.0, 2.0);
            Double safeSkewX = finiteClamp(skewX, -45.0, 45.0);
            Double safeSkewY = finiteClamp(skewY, -45.0, 45.0);
            Integer safeWeight = fontWeight == null ? null : Math.clamp(fontWeight, 100, 900);
            Double safeOutlineW = finiteClamp(outlineWidth, 0.1, 6.0);
            Integer safeGradient = gradientEnd == null ? null : gradientEnd & 0xFFFFFF;
            Integer safeShadowCol = shadowColor == null ? null : shadowColor & 0xFFFFFF;
            Double safeShadowX = finiteClamp(shadowOffsetX, -8.0, 8.0);
            Double safeShadowY = finiteClamp(shadowOffsetY, -8.0, 8.0);
            Double safeShadowBlur = finiteClamp(shadowBlur, 0.0, 2.0);
            Double safeShadowOpacity = finiteClamp(shadowOpacity, 0.0, 1.0);
            Double safeShadowSpread = finiteClamp(shadowSpread, 0.0, 1.0);
            Double safeBloomRadius = finiteClamp(bloomRadius, 0.0, 2.0);
            Double safeBloomIntensity = finiteClamp(bloomIntensity, 0.0, 2.0);
            Double safeBlur = finiteClamp(blur, 0.0, 2.0);
            return new PieceOverride(safeAlpha, safeScale, safeX, safeY, safeDepth, safeRot, safeRotX, safeRotY,
                    safeFace, safeSide, volumetric, outline, safeOutlineColor,
                    bold, italic, underline, strikethrough, obfuscated,
                    safeEmissive, safeAmbient, safeLightBlend,
                    safeScaleX, safeScaleY, safeScaleZ, safeCharSpacing, safeAnchorX, safeAnchorY,
                    safeSkewX, safeSkewY, textCase, fontFamily, safeWeight, safeOutlineW,
                    fillEnabled, hollow, safeGradient, shadow, safeShadowCol, safeShadowX, safeShadowY,
                    layoutMode, visuals,
                    safeShadowBlur, safeShadowOpacity, safeShadowSpread,
                    safeBloomRadius, safeBloomIntensity, safeBlur);
        }

        private static Double finiteClamp(Double value, double min, double max) {
            return value == null || !Double.isFinite(value) ? null : Math.clamp(value, min, max);
        }
    }
}
