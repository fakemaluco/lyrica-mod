package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.expression.MusicTelemetry;
import dev.relaylyrics.client.studio.particles.CustomParticlePool;
import dev.relaylyrics.client.studio.particles.LyricsParticleRuntime;
import dev.relaylyrics.client.studio.particles.ParticleSpec;
import dev.relaylyrics.client.studio.particles.ParticleSpriteValidator;
import dev.relaylyrics.client.studio.reactive.PhotosensitivityGuard;
import dev.relaylyrics.client.studio.reactive.ReactiveEventBus;
import dev.relaylyrics.client.studio.reactive.WorldReactiveConfig;
import dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime;
import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ReactiveAndParticlesTest {

    @AfterEach
    void cleanup() {
        LyricsParticleRuntime.clear();
        WorldReactiveRuntime.reset();
        WorldReactiveRuntime.setConfig(WorldReactiveConfig.EMPTY);
    }

    @Test
    void eventBusFiresRisingEdgesWithCooldown() {
        var bus = new ReactiveEventBus();
        var t0 = new MusicTelemetry(true, 1.0, 0.0, 120.0, true, 0.5, 0.4, 0.3, 0.2,
                1, 0, false, 0.4, 0.1, 0.0, 0.2, 0, "", 0.0, 0.0, 0.0, 0.0, false, false, false);
        assertTrue(bus.sample(t0, 100_000_000L).isEmpty());

        var t1 = new MusicTelemetry(true, 1.0, 0.0, 120.0, true, 0.9, 0.9, 0.4, 0.3,
                2, 1, true, 0.5, 0.0, 0.8, 0.5, 0, "chorus", 0.9, 0.1, 0.1, 0.0, false, true, true);
        var events = bus.sample(t1, 200_000_000L);
        assertTrue(events.contains(ReactiveEventBus.Event.BEAT));
        assertTrue(events.contains(ReactiveEventBus.Event.KICK));
        assertTrue(events.contains(ReactiveEventBus.Event.DROP));
        assertTrue(events.contains(ReactiveEventBus.Event.SECTION_CHANGE));
        assertTrue(events.contains(ReactiveEventBus.Event.BASS_HIGH));

        // Same beat/kick within cooldown does not re-fire
        assertTrue(bus.sample(t1, 220_000_000L).isEmpty());
    }

    @Test
    void photosensitivityGuardClampsAndLimitsRate() {
        var guard = new PhotosensitivityGuard();
        var f1 = guard.filter(1_000_000_000L, 40.0, 2.0, 5.0, 3.0, 4.0, 2.0);
        assertTrue(f1.fovPulse() <= PhotosensitivityGuard.MAX_FOV_PULSE);
        assertTrue(f1.bloom() <= PhotosensitivityGuard.MAX_BLOOM);
        assertTrue(f1.chromatic() <= PhotosensitivityGuard.MAX_CHROMATIC);
        assertTrue(f1.distortion() <= PhotosensitivityGuard.MAX_DISTORTION);
        assertTrue(f1.exposureDelta() <= PhotosensitivityGuard.MAX_EXPOSURE_DELTA);
    }

    @Test
    void adaptiveQualityLowShutsDownParticlesAndPostPass() {
        assertEquals(0, StudioAdaptiveQuality.Tier.LOW.maxActiveParticles());
        assertFalse(StudioAdaptiveQuality.Tier.LOW.allowCustomSprites());
        assertFalse(StudioAdaptiveQuality.Tier.LOW.allowWorldPostPass());
        assertTrue(StudioAdaptiveQuality.Tier.ULTRA.allowCustomSprites());
        assertTrue(StudioAdaptiveQuality.Tier.ULTRA.allowWorldPostPass());
    }

    @Test
    void spriteValidatorRejectsOversizedAndMalformedPng() {
        assertFalse(ParticleSpriteValidator.validateBytes(new byte[]{1, 2, 3}).valid());

        byte[] zipBomb = new byte[64];
        byte[] magic = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        System.arraycopy(magic, 0, zipBomb, 0, 8);
        zipBomb[12] = 'I'; zipBomb[13] = 'H'; zipBomb[14] = 'D'; zipBomb[15] = 'R';
        ByteBuffer.wrap(zipBomb, 16, 8).putInt(4096).putInt(4096);
        assertFalse(ParticleSpriteValidator.validateBytes(zipBomb).valid());

        byte[] valid = zipBomb.clone();
        ByteBuffer.wrap(valid, 16, 8).putInt(64).putInt(64);
        assertTrue(ParticleSpriteValidator.validateBytes(valid).valid());
    }

    @Test
    void particlePoolCapsAndLerpsGradientColors() {
        var pool = new CustomParticlePool();
        for (int i = 0; i < 500; i++) {
            pool.spawn(StudioAdaptiveQuality.Tier.ULTRA, 5.0, 1_000_000_000L + i * 1_000_000L,
                    0, 64, 0, 0, 1, 0, 1.0, 0.2, 0.05, 0, 90, 0.05, 0.2, -1.0, 0xFFFFFF, "star.png");
        }
        assertTrue(pool.activeCount() <= StudioAdaptiveQuality.Tier.ULTRA.maxSpawnsPerSecond());
        assertFalse(pool.spawn(StudioAdaptiveQuality.Tier.LOW, 5.0, 10_000_000_000L,
                0, 64, 0, 0, 1, 0, 1.0, 0.2, 0.05, 0, 90, 0.05, 0.2, -1.0, 0xFFFFFF, "star.png"));
        assertEquals(0x808080, CustomParticlePool.lerpRgb(0x000000, 0xFFFFFF, 0.5), 0x020202);
    }

    @Test
    void parserCompilesConsolidatedParticlesAndStandaloneWorldScript() {
        var plain = LyricaScriptParser.compile("word.color = \"#FFFFFF\"");
        assertFalse(plain.usesParticles());
        assertFalse(plain.usesWorldReactive());

        var rich = LyricaScriptParser.compile("""
                particles("hero"):
                    particle = sprite("star.png")
                    scope = "emphasis"
                    trigger = "on_enter"
                    origin = "outline"
                    color = "inherit"
                    count = 12
                on_char_exit:
                    emit(particle="dust", origin="surface", count=3)
                on_ground_impact:
                    emit(particle="spark", count=8)
                world.sky.color = "#1A0D2E"
                world.sky.pulse = kick() * 0.3
                world.screen.bloom = 0.25 + bass() * 0.4
                world.screen.fov_pulse = kick() * 3.5
                world.ambient.particle = "end_rod"
                world.ambient.rate = 10
                """);
        assertTrue(rich.usesParticles());
        assertTrue(rich.usesWorldReactive());
        assertEquals(3, rich.particleSpecs().size());
        assertEquals(ParticleSpec.Scope.EMPHASIS, rich.particleSpecs().get(0).scope());
        assertTrue(rich.particleSpecs().get(0).isCustomSprite());
        assertEquals(ParticleSpec.Trigger.ON_CHAR_EXIT, rich.particleSpecs().get(1).trigger());
        assertEquals(ParticleSpec.Trigger.ON_GROUND_IMPACT, rich.particleSpecs().get(2).trigger());

        AtomicInteger spawned = new AtomicInteger();
        LyricsParticleRuntime.installNativeSpawner((id, x, y, z, vx, vy, vz, rgb, sc, always) -> spawned.incrementAndGet());
        WorldReactiveRuntime.setConfig(rich.worldReactive());
        var telemetry = new MusicTelemetry(true, 1.0, 0.0, 128.0, true, 0.8, 0.9, 0.4, 0.2,
                4, 1, true, 0.2, 0.1, 0.5, 0.3, 0, "chorus", 1.0, 0.0, 0.0, 0.0, false, false, false);
        WorldReactiveRuntime.tick(new Object(), true, 0, 64, 0, telemetry, StudioAdaptiveQuality.Tier.ULTRA, 1_000_000_000L);
        assertTrue(WorldReactiveRuntime.isActive());
        assertTrue(WorldReactiveRuntime.fovOffset() > 0.0);

        WorldReactiveRuntime.tick(null, false, 0, 64, 0, telemetry, StudioAdaptiveQuality.Tier.ULTRA, 1_050_000_000L);
        assertFalse(WorldReactiveRuntime.isActive());
        assertEquals(0.0, WorldReactiveRuntime.fovOffset(), 1e-6);
    }

    @Test
    void advancedParticleControlsAndBeatGatingWork() {
        var compiled = LyricaScriptParser.compile("""
                particles("sparkle_beat"):
                    particle = "sparkle"
                    scope = word(1)
                    trigger = "on_phrase_start"
                    amplitude = 0.6
                    frequency = 4.0
                    drag = 0.3
                    scale_with_word = true
                    always_visible = true
                    see_through = true
                    fullbright = true
                    beat_only = true
                    beat_divisor = 2
                    count = 5
                particles("any_mc"):
                    particle = "minecraft:cherry_leaves"
                    scope = "last"
                    trigger = "on_phrase_end"
                    always_visible = true
                    count = 3
                """);
        assertEquals(2, compiled.particleSpecs().size());
        var s0 = compiled.particleSpecs().get(0);
        assertTrue(s0.isProceduralShape());
        assertEquals(ParticleSpec.Scope.INDEX, s0.scope());
        assertEquals(1, s0.targetWordIndex());
        assertEquals(ParticleSpec.Trigger.ON_PHRASE_START, s0.trigger());
        assertTrue(s0.alwaysVisible());
        assertEquals(Boolean.TRUE, s0.seeThrough());
        assertTrue(s0.beatOnly());
        assertEquals(2, s0.beatDivisor());
        assertFalse(s0.matchesWord("hello", 0, false, false, true, false));
        assertTrue(s0.matchesWord("world", 1, false, false, false, true));

        var s1 = compiled.particleSpecs().get(1);
        assertEquals("minecraft:cherry_leaves", s1.particle());
        assertEquals(ParticleSpec.Scope.LAST, s1.scope());
        assertEquals(ParticleSpec.Trigger.ON_PHRASE_END, s1.trigger());
    }

    @Test
    void spreadScalesDistributionNotVelocityAndConsecutiveEmissionsCoexist() {
        LyricsParticleRuntime.clear();
        var capturedVels = new java.util.ArrayList<double[]>();
        var capturedPos = new java.util.ArrayList<double[]>();
        LyricsParticleRuntime.installNativeSpawner((id, x, y, z, vx, vy, vz, rgb, sc, always) -> {
            capturedPos.add(new double[]{x, y, z});
            capturedVels.add(new double[]{vx, vy, vz});
        });

        // 2.0 blocks/sec -> 2.0 * 0.05 = 0.10 blocks/tick regardless of spread=2.5
        var compiled = LyricaScriptParser.compile("""
                particles("spread_test"):
                    particle = "end_rod"
                    scope = "word"
                    trigger = "on_enter"
                    origin = "surface"
                    count = 6
                    speed = 2.0
                    spread = 2.5
                """);
        LyricsParticleRuntime.setEmitters(compiled.particleSpecs());
        var ctx = new LyricsParticleRuntime.WordEmissionContext(
                "NIGHT", 0, 1, false, true, true, true,
                10.0, 65.0, 10.0, 1, 0, 0, 0, 1, 0,
                1.8, 0.5, 0x80FFEE, 0x80FFEE, 8.0, 1.0, false);
        var telemetry = new MusicTelemetry(true, 1.0, 0.0, 120.0, false, 0.2, 0.2, 0.2, 0.2,
                1, 1, false, 0.1, 0.1, 0.1, 0.1, 0, "", 0.0, 0.0, 0.0, 0.0, false, false, false);

        LyricsParticleRuntime.onWordEvent(ParticleSpec.Trigger.ON_ENTER, ctx, telemetry, StudioAdaptiveQuality.Tier.ULTRA, 1_000_000_000L);
        LyricsParticleRuntime.onWordEvent(ParticleSpec.Trigger.ON_ENTER, ctx, telemetry, StudioAdaptiveQuality.Tier.ULTRA, 1_000_000_000L);

        assertEquals(12, capturedVels.size());
        for (double[] v : capturedVels) {
            double mag = Math.hypot(v[0], Math.hypot(v[1], v[2]));
            assertEquals(0.10, mag, 1e-6);
        }
        // Consecutive emissions at the exact same timestamp must not clump to identical coordinates
        assertNotEquals(capturedPos.get(0)[0], capturedPos.get(6)[0], 1e-6);
        LyricsParticleRuntime.clear();
    }

    @Test
    void worldReactiveSupportsFogHighlightLightWaveAndMathFunctions() {
        WorldReactiveRuntime.reset();
        var compiled = LyricaScriptParser.compile("""
                world.smooth = 0.05
                world.sky.color = "#220A44"
                world.sky.mix = 0.7
                world.sky.pulse = kick() * 0.25
                world.fog.color = "#120628"
                world.fog.mix = 0.5
                world.fog.density = 0.35
                world.fog.distance = 48
                world.highlight.color = "#33FFCC"
                world.highlight.glow = 0.8 + bass() * 0.4
                world.highlight.tolerance = 0.22
                world.light_wave.color = "#A98CFF"
                world.light_wave.intensity = 0.9
                world.light_wave.speed = 2.0
                world.screen.fov_pulse = smoothstep(0.2, 1.0, energy()) * 3.0
                world.ambient.particle = "cherry_leaves"
                world.ambient.rate = 8
                world.ambient.only_on_beat = true
                """);
        assertTrue(compiled.usesWorldReactive());
        WorldReactiveRuntime.setConfig(compiled.worldReactive());
        var t0 = new MusicTelemetry(true, 1.0, 0.0, 128.0, true, 0.2, 0.1, 0.2, 0.2,
                4, 1, false, 0.1, 0.1, 0.2, 0.2, 0, "verse", 0.3, 0.0, 0.0, 0.0, false, false, false);
        var t1 = new MusicTelemetry(true, 1.0, 0.0, 128.0, true, 0.85, 0.95, 0.4, 0.2,
                5, 1, true, 0.25, 0.1, 0.5, 0.3, 0, "drop", 1.0, 0.0, 0.0, 0.0, false, false, false);
        Object world = new Object();
        WorldReactiveRuntime.tick(world, true, 0, 64, 0, t0, StudioAdaptiveQuality.Tier.ULTRA, 1_000_000_000L);
        WorldReactiveRuntime.tick(world, true, 0, 64, 0, t1, StudioAdaptiveQuality.Tier.ULTRA, 1_100_000_000L);
        assertTrue(WorldReactiveRuntime.isActive());
        assertTrue(WorldReactiveRuntime.postPassActive());
        assertEquals(0x33FFCC, WorldReactiveRuntime.state().highlightColor);
        assertTrue(WorldReactiveRuntime.state().highlightGlow > 0.0);
        assertEquals(0xA98CFF, WorldReactiveRuntime.state().lightWaveColor);
        assertTrue(WorldReactiveRuntime.state().lightWaveProgress > 0.0);
        assertTrue(WorldReactiveRuntime.state().ambientOnlyOnBeat);
        WorldReactiveRuntime.reset();
        assertFalse(WorldReactiveRuntime.isActive());
    }

    @Test
    void eventBusRecoversAfterBeatIndexResetAndRuntimeLatchesBeatOncePerBeat() {
        var bus = new ReactiveEventBus();
        var t50 = new MusicTelemetry(true, 1.0, 0.0, 120.0, true, 0.5, 0.4, 0.3, 0.2,
                50, 12, false, 0.4, 0.1, 0.0, 0.2, 0, "", 0.0, 0.0, 0.0, 0.0, false, false, false);
        assertTrue(bus.sample(t50, 100_000_000L).isEmpty());

        var t0 = new MusicTelemetry(true, 1.0, 0.0, 120.0, true, 0.5, 0.4, 0.3, 0.2,
                0, 0, true, 0.4, 0.0, 0.0, 0.2, 0, "", 0.0, 0.0, 0.0, 0.0, false, false, false);
        assertTrue(bus.sample(t0, 200_000_000L).contains(ReactiveEventBus.Event.BEAT));
        var t1 = new MusicTelemetry(true, 1.0, 0.0, 120.0, true, 0.5, 0.4, 0.3, 0.2,
                1, 0, false, 0.4, 0.0, 0.0, 0.2, 0, "", 0.0, 0.0, 0.0, 0.0, false, false, false);
        assertTrue(bus.sample(t1, 300_000_000L).contains(ReactiveEventBus.Event.BEAT));

        var compiled = LyricaScriptParser.compile("""
                particles("beat_latch"):
                    particle = "sparkle"
                    trigger = "on_beat"
                    count = 4
                """);
        LyricsParticleRuntime.setEmitters(compiled.particleSpecs());
        var word = new LyricsParticleRuntime.WordEmissionContext(
                "night", 0, 1, false, true, true, true,
                0, 64, 0, 1, 0, 0, 0, 1, 0, 1.0, 0.3, 0xFFFFFF, 0x33FFCC, 6.0);

        // Two client ticks before one render frame: beat is preserved, not lost
        LyricsParticleRuntime.tick(100_000_000L, StudioAdaptiveQuality.Tier.ULTRA, t50);
        LyricsParticleRuntime.tick(150_000_000L, StudioAdaptiveQuality.Tier.ULTRA, t0);
        LyricsParticleRuntime.tick(200_000_000L, StudioAdaptiveQuality.Tier.ULTRA, t0);

        LyricsParticleRuntime.beginRenderFrame();
        LyricsParticleRuntime.onWordEvent(ParticleSpec.Trigger.ON_IDLE, word, t0, StudioAdaptiveQuality.Tier.ULTRA, 210_000_000L);
        LyricsParticleRuntime.endRenderFrame();
        assertEquals(4, LyricsParticleRuntime.pool().activeCount());

        // Second render frame in same beat does not re-emit
        LyricsParticleRuntime.beginRenderFrame();
        LyricsParticleRuntime.onWordEvent(ParticleSpec.Trigger.ON_IDLE, word, t0, StudioAdaptiveQuality.Tier.ULTRA, 220_000_000L);
        LyricsParticleRuntime.endRenderFrame();
        assertEquals(4, LyricsParticleRuntime.pool().activeCount());
    }

    @Test
    void worldEnabledFalseDeactivatesRuntime() {
        var compiled = LyricaScriptParser.compile("""
                world.enabled = false
                world.sky.color = "#FF00AA"
                world.sky.mix = 0.8
                """);
        WorldReactiveRuntime.setConfig(compiled.worldReactive());
        var t0 = new MusicTelemetry(true, 1.0, 0.0, 120.0, true, 0.5, 0.4, 0.3, 0.2,
                1, 0, false, 0.4, 0.1, 0.0, 0.2, 0, "", 0.0, 0.0, 0.0, 0.0, false, false, false);
        WorldReactiveRuntime.tick(new Object(), true, 0, 64, 0, t0, StudioAdaptiveQuality.Tier.ULTRA, 1_000_000_000L);
        assertFalse(WorldReactiveRuntime.isActive());
    }
}
