package dev.relaylyrics.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.relaylyrics.client.ui.WorldBuffers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;

import java.util.Optional;
import java.util.OptionalDouble;

/** Render the unoccluded glyphs directly onto the final color target, after the shader. */
final class LateWorldLyricsDraw {
    private LateWorldLyricsDraw() { }

    static void draw(WorldBuffers buffers) {
        var renderer = Minecraft.getInstance().gameRenderer;
        var storage = new SubmitNodeStorage();
        buffers.submit(storage);
        try (var frame = renderer.featureRenderDispatcher().prepareFrame(storage)) {
            if (frame.isEmpty()) return;
            var target = renderer.mainRenderTarget();
            try (var pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Lyrica always-visible lyrics", target.getColorTextureView(), Optional.empty(),
                    target.getDepthTextureView(), OptionalDouble.empty())) {
                RenderSystem.bindDefaultUniforms(pass);
                FeatureRenderDispatcher.renderAllFeatures(pass, frame);
            }
        }
    }
}
