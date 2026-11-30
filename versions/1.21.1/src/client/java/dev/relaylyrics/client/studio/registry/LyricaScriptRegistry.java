package dev.relaylyrics.client.studio.registry;

import java.util.List;

/**
 * Single source of truth for the LyricaScript language surface:
 * properties, functions, lifecycle stages/events, contexts, variables,
 * easing curves, blend modes, and dynamic layout modes.
 */
public final class LyricaScriptRegistry {
    private LyricaScriptRegistry() { }

    public record Entry(String name, String category, String description) { }

    public static final List<Entry> CONTEXTS = List.of(
            new Entry("phrase / line", "context", "Active phrase/line context (text, progress, index, total, words)"),
            new Entry("group", "context", "Word group context (index, name, words)"),
            new Entry("word", "context", "Current word context (position, scale, rotation, anchor, style, typography)"),
            new Entry("char / character", "context", "Grapheme cluster character context (index, total, delay, animation)"),
            new Entry("previous / next", "context", "Adjacent words in the same phrase"),
            new Entry("previous_line / next_line", "context", "Adjacent lines in the song"),
            new Entry("song", "context", "Song metadata, clock, sync_type, bpm, beat, audio"),
            new Entry("world / player / camera", "context", "Read-only Minecraft client environment contexts"),
            new Entry("line.ground_available / line.ground_supported / line.ground_height / line.ground_clearance", "context", "Read-only sampled terrain support; height is world Y"),
            new Entry("line.player_flying / line.player_on_ground / line.sky_mode / line.ground_transitioning", "context", "Read-only player and placement state"),
            new Entry("word.landing_lift / word.landing_impact / word.landing_squash", "context", "Nominal word-clock landing envelope before per-glyph collision adjustment")
    );

    public static final List<Entry> VARIABLES = List.of(
            new Entry("index", "variable", "0-based element index (works in both static and dynamic scopes)"),
            new Entry("total", "variable", "Total element count in the current collection"),
            new Entry("time", "variable", "Song time in seconds"),
            new Entry("age / word.age", "variable", "Seconds since element onset"),
            new Entry("progress / word.progress / line.progress", "variable", "Normalized [0..1] progress"),
            new Entry("delta_time", "variable", "Frame delta in seconds"),
            new Entry("base_value / value", "variable", "Pre-expression property value (non-accumulating)")
    );

    public static final List<Entry> PROPERTIES = List.of(
            new Entry("position.x / position.y / position.z", "transform", "Local offset in line-height units"),
            new Entry("scale / scale.x / scale.y / scale.z", "transform", "Unified scale (<= 6.0 multiplier, > 6.0 legacy 20=1.0x units)"),
            new Entry("rotation / rotation.x / rotation.y / rotation.z", "transform", "Euler rotation in degrees around element pivot"),
            new Entry("anchor.x / anchor.y", "transform", "Normalized pivot offset on the element"),
            new Entry("skew.x / skew.y", "typography", "Horizontal and vertical shear in degrees"),
            new Entry("char_spacing / letter_spacing / tracking", "typography", "Character spacing / tracking"),
            new Entry("text_case", "typography", "Case transform: none, upper, lower, title"),
            new Entry("font_family / font_weight", "typography", "Sandboxed custom font family and weight"),
            new Entry("color / gradient_end", "style", "Face color and optional gradient end color"),
            new Entry("opacity / alpha", "style", "Opacity multiplier [0..1]"),
            new Entry("glow / emissive", "style", "Emissive glow [0..1] or boolean"),
            new Entry("outline / outline_color / outline_width", "style", "Outline toggle, color, and width"),
            new Entry("scene.ground_physics", "scene", "Enable timed ground landing motion"),
            new Entry("scene.fall_unit", "scene", "character, word, chunk, phrase"),
            new Entry("scene.fall_height / scene.fall_duration / scene.gravity", "scene", "Height in blocks, seconds, gravity multiplier"),
            new Entry("scene.impact_bounce / scene.impact_squash / scene.impact_shadow", "scene", "Rebound, compression, optional contact shadow"),
            new Entry("scene.ground_terrain", "scene", "Allow individual word support adjustment on uneven ground"),
            new Entry("scene.impact_particles / scene.impact_wave", "scene", "Optional deterministic local impact graphics"),
            new Entry("scene.ground_tilt", "scene", "Ground orientation in degrees: 0 upright, 90 horizontal"),
            new Entry("scene.ground_offset", "scene", "Ground clearance in blocks, 0.04 to 2.0"),
            new Entry("scene.ground_orientation", "scene", "Vertical or horizontal orientation"),
            new Entry("scene.grouping", "scene", "Independent grouping: adaptive, word, short, medium, full"),
            new Entry("scene.position", "scene", "World placement: adaptive, around, sky, ground, ground_flat, ground_sky, ground_flat_sky"),
            new Entry("scene.billboard", "scene", "Faces the camera using a shared pivot while preserving local transforms"),
            new Entry("scene.bevel", "scene", "Enables or disables the extruded bevel independently of the outline"),
            new Entry("hollow / fill_enabled", "style", "Outline-only hollow rendering mode"),
            new Entry("shadow / shadow_color / shadow_offset_x / shadow_offset_y", "style", "Drop shadow rendering"),
            new Entry("layout_mode", "layout", "Dynamic reflow mode: fixed, dynamic, push, elastic, overlap")
    );

