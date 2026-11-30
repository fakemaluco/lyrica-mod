package dev.relaylyrics.client.ui;

import dev.relaylyrics.client.CompatibilityManager;
import dev.relaylyrics.client.WorldLyricsRenderHook;
import dev.relaylyrics.client.music.LyricsEffectRaster;
import dev.relaylyrics.client.music.PlatformTextures;
import dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime;
import dev.relaylyrics.client.studio.reactive.WorldReactiveState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/**
 * Shader-compatible reactive sky dome and post-shader atmosphere overlay for 1.21.1 / 1.21.11.
 * Runs in the late world pass (after Iris shader composition) using depth-tested geometry for
 * the sky dome so blocks/terrain occlude it naturally, plus see-through screen atmosphere.
 */
public final class WorldReactiveShaderOverlay {
    private static Identifier whiteTexture;
    private static RenderLayer whiteDepthLayer;
    private static RenderLayer whiteSeeThroughLayer;
    private static Identifier vignetteTexture;
    private static RenderLayer vignetteLayer;

    private WorldReactiveShaderOverlay() { }

    public static void render(MatrixStack matrices, VertexConsumerProvider buffers, MinecraftClient client) {
        if (matrices == null || buffers == null || client == null || client.world == null) return;
        if (!WorldReactiveRuntime.isActive() || CompatibilityManager.worldShadowPass()) return;
        WorldReactiveState s = WorldReactiveRuntime.state();

        boolean shaderSky = CompatibilityManager.worldShaderActive()
                && (s.skyMix > 0.005 || s.skyPulse > 0.005 || s.fogMix > 0.005);
        boolean hasAtmosphere = s.tintMix > 0.005 || s.bloom > 0.005 || s.vignette > 0.005 || s.skyPulse > 0.015;
        if (!shaderSky && !hasAtmosphere) return;

        ensureLayers();
        Matrix4f matrix = matrices.peek().getPositionMatrix();

        if (shaderSky) {
            drawReactiveSkyDome(matrix, buffers.getBuffer(whiteDepthLayer), client, s);
        }

        if (hasAtmosphere) {
            Vec3d fwd = WorldLyricsRenderHook.cameraForward(client);
            Vec3d up = WorldLyricsRenderHook.cameraUp(client);
            double fx = fwd.x, fy = fwd.y, fz = fwd.z;
            double ux = up.x, uy = up.y, uz = up.z;
            // right = forward x up
            double rx = fy * uz - fz * uy;
            double ry = fz * ux - fx * uz;
            double rz = fx * uy - fy * ux;
            double rLen = Math.hypot(rx, Math.hypot(ry, rz));
            if (rLen > 1e-6) {
                rx /= rLen; ry /= rLen; rz /= rLen;
                float dist = 0.25f;
                float half = 2.0f;
                float cx = (float) (fx * dist);
                float cy = (float) (fy * dist);
                float cz = (float) (fz * dist);

                if (s.tintMix > 0.005) {
                    int argb = argb(s.tintColor, Math.min(0.45, s.tintMix * 0.45));
                    drawScreenQuad(matrix, buffers.getBuffer(whiteSeeThroughLayer),
                            cx, cy, cz, rx, ry, rz, ux, uy, uz, half, argb);
                }
                double glowAlpha = Math.min(0.28, s.bloom * 0.14 + s.skyPulse * 0.18);
                if (glowAlpha > 0.005) {
                    int glowRgb = s.skyPulse > 0.015 ? s.skyColor : 0xFFFFFF;
                    drawScreenQuad(matrix, buffers.getBuffer(whiteSeeThroughLayer),
                            cx, cy, cz, rx, ry, rz, ux, uy, uz, half, argb(glowRgb, glowAlpha));
                }
                if (s.vignette > 0.005) {
                    int vigArgb = argb(0x000000, Math.min(0.75, s.vignette * 0.85));
                    drawScreenQuad(matrix, buffers.getBuffer(vignetteLayer),
                            cx, cy, cz, rx, ry, rz, ux, uy, uz, 0.55f, vigArgb);
                }
            }
        }
    }

