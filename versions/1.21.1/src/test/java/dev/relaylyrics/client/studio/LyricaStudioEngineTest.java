package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.ClientPreferences;
import dev.relaylyrics.client.LyricsSettingsCatalog;
import dev.relaylyrics.client.music.WorldLyricsPlan;
import dev.relaylyrics.client.music.WorldLyricsPresentation;
import dev.relaylyrics.protocol.lyrics.LyricAlignment;
import dev.relaylyrics.protocol.lyrics.LyricLine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

final class LyricaStudioEngineTest {

    private static StudioContext.LineContext sampleLineContext() {
        return new StudioContext.LineContext(
                "cue-1", "Hello world", 1000L, 4000L, 2500L,
                false, 2, 12.0, false, false);
    }

    private static StudioContext.TokenContext sampleTokenContext(StudioContext.LineContext line) {
        return new StudioContext.TokenContext(
                line, 0, 0, 0, "Hello", 1000L, 2500L, 0.5, 0.25, false);
    }

    @Test
    void disabledEngineActsAsZeroOverheadPassThrough() {
        var engine = new LyricaStudioEngine();
        var invocations = new AtomicInteger();
        engine.setRuleSet(new StudioRule.StudioRuleSet(
                "test-disabled",
                "Test Disabled",
                List.of(new StudioRule.PositioningRule() {
                    @Override
                    public StudioOverrides.CueOverride evaluatePositioning(StudioContext.LineContext ctx) {
                        invocations.incrementAndGet();
                        return new StudioOverrides.CueOverride(
                                null, WorldLyricsPresentation.Region.TOP, null, null, null, 20.0, null, null);
                    }
                }),
                List.of(),
                List.of(ctx -> {
                    invocations.incrementAndGet();
                    return new StudioOverrides.PieceOverride(0.5, null, null, null, null, null, null, null, null, null, null);
                }),
                List.of()));

        var line = sampleLineContext();
        assertThat(engine.hasCueRules(false)).isFalse();
        assertThat(engine.hasPieceRules(false)).isFalse();
        assertThat(engine.evaluateCue(false, line)).isEqualTo(StudioOverrides.CueOverride.EMPTY);
        assertThat(engine.evaluatePiece(false, sampleTokenContext(line))).isEqualTo(StudioOverrides.PieceOverride.EMPTY);
        assertThat(invocations.get()).isZero();
    }

    @Test
    void composesModularRuleStagesAndPreservesUntouchedCueProperties() {
        var engine = new LyricaStudioEngine();
        engine.setRuleSet(new StudioRule.StudioRuleSet(
                "modular-demo",
                "Modular Demo",
                List.of(new StudioRule.PositioningRule() {
                    @Override
                    public StudioOverrides.CueOverride evaluatePositioning(StudioContext.LineContext ctx) {
                        return new StudioOverrides.CueOverride(
                                null, WorldLyricsPresentation.Region.LEFT, null, null, null, 18.5, null, null);
                    }

                    @Override
                    public StudioOverrides.PieceOverride evaluateOffset(StudioContext.TokenContext ctx) {
                        return new StudioOverrides.PieceOverride(
                                null, null, 0.75, -0.5, 0.25, null, null, null, null, null, null);
                    }
                }),
                List.of(ctx -> new StudioOverrides.CueOverride(
                        WorldLyricsPresentation.Composition.STAIRCASE, null, null, null, 400L, null, null, null)),
                List.of(ctx -> new StudioOverrides.PieceOverride(
                        0.8, 1.25, null, null, null, 12.0, null, null, null, null, null)),
                List.of(new StudioRule.StylingRule() {
                    @Override
                    public StudioOverrides.CueOverride evaluateCueStyle(StudioContext.LineContext ctx) {
                        return new StudioOverrides.CueOverride(
                                null, null, null, true, null, null, null, 0xFF9966FF);
                    }

                    @Override
                    public StudioOverrides.PieceOverride evaluatePieceStyle(StudioContext.TokenContext ctx) {
                        return new StudioOverrides.PieceOverride(
                                null, null, null, null, null, null, 0xFFE879F9, 0xFF1E1B4B, true, true, 0xFF000000);
                    }
                })));

        var lineCtx = sampleLineContext();
        var cueOverride = engine.evaluateCue(true, lineCtx);
        assertThat(cueOverride.composition()).isEqualTo(WorldLyricsPresentation.Composition.STAIRCASE);
        assertThat(cueOverride.region()).isEqualTo(WorldLyricsPresentation.Region.LEFT);
        assertThat(cueOverride.entrance()).isNull();
        assertThat(cueOverride.volumetric()).isTrue();
        assertThat(cueOverride.holdMillis()).isEqualTo(400L);
        assertThat(cueOverride.distance()).isCloseTo(18.5, within(0.001));
        assertThat(cueOverride.color()).isEqualTo(0x9966FF);

        var sourceLine = new LyricLine(1000L, 4000L, "Hello world", List.of(), "", false, "", "");
        var baseCue = WorldLyricsPresentation.demonstration(
                new WorldLyricsPlan.WorldLine(sourceLine, LyricAlignment.NORMAL, false),
                WorldLyricsPresentation.Composition.PROGRESSIVE);
        var applied = cueOverride.applyTo(baseCue);
        assertThat(applied.id()).isEqualTo(baseCue.id());
        assertThat(applied.composition()).isEqualTo(WorldLyricsPresentation.Composition.STAIRCASE);
        assertThat(applied.region()).isEqualTo(WorldLyricsPresentation.Region.LEFT);
        assertThat(applied.entrance()).isEqualTo(baseCue.entrance());
        assertThat(applied.volumetric()).isTrue();
        assertThat(applied.holdMillis()).isEqualTo(400L);
        assertThat(applied.look().color()).isEqualTo(0x9966FF);
        assertThat(applied.look().font()).isEqualTo(baseCue.look().font());

        var pieceOverride = engine.evaluatePiece(true, sampleTokenContext(lineCtx));
        assertThat(pieceOverride.alphaMultiplier()).isCloseTo(0.8, within(0.001));
        assertThat(pieceOverride.scaleMultiplier()).isCloseTo(1.25, within(0.001));
        assertThat(pieceOverride.offsetX()).isCloseTo(0.75, within(0.001));
        assertThat(pieceOverride.offsetY()).isCloseTo(-0.5, within(0.001));
        assertThat(pieceOverride.offsetDepth()).isCloseTo(0.25, within(0.001));
        assertThat(pieceOverride.rotationDegrees()).isCloseTo(12.0, within(0.001));
        assertThat(pieceOverride.faceColor()).isEqualTo(0xE879F9);
        assertThat(pieceOverride.sideColor()).isEqualTo(0x1E1B4B);
        assertThat(pieceOverride.volumetric()).isTrue();
        assertThat(pieceOverride.outline()).isTrue();
        assertThat(pieceOverride.outlineColor()).isEqualTo(0x000000);
    }

