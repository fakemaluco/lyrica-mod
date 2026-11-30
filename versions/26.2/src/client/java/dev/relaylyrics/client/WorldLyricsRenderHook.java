package dev.relaylyrics.client;

import dev.relaylyrics.client.ui.WorldLyricsRenderer;
import dev.relaylyrics.client.ui.WorldBuffers;
import com.mojang.blaze3d.systems.RenderSystem;
import org.joml.Matrix4f;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;

/** Minecraft 26.2 world-render submit adapter. */
public final class WorldLyricsRenderHook {
    private WorldLyricsRenderHook() { }
    public static net.minecraft.world.phys.Vec3 cameraPosition(net.minecraft.client.Minecraft client) { return client.gameRenderer.mainCamera().position(); }
    public static double cameraFov(net.minecraft.client.Minecraft client) { return client.gameRenderer.mainCamera().getFov(); }
    public static net.minecraft.world.phys.Vec3 cameraUp(net.minecraft.client.Minecraft client) {
        var vector = client.gameRenderer.mainCamera().upVector();
        return new net.minecraft.world.phys.Vec3(vector.x(), vector.y(), vector.z());
    }
    public static net.minecraft.world.phys.Vec3 cameraForward(net.minecraft.client.Minecraft client) {
        var vector = client.gameRenderer.mainCamera().forwardVector();
        return new net.minecraft.world.phys.Vec3(vector.x(), vector.y(), vector.z());
    }
    public static net.minecraft.resources.Identifier defaultFont() { return net.minecraft.resources.Identifier.fromNamespaceAndPath("relaylyrics", "world"); }
    public static boolean gliding(net.minecraft.client.player.LocalPlayer player) { return player.isFallFlying(); }

    private static Runnable latePass;
    private static final dev.relaylyrics.client.studio.StudioRenderPassGate FRAME = new dev.relaylyrics.client.studio.StudioRenderPassGate();

    public static void clearLatePass() {
        if (CompatibilityManager.worldShadowPass()) return;
        FRAME.begin(false);
        latePass = null;
    }

    public static void renderLatePass() {
        if (!FRAME.finish(CompatibilityManager.worldShadowPass())) return;
        Runnable pass = latePass;
        latePass = null;
        if (pass != null) pass.run();
    }

    private static boolean queueLatePass(WorldBuffers buffers) {
        var projection = RenderSystem.getProjectionMatrixBuffer();
        if (projection == null) return false;
        var type = RenderSystem.getProjectionType();
        var modelView = new Matrix4f(RenderSystem.getModelViewStack());
        latePass = () -> {
            var previousProjection = RenderSystem.getProjectionMatrixBuffer();
            var previousType = RenderSystem.getProjectionType();
            var stack = RenderSystem.getModelViewStack();
            stack.pushMatrix();
            try {
                stack.set(modelView);
                RenderSystem.setProjectionMatrix(projection, type);
                LateWorldLyricsDraw.draw(buffers);
            } finally {
                stack.popMatrix();
                if (previousProjection != null) RenderSystem.setProjectionMatrix(previousProjection, previousType);
            }
        };
        return true;
    }

    public static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            if (!FRAME.claim(CompatibilityManager.worldShadowPass())) return;
            WorldBuffers buffers = new WorldBuffers();
            dev.relaylyrics.client.ui.MusicPresenceRenderer.renderWorld(context.poseStack(), buffers, context.gameRenderer().mainCamera().position());
            dev.relaylyrics.client.karaoke.KaraokePlatform.render(context.poseStack(), buffers, context.gameRenderer().mainCamera().position(), context.gameRenderer().mainCamera().getCullFrustum());
            if (!dev.relaylyrics.client.compat.JiAfkRhythm.usesCenteredLyrics() && !CompatibilityManager.worldShadowPass()) {
                if (WorldLyricsRenderer.usesAlwaysVisiblePass()) {
                    var lyrics = new WorldBuffers();
                    WorldLyricsRenderer.render(context.poseStack(), lyrics, context.gameRenderer().mainCamera().position());
                    if (!queueLatePass(lyrics)) lyrics.submit(context.submitNodeCollector());
                } else {
                    WorldLyricsRenderer.render(context.poseStack(), buffers, context.gameRenderer().mainCamera().position());
                }
            }
            buffers.submit(context.submitNodeCollector());
        });
    }
}
