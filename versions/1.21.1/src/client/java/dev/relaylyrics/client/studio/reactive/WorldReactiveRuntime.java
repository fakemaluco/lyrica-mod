package dev.relaylyrics.client.studio.reactive;

import dev.relaylyrics.client.studio.StudioAdaptiveQuality;
import dev.relaylyrics.client.studio.expression.AudioEnvelopeState;
import dev.relaylyrics.client.studio.expression.MusicTelemetry;
import dev.relaylyrics.client.studio.particles.LyricsParticleRuntime;
import dev.relaylyrics.client.studio.script.ScriptAst;
import dev.relaylyrics.client.studio.script.ScriptValue;

import java.util.Locale;
import java.util.Random;

/**
 * Evaluates {@code world.*} reactive scripts independently of whether any lyrics are visible.
 * Automatically restores neutral state when disabled, paused, disconnected, or on FPS drop.
 */
public final class WorldReactiveRuntime {
    private static volatile WorldReactiveConfig config = WorldReactiveConfig.EMPTY;
    private static final WorldReactiveState STATE = new WorldReactiveState();
    private static final PhotosensitivityGuard GUARD = new PhotosensitivityGuard();
    private static final ReactiveEventBus EVENT_BUS = new ReactiveEventBus();
    private static final AudioEnvelopeState ENV_STATE = new AudioEnvelopeState();
    private static final Random RNG = new Random(90125L);
    private static long lastNanos;
    private static Object lastWorld;

    private WorldReactiveRuntime() { }

    public static void setConfig(WorldReactiveConfig next) {
        config = next == null ? WorldReactiveConfig.EMPTY : next;
        if (!config.isActive()) {
            reset();
        }
    }

    public static WorldReactiveConfig config() {
        return config;
    }

    public static boolean isActive() {
        return STATE.active && config.isActive();
    }

    public static boolean postPassActive() {
        return STATE.active && STATE.postPassActive && config.isActive();
    }

    public static WorldReactiveState state() {
        return STATE;
    }

    public static double fovOffset() {
        return isActive() ? STATE.fovPulse : 0.0;
    }

