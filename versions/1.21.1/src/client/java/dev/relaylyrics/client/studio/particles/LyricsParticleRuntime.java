package dev.relaylyrics.client.studio.particles;

import dev.relaylyrics.client.studio.StudioAdaptiveQuality;
import dev.relaylyrics.client.studio.expression.MusicTelemetry;
import dev.relaylyrics.client.studio.reactive.ReactiveEventBus;

import java.util.EnumSet;
import java.util.List;
import java.util.Random;

/**
 * Central runtime for LyricaScript lyric particle emission.
 * Zero per-frame cost when {@link #isActive()} is false (no emitters configured).
 */
public final class LyricsParticleRuntime {
    @FunctionalInterface
    public interface NativeSpawner {
        void spawn(String particleId, double x, double y, double z, double vx, double vy, double vz,
                   int rgb, float scale, boolean alwaysVisible);
    }

    public record WordEmissionContext(
            String wordText,
            int wordIndex,
            int wordCount,
            boolean emphasis,
            boolean sung,
            boolean first,
            boolean last,
            double cx, double cy, double cz,
            double rx, double ry, double rz,
            double ux, double uy, double uz,
            double width, double height,
            int faceColor,
            int gradientEnd,
            double distanceToCamera,
            double lyricScale,
            boolean sceneSeeThrough) {
        public WordEmissionContext(
                String wordText, int wordIndex, int wordCount,
                boolean emphasis, boolean sung, boolean first, boolean last,
                double cx, double cy, double cz,
                double rx, double ry, double rz,
                double ux, double uy, double uz,
                double width, double height,
                int faceColor, int gradientEnd, double distanceToCamera) {
            this(wordText, wordIndex, wordCount, emphasis, sung, first, last,
                    cx, cy, cz, rx, ry, rz, ux, uy, uz, width, height,
                    faceColor, gradientEnd, distanceToCamera, 1.0, false);
        }
    }

    private static volatile NativeSpawner nativeSpawner;
    private static volatile List<ParticleSpec> emitters = List.of();
    private static final CustomParticlePool POOL = new CustomParticlePool();
    private static final ReactiveEventBus EVENT_BUS = new ReactiveEventBus();
    private static final EnumSet<ReactiveEventBus.Event> pendingEvents = EnumSet.noneOf(ReactiveEventBus.Event.class);
    private static EnumSet<ReactiveEventBus.Event> activeFrameEvents = EnumSet.noneOf(ReactiveEventBus.Event.class);
    private static boolean renderFrameOpen;
    private static long lastBeatIndex = -1L;
    private static long lastTickNanos;
    private static final java.util.concurrent.atomic.AtomicLong EMISSION_SEQ = new java.util.concurrent.atomic.AtomicLong(1L);
    private static final ThreadLocal<double[]> SCRATCH_XYZU = ThreadLocal.withInitial(() -> new double[4]);

    private LyricsParticleRuntime() { }

    public static void installNativeSpawner(NativeSpawner spawner) {
        nativeSpawner = spawner;
    }

    public static void setEmitters(List<ParticleSpec> specs) {
        emitters = specs == null || specs.isEmpty() ? List.of() : List.copyOf(specs);
        if (emitters.isEmpty()) {
            POOL.clear();
            EVENT_BUS.reset();
            pendingEvents.clear();
            activeFrameEvents = EnumSet.noneOf(ReactiveEventBus.Event.class);
            renderFrameOpen = false;
        }
    }

    public static boolean isActive() {
        return !emitters.isEmpty();
    }

    public static List<ParticleSpec> emitters() {
        return emitters;
    }

    public static CustomParticlePool pool() {
        return POOL;
    }