    @Test
    void sanitizesNonFiniteAndOutOfRangeValues() {
        var rawPiece = new StudioOverrides.PieceOverride(
                5.0, Double.NaN, 999.0, Double.NEGATIVE_INFINITY, -99.0, 900.0,
                0xAABBCCDD, null, null, null, null);
        var safePiece = rawPiece.sanitize();
        assertThat(safePiece.alphaMultiplier()).isEqualTo(1.0);
        assertThat(safePiece.scaleMultiplier()).isNull();
        assertThat(safePiece.offsetX()).isEqualTo(24.0);
        assertThat(safePiece.offsetY()).isNull();
        assertThat(safePiece.offsetDepth()).isEqualTo(-12.0);
        assertThat(safePiece.rotationDegrees()).isEqualTo(360.0);
        assertThat(safePiece.faceColor()).isEqualTo(0xBBCCDD);

        var rawCue = new StudioOverrides.CueOverride(
                null, null, null, null, -50L, Double.POSITIVE_INFINITY, null, 0xFF123456);
        var safeCue = rawCue.sanitize();
        assertThat(safeCue.holdMillis()).isEqualTo(0L);
        assertThat(safeCue.distance()).isNull();
        assertThat(safeCue.color()).isEqualTo(0x123456);
    }

    @Test
    void tripsFallbackOnRuleErrorAndRecoversAfterReset() {
        var engine = new LyricaStudioEngine();
        var shouldFail = new boolean[] { true };
        var calls = new AtomicInteger();

        engine.setRuleSet(new StudioRule.StudioRuleSet(
                "faulty",
                "Faulty Script",
                List.of(),
                List.of(),
                List.of(ctx -> {
                    calls.incrementAndGet();
                    if (shouldFail[0]) {
                        throw new IllegalStateException("division by zero");
                    }
                    return new StudioOverrides.PieceOverride(
                            0.5, null, null, null, null, null, null, null, null, null, null);
                }),
                List.of()));

        var token = sampleTokenContext(sampleLineContext());
        assertThat(engine.evaluatePiece(true, token)).isEqualTo(StudioOverrides.PieceOverride.EMPTY);
        assertThat(engine.isFallbackActive()).isTrue();
        var status = engine.status(true);
        assertThat(status.fallbackActive()).isTrue();
        assertThat(status.evaluationErrors()).isEqualTo(1L);
        assertThat(status.lastError()).contains("piece").contains("division by zero");

        // While fallback is active, rules are bypassed and original behavior is preserved
        assertThat(engine.evaluatePiece(true, token)).isEqualTo(StudioOverrides.PieceOverride.EMPTY);
        assertThat(calls.get()).isEqualTo(1);

        // Recovering fallback resumes rule evaluation
        shouldFail[0] = false;
        engine.resetFallback();
        assertThat(engine.isFallbackActive()).isFalse();
        var recovered = engine.evaluatePiece(true, token);
        assertThat(recovered.alphaMultiplier()).isCloseTo(0.5, within(0.001));
    }

    @Test
    void studioEditorIsRemovedFromExperimentsAndWorldSearch() {
        var preferences = new ClientPreferences();
        assertThat(preferences.isLyricaStudioEnabled()).isFalse();
        assertThat(preferences.isWorldLyricsPlacementDebug()).isFalse();

        var catalog = new LyricsSettingsCatalog(preferences, new LyricsSettingsCatalog.Actions() {
            @Override
            public void run(String action) { }

            @Override
            public String status(String name) { return ""; }
        });
        assertThat(catalog.entries(LyricsSettingsCatalog.Category.EXPERIMENTS))
                .noneMatch(entry -> entry.key.equals(LyricsSettingsCatalog.PREFIX + "lyrica_studio.enabled"));
        assertThat(catalog.searchEntries(LyricsSettingsCatalog.Category.WORLD))
                .noneMatch(entry -> entry.key.equals(LyricsSettingsCatalog.PREFIX + "lyrica_studio.status"))
                .noneMatch(entry -> entry.key.equals(LyricsSettingsCatalog.PREFIX + "world_placement_debug"));

        preferences.setWorldLyricsPlacementDebug(true);
        assertThat(preferences.isWorldLyricsPlacementDebug()).isFalse();

        catalog.restore("all");
        assertThat(preferences.isLyricaStudioEnabled()).isFalse();
    }
}
