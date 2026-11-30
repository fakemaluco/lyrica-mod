package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.animation.AnimationEvaluator;
import dev.relaylyrics.client.studio.expression.MusicTelemetry;
import dev.relaylyrics.client.studio.expression.ProceduralMath;
import dev.relaylyrics.client.studio.particles.CustomParticlePool;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.script.LyricaScriptRule;
import dev.relaylyrics.client.studio.world.StudioWorldView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Sandboxed LRU cache & full-fidelity phrase/character evaluator for Community preset previews.
 * Uses the same Y-UP world coordinate system as {@code WorldLyricsRenderer}.
 */
public final class StudioCommunityPreview {
    private static final int MAX_ENTRIES = 48;
    private static final int MAX_IN_FLIGHT = 3;

    public record CachedPreview(LyricaStudioEngine engine, StudioOverrides.SceneSettings scene, boolean failed) {
        public static final CachedPreview FAILED = new CachedPreview(null, StudioOverrides.SceneSettings.EMPTY, true);
    }

    public record EvaluatedGlyph(
            String text,
            double x,
            double y,
            double width,
            double scaleX,
            double scaleY,
            double rotationDegrees,
            int faceColor,
            int sideColor,
            boolean is3d,
            int extrudeLayers,
            boolean outline,
            int outlineColor,
            boolean hollow,
            boolean bold,
            boolean italic,
            boolean customFont,
            double alpha) { }

    public record EvaluatedPhrase(
            List<EvaluatedGlyph> glyphs,
            double minX,
            double maxX,
            double minY,
            double maxY) { }

    private static final Map<UUID, CachedPreview> CACHE = new HashMap<>();
    private static final Deque<UUID> LRU = new ArrayDeque<>();
    private static final Set<UUID> IN_FLIGHT = new HashSet<>();
    private static final Deque<UUID> QUEUE = new ArrayDeque<>();

    private StudioCommunityPreview() { }

    public static synchronized void clear() {
        CACHE.clear();
        LRU.clear();
        IN_FLIGHT.clear();
        QUEUE.clear();
    }

    public static CachedPreview request(UUID code, Function<UUID, CompletableFuture<StudioCommunity.Preset>> fetcher) {
        if (code == null || fetcher == null) return null;
        synchronized (StudioCommunityPreview.class) {
            CachedPreview hit = CACHE.get(code);
            if (hit != null) {
                LRU.remove(code);
                LRU.addLast(code);
                return hit;
            }
            if (!IN_FLIGHT.contains(code) && !QUEUE.contains(code)) {
                QUEUE.addLast(code);
                drainQueue(fetcher);
            }
            return null;
        }
    }

    private static void drainQueue(Function<UUID, CompletableFuture<StudioCommunity.Preset>> fetcher) {
        while (IN_FLIGHT.size() < MAX_IN_FLIGHT && !QUEUE.isEmpty()) {
            UUID code = QUEUE.removeFirst();
            if (CACHE.containsKey(code) || !IN_FLIGHT.add(code)) continue;
            try {
                fetcher.apply(code).whenComplete((preset, error) -> {
                    CachedPreview compiled = compileSafely(error == null ? preset : null);
                    synchronized (StudioCommunityPreview.class) {
                        IN_FLIGHT.remove(code);
                        putCached(code, compiled);
                        drainQueue(fetcher);
                    }
                });
            } catch (Throwable ignored) {
                IN_FLIGHT.remove(code);
                putCached(code, CachedPreview.FAILED);
            }
        }
    }

    private static void putCached(UUID code, CachedPreview value) {
        CACHE.put(code, value);
        LRU.remove(code);
        LRU.addLast(code);
        while (LRU.size() > MAX_ENTRIES) {
            UUID oldest = LRU.removeFirst();
            CACHE.remove(oldest);
        }
    }

    private static CachedPreview compileSafely(StudioCommunity.Preset preset) {
        if (preset == null || preset.script() == null || preset.script().isBlank()) {
            return CachedPreview.FAILED;
        }
        try {
            var compiled = LyricaScriptParser.compile(preset.script());
            var engine = new LyricaStudioEngine();
            var rule = new LyricaScriptRule(compiled, 1L);
            engine.setAnimationProgram(compiled.animationProgram());
            engine.setRuleSet(new StudioRule.StudioRuleSet(
                    "community-preview", "Community Preview",
                    List.of(rule), List.of(), List.of(), List.of(rule)));
            var scene = engine.activeSceneSettings(true);
            return new CachedPreview(engine, scene == null ? StudioOverrides.SceneSettings.EMPTY : scene, false);
        } catch (Throwable ignored) {
            return CachedPreview.FAILED;
        }
    }