    public static void tick(long nowNanos, StudioAdaptiveQuality.Tier tier, MusicTelemetry telemetry) {
        if (emitters.isEmpty()) return;
        double dt = lastTickNanos == 0 || nowNanos <= lastTickNanos
                ? 1.0 / 60.0
                : Math.min(0.1, (nowNanos - lastTickNanos) / 1_000_000_000.0);
        lastTickNanos = nowNanos;
        if (tier == StudioAdaptiveQuality.Tier.LOW) {
            POOL.clear();
            pendingEvents.clear();
            activeFrameEvents = EnumSet.noneOf(ReactiveEventBus.Event.class);
            renderFrameOpen = false;
            return;
        }
        POOL.step(dt);
        pendingEvents.addAll(EVENT_BUS.sample(telemetry, nowNanos));
        if (telemetry != null) {
            lastBeatIndex = telemetry.beatIndex();
        }
    }

    public static void beginRenderFrame() {
        if (emitters.isEmpty()) {
            renderFrameOpen = false;
            activeFrameEvents = EnumSet.noneOf(ReactiveEventBus.Event.class);
            return;
        }
        renderFrameOpen = true;
        if (pendingEvents.isEmpty()) {
            activeFrameEvents = EnumSet.noneOf(ReactiveEventBus.Event.class);
        } else {
            activeFrameEvents = EnumSet.copyOf(pendingEvents);
            pendingEvents.clear();
        }
    }

    public static void endRenderFrame() {
        activeFrameEvents = EnumSet.noneOf(ReactiveEventBus.Event.class);
        renderFrameOpen = false;
    }

    private static EnumSet<ReactiveEventBus.Event> currentEvents() {
        return renderFrameOpen ? activeFrameEvents : pendingEvents;
    }

    public static void onWordEvent(
            ParticleSpec.Trigger trigger,
            WordEmissionContext ctx,
            MusicTelemetry telemetry,
            StudioAdaptiveQuality.Tier tier,
            long nowNanos) {
        if (emitters.isEmpty() || ctx == null || tier == StudioAdaptiveQuality.Tier.LOW) return;
        for (ParticleSpec spec : emitters) {
            if (!matchesTrigger(spec, trigger)) continue;
            if (!matchesBeatGate(spec)) continue;
            if (!spec.matchesWord(ctx.wordText(), ctx.wordIndex(), ctx.emphasis(), ctx.sung(), ctx.first(), ctx.last())) continue;
            emitSpec(spec, ctx, telemetry, tier, nowNanos, 1.0);
        }
    }

    public static void onContinuousWord(
            WordEmissionContext ctx,
            double dtSec,
            MusicTelemetry telemetry,
            StudioAdaptiveQuality.Tier tier,
            long nowNanos) {
        if (emitters.isEmpty() || ctx == null || tier == StudioAdaptiveQuality.Tier.LOW || dtSec <= 0) return;
        for (ParticleSpec spec : emitters) {
            boolean isContinuous = spec.trigger() == ParticleSpec.Trigger.CONTINUOUS
                    || spec.mode() == ParticleSpec.Mode.CONTINUOUS;
            if (!isContinuous) continue;
            if (!matchesBeatGate(spec)) continue;
            if (!spec.matchesWord(ctx.wordText(), ctx.wordIndex(), ctx.emphasis(), ctx.sung(), ctx.first(), ctx.last())) continue;
            double expected = spec.rate() * dtSec;
            int count = (int) Math.floor(expected);
            if (Math.random() < (expected - count)) count++;
            if (count > 0) emitFixedCount(spec, ctx, tier, nowNanos, count);
        }
    }

    private static boolean matchesBeatGate(ParticleSpec spec) {
        if (!spec.beatOnly() && spec.trigger() != ParticleSpec.Trigger.ON_BEAT) return true;
        if (!currentEvents().contains(ReactiveEventBus.Event.BEAT)) return false;
        int div = Math.max(1, spec.beatDivisor());
        return div == 1 || (Math.abs(lastBeatIndex) % div) == 0;
    }

