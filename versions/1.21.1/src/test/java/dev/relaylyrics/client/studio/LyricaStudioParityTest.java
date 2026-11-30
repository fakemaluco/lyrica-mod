package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsDirector;
import dev.relaylyrics.client.music.WorldLyricsExperience;
import dev.relaylyrics.client.music.WorldLyricsPresentation;
import dev.relaylyrics.client.music.WorldLyricsSpace;
import dev.relaylyrics.client.studio.expression.MusicTelemetry;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.script.LyricaScriptRule;
import dev.relaylyrics.client.studio.script.ScriptAst;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class LyricaStudioParityTest {

    private static StudioContext.PhraseContext samplePhrase() {
        var line = new StudioContext.LineContext(
                "cue-1", "Hello world test", 1000L, 4000L, 2000L, false, 3, 8.0, false, false, "word");
        var song = new StudioContext.SongContext("track-1", "Song", "Artist", "Album", 2000L, 180000L, true, "word");
        var words = List.of(
                new StudioContext.MeasuredWord(0, 0, 0, 0, "Hello", 1000L, 1800L, 2.5, 1.0, -2.5, 0.0, 0.0, false),
                new StudioContext.MeasuredWord(1, 1, 1, 0, "world", 1800L, 2800L, 2.5, 1.0, 0.0, 0.0, 0.5, false),
                new StudioContext.MeasuredWord(2, 2, 2, 0, "test", 2800L, 4000L, 2.0, 1.0, 2.5, 0.0, 1.0, false)
        );
        var music = new MusicTelemetry(true, 0.8, 0.4, 124.0, true, 0.65, 0.7, 0.4, 0.3);
        return new StudioContext.PhraseContext(line, song, 0, words, 2000L, null, music);
    }

    @Test
    void allStudioOfficialPresetsCompileAndRunCleanly() {
        List<String> presets = List.of(
                """
                # TYPELOCK
                word.text_case = "upper"
                word.char_spacing = 0.25
                word.skew_x = -8
                word.bold = true
                fit_box(7.5)
                if word.state == "active":
                    word.color = "#CBB9FF"
                    word.glow = 0.55
                """,
                """
                # PAPERCUT
                word.hollow = true
                word.outline = true
                word.outline_color = "#FFFFFF"
                word.shadow = true
                add_background("#1A1A2E")
                add_duplicator(2)
                set_grain(0.25)
                word.rotation.z = sin(index * 1.3) * 4
                """,
                """
                # FLIP
                transition(overlap=0.4)
                direction = 1
                if index % 2 == 1:
                    direction = -1
                word.anchor.y = -0.2
                on_word_enter:
                    keyframes(rotation.y, [[0.0, direction * 90], [0.35, 0]], easing="easeOutBack")
                    animate(opacity, 0.0, 1.0, duration=0.18, delay=-0.06)
                """,
                """
                # MINIMAL
                transition(overlap=0.35)
                on_word_enter:
                    animate(opacity, 0.0, 1.0, duration=0.22, easing="easeOutSine")
                    animate(position.y, -0.2, 0.0, duration=0.28, easing="easeOutCubic")
                if word.state == "active":
                    word.color = "#FFFFFF"
                else:
                    word.opacity = 0.65
                """,
                """
                # AUDIO REACTIVE
                word.layout_mode = "push"
                word.scale = 1.0 + beat(0.0) * 0.24 + bass(0.0) * 0.15
                word.glow = clamp(vocal_intensity(0.2) + beat(0.0) * 0.45, 0.0, 1.0)
                word.rotation.z = wiggle(1.8, 3.0)
                """,
                """
                # ENVIRONMENT
                if world.light_at() <= 6:
                    word.glow = 0.9
                    word.color = "#70D6FF"
                else:
                    word.glow = 0.15
                    word.color = "#F4F4F5"
                if world.is_raining:
                    word.skew_x = -12
                word.scale = 1.0 + clamp(player.speed * 0.08, 0.0, 0.4)
                """
        );

        var ctx = samplePhrase();
        for (int i = 0; i < presets.size(); i++) {
            ScriptAst.CompiledLyricaScript compiled = LyricaScriptParser.compile(presets.get(i));
            var rule = new LyricaScriptRule(compiled, i + 1L);
            List<StudioOverrides.PieceOverride> out = rule.evaluatePhrase(ctx);
            assertEquals(3, out.size(), "Preset #" + i + " should return 3 word overrides");
            if (i == 0) {
                assertEquals(-8.0, out.get(0).skewX(), 1e-6, "skew_x=-8 should not be clamped to -2");
                assertEquals(0.25, out.get(0).charSpacing(), 1e-6);
                assertEquals("upper", out.get(0).textCase());
            }
        }
    }

    @Test
    void sceneSettingsExposeAllWorld3DOptions() {
        String script = """
                scene.mode = "2d_fixed"
                scene.spawn_near = true
                scene.distance_min = 3.0
                scene.distance_max = 6.0
                scene.position = "around"
                scene.style = "sculpted"
                scene.reveal = "word"
                scene.sung_only = false
                scene.intensity = "expressive"
                scene.world_size = 1.4
                scene.reposition = true
                scene.cinematic = true
                scene.luminance = 12
                scene.terrain_light = false
                scene.quality = "high"
                scene.font = "oswald"
                scene.uppercase = true
                scene.depth = 0.25
                scene.face_color = "#FFFFFF"
                scene.side_color = "#56647A"
                scene.outline = true
                scene.outline_color = "#000000"
                scene.outline_width = 1.2
                scene.animation_strength = 1.5
                scene.transition_speed = 1.25
                scene.ambient_light = false
                scene.shadow = true
                scene.shadow_color = "#111111"
                scene.shadow_offset = [1.5, 2.0]
                """;
        ScriptAst.CompiledLyricaScript compiled = LyricaScriptParser.compile(script);
        var rule = new LyricaScriptRule(compiled, 1L);
        var ctx = samplePhrase();
        var cue = rule.evaluatePositioning(ctx.line());
        var scene = cue.scene();

        assertEquals("2d_fixed", scene.renderMode());
        assertEquals(Boolean.FALSE, cue.volumetric());
        assertEquals(Boolean.TRUE, scene.spawnNear());
        assertEquals(3.0, scene.distanceMin());
        assertEquals(6.0, scene.distanceMax());
        assertEquals(WorldLyricsSpace.Position.AROUND, scene.position());
        assertEquals(WorldLyricsExperience.Style.SCULPTED, scene.style());
        assertEquals(WorldLyricsPresentation.Reveal.WORD_BY_WORD, scene.reveal());
        assertEquals(Boolean.FALSE, scene.sungOnly());
        assertEquals(WorldLyricsPresentation.Intensity.EXPRESSIVE, scene.intensity());
        assertEquals(1.4, scene.worldSize());
        assertEquals(Boolean.TRUE, scene.reposition());
        assertEquals(Boolean.TRUE, scene.cinematic());
        assertEquals(12, scene.luminance());
        assertEquals(Boolean.FALSE, scene.terrainLight());
        assertEquals(WorldLyricsDirector.Quality.HIGH, scene.quality());
        assertEquals("oswald", scene.fontFamily());
        assertEquals("upper", scene.textCase());
        assertEquals(0.25, scene.extrudeDepth());
        assertEquals(0xFFFFFF, scene.faceColor());
        assertEquals(0x56647A, scene.sideColor());
        assertEquals(Boolean.TRUE, scene.outline());
        assertEquals(0x000000, scene.outlineColor());
        assertEquals(1.2, scene.outlineWidth());
        assertEquals(1.5, scene.animationStrength());
        assertEquals(1.25, scene.transitionSpeed());
        assertEquals(Boolean.FALSE, scene.ambientLight());
        assertEquals(Boolean.TRUE, scene.shadow());
        assertEquals(0x111111, scene.shadowColor());
        assertEquals(1.5, scene.shadowOffsetX());
        assertEquals(2.0, scene.shadowOffsetY());
    }
}
