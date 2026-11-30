package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.script.LyricaScriptException;
import dev.relaylyrics.client.studio.script.LyricaScriptLexer;
import dev.relaylyrics.client.studio.script.ScriptValue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Tolerant editor model. Incomplete drafts never need to pass the runtime lexer. */
public final class StudioCodeModel {
    private StudioCodeModel() { }

    public enum Tone {
        TEXT(0xFFD3D1E0), KEYWORD(0xFFD8A5F2), PROPERTY(0xFF9EDBF5),
        STRING(0xFFD9B495), NUMBER(0xFFB6DFA3), COMMENT(0xFF829B7D), FUNCTION(0xFFE7D99F);

        public final int color;
        Tone(int color) { this.color = color; }
    }

    public record Span(int start, int end, Tone tone, Integer swatch) { }
    public record Suggestion(String label, String insertion, int start, int end, Tone tone) { }

    private static final Pattern TOKEN = Pattern.compile(
            "#.*|\"(?:\\\\.|[^\"\\\\])*(?:\"|$)|'(?:\\\\.|[^'\\\\])*(?:'|$)"
            + "|[0-9]+(?:\\.[0-9]+)?|[\\p{L}_][\\p{L}\\p{N}_]*");
    private static final Pattern HEX = Pattern.compile("(?i)(?:#|0x)?[0-9a-f]{6}(?:[0-9a-f]{2})?");
    private static final Pattern COLOR_FIELD = Pattern.compile("(?:color|gradient(?:_end)?)\\s*=\\s*$");
    private static final Pattern WORD = Pattern.compile("[A-Za-z0-9_.]*$");
    private static final Pattern BOOLEAN_VALUE = Pattern.compile("\\b(scene\\.follow_(?:yaw|pitch))\\s*=\\s*([a-z]*)$");
    private static final Pattern VALUE = Pattern.compile("\\b([a-z_]+\\.[a-z_]+)\\s*=\\s*([\"'])([A-Za-z0-9_]*)$");
    private static final String ROOTS = "word scene line phrase song group previous next world player camera char words";
    private static final Set<String> ROOT_NAMES = Set.of(ROOTS.split(" "));
    private static final String KEYWORDS = "if elif else for in and or not const def return pass true false none "
            + "on_enter on_active on_idle on_exit on_line_enter on_line_exit on_word_enter on_word_active on_word_end "
            + "on_char_enter on_char_exit on_ground_impact "
            + "on_beat on_bar on_drop on_chorus on_kick on_snare on_vocal_peak on_vocal_hold on_silence on_section_change "
            + "layer particles param sequence parallel";
    private static final String FUNCTIONS = "animate keyframes spring_to transition bezier vec compose auto_layout pack grid justify fit_width "
            + "fit_height fit_box align_edges align_baseline measure_text group group_transform avoid_overlap above below "
            + "beside behind in_front center row stack around fill_space split_characters distribute_characters emit sprite "
            + "add_background add_shape add_duplicator set_mask follow_path beat bpm bass mid treble audio_intensity beat_accumulator frequency_split extrude_depth chromatic_aberration circle "
            + "smooth_audio envelope has_beat has_audio clamp lerp sin cos wiggle spring noise pulse choose length upper lower";

    private static final Map<String, List<String>> VALUES = Map.of(
            "scene.mode", List.of("3d", "2d", "2d_fixed"),
            "scene.reveal", List.of("full", "words", "half", "half_then_words", "syllables", "auto"),
            "scene.motion", List.of("world", "follow", "orbit", "camera_follow"),
            "scene.font_family", List.of("minecraft", "inter", "oswald", "caveat"),
            "word.font_family", List.of("minecraft", "inter", "oswald", "caveat"),
            "scene.text_case", List.of("none", "upper", "lower", "title"),
            "word.text_case", List.of("none", "upper", "lower", "title"),
            "word.layout_mode", List.of("fixed", "dynamic", "push", "elastic", "overlap"));
    private static final Map<String, List<String>> CONTEXTS = Map.of(
            "line", List.of("id", "text", "length", "start", "end", "duration", "time", "progress", "words", "backing", "sync_type"),
            "song", List.of("title", "artist", "album", "time", "duration", "progress", "sync_type", "has_word_sync", "has_syllable_sync"),
            "world", List.of("light_at()", "block_at()", "find_surface()", "is_empty()", "is_night", "is_raining"),
            "player", List.of("position", "speed", "yaw", "pitch", "on_ground"),
            "camera", List.of("position", "direction", "yaw", "pitch"),
            "char", List.of("index", "text", "progress"),
            "word.position", List.of("x", "y", "z"),
            "word.rotation", List.of("x", "y", "z"),
            "word.scale", List.of("x", "y", "z"));