    public static final List<Entry> FUNCTIONS = List.of(
            new Entry("animate(prop, from, to, duration=..., delay=..., easing=..., blend=..., stagger=..., stagger_order=..., time_base=..., anticipation=..., selector=...)", "animation", "Keyframed property animation"),
            new Entry("keyframes(prop, times=[...], values=[...], easing=...)", "animation", "Multi-keyframe animation (supports math expressions)"),
            new Entry("transition(overlap=0.4)", "animation", "Cross-phrase enter/exit overlap in seconds"),
            new Entry("wiggle(freq, amp, octaves)", "expression", "Deterministic continuous procedural wiggle"),
            new Entry("noise(x, y, z)", "expression", "Deterministic 1D/2D/3D coherent noise"),
            new Entry("spring(t, stiffness, damping, mass)", "expression", "Analytical damped harmonic spring"),
            new Entry("bounce / loop / pingpong / pulse / overshoot / stagger", "expression", "Procedural motion curves"),
            new Entry("lerp / smoothstep / ease / sin / cos / map / clamp / random / seed_random", "math", "Math & interpolation builtins"),
            new Entry("beat / beat_phase / bpm / audio_intensity / bass / mid / treble", "music", "Musical telemetry with explicit fallbacks"),
            new Entry("beat_index / bar_index / is_downbeat / next_beat / prev_beat / onset / vocal_intensity / music_section / has_section / smooth_audio", "music", "Expanded musical intelligence"),
            new Entry("fit_width / fit_height / fit_box / align_edges / align_baseline / pack / grid / justify / auto_layout / measure_text", "layout", "Auto layout & typographic measurement"),
            new Entry("add_background / add_shape / set_mask / add_duplicator / add_trail / follow_path / set_grain", "graphics", "Sandboxed vector/graphic primitives"),
            new Entry("block_at / is_empty / find_empty_space / find_surface / align_to_wall / snap_to_block / avoid_collision / face_player / face_camera / is_visible", "world", "Read-only Minecraft world queries")
    );

    public static final List<String> STAGES = List.of(
            "on_enter", "on_active", "on_exit",
            "on_line_enter", "on_word_enter", "on_word_active", "on_word_end", "on_line_exit",
            "on_beat", "on_bar", "on_drop", "on_chorus"
    );

    public static final List<String> EASINGS = List.of(
            "linear", "easeIn", "easeOut", "easeInOut",
            "easeInCubic", "easeOutCubic", "easeInOutCubic",
            "easeInQuart", "easeOutQuart", "easeInOutQuart",
            "easeInQuint", "easeOutQuint", "easeInOutQuint",
            "easeInSine", "easeOutSine", "easeInOutSine",
            "easeInExpo", "easeOutExpo", "easeInOutExpo",
            "easeInBack", "easeOutBack", "easeInOutBack",
            "easeInElastic", "easeOutElastic", "easeInOutElastic",
            "easeInBounce", "easeOutBounce", "easeInOutBounce"
    );

    public static final List<String> BLEND_MODES = List.of("replace", "additive", "multiply");
    public static final List<String> LAYOUT_MODES = List.of("fixed", "dynamic", "push", "elastic", "overlap");

    public static boolean hasProperty(String name) {
        return PROPERTIES.stream().anyMatch(e -> e.name().contains(name));
    }

    public static boolean hasFunction(String name) {
        return FUNCTIONS.stream().anyMatch(e -> e.name().contains(name));
    }

    public static String generateMarkdownReference() {
        StringBuilder sb = new StringBuilder();
        sb.append("# LyricaScript Language Reference\n\n");
        sb.append("> Auto-generated from `LyricaScriptRegistry` — single source of truth.\n\n");
        appendSection(sb, "## Contexts", CONTEXTS);
        appendSection(sb, "## Variables", VARIABLES);
        appendSection(sb, "## Animatable & Stylable Properties", PROPERTIES);
        appendSection(sb, "## Functions", FUNCTIONS);
        sb.append("## Lifecycle Stages & Musical Events\n");
        for (String s : STAGES) sb.append("- `").append(s).append("`\n");
        sb.append("\n## Easing Curves\n");
        for (String e : EASINGS) sb.append("- `").append(e).append("`\n");
        sb.append("\n## Blend Modes\n");
        for (String b : BLEND_MODES) sb.append("- `").append(b).append("`\n");
        sb.append("\n## Dynamic Layout Modes\n");
        for (String l : LAYOUT_MODES) sb.append("- `").append(l).append("`\n");
        return sb.toString();
    }

    private static void appendSection(StringBuilder sb, String title, List<Entry> entries) {
        sb.append(title).append("\n\n| Name | Category | Description |\n|---|---|---|\n");
        for (Entry e : entries) {
            sb.append("| `").append(e.name()).append("` | ").append(e.category()).append(" | ").append(e.description()).append(" |\n");
        }
        sb.append("\n");
    }
}
