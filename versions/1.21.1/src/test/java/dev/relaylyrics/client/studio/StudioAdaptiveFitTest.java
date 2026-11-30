package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.composition.StudioAdaptiveFit;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.animation.AnimationEvaluator;
import dev.relaylyrics.client.studio.animation.AnimationModels;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StudioAdaptiveFitTest {
    @Test void fitsAnEnlargedAndRotatedWordWithoutEnlargingNativeText() {
        var word = new StudioContext.MeasuredWord(0, 0, 0, 0, "MUSIC", 0, 1000, 4, 1, 0, 0, 0, false);
        var empty = StudioOverrides.PieceOverride.EMPTY;
        assertEquals(1, StudioAdaptiveFit.factor(List.of(word), List.of(empty), empty, 1, 6, 5, 0), 1e-6);
        var program = LyricaScriptParser.compile("""
                on_enter:
                    animate(scale, 3, 3, duration=0.3)
                    animate(rotation.z, 45, 45, duration=0.3)
                """).animationProgram();
        var timing = new AnimationEvaluator.ElementTiming(100, 0, 1000, 0, 1000, 0, 1, .4);
        var large = AnimationEvaluator.applyToOverride(empty, program, AnimationModels.Scope.WORD, timing);
        assertTrue(StudioAdaptiveFit.factor(List.of(word), List.of(large), empty, 1, 6, 5, 0) < .8);
    }

    @Test void shrinkIsImmediateAndRecoveryIsSmooth() {
        var fit = new StudioAdaptiveFit.State();
        assertEquals(.4, fit.update(.4, 0), 1e-9);
        double next = fit.update(1, 16_000_000);
        assertTrue(next > .4 && next < .6);
        assertEquals(.2, fit.update(.2, 32_000_000), 1e-9);
    }
}