    private static void drawReactiveSkyDome(Matrix4f matrix, VertexConsumer v, MinecraftClient client, WorldReactiveState s) {
        int viewChunks = client.options != null ? client.options.getViewDistance().getValue() : 12;
        float radius = Math.clamp(viewChunks * 16.0f - 8.0f, 96.0f, 320.0f);
        double zenithAlpha = Math.clamp(s.skyMix * 0.72 + s.skyPulse * 0.55, 0.0, 0.88);
        int horizonRgb = s.fogMix > 0.005 ? s.fogColor : s.skyColor;
        double horizonAlpha = Math.clamp(Math.max(s.fogMix * 0.65, s.skyMix * 0.50) + s.skyPulse * 0.35, 0.0, 0.82);
        if (zenithAlpha <= 0.005 && horizonAlpha <= 0.005) return;

        final int segs = 16;
        final double[] pitchesDeg = { -10.0, 0.0, 12.0, 26.0, 44.0, 66.0, 90.0 };
        for (int r = 0; r < pitchesDeg.length - 1; r++) {
            double p0 = Math.toRadians(pitchesDeg[r]);
            double p1 = Math.toRadians(pitchesDeg[r + 1]);
            float y0 = (float) (Math.sin(p0) * radius);
            float y1 = (float) (Math.sin(p1) * radius);
            float hr0 = (float) (Math.cos(p0) * radius);
            float hr1 = (float) (Math.cos(p1) * radius);
            int c0 = ringColor(pitchesDeg[r], s.skyColor, zenithAlpha, horizonRgb, horizonAlpha);
            int c1 = ringColor(pitchesDeg[r + 1], s.skyColor, zenithAlpha, horizonRgb, horizonAlpha);

            for (int i = 0; i < segs; i++) {
                double a0 = i * 2.0 * Math.PI / segs;
                double a1 = (i + 1) * 2.0 * Math.PI / segs;
                float x00 = (float) (Math.cos(a0) * hr0), z00 = (float) (Math.sin(a0) * hr0);
                float x10 = (float) (Math.cos(a1) * hr0), z10 = (float) (Math.sin(a1) * hr0);
                float x11 = (float) (Math.cos(a1) * hr1), z11 = (float) (Math.sin(a1) * hr1);
                float x01 = (float) (Math.cos(a0) * hr1), z01 = (float) (Math.sin(a0) * hr1);
                // Emit inward-facing winding
                v.vertex(matrix, x00, y0, z00).color(c0).texture(0.5f, 0.5f).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
                v.vertex(matrix, x01, y1, z01).color(c1).texture(0.5f, 0.5f).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
                v.vertex(matrix, x11, y1, z11).color(c1).texture(0.5f, 0.5f).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
                v.vertex(matrix, x10, y0, z10).color(c0).texture(0.5f, 0.5f).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
            }
        }
    }

    private static int ringColor(double pitchDeg, int skyRgb, double zenithAlpha, int horizonRgb, double horizonAlpha) {
        if (pitchDeg < 0.0) {
            return horizonRgb & 0xFFFFFF;
        }
        double t = Math.clamp(pitchDeg / 26.0, 0.0, 1.0);
        int rgb = dev.relaylyrics.client.studio.particles.CustomParticlePool.lerpRgb(horizonRgb, skyRgb, t);
        double alpha = horizonAlpha + (zenithAlpha - horizonAlpha) * t;
        return argb(rgb, alpha);
    }

    private static void drawScreenQuad(Matrix4f matrix, VertexConsumer v,
                                       float cx, float cy, float cz,
                                       double rx, double ry, double rz,
                                       double ux, double uy, double uz,
                                       float half, int argb) {
        v.vertex(matrix, cx - (float) rx * half - (float) ux * half, cy - (float) ry * half - (float) uy * half, cz - (float) rz * half - (float) uz * half)
                .color(argb).texture(0f, 1f).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
        v.vertex(matrix, cx - (float) rx * half + (float) ux * half, cy - (float) ry * half + (float) uy * half, cz - (float) rz * half + (float) uz * half)
                .color(argb).texture(0f, 0f).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
        v.vertex(matrix, cx + (float) rx * half + (float) ux * half, cy + (float) ry * half + (float) uy * half, cz + (float) rz * half + (float) uz * half)
                .color(argb).texture(1f, 0f).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
        v.vertex(matrix, cx + (float) rx * half - (float) ux * half, cy + (float) ry * half - (float) uy * half, cz + (float) rz * half - (float) uz * half)
                .color(argb).texture(1f, 1f).light(LightmapTextureManager.MAX_LIGHT_COORDINATE);
    }

    private static void ensureLayers() {
        if (whiteTexture == null) {
            whiteTexture = PlatformTextures.registerEffectMask("world_reactive_white",
                    new LyricsEffectRaster.Mask(1, 1, 0, 0, 1, new byte[] { (byte) 255 }));
            whiteDepthLayer = WorldOutlineLayer.create(whiteTexture);
            whiteSeeThroughLayer = WorldOutlineLayer.seeThrough(whiteTexture);
        }
        if (vignetteTexture == null) {
            final int size = 64;
            byte[] alpha = new byte[size * size];
            for (int y = 0; y < size; y++) {
                double ny = (y + 0.5) / size * 2.0 - 1.0;
                for (int x = 0; x < size; x++) {
                    double nx = (x + 0.5) / size * 2.0 - 1.0;
                    double r = Math.hypot(nx, ny);
                    double u = Math.clamp((r - 0.38) / 0.88, 0.0, 1.0);
                    double smooth = u * u * (3.0 - 2.0 * u);
                    alpha[y * size + x] = (byte) Math.round(smooth * 255.0);
                }
            }
            vignetteTexture = PlatformTextures.registerEffectMask("world_reactive_vignette",
                    new LyricsEffectRaster.Mask(size, size, 0, 0, 1, alpha));
            vignetteLayer = WorldOutlineLayer.seeThrough(vignetteTexture);
        }
    }

    private static int argb(int rgb, double opacity) {
        return ((int) Math.round(255.0 * Math.clamp(opacity, 0.0, 1.0)) << 24) | (rgb & 0xFFFFFF);
    }
}