    public static List<Span> highlight(String line) {
        List<Span> spans = new ArrayList<>();
        var matcher = TOKEN.matcher(line);
        int cursor = 0;
        while (matcher.find()) {
            int start = matcher.start(), end = matcher.end();
            if (start > cursor) spans.add(new Span(cursor, start, Tone.TEXT, null));
            String token = matcher.group();
            Tone tone;
            Integer color = null;
            char first = token.charAt(0);
            if (first == '#') tone = Tone.COMMENT;
            else if (first == '\'' || first == '"') {
                tone = Tone.STRING;
                if (token.length() > 1 && token.charAt(token.length() - 1) == first) {
                    String body = token.substring(1, token.length() - 1);
                    if (HEX.matcher(body).matches() || COLOR_FIELD.matcher(line.substring(0, start)).find()) {
                        try { color = ScriptValue.parseColor(new ScriptValue.Str(body), 1, start + 1); }
                        catch (LyricaScriptException ignored) { /* The runtime reports invalid colors on Apply. */ }
                    }
                }
            } else if (Character.isDigit(first)) tone = Tone.NUMBER;
            else if (LyricaScriptLexer.isKeyword(token)) tone = Tone.KEYWORD;
            else if (callFollows(line, end)) tone = Tone.FUNCTION;
            else if ((start > 0 && line.charAt(start - 1) == '.') || ROOT_NAMES.contains(token)) tone = Tone.PROPERTY;
            else tone = Tone.TEXT;
            spans.add(new Span(start, end, tone, color));
            cursor = end;
        }
        if (cursor < line.length()) spans.add(new Span(cursor, line.length(), Tone.TEXT, null));
        return List.copyOf(spans);
    }

    public static List<Suggestion> suggestions(String code, int cursor, boolean manual) {
        int offset = code.lastIndexOf('\n', cursor - 1) + 1;
        String before = code.substring(offset, cursor);
        var spans = highlight(before);
        var last = spans.isEmpty() ? null : spans.getLast();
        if (last != null && last.tone() == Tone.COMMENT) return List.of();
        var bool = BOOLEAN_VALUE.matcher(before);
        if (bool.find()) {
            int start = offset + bool.start(2), end = identifierEnd(code, cursor);
            return List.of("true", "false").stream()
                    .filter(item -> item.startsWith(bool.group(2)) && !item.equals(bool.group(2)))
                    .map(item -> new Suggestion(item, item, start, end, Tone.KEYWORD)).toList();
        }
        var value = VALUE.matcher(before);
        if (value.find()) {
            int start = offset + value.start(3);
            int end = identifierEnd(code, cursor);
            String suffix = end < code.length() && code.charAt(end) == value.group(2).charAt(0)
                    ? "" : value.group(2);
            return VALUES.getOrDefault(value.group(1), List.of()).stream()
                    .filter(item -> item.startsWith(value.group(3)))
                    .map(item -> new Suggestion(item, item + suffix, start, end, Tone.STRING)).toList();
        }
        if (last != null && last.tone() == Tone.STRING && last.end() == before.length()) return List.of();
        var match = WORD.matcher(before);
        if (!match.find()) return List.of();
        String path = match.group();
        int dot = path.lastIndexOf('.');
        String prefix = path.substring(dot + 1);
        int start = cursor - prefix.length(), end = identifierEnd(code, cursor);
        if (dot >= 0) {
            String target = path.substring(0, dot);
            String context = switch (target) {
                case "previous", "next" -> "word";
                case "phrase" -> "line";
                case "config", "world_config" -> "scene";
                default -> target;
            };
            var fields = CONTEXTS.get(context);
            if (fields == null) fields = StudioEditorHelp.fields(context);
            return fields.stream().filter(item -> item.startsWith(prefix) && !item.equals(prefix))
                    .map(item -> new Suggestion(item, item, start, end, Tone.PROPERTY)).toList();
        }
        if (!manual && prefix.length() < 2) return List.of();
        List<Suggestion> result = new ArrayList<>();
        addMatches(result, ROOTS, prefix, start, end, Tone.PROPERTY);
        addMatches(result, KEYWORDS, prefix, start, end, Tone.KEYWORD);
        addMatches(result, FUNCTIONS, prefix, start, end, Tone.FUNCTION);
        return List.copyOf(result);
    }

    private static void addMatches(List<Suggestion> result, String pool, String prefix,
                                   int start, int end, Tone tone) {
        for (String item : pool.split(" ")) {
            if (item.startsWith(prefix) && !item.equals(prefix))
                result.add(new Suggestion(tone == Tone.FUNCTION ? item + "()" : item, item, start, end, tone));
        }
    }

    private static boolean callFollows(String line, int end) {
        while (end < line.length() && Character.isWhitespace(line.charAt(end))) end++;
        return end < line.length() && line.charAt(end) == '(';
    }

    private static int identifierEnd(String text, int from) {
        int end = from;
        while (end < text.length()) {
            char c = text.charAt(end);
            if (c != '_' && !Character.isLetterOrDigit(c)) break;
            end++;
        }
        return end;
    }
}
