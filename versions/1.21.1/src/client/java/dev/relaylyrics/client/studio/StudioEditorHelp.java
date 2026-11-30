package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.script.LyricaScriptException;
import dev.relaylyrics.client.studio.script.LyricaScriptLexer;
import dev.relaylyrics.client.studio.script.ScriptToken;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class StudioEditorHelp {
    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("word.spacing", "word.char_spacing"),
            Map.entry("word.tracking", "word.char_spacing"),
            Map.entry("word.letter_spacing", "word.char_spacing"),
            Map.entry("word.font", "word.font_family"),
            Map.entry("scene.font", "scene.font_family"),
            Map.entry("scene.through_walls", "scene.see_through"));
    private static final Map<String, List<String>> FIELDS = Map.of(
            "word", List.of("index", "state", "progress", "position", "scale", "rotation", "color",
                    "font_family", "font_weight", "text_case", "char_spacing", "outline", "outline_color",
                    "outline_width", "opacity", "shadow", "shadow_blur", "shadow_opacity", "shadow_spread",
                    "bloom_radius", "bloom_intensity", "blur", "hollow", "bold", "italic", "glow"),
            "scene", List.of("mode", "compose", "motion", "motion_radius", "motion_height", "motion_speed",
                    "motion_phase", "motion_spread", "follow_yaw", "follow_pitch", "follow_smoothing",
                    "screen_anchor", "parallax", "constant_screen_size", "camera_deadzone",
                    "see_through", "font_family", "text_case", "spawn_near", "distance",
                    "sung_only", "reveal", "extrude_depth", "billboard", "bevel", "wiggle_amplitude", "wiggle_frequency", "outline", "outline_color", "outline_width"));
    private static final List<String> RENDERER_GAPS = List.of("add_trail", "set_grain");
    private static final Pattern PREFIX = Pattern.compile("([A-Za-z_][A-Za-z_0-9]*)\\.([A-Za-z_0-9]*)$");
    private static final Pattern LITERAL = Pattern.compile(
            "(?m)^\\h*(?:scene|config|world_config)\\.(mode|render_mode|see_through|through_walls|bevel)\\h*=\\h*([\"']?)([A-Za-z0-9_]+)\\2\\h*(?:#.*)?$");

    private StudioEditorHelp() { }

    static List<String> fields(String context) {
        return FIELDS.getOrDefault(context, List.of());
    }

    public record Notice(int line, String key, String detail) { }

    public static List<Notice> notices(String code) {
        List<ScriptToken> tokens;
        try {
            tokens = LyricaScriptLexer.tokenize(code);
        } catch (LyricaScriptException invalid) {
            return List.of(); // Apply reports the syntax error with its position.
        }
        List<Notice> result = new ArrayList<>();
        for (int i = 0; i + 1 < tokens.size(); i++) {
            var token = tokens.get(i);
            if (token.type() != ScriptToken.Type.IDENT) continue;
            var next = tokens.get(i + 1);
            if (next.type() == ScriptToken.Type.LPAREN && RENDERER_GAPS.contains(token.lexeme())) {
                result.add(new Notice(token.line(), "unsupported", token.lexeme() + "()"));
            }
            if (next.type() != ScriptToken.Type.DOT || i + 2 >= tokens.size()) continue;
            var tail = tokens.get(i + 2);
            if (tail.type() != ScriptToken.Type.IDENT) continue;
            String name = token.lexeme() + "." + tail.lexeme();
            if (ALIASES.containsKey(name)) result.add(new Notice(token.line(), "alias",
                    name + " → " + ALIASES.get(name)));
        }
        var matcher = LITERAL.matcher(code);
        boolean walls = false;
        int wallLine = 0;
        int bevelLine = 0;
        String mode = "";
        while (matcher.find()) {
            switch (matcher.group(1)) {
                case "mode", "render_mode" -> mode = matcher.group(3);
                case "bevel" -> bevelLine = matcher.group(3).equalsIgnoreCase("true")
                        ? (int) code.substring(0, matcher.start()).chars().filter(c -> c == '\n').count() + 1 : 0;
                default -> {
                    walls = matcher.group(3).equalsIgnoreCase("true");
                    wallLine = (int) code.substring(0, matcher.start()).chars().filter(c -> c == '\n').count() + 1;
                }
            }
        }
        boolean planar = List.of("2d", "2d_fixed", "flat", "fixed_2d", "2dfixed", "fixed", "hud").contains(mode);
        if (walls && !planar) {
            result.add(new Notice(wallLine, "walls_require_2d", "scene.mode"));
        }
        if (planar && bevelLine > 0) result.add(new Notice(bevelLine, "bevel_requires_volume", "scene.bevel"));
        return List.copyOf(result);
    }

    public static List<String> completions(String code, int cursor) {
        String before = code.substring(code.lastIndexOf('\n', cursor - 1) + 1, cursor);
        if (before.indexOf('#') >= 0 || before.indexOf('\"') >= 0 || before.indexOf('\'') >= 0) return List.of();
        var match = PREFIX.matcher(before);
        if (!match.find()) return List.of();
        String prefix = match.group(2);
        return FIELDS.getOrDefault(match.group(1), List.of()).stream()
                .filter(field -> field.startsWith(prefix) && !field.equals(prefix))
                .map(field -> field.substring(prefix.length()))
                .toList();
    }
}