    public static void tick(
            Object world,
            boolean inWorld,
            double playerX, double playerY, double playerZ,
            MusicTelemetry telemetry,
            StudioAdaptiveQuality.Tier tier,
            long nowNanos) {
        if (!inWorld || !config.isActive()) {
            if (STATE.active) reset();
            lastWorld = world;
            return;
        }
        if (lastWorld != null && lastWorld != world) {
            reset();
        }
        lastWorld = world;

        double dt = lastNanos == 0 || nowNanos <= lastNanos
                ? 1.0 / 60.0
                : Math.min(0.1, (nowNanos - lastNanos) / 1_000_000_000.0);
        lastNanos = nowNanos;

        var events = EVENT_BUS.sample(telemetry, nowNanos);
        boolean worldEnabled = true;
        double smoothHalfLife = 0.12;
        double targetSkyMix = 0.0;
        int targetSkyColor = STATE.skyColor;
        double targetSkyPulse = 0.0;
        double targetFogMix = 0.0;
        int targetFogColor = STATE.fogColor;
        double targetFogDensity = 0.0;
        double targetFogDistance = 0.0;
        double targetFovPulse = 0.0;
        double targetBloom = 0.0;
        double targetVignette = 0.0;
        double targetChromatic = 0.0;
        double targetSaturation = 1.0;
        double targetContrast = 1.0;
        double targetExposure = 1.0;
        int targetTintColor = 0xFFFFFF;
        double targetTintMix = 0.0;
        double targetDistortion = 0.0;
        double targetCameraSway = 0.0;
        int targetHighlightColor = STATE.highlightColor;
        double targetHighlightGlow = 0.0;
        double targetHighlightTolerance = 0.14;
        int targetLightWaveColor = 0xFFFFFF;
        double targetLightWaveIntensity = 0.0;
        double targetLightWaveRadius = 24.0;
        double targetLightWaveSpeed = 1.0;
        String ambientParticle = "";
        double ambientRate = 0.0;
        double ambientSpeed = 0.4;
        double ambientRadius = 14.0;
        boolean ambientOnlyOnBeat = false;

        MusicTelemetry t = telemetry == null ? MusicTelemetry.UNAVAILABLE : telemetry;
        for (WorldReactiveConfig.Rule rule : config.rules()) {
            ScriptValue val = evalWorldExpr(rule.expr(), t, nowNanos);
            switch (rule.property()) {
                case "world.enabled" -> worldEnabled = val.isTruthy();
                case "world.smooth" -> smoothHalfLife = Math.clamp(val.asNumber(0, 0), 0.0, 1.0);
                case "world.sky.color" -> {
                    Integer c = parseHexColor(val.asString());
                    if (c != null) { targetSkyColor = c; targetSkyMix = Math.max(targetSkyMix, 1.0); }
                }
                case "world.sky.mix" -> targetSkyMix = Math.clamp(val.asNumber(0, 0), 0.0, 1.0);
                case "world.sky.pulse" -> targetSkyPulse = val.asNumber(0, 0);
                case "world.fog.color" -> {
                    Integer c = parseHexColor(val.asString());
                    if (c != null) { targetFogColor = c; targetFogMix = Math.max(targetFogMix, 1.0); }
                }
                case "world.fog.mix" -> targetFogMix = Math.clamp(val.asNumber(0, 0), 0.0, 1.0);
                case "world.fog.density" -> targetFogDensity = Math.clamp(val.asNumber(0, 0), 0.0, 1.0);
                case "world.fog.distance" -> targetFogDistance = Math.clamp(val.asNumber(0, 0), 8.0, 256.0);
                case "world.screen.fov_pulse" -> targetFovPulse = val.asNumber(0, 0);
                case "world.screen.bloom" -> targetBloom = val.asNumber(0, 0);
                case "world.screen.vignette" -> targetVignette = Math.clamp(val.asNumber(0, 0), 0.0, 0.85);
                case "world.screen.chromatic" -> targetChromatic = val.asNumber(0, 0);
                case "world.screen.saturation" -> targetSaturation = Math.clamp(val.asNumber(0, 0), 0.0, 2.0);
                case "world.screen.contrast" -> targetContrast = Math.clamp(val.asNumber(0, 0), 0.5, 1.8);
                case "world.screen.exposure" -> targetExposure = val.asNumber(0, 0);
                case "world.screen.tint" -> {
                    Integer c = parseHexColor(val.asString());
                    if (c != null) { targetTintColor = c; targetTintMix = Math.max(targetTintMix, 0.25); }
                }
                case "world.screen.tint_mix" -> targetTintMix = Math.clamp(val.asNumber(0, 0), 0.0, 0.75);
                case "world.screen.distortion" -> targetDistortion = val.asNumber(0, 0);
                case "world.camera.sway" -> targetCameraSway = Math.clamp(val.asNumber(0, 0), 0.0, 1.0);
                case "world.highlight.color" -> {
                    Integer c = parseHexColor(val.asString());
                    if (c != null) targetHighlightColor = c;
                }
                case "world.highlight.glow" -> targetHighlightGlow = Math.clamp(val.asNumber(0, 0), 0.0, 2.0);
                case "world.highlight.tolerance" -> targetHighlightTolerance = Math.clamp(val.asNumber(0, 0), 0.02, 0.6);
                case "world.light_wave.color" -> {
                    Integer c = parseHexColor(val.asString());
                    if (c != null) targetLightWaveColor = c;
                }
                case "world.light_wave.intensity" -> targetLightWaveIntensity = Math.clamp(val.asNumber(0, 0), 0.0, 1.5);
                case "world.light_wave.radius" -> targetLightWaveRadius = Math.clamp(val.asNumber(0, 0), 4.0, 96.0);
                case "world.light_wave.speed" -> targetLightWaveSpeed = Math.clamp(val.asNumber(0, 0), 0.2, 5.0);
                case "world.ambient.particle" -> ambientParticle = val.asString();
                case "world.ambient.rate" -> ambientRate = Math.clamp(val.asNumber(0, 0), 0.0, 60.0);
                case "world.ambient.speed" -> ambientSpeed = Math.clamp(val.asNumber(0, 0), 0.0, 3.0);
                case "world.ambient.radius" -> ambientRadius = Math.clamp(val.asNumber(0, 0), 4.0, 48.0);
                case "world.ambient.only_on_beat" -> ambientOnlyOnBeat = val.isTruthy();
                default -> { }
            }
        }
        if (!worldEnabled) {
            reset();
            return;
        }

        if (targetLightWaveIntensity > 0.01) {
            if (events.contains(ReactiveEventBus.Event.KICK) || events.contains(ReactiveEventBus.Event.BEAT)) {
                STATE.lightWaveProgress = 0.02;
            } else if (STATE.lightWaveProgress > 0.0) {
                STATE.lightWaveProgress = Math.min(1.0, STATE.lightWaveProgress + dt * targetLightWaveSpeed);
                if (STATE.lightWaveProgress >= 1.0) STATE.lightWaveProgress = 0.0;
            }
        } else {
            STATE.lightWaveProgress = 0.0;
        }

        var guarded = GUARD.filter(
                nowNanos,
                targetFovPulse,
                targetSkyPulse,
                targetBloom,
                targetExposure - 1.0,
                targetChromatic,
                targetDistortion);

        double weight = smoothHalfLife <= 1e-4 ? 1.0 : -Math.expm1(-Math.log(2.0) * dt / smoothHalfLife);
        STATE.active = true;
        STATE.skyColor = targetSkyColor;
        STATE.skyMix += (targetSkyMix - STATE.skyMix) * weight;
        STATE.skyPulse = guarded.skyPulse();
        STATE.fogColor = targetFogColor;
        STATE.fogMix += (targetFogMix - STATE.fogMix) * weight;
        STATE.fogDensity += (targetFogDensity - STATE.fogDensity) * weight;
        STATE.fogDistance += (targetFogDistance - STATE.fogDistance) * weight;
        STATE.fovPulse = guarded.fovPulse();
        STATE.bloom = guarded.bloom();
        STATE.vignette += (targetVignette - STATE.vignette) * weight;
        STATE.chromatic = guarded.chromatic();
        STATE.saturation += (targetSaturation - STATE.saturation) * weight;
        STATE.contrast += (targetContrast - STATE.contrast) * weight;
        STATE.exposure = 1.0 + guarded.exposureDelta();
        STATE.tintColor = targetTintColor;
        STATE.tintMix += (targetTintMix - STATE.tintMix) * weight;
        STATE.distortion = guarded.distortion();
        STATE.cameraSway += (targetCameraSway - STATE.cameraSway) * weight;
        STATE.highlightColor = targetHighlightColor;
        STATE.highlightGlow += (targetHighlightGlow - STATE.highlightGlow) * weight;
        STATE.highlightTolerance = targetHighlightTolerance;
        STATE.lightWaveColor = targetLightWaveColor;
        STATE.lightWaveIntensity += (targetLightWaveIntensity - STATE.lightWaveIntensity) * weight;
        STATE.lightWaveRadius = targetLightWaveRadius;
        STATE.lightWaveSpeed = targetLightWaveSpeed;
        STATE.ambientParticle = ambientParticle;
        STATE.ambientRate = ambientRate;
        STATE.ambientSpeed = ambientSpeed;
        STATE.ambientRadius = ambientRadius;
        STATE.ambientOnlyOnBeat = ambientOnlyOnBeat;

        STATE.postPassActive = tier != null && tier.allowWorldPostPass()
                && (guarded.bloom() > 0.005 || STATE.vignette > 0.005 || guarded.chromatic() > 0.005
                || Math.abs(STATE.saturation - 1.0) > 0.01 || Math.abs(STATE.contrast - 1.0) > 0.01
                || Math.abs(guarded.exposureDelta()) > 0.005 || STATE.tintMix > 0.005
                || guarded.distortion() > 0.002 || STATE.skyMix > 0.005 || guarded.skyPulse() > 0.005
                || STATE.fogMix > 0.005 || STATE.fogDensity > 0.005
                || STATE.highlightGlow > 0.005 || STATE.lightWaveIntensity > 0.005);

        if (!ambientParticle.isBlank() && ambientRate > 0.0 && tier != null && tier != StudioAdaptiveQuality.Tier.LOW) {
            int count = 0;
            if (ambientOnlyOnBeat) {
                if (events.contains(ReactiveEventBus.Event.BEAT)) {
                    count = Math.max(1, Math.min(24, (int) Math.round(ambientRate)));
                }
            } else {
                double expected = ambientRate * dt;
                count = (int) Math.floor(expected);
                if (RNG.nextDouble() < (expected - count)) count++;
            }
            for (int i = 0; i < count; i++) {
                double ox = (RNG.nextDouble() - 0.5) * 2.0 * ambientRadius;
                double oy = RNG.nextDouble() * 8.0 - 1.0;
                double oz = (RNG.nextDouble() - 0.5) * 2.0 * ambientRadius;
                double vy = ambientSpeed * 0.05;
                LyricsParticleRuntime.spawnNative(ambientParticle,
                        playerX + ox, playerY + oy, playerZ + oz,
                        0.0, vy, 0.0, 0xFFFFFF, 1.0f, true);
            }
        }
    }