    private static boolean matchesTrigger(ParticleSpec spec, ParticleSpec.Trigger trigger) {
        if (spec.trigger() == trigger) return true;
        EnumSet<ReactiveEventBus.Event> events = currentEvents();
        return switch (spec.trigger()) {
            case ON_BEAT -> trigger == ParticleSpec.Trigger.ON_IDLE && events.contains(ReactiveEventBus.Event.BEAT);
            case ON_KICK -> trigger == ParticleSpec.Trigger.ON_IDLE && events.contains(ReactiveEventBus.Event.KICK);
            case ON_SNARE -> trigger == ParticleSpec.Trigger.ON_IDLE && events.contains(ReactiveEventBus.Event.SNARE);
            case ON_VOCAL_PEAK -> trigger == ParticleSpec.Trigger.ON_IDLE && events.contains(ReactiveEventBus.Event.VOCAL_PEAK);
            case ON_DROP -> trigger == ParticleSpec.Trigger.ON_IDLE && events.contains(ReactiveEventBus.Event.DROP);
            case ON_THRESHOLD -> trigger == ParticleSpec.Trigger.ON_IDLE
                    && events.contains(ReactiveEventBus.parseBandEvent(spec.musicBand()));
            default -> false;
        };
    }

    private static void emitSpec(
            ParticleSpec spec,
            WordEmissionContext ctx,
            MusicTelemetry telemetry,
            StudioAdaptiveQuality.Tier tier,
            long nowNanos,
            double intensityScale) {
        int count = Math.max(1, (int) Math.round(spec.count() * intensityScale));
        emitFixedCount(spec, ctx, tier, nowNanos, count);
    }