    private static MusicTelemetry simulatedAudio(double seconds) {
        double bpm = 120.0;
        double phase = ((seconds * bpm / 60.0) % 1.0 + 1.0) % 1.0;
        double pulse = Math.pow(Math.sin(Math.PI * phase), 2.0);
        double kick = Math.pow(Math.sin(Math.PI * phase), 6.0);
        double bass = Math.clamp(0.2 + 0.5 * pulse + 0.12 * Math.sin(seconds * 1.3), 0.0, 1.0);
        double mid = Math.clamp(0.35 + 0.15 * Math.sin(seconds * 2.0), 0.0, 1.0);
        double treble = Math.clamp(0.18 + 0.35 * kick, 0.0, 1.0);
        double vocal = Math.clamp(0.45 + 0.22 * Math.sin(seconds * 1.7), 0.0, 1.0);
        double energy = Math.clamp(0.3 + 0.45 * pulse, 0.0, 1.0);
        long beatIdx = Math.max(0L, (long) Math.floor(seconds * bpm / 60.0));
        return new MusicTelemetry(true, kick, phase, bpm, true, energy, bass, mid, treble,
                beatIdx, beatIdx / 4L, (beatIdx % 4L) == 0L, 0.5 * (1.0 - phase), 0.5 * phase,
                kick, vocal, 0L, "verse", kick, (beatIdx % 2L) == 1L ? kick : 0.0,
                Math.max(0.0, Math.sin(seconds * 1.7)), 1.0, false, false, false);
    }

