package dev.relaylyrics.client;

import dev.relaylyrics.client.ui.WorldLyricsRenderer;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import net.minecraft.client.render.Frustum;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;

/** Minecraft 1.21.11 world-render adapter. */
public final class WorldLyricsRenderHook {
    private WorldLyricsRenderHook() { }
    public static net.minecraft.util.Identifier defaultFont() { return net.minecraft.util.Identifier.of("relaylyrics", "world"); }
    public static void probeCommand(net.minecraft.server.MinecraftServer server, String command) { server.getCommandManager().parseAndExecute(server.getCommandSource(), command); }
    public static net.minecraft.util.math.Vec3d cameraPosition(net.minecraft.client.MinecraftClient client) { return client.gameRenderer.getCamera().getCameraPos(); }
    public static double cameraFov(net.minecraft.client.MinecraftClient client) { return PresencePlatform.fov(PresencePlatform.renderDelta()); }
    public static net.minecraft.util.math.Vec3d cameraUp(net.minecraft.client.MinecraftClient client) {
        var vector = client.gameRenderer.getCamera().getVerticalPlane();
        return new net.minecraft.util.math.Vec3d(vector.x(), vector.y(), vector.z());
    }
    public static net.minecraft.util.math.Vec3d cameraForward(net.minecraft.client.MinecraftClient client) {
        var vector = client.gameRenderer.getCamera().getHorizontalPlane();
        return new net.minecraft.util.math.Vec3d(vector.x(), vector.y(), vector.z());
    }
    public static boolean gliding(net.minecraft.client.network.ClientPlayerEntity player) { return player.isGliding(); }

    private static Frustum karaokeFrustum;

    public static void captureKaraokeFrustum(Frustum frustum) {
        karaokeFrustum = frustum;
    }

    private static Runnable latePass;
    private static Runnable worldReactiveLatePass;
    private static final dev.relaylyrics.client.studio.StudioRenderPassGate FRAME = new dev.relaylyrics.client.studio.StudioRenderPassGate();

    public static void clearLatePass() {
        if (CompatibilityManager.worldShadowPass()) return;
        FRAME.begin(false);
        latePass = null;
        worldReactiveLatePass = null;
    }

    public static void renderLatePass() {
        if (!FRAME.finish(CompatibilityManager.worldShadowPass())) return;
        Runnable worldPass = worldReactiveLatePass;
        worldReactiveLatePass = null;
        if (worldPass != null) worldPass.run();
        Runnable pass = latePass;
        latePass = null;
        if (pass != null) pass.run();
    }

    private static boolean queueWorldReactivePass(MatrixStack source) {
        if (source == null || !dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime.isActive()) return false;
        var matrices = new MatrixStack();
        matrices.peek().getPositionMatrix().set(source.peek().getPositionMatrix());
        var projection = RenderSystem.getProjectionMatrixBuffer();
        var projectionType = RenderSystem.getProjectionType();
        if (projection == null) return false;
        var modelView = new Matrix4f(RenderSystem.getModelViewMatrix());
        worldReactiveLatePass = () -> {
            var previousProjection = RenderSystem.getProjectionMatrixBuffer();
            var previousType = RenderSystem.getProjectionType();
            var stack = RenderSystem.getModelViewStack();
            stack.pushMatrix();
            try (var allocator = new BufferAllocator(32768)) {
                stack.set(modelView);
                RenderSystem.setProjectionMatrix(projection, projectionType);
                var buffers = VertexConsumerProvider.immediate(allocator);
                dev.relaylyrics.client.ui.WorldReactiveShaderOverlay.render(matrices, buffers, net.minecraft.client.MinecraftClient.getInstance());
                buffers.draw();
            } finally {
                stack.popMatrix();
                if (previousProjection != null) RenderSystem.setProjectionMatrix(previousProjection, previousType);
            }
        };
        return true;
    }

    private static boolean queueLatePass(MatrixStack source, Vec3d camera) {
        if (source == null) return false;
        var matrices = new MatrixStack();
        matrices.peek().getPositionMatrix().set(source.peek().getPositionMatrix());
        var projection = RenderSystem.getProjectionMatrixBuffer();
        var projectionType = RenderSystem.getProjectionType();
        if (projection == null) return false;
        var modelView = new Matrix4f(RenderSystem.getModelViewMatrix());
        latePass = () -> {
            var previousProjection = RenderSystem.getProjectionMatrixBuffer();
            var previousType = RenderSystem.getProjectionType();
            var stack = RenderSystem.getModelViewStack();
            stack.pushMatrix();
            try (var allocator = new BufferAllocator(65536)) {
                stack.set(modelView);
                RenderSystem.setProjectionMatrix(projection, projectionType);
                var buffers = VertexConsumerProvider.immediate(allocator);
                WorldLyricsRenderer.render(matrices, buffers, camera);
                buffers.draw();
            } finally {
                stack.popMatrix();
                if (previousProjection != null) RenderSystem.setProjectionMatrix(previousProjection, previousType);
            }
        };
        return true;
    }

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (!FRAME.claim(CompatibilityManager.worldShadowPass())) return;
            dev.relaylyrics.client.ui.MusicPresenceRenderer.renderWorld(context.matrices(), context.consumers(), context.gameRenderer().getCamera().getCameraPos());
            dev.relaylyrics.client.karaoke.KaraokePlatform.render(context.matrices(), context.consumers(), context.gameRenderer().getCamera().getCameraPos(), karaokeFrustum);
            if (!CompatibilityManager.worldShadowPass()) {
                queueWorldReactivePass(context.matrices());
            }
            if (!dev.relaylyrics.client.compat.JiAfkRhythm.usesCenteredLyrics() && !CompatibilityManager.worldShadowPass()) {
                if (!(WorldLyricsRenderer.usesAlwaysVisiblePass() && queueLatePass(context.matrices(), context.gameRenderer().getCamera().getCameraPos())))
                    WorldLyricsRenderer.render(context.matrices(), context.consumers(), context.gameRenderer().getCamera().getCameraPos());
            }
        });
    }
}
