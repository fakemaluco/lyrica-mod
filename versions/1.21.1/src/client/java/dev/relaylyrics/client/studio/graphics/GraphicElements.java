package dev.relaylyrics.client.studio.graphics;

import java.util.List;
import java.util.Locale;

/**
 * Sandboxed, strictly budgeted graphic element primitives for Lyrica Studio
 * (backgrounds, shape layers, masks, duplicators, motion trails, paper grain, and text paths).
 */
public final class GraphicElements {
    private GraphicElements() { }

    public static final int MAX_ELEMENTS_PER_WORD = 16;
    public static final int MAX_DUPLICATOR_COPIES = 12;
    public static final int MAX_TRAIL_SAMPLES = 8;

    public enum ShapeKind {
        RECT, CIRCLE, POLYGON, LINE, PAPERCUT, PATH;

        public static ShapeKind parse(String raw) {
            if (raw == null || raw.isBlank()) return RECT;
            return switch (raw.strip().toLowerCase(Locale.ROOT)) {
                case "circle", "ellipse" -> CIRCLE;
                case "polygon", "poly" -> POLYGON;
                case "line" -> LINE;
                case "papercut", "paper" -> PAPERCUT;
                case "path" -> PATH;
                default -> RECT;
            };
        }
    }

    public record BackgroundSpec(
            int color,
            double opacity,
            double paddingX,
            double paddingY,
            double borderRadius,
            int borderColor,
            double borderWidth,
            double papercutJitter,
            double grainIntensity,
            String textureId) {
        public BackgroundSpec {
            color = color & 0xFFFFFF;
            opacity = Double.isFinite(opacity) ? Math.clamp(opacity, 0.0, 1.0) : 0.85;
            paddingX = Double.isFinite(paddingX) ? Math.clamp(paddingX, 0.0, 2.0) : 0.2;
            paddingY = Double.isFinite(paddingY) ? Math.clamp(paddingY, 0.0, 2.0) : 0.14;
            borderRadius = Double.isFinite(borderRadius) ? Math.clamp(borderRadius, 0.0, 1.0) : 0.0;
            borderColor = borderColor & 0xFFFFFF;
            borderWidth = Double.isFinite(borderWidth) ? Math.clamp(borderWidth, 0.0, 0.4) : 0.0;
            papercutJitter = Double.isFinite(papercutJitter) ? Math.clamp(papercutJitter, 0.0, 0.5) : 0.0;
            grainIntensity = Double.isFinite(grainIntensity) ? Math.clamp(grainIntensity, 0.0, 1.0) : 0.0;
            textureId = textureId == null ? "" : textureId;
        }
    }

    public record ShapeLayer(
            ShapeKind kind,
            double offsetX,
            double offsetY,
            double width,
            double height,
            int sides,
            int fillColor,
            double opacity,
            int strokeColor,
            double strokeWidth,
            double rotationDeg) {
        public ShapeLayer {
            kind = kind == null ? ShapeKind.RECT : kind;
            width = Double.isFinite(width) ? Math.clamp(width, 0.02, 12.0) : 1.0;
            height = Double.isFinite(height) ? Math.clamp(height, 0.02, 12.0) : 1.0;
            sides = Math.clamp(sides, 3, 16);
            fillColor = fillColor & 0xFFFFFF;
            opacity = Double.isFinite(opacity) ? Math.clamp(opacity, 0.0, 1.0) : 1.0;
            strokeColor = strokeColor & 0xFFFFFF;
            strokeWidth = Double.isFinite(strokeWidth) ? Math.clamp(strokeWidth, 0.0, 0.5) : 0.0;
            rotationDeg = Double.isFinite(rotationDeg) ? rotationDeg : 0.0;
        }
    }

    public record MaskSpec(
            ShapeKind shape,
            double progress,
            double feather,
            boolean inverted) {
        public MaskSpec {
            shape = shape == null ? ShapeKind.RECT : shape;
            progress = Double.isFinite(progress) ? Math.clamp(progress, 0.0, 1.0) : 1.0;
            feather = Double.isFinite(feather) ? Math.clamp(feather, 0.0, 1.0) : 0.0;
        }
    }

    public record DuplicatorSpec(
            int copies,
            double offsetX,
            double offsetY,
            double offsetZ,
            double scaleStep,
            double opacityDecay) {
        public DuplicatorSpec {
            copies = Math.clamp(copies, 1, MAX_DUPLICATOR_COPIES);
            scaleStep = Double.isFinite(scaleStep) ? Math.clamp(scaleStep, 0.5, 1.5) : 0.95;
            opacityDecay = Double.isFinite(opacityDecay) ? Math.clamp(opacityDecay, 0.05, 1.0) : 0.6;
        }
    }

    public record TrailSpec(
            int samples,
            double stepX,
            double stepY,
            double stepZ,
            double opacityDecay,
            boolean motionBlur) {
        public TrailSpec {
            samples = Math.clamp(samples, 1, MAX_TRAIL_SAMPLES);
            opacityDecay = Double.isFinite(opacityDecay) ? Math.clamp(opacityDecay, 0.05, 1.0) : 0.55;
        }
    }