    public static void reset() {
        STATE.reset();
        GUARD.reset();
        EVENT_BUS.reset();
        ENV_STATE.reset();
        lastNanos = 0L;
    }

    static ScriptValue evalWorldExpr(ScriptAst.Expr expr, MusicTelemetry t, long nowNanos) {
        if (expr == null) return new ScriptValue.Num(0.0);
        if (expr instanceof ScriptAst.LiteralExpr lit) return lit.value();
        if (expr instanceof ScriptAst.VarExpr id) {
            return switch (id.name().toLowerCase(Locale.ROOT)) {
                case "true" -> ScriptValue.Bool.TRUE;
                case "false" -> ScriptValue.Bool.FALSE;
                case "drop" -> ScriptValue.Bool.of(t.drop());
                case "silence" -> ScriptValue.Bool.of(t.silence());
                case "time" -> new ScriptValue.Num(nowNanos / 1_000_000_000.0);
                case "bpm" -> new ScriptValue.Num(t.bpm());
                case "beat" -> new ScriptValue.Num(t.beat());
                case "beat_phase" -> new ScriptValue.Num(t.beatPhase());
                case "beat_index" -> new ScriptValue.Num(t.beatIndex());
                case "bass" -> new ScriptValue.Num(t.bass());
                case "mid" -> new ScriptValue.Num(t.mid());
                case "treble" -> new ScriptValue.Num(t.treble());
                case "kick" -> new ScriptValue.Num(t.kick());
                case "snare" -> new ScriptValue.Num(t.snare());
                case "vocal", "vocal_intensity" -> new ScriptValue.Num(t.vocalIntensity());
                case "vocal_peak" -> new ScriptValue.Num(t.vocalPeak());
                case "energy", "audio_intensity", "intensity" -> new ScriptValue.Num(t.audioIntensity());
                default -> new ScriptValue.Num(0.0);
            };
        }
        if (expr instanceof ScriptAst.UnaryExpr un) {
            double v = evalWorldExpr(un.operand(), t, nowNanos).asNumber(0, 0);
            return switch (un.op()) {
                case NEG -> new ScriptValue.Num(-v);
                case NOT -> ScriptValue.Bool.of(!evalWorldExpr(un.operand(), t, nowNanos).isTruthy());
                default -> new ScriptValue.Num(v);
            };
        }
        if (expr instanceof ScriptAst.BinaryExpr bin) {
            double a = evalWorldExpr(bin.left(), t, nowNanos).asNumber(0, 0);
            double b = evalWorldExpr(bin.right(), t, nowNanos).asNumber(0, 0);
            return switch (bin.op()) {
                case ADD -> new ScriptValue.Num(a + b);
                case SUB -> new ScriptValue.Num(a - b);
                case MUL -> new ScriptValue.Num(a * b);
                case DIV -> new ScriptValue.Num(Math.abs(b) < 1e-9 ? 0.0 : a / b);
                case MOD -> new ScriptValue.Num(Math.abs(b) < 1e-9 ? 0.0 : a % b);
                case GT -> ScriptValue.Bool.of(a > b);
                case GTE -> ScriptValue.Bool.of(a >= b);
                case LT -> ScriptValue.Bool.of(a < b);
                case LTE -> ScriptValue.Bool.of(a <= b);
                default -> new ScriptValue.Num(a);
            };
        }
        if (expr instanceof ScriptAst.CallExpr call) {
            String name = call.name().toLowerCase(Locale.ROOT);
            return switch (name) {
                case "bass" -> new ScriptValue.Num(t.bass());
                case "mid" -> new ScriptValue.Num(t.mid());
                case "treble" -> new ScriptValue.Num(t.treble());
                case "kick" -> new ScriptValue.Num(t.kick());
                case "snare" -> new ScriptValue.Num(t.snare());
                case "vocal", "vocal_intensity" -> new ScriptValue.Num(t.vocalIntensity());
                case "vocal_peak" -> new ScriptValue.Num(t.vocalPeak());
                case "energy", "audio_intensity" -> new ScriptValue.Num(t.audioIntensity());
                case "beat" -> new ScriptValue.Num(t.beat());
                case "beat_phase" -> new ScriptValue.Num(t.beatPhase());
                case "bpm" -> new ScriptValue.Num(t.bpm());
                case "sin" -> new ScriptValue.Num(Math.sin(call.args().isEmpty() ? 0.0 : evalWorldExpr(call.args().get(0), t, nowNanos).asNumber(0, 0)));
                case "cos" -> new ScriptValue.Num(Math.cos(call.args().isEmpty() ? 0.0 : evalWorldExpr(call.args().get(0), t, nowNanos).asNumber(0, 0)));
                case "abs" -> new ScriptValue.Num(Math.abs(call.args().isEmpty() ? 0.0 : evalWorldExpr(call.args().get(0), t, nowNanos).asNumber(0, 0)));
                case "sqrt" -> new ScriptValue.Num(Math.sqrt(Math.max(0.0, call.args().isEmpty() ? 0.0 : evalWorldExpr(call.args().get(0), t, nowNanos).asNumber(0, 0))));
                case "pow" -> {
                    double a = call.args().isEmpty() ? 0.0 : evalWorldExpr(call.args().get(0), t, nowNanos).asNumber(0, 0);
                    double b = call.args().size() > 1 ? evalWorldExpr(call.args().get(1), t, nowNanos).asNumber(0, 0) : 1.0;
                    yield new ScriptValue.Num(Math.pow(a, b));
                }
                case "min" -> {
                    double a = call.args().isEmpty() ? 0.0 : evalWorldExpr(call.args().get(0), t, nowNanos).asNumber(0, 0);
                    double b = call.args().size() > 1 ? evalWorldExpr(call.args().get(1), t, nowNanos).asNumber(0, 0) : a;
                    yield new ScriptValue.Num(Math.min(a, b));
                }
                case "max" -> {
                    double a = call.args().isEmpty() ? 0.0 : evalWorldExpr(call.args().get(0), t, nowNanos).asNumber(0, 0);
                    double b = call.args().size() > 1 ? evalWorldExpr(call.args().get(1), t, nowNanos).asNumber(0, 0) : a;
                    yield new ScriptValue.Num(Math.max(a, b));
                }
                case "smoothstep" -> {
                    if (call.args().size() < 3) yield new ScriptValue.Num(0.0);
                    double e0 = evalWorldExpr(call.args().get(0), t, nowNanos).asNumber(0, 0);
                    double e1 = evalWorldExpr(call.args().get(1), t, nowNanos).asNumber(0, 0);
                    double x = evalWorldExpr(call.args().get(2), t, nowNanos).asNumber(0, 0);
                    double u = Math.abs(e1 - e0) < 1e-9 ? 0.0 : Math.clamp((x - e0) / (e1 - e0), 0.0, 1.0);
                    yield new ScriptValue.Num(u * u * (3.0 - 2.0 * u));
                }
                case "envelope" -> {
                    double input = call.args().isEmpty() ? t.bass() : evalWorldExpr(call.args().get(0), t, nowNanos).asNumber(0, 0);
                    double atk = call.args().size() > 1 ? evalWorldExpr(call.args().get(1), t, nowNanos).asNumber(0, 0) : 0.04;
                    double rel = call.args().size() > 2 ? evalWorldExpr(call.args().get(2), t, nowNanos).asNumber(0, 0) : 0.35;
                    yield new ScriptValue.Num(ENV_STATE.step("world_env_" + call.line() + "_" + call.column(), input, atk, rel, 1.0 / 60.0));
                }
                case "lerp", "mix" -> {
                    if (call.args().size() < 3) yield new ScriptValue.Num(0.0);
                    var v0 = evalWorldExpr(call.args().get(0), t, nowNanos);
                    var v1 = evalWorldExpr(call.args().get(1), t, nowNanos);
                    double k = Math.clamp(evalWorldExpr(call.args().get(2), t, nowNanos).asNumber(0, 0), 0.0, 1.0);
                    Integer c0 = parseHexColor(v0.asString());
                    Integer c1 = parseHexColor(v1.asString());
                    if (c0 != null && c1 != null) {
                        int rgb = dev.relaylyrics.client.studio.particles.CustomParticlePool.lerpRgb(c0, c1, k);
                        yield new ScriptValue.Str(String.format(Locale.ROOT, "#%06X", rgb));
                    }
                    double n0 = v0.asNumber(0, 0);
                    double n1 = v1.asNumber(0, 0);
                    yield new ScriptValue.Num(n0 + (n1 - n0) * k);
                }
                case "clamp" -> {
                    if (call.args().size() < 3) yield new ScriptValue.Num(0.0);
                    double v = evalWorldExpr(call.args().get(0), t, nowNanos).asNumber(0, 0);
                    double lo = evalWorldExpr(call.args().get(1), t, nowNanos).asNumber(0, 0);
                    double hi = evalWorldExpr(call.args().get(2), t, nowNanos).asNumber(0, 0);
                    yield new ScriptValue.Num(Math.clamp(v, Math.min(lo, hi), Math.max(lo, hi)));
                }
                default -> new ScriptValue.Num(0.0);
            };
        }
        return new ScriptValue.Num(0.0);
    }

    private static Integer parseHexColor(String raw) {
        if (raw == null) return null;
        String s = raw.strip();
        if (s.startsWith("#")) s = s.substring(1);
        if (s.length() != 6) return null;
        try {
            return Integer.parseInt(s, 16) & 0xFFFFFF;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