    private static long splitMix64(long z) {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static double nextUnit(long state) {
        return ((state >>> 11) * 0x1.0p-53);
    }

    private static void emitFixedCount(
            ParticleSpec spec,
            WordEmissionContext ctx,
            StudioAdaptiveQuality.Tier tier,
            long nowNanos,
            int count) {
        long seq = EMISSION_SEQ.getAndIncrement();
        long rngState = spec.seed() ^ (ctx.wordIndex() * 0x9E3779B97F4A7C15L) ^ (seq * 0xBF58476D1CE4E5B9L) ^ nowNanos;
        double[] xyzu = SCRATCH_XYZU.get();
        double wordScale = spec.scaleWithWord() ? Math.clamp(ctx.lyricScale(), 0.4, 6.0) : 1.0;
        double effSizeStart = spec.sizeStart() * wordScale;
        double effSizeEnd = spec.sizeEnd() * wordScale;
        double effSpread = Math.max(0.0, spec.spread());
        boolean effSeeThrough = spec.seeThrough() != null ? spec.seeThrough() : ctx.sceneSeeThrough();

        // Normalize base emission direction so spread only widens cone angle, never boosts speed.
        double dirLen = Math.hypot(spec.dirX(), Math.hypot(spec.dirY(), spec.dirZ()));
        double baseDx = dirLen > 1e-5 ? spec.dirX() / dirLen : 0.0;
        double baseDy = dirLen > 1e-5 ? spec.dirY() / dirLen : 1.0;
        double baseDz = dirLen > 1e-5 ? spec.dirZ() / dirLen : 0.0;
        double coneWeight = Math.min(1.0, effSpread * 0.45);

        for (int i = 0; i < count; i++) {
            rngState = splitMix64(rngState);
            double r1 = nextUnit(rngState);
            rngState = splitMix64(rngState);
            double r2 = nextUnit(rngState);
            rngState = splitMix64(rngState);
            double r3 = nextUnit(rngState);
            CustomParticlePool.sampleOrigin(
                    spec.origin(),
                    ctx.cx(), ctx.cy(), ctx.cz(),
                    ctx.rx(), ctx.ry(), ctx.rz(),
                    ctx.ux(), ctx.uy(), ctx.uz(),
                    ctx.width(), ctx.height(),
                    effSpread * Math.sqrt(wordScale),
                    r1, r2, r3, xyzu);

            rngState = splitMix64(rngState);
            double rSpd = nextUnit(rngState);
            double speed = spec.speedMin() + rSpd * Math.max(0.0, spec.speedMax() - spec.speedMin());

            rngState = splitMix64(rngState);
            double jx = (nextUnit(rngState) - 0.5) * 2.0;
            rngState = splitMix64(rngState);
            double jy = (nextUnit(rngState) - 0.5) * 2.0;
            rngState = splitMix64(rngState);
            double jz = (nextUnit(rngState) - 0.5) * 2.0;

            double dx = baseDx + jx * coneWeight;
            double dy = baseDy + jy * coneWeight;
            double dz = baseDz + jz * coneWeight;
            double dLen = Math.hypot(dx, Math.hypot(dy, dz));
            if (dLen > 1e-5) {
                dx /= dLen;
                dy /= dLen;
                dz /= dLen;
            } else {
                dx = baseDx;
                dy = baseDy;
                dz = baseDz;
            }
            double vx = dx * speed;
            double vy = dy * speed;
            double vz = dz * speed;

            int rgb = spec.inheritColor() || spec.colorRgb() == null
                    ? CustomParticlePool.lerpRgb(ctx.faceColor(), ctx.gradientEnd(), xyzu[3])
                    : spec.colorRgb();

            if (spec.isCustomSprite() || spec.isProceduralShape()) {
                if (spec.isCustomSprite() && !tier.allowCustomSprites()) continue;
                rngState = splitMix64(rngState);
                double rLife = nextUnit(rngState);
                double baseLife = spec.lifetimeMin() + rLife * Math.max(0.0, spec.lifetimeMax() - spec.lifetimeMin());
                double life = spec.lifetimeMax() <= spec.lifetimeMin() + 0.05
                        ? baseLife * (0.80 + rLife * 0.45)
                        : baseLife;
                rngState = splitMix64(rngState);
                double sizeVar = 0.78 + nextUnit(rngState) * 0.44;
                rngState = splitMix64(rngState);
                double rRot = nextUnit(rngState);
                String spriteId = spec.isCustomSprite() ? spec.spriteAssetId() : "shape:" + spec.particle().strip().toLowerCase(java.util.Locale.ROOT);
                double rot0 = spec.rotStart();
                double rot1 = spec.rotEnd();
                if (Math.abs(rot0) < 1e-4 && Math.abs(rot1) < 1e-4
                        && ("shape:sparkle".equals(spriteId) || "shape:diamond".equals(spriteId)
                        || "shape:petal".equals(spriteId) || "shape:star_5pt".equals(spriteId))) {
                    rot0 = (rRot - 0.5) * 40.0;
                    rot1 = rot0 + (rRot - 0.5) * 55.0;
                }
                POOL.spawn(tier, ctx.distanceToCamera(), nowNanos,
                        xyzu[0], xyzu[1], xyzu[2], vx, vy, vz,
                        life, effSizeStart * sizeVar, effSizeEnd * sizeVar,
                        rot0, rot1,
                        spec.fadeIn(), spec.fadeOut(), spec.gravity(),
                        spec.amplitude() * wordScale, spec.frequency(), spec.drag(),
                        spec.alwaysVisible(), effSeeThrough,
                        rgb, spriteId);
            } else {
                if (!POOL.tryReserveSpawn(tier, ctx.distanceToCamera(), nowNanos, spec.alwaysVisible())) break;
                // Convert blocks/second to Minecraft blocks/tick (20 ticks/sec).
                spawnNative(spec.particle(), xyzu[0], xyzu[1], xyzu[2], vx * 0.05, vy * 0.05, vz * 0.05,
                        rgb, (float) Math.clamp(effSizeStart * 4.5, 0.25, 4.0), spec.alwaysVisible());
            }
        }
    }

    public static void spawnNative(String particleId, double x, double y, double z,
                                   double vx, double vy, double vz, int rgb, float scale) {
        spawnNative(particleId, x, y, z, vx, vy, vz, rgb, scale, false);
    }

    public static void spawnNative(String particleId, double x, double y, double z,
                                   double vx, double vy, double vz, int rgb, float scale, boolean alwaysVisible) {
        NativeSpawner spawner = nativeSpawner;
        if (spawner != null) {
            spawner.spawn(particleId, x, y, z, vx, vy, vz, rgb, scale, alwaysVisible);
        }
    }

    public static void clear() {
        emitters = List.of();
        POOL.clear();
        EVENT_BUS.reset();
        pendingEvents.clear();
        activeFrameEvents = EnumSet.noneOf(ReactiveEventBus.Event.class);
        renderFrameOpen = false;
        lastTickNanos = 0L;
    }
}