    public record TextPathSpec(
            String kind,
            double amplitude,
            double frequency,
            double phase) {
        public TextPathSpec {
            kind = kind == null || kind.isBlank() ? "arc" : kind.strip().toLowerCase(Locale.ROOT);
            amplitude = Double.isFinite(amplitude) ? Math.clamp(amplitude, -4.0, 4.0) : 0.4;
            frequency = Double.isFinite(frequency) ? Math.clamp(frequency, 0.1, 10.0) : 1.0;
            phase = Double.isFinite(phase) ? phase : 0.0;
        }
    }

    public record LayerSpec(
            String name,
            Integer color,
            Boolean hollow,
            Double opacity,
            double offsetX,
            double offsetY,
            double offsetZ,
            double scale,
            double rotationZ,
            double animationDelaySec,
            Double blur,
            Double glow) {
        public LayerSpec {
            name = name == null || name.isBlank() ? "layer" : name;
            color = color == null ? null : (color & 0xFFFFFF);
            opacity = opacity == null ? null : (Double.isFinite(opacity) ? Math.clamp(opacity, 0.0, 1.0) : 1.0);
            offsetX = Double.isFinite(offsetX) ? Math.clamp(offsetX, -12.0, 12.0) : 0.0;
            offsetY = Double.isFinite(offsetY) ? Math.clamp(offsetY, -12.0, 12.0) : 0.0;
            offsetZ = Double.isFinite(offsetZ) ? Math.clamp(offsetZ, -8.0, 8.0) : 0.0;
            scale = Double.isFinite(scale) ? Math.clamp(scale, 0.1, 4.0) : 1.0;
            rotationZ = Double.isFinite(rotationZ) ? Math.clamp(rotationZ, -360.0, 360.0) : 0.0;
            animationDelaySec = Double.isFinite(animationDelaySec) ? Math.clamp(animationDelaySec, 0.0, 2.0) : 0.0;
            blur = blur == null ? null : (Double.isFinite(blur) ? Math.clamp(blur, 0.0, 2.0) : 0.0);
            glow = glow == null ? null : (Double.isFinite(glow) ? Math.clamp(glow, 0.0, 1.0) : 0.0);
        }
    }

    public record ElementVisuals(
            BackgroundSpec background,
            List<ShapeLayer> shapes,
            MaskSpec mask,
            DuplicatorSpec duplicator,
            TrailSpec trail,
            TextPathSpec textPath,
            double grain,
            List<LayerSpec> layers) {
        public static final ElementVisuals EMPTY = new ElementVisuals(null, List.of(), null, null, null, null, 0.0, List.of());

        public ElementVisuals(
                BackgroundSpec background,
                List<ShapeLayer> shapes,
                MaskSpec mask,
                DuplicatorSpec duplicator,
                TrailSpec trail,
                TextPathSpec textPath,
                double grain) {
            this(background, shapes, mask, duplicator, trail, textPath, grain, List.of());
        }

        public ElementVisuals {
            shapes = shapes == null ? List.of()
                    : (shapes.size() > MAX_ELEMENTS_PER_WORD ? List.copyOf(shapes.subList(0, MAX_ELEMENTS_PER_WORD)) : List.copyOf(shapes));
            grain = Double.isFinite(grain) ? Math.clamp(grain, 0.0, 1.0) : 0.0;
            layers = layers == null ? List.of()
                    : (layers.size() > 8 ? List.copyOf(layers.subList(0, 8)) : List.copyOf(layers));
        }

        public boolean isEmpty() {
            return background == null && shapes.isEmpty() && mask == null
                    && duplicator == null && trail == null && textPath == null && grain <= 1e-4 && layers.isEmpty();
        }

        public ElementVisuals merge(ElementVisuals next) {
            if (next == null || next.isEmpty()) return this;
            if (this.isEmpty()) return next;
            List<LayerSpec> mergedLayers = next.layers.isEmpty() ? this.layers
                    : (this.layers.isEmpty() ? next.layers : concatLayers(this.layers, next.layers));
            return new ElementVisuals(
                    next.background != null ? next.background : this.background,
                    !next.shapes.isEmpty() ? next.shapes : this.shapes,
                    next.mask != null ? next.mask : this.mask,
                    next.duplicator != null ? next.duplicator : this.duplicator,
                    next.trail != null ? next.trail : this.trail,
                    next.textPath != null ? next.textPath : this.textPath,
                    next.grain > 1e-4 ? next.grain : this.grain,
                    mergedLayers);
        }

        private static List<LayerSpec> concatLayers(List<LayerSpec> a, List<LayerSpec> b) {
            var out = new java.util.ArrayList<LayerSpec>(a.size() + b.size());
            out.addAll(a);
            out.addAll(b);
            return out.size() > 8 ? List.copyOf(out.subList(0, 8)) : List.copyOf(out);
        }
    }
}