    public static EvaluatedPhrase evaluatePhrase(
            CachedPreview preview,
            StudioCommunity.Card card,
            String[] words,
            double[] mcWidthsNorm,
            double[] uiWidthsNorm,
            double seconds,
            boolean animate) {
        int wordCount = words == null ? 0 : words.length;
        if (wordCount == 0) return new EvaluatedPhrase(List.of(), -1, 1, -0.5, 0.5);

        double t = animate ? ((seconds % 6.0) + 6.0) % 6.0 : 1.5;
        long songMs = Math.round(t * 1000.0);
        MusicTelemetry music = simulatedAudio(animate ? seconds : 1.5);

        int fallbackFace = switch (card.typography() == null ? "" : card.typography()) {
            case "cream" -> 0xF5E9D1;
            case "violet", "lavender" -> 0xD8C7FF;
            case "gold" -> 0xF7DDA4;
            case "neon" -> 0xB5E6FF;
            default -> 0xF6F1FF;
        };
        boolean fallback3d = "volume".equals(card.output()) || "sculpt".equals(card.output())
                || "thin".equals(card.output()) || "3d".equals(card.output());

        LyricaStudioEngine engine = preview != null && !preview.failed() ? preview.engine() : null;
        StudioOverrides.SceneSettings scene = preview != null && !preview.failed()
                ? preview.scene() : StudioOverrides.SceneSettings.EMPTY;

        if (engine != null) {
            var lineCtx = new StudioContext.LineContext(
                    "preview", card.phrase(), 0L, 4800L, songMs,
                    false, wordCount, 6.0, false, false, "word");
            var cue = engine.evaluateCue(true, lineCtx);
            if (cue != null && !cue.isEmpty()) {
                scene = scene.merge(cue.scene());
            }
        }

        boolean sceneCustomFont = scene.fontFamily() != null && !scene.fontFamily().isBlank()
                && !"minecraft".equalsIgnoreCase(scene.fontFamily().strip())
                && !"default".equalsIgnoreCase(scene.fontFamily().strip());
        double[] baseWidths = sceneCustomFont && uiWidthsNorm != null ? uiWidthsNorm : mcWidthsNorm;

        // Clean single-line Y-UP baseline so script layout rules compute exact positions without double-wrapping
        double singleGap = 0.55;
        double totalSingleW = 0.0;
        for (int i = 0; i < wordCount; i++) {
            totalSingleW += baseWidths[i];
            if (i + 1 < wordCount) totalSingleW += singleGap;
        }
        double[] baseX = new double[wordCount];
        double[] baseY = new double[wordCount];
        double curX = -totalSingleW * 0.5;
        for (int i = 0; i < wordCount; i++) {
            baseX[i] = curX + baseWidths[i] * 0.5;
            baseY[i] = 0.0;
            curX += baseWidths[i] + singleGap;
        }

        List<StudioOverrides.PieceOverride> phraseOverrides = List.of();
        StudioOverrides.PieceOverride phraseTransform = StudioOverrides.PieceOverride.EMPTY;
        if (engine != null) {
            var lineCtx = new StudioContext.LineContext(
                    "preview", card.phrase(), 0L, 4800L, songMs,
                    false, wordCount, 6.0, false, false, "word");
            List<StudioContext.MeasuredWord> measured = new ArrayList<>(wordCount);
            for (int i = 0; i < wordCount; i++) {
                long ws = 400L + (4000L * i) / wordCount;
                long we = 400L + (4000L * (i + 1)) / wordCount;
                measured.add(new StudioContext.MeasuredWord(
                        i, i, i, i, words[i], ws, we,
                        Math.max(0.25, baseWidths[i]), 1.0, baseX[i], baseY[i],
                        wordCount <= 1 ? 0.5 : i / (double) (wordCount - 1), false));
            }
            var phraseCtx = new StudioContext.PhraseContext(
                    lineCtx, StudioContext.SongContext.EMPTY, 0, measured, songMs,
                    StudioWorldView.EMPTY, music);
            phraseOverrides = engine.evaluatePhrase(true, phraseCtx, true);
            var phraseTiming = new AnimationEvaluator.ElementTiming(
                    songMs, 0L, 4800L, 0L, 4800L, 0, 1,
                    engine.transitionOverlapMillis(true) / 1000.0, music);
            phraseTransform = engine.evaluatePhraseTransform(phraseTiming);
        }

        // Check if script produced its own vertical/2D layout; otherwise wrap long phrases into clean Y-UP rows
        boolean hasVerticalLayout = false;
        for (var ov : phraseOverrides) {
            if (ov != null && ov.offsetY() != null && Math.abs(ov.offsetY()) > 0.05) {
                hasVerticalLayout = true;
                break;
            }
        }
        if (!hasVerticalLayout && (totalSingleW > 14.5 || card.layout().contains("stack") || card.layout().equals("compact"))) {
            int wrapTarget = card.layout().contains("stack") ? 11 : card.layout().equals("compact") ? 18 : 22;
            List<List<Integer>> rows = new ArrayList<>();
            List<Integer> cur = new ArrayList<>();
            int len = 0;
            for (int i = 0; i < wordCount; i++) {
                if (!cur.isEmpty() && len + words[i].length() + 1 > wrapTarget) {
                    rows.add(cur);
                    cur = new ArrayList<>();
                    len = 0;
                }
                cur.add(i);
                len += words[i].length() + 1;
            }
            if (!cur.isEmpty()) rows.add(cur);
            double lineStep = 1.28;
            for (int r = 0; r < rows.size(); r++) {
                var line = rows.get(r);
                double lw = 0;
                for (int k = 0; k < line.size(); k++) {
                    lw += baseWidths[line.get(k)];
                    if (k + 1 < line.size()) lw += singleGap;
                }
                double cx = -lw * 0.5;
                // Y-UP: top row has positive Y, bottom row has negative Y
                double cy = ((rows.size() - 1) * 0.5 - r) * lineStep;
                for (int k = 0; k < line.size(); k++) {
                    int wi = line.get(k);
                    baseX[wi] = cx + baseWidths[wi] * 0.5;
                    baseY[wi] = cy;
                    cx += baseWidths[wi] + singleGap;
                }
            }
        }

        double wiggleAmp = scene.wiggleAmplitude() != null ? scene.wiggleAmplitude() : 0.0;
        double wiggleHz = scene.wiggleFrequency() != null ? scene.wiggleFrequency() : 1.0;
        String idleLower = card.idle() == null ? "" : card.idle().toLowerCase(Locale.ROOT);
        if (wiggleAmp <= 1e-4 && (idleLower.contains("wiggle") || idleLower.contains("shake")
                || idleLower.contains("tremble") || idleLower.contains("jitter"))) {
            wiggleAmp = 0.14;
            wiggleHz = 3.2;
        }
        int seed = card.code() != null ? card.code().hashCode() : 17;
        double pWigX = animate && wiggleAmp > 0 ? ProceduralMath.wiggle(wiggleHz, wiggleAmp, seconds, seed, 2) : 0.0;
        double pWigY = animate && wiggleAmp > 0 ? ProceduralMath.wiggle(wiggleHz, wiggleAmp, seconds, seed + 1L, 2) : 0.0;

        boolean hasCharAnim = engine != null && engine.hasCharAnimations(true);
        double overlapSec = engine != null ? engine.transitionOverlapMillis(true) / 1000.0 : 0.0;
        var lineCtxForToken = new StudioContext.LineContext(
                "preview", card.phrase(), 0L, 4800L, songMs,
                false, wordCount, 6.0, false, false, "word");

        List<EvaluatedGlyph> glyphs = new ArrayList<>();
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;

        for (int wi = 0; wi < wordCount; wi++) {
            long ws = 400L + (4000L * wi) / wordCount;
            long we = 400L + (4000L * (wi + 1)) / wordCount;
            boolean active = animate && songMs >= ws && songMs < we;

            StudioOverrides.PieceOverride wordOv = wi < phraseOverrides.size()
                    ? phraseOverrides.get(wi) : StudioOverrides.PieceOverride.EMPTY;
            if (engine != null && wordOv.isEmpty()) {
                double sp = songMs <= ws ? 0.0 : songMs >= we ? 1.0 : (songMs - ws) / (double) Math.max(1L, we - ws);
                wordOv = engine.evaluatePiece(true, new StudioContext.TokenContext(
                        lineCtxForToken, wi, wi, wi, words[wi], ws, we, sp,
                        wordCount <= 1 ? 0.5 : wi / (double) (wordCount - 1), false));
            }
            wordOv = phraseTransform.merge(wordOv);

            String display = words[wi];
            String textCase = wordOv.textCase() != null ? wordOv.textCase() : scene.textCase();
            if ("upper".equalsIgnoreCase(textCase) || "uppercase".equalsIgnoreCase(textCase)) {
                display = display.toUpperCase(Locale.ROOT);
            } else if ("lower".equalsIgnoreCase(textCase) || "lowercase".equalsIgnoreCase(textCase)) {
                display = display.toLowerCase(Locale.ROOT);
            }

            int baseFace = wordOv.faceColor() != null ? wordOv.faceColor()
                    : scene.faceColor() != null ? scene.faceColor()
                    : (active ? 0xFFFFFF : fallbackFace);
            int side = wordOv.sideColor() != null ? wordOv.sideColor()
                    : scene.sideColor() != null ? scene.sideColor()
                    : 0xA89A80;
            boolean is3d = wordOv.volumetric() != null ? wordOv.volumetric()
                    : !"2d".equalsIgnoreCase(scene.renderMode()) && (scene.extrudeDepth() == null || scene.extrudeDepth() > 0.01 || fallback3d);
            double depth = scene.extrudeDepth() != null ? scene.extrudeDepth() : (is3d ? 0.12 : 0.0);
            int layers = is3d ? Math.clamp((int) Math.round(depth * 18.0), 1, 3) : 0;
            boolean outline = Boolean.TRUE.equals(wordOv.outline()) || Boolean.TRUE.equals(scene.outline());
            int outlineCol = wordOv.outlineColor() != null ? wordOv.outlineColor()
                    : scene.outlineColor() != null ? scene.outlineColor()
                    : 0xF5E9D1;
            boolean hollow = Boolean.TRUE.equals(wordOv.hollow()) || Boolean.FALSE.equals(wordOv.fillEnabled());
            boolean bold = Boolean.TRUE.equals(wordOv.bold());
            boolean italic = Boolean.TRUE.equals(wordOv.italic());
            String ff = wordOv.fontFamily() != null ? wordOv.fontFamily() : scene.fontFamily();
            boolean customFont = ff != null && !ff.isBlank()
                    && !"minecraft".equalsIgnoreCase(ff.strip())
                    && !"default".equalsIgnoreCase(ff.strip());
            double wordWidthNorm = customFont && uiWidthsNorm != null ? uiWidthsNorm[wi] : mcWidthsNorm[wi];

            // Y-UP world position, then convert to Y-DOWN screen position
            double worldX = baseX[wi] + (wordOv.offsetX() != null ? wordOv.offsetX() : 0.0) + pWigX;
            double worldY = baseY[wi] + (wordOv.offsetY() != null ? wordOv.offsetY() : 0.0) + pWigY;
            double wx = worldX;
            double wy = -worldY;
            double wScale = wordOv.scaleMultiplier() != null ? wordOv.scaleMultiplier() : 1.0;
            double wSx = wScale * (wordOv.scaleX() != null ? wordOv.scaleX() : 1.0);
            double wSy = wScale * (wordOv.scaleY() != null ? wordOv.scaleY() : 1.0);
            double wRot = wordOv.rotationDegrees() != null ? wordOv.rotationDegrees() : 0.0;
            double wAlpha = wordOv.alphaMultiplier() != null ? wordOv.alphaMultiplier() : 1.0;

            if (engine == null) {
                var fb = StudioCommunity.previewWord(card, wi, wordCount, seconds, animate);
                wx += fb.x() / 10.0;
                wy += fb.y() / 10.0;
                wSx *= fb.scale() * (active ? 1.05 : 1.0);
                wSy *= fb.scale() * (active ? 1.05 : 1.0);
                wAlpha *= fb.alpha() * (animate && !active ? 0.85 : 1.0);
            }

            if (hasCharAnim || wordOv.gradientEnd() != null) {
                int charCount = Math.max(1, display.length());
                double cw = wordWidthNorm / charCount;
                double startCx = wx - wordWidthNorm * 0.5 * wSx;
                for (int ci = 0; ci < charCount; ci++) {
                    String ch = display.substring(ci, ci + 1);
                    StudioOverrides.PieceOverride cov = StudioOverrides.PieceOverride.EMPTY;
                    if (hasCharAnim) {
                        var ct = new AnimationEvaluator.ElementTiming(
                                songMs, 0L, 4800L, ws, we, ci, charCount, overlapSec, music);
                        cov = engine.evaluateCharAnimation(true, StudioOverrides.PieceOverride.EMPTY, ct);
                    }
                    double cScale = cov.scaleMultiplier() != null ? cov.scaleMultiplier() : 1.0;
                    double csx = wSx * cScale * (cov.scaleX() != null ? cov.scaleX() : 1.0);
                    double csy = wSy * cScale * (cov.scaleY() != null ? cov.scaleY() : 1.0);
                    double cx = startCx + (ci + 0.5) * cw * wSx + (cov.offsetX() != null ? cov.offsetX() : 0.0);
                    double cy = wy - (cov.offsetY() != null ? cov.offsetY() : 0.0);
                    double cRot = wRot + (cov.rotationDegrees() != null ? cov.rotationDegrees() : 0.0);
                    double calpha = wAlpha * (cov.alphaMultiplier() != null ? cov.alphaMultiplier() : 1.0);
                    int face = cov.faceColor() != null ? cov.faceColor() : baseFace;
                    if (wordOv.gradientEnd() != null && charCount > 1) {
                        face = CustomParticlePool.lerpRgb(baseFace, wordOv.gradientEnd(), ci / (double) (charCount - 1));
                    }
                    glyphs.add(new EvaluatedGlyph(
                            ch, cx, cy, cw, csx, csy, cRot, face & 0xFFFFFF, side & 0xFFFFFF,
                            is3d, layers, outline, outlineCol & 0xFFFFFF, hollow, bold, italic, customFont,
                            Math.clamp(calpha, 0.0, 1.0)));
                    double hw = cw * 0.5 * csx;
                    double hh = 0.55 * csy;
                    minX = Math.min(minX, cx - hw);
                    maxX = Math.max(maxX, cx + hw);
                    minY = Math.min(minY, cy - hh);
                    maxY = Math.max(maxY, cy + hh);
                }
            } else {
                glyphs.add(new EvaluatedGlyph(
                        display, wx, wy, wordWidthNorm, wSx, wSy, wRot, baseFace & 0xFFFFFF, side & 0xFFFFFF,
                        is3d, layers, outline, outlineCol & 0xFFFFFF, hollow, bold, italic, customFont,
                        Math.clamp(wAlpha, 0.0, 1.0)));
                double hw = wordWidthNorm * 0.5 * wSx;
                double hh = 0.55 * wSy;
                minX = Math.min(minX, wx - hw);
                maxX = Math.max(maxX, wx + hw);
                minY = Math.min(minY, wy - hh);
                maxY = Math.max(maxY, wy + hh);
            }
        }

        if (minX > maxX) {
            minX = -1; maxX = 1; minY = -0.5; maxY = 0.5;
        }
        return new EvaluatedPhrase(glyphs, minX, maxX, minY, maxY);
    }
}
