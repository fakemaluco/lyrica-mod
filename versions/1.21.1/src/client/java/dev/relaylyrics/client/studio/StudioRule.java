package dev.relaylyrics.client.studio;

import java.util.List;

/**
 * Modular rule stage contracts for future LyricaScript compilation targets.
 * Each stage owns a focused concern (positioning, composition, animation, styling).
 */
public final class StudioRule {
    private StudioRule() { }

    public interface PositioningRule {
        default StudioOverrides.CueOverride evaluatePositioning(StudioContext.LineContext ctx) {
            return StudioOverrides.CueOverride.EMPTY;
        }

        default StudioOverrides.PieceOverride evaluateOffset(StudioContext.TokenContext ctx) {
            return StudioOverrides.PieceOverride.EMPTY;
        }

        default List<StudioOverrides.PieceOverride> evaluatePhrase(StudioContext.PhraseContext ctx) {
            return List.of();
        }
    }

    @FunctionalInterface
    public interface CompositionRule {
        StudioOverrides.CueOverride evaluateComposition(StudioContext.LineContext ctx);
    }

    @FunctionalInterface
    public interface AnimationRule {
        StudioOverrides.PieceOverride evaluateAnimation(StudioContext.TokenContext ctx);
    }

    public interface StylingRule {
        default StudioOverrides.CueOverride evaluateCueStyle(StudioContext.LineContext ctx) {
            return StudioOverrides.CueOverride.EMPTY;
        }

        default StudioOverrides.PieceOverride evaluatePieceStyle(StudioContext.TokenContext ctx) {
            return StudioOverrides.PieceOverride.EMPTY;
        }
    }

    /** Immutable bundle of compiled or registered rules across all 4 Studio stages. */
    public record StudioRuleSet(
            String id,
            String name,
            List<PositioningRule> positioning,
            List<CompositionRule> composition,
            List<AnimationRule> animation,
            List<StylingRule> styling) {
        public static final StudioRuleSet EMPTY = new StudioRuleSet(
                "default", "Default (Pass-through)", List.of(), List.of(), List.of(), List.of());

        public StudioRuleSet {
            id = id == null || id.isBlank() ? "custom" : id.strip();
            name = name == null || name.isBlank() ? id : name.strip();
            positioning = positioning == null ? List.of() : List.copyOf(positioning);
            composition = composition == null ? List.of() : List.copyOf(composition);
            animation = animation == null ? List.of() : List.copyOf(animation);
            styling = styling == null ? List.of() : List.copyOf(styling);
        }

        public int ruleCount() {
            return positioning.size() + composition.size() + animation.size() + styling.size();
        }

        public boolean isEmpty() {
            return ruleCount() == 0;
        }

        public boolean hasCueRules() {
            return !composition.isEmpty() || !positioning.isEmpty() || !styling.isEmpty();
        }

        public boolean hasPieceRules() {
            return !positioning.isEmpty() || !animation.isEmpty() || !styling.isEmpty();
        }
    }
}
