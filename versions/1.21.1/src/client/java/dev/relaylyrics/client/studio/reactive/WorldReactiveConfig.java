package dev.relaylyrics.client.studio.reactive;

import dev.relaylyrics.client.studio.script.ScriptAst;

import java.util.List;

/**
 * Immutable compiled configuration for {@code world.*} reactive properties and ambient emitters.
 * Empty when a script has no {@code world.*} directives, ensuring zero runtime cost.
 */
public record WorldReactiveConfig(
        boolean enabled,
        List<Rule> rules) {

    public static final WorldReactiveConfig EMPTY = new WorldReactiveConfig(false, List.of());

    public record Rule(String property, ScriptAst.Expr expr) { }

    public boolean isActive() {
        return enabled && !rules.isEmpty();
    }
}
