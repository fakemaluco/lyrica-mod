package dev.relaylyrics.client;

import dev.relaylyrics.client.ui.WorldBuffers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeStorage;

/** Draw a separate set of submissions after the world frame graph has finished. */
final class LateWorldLyricsDraw {
    private LateWorldLyricsDraw() { }

    static void draw(WorldBuffers buffers) {
        var renderer = Minecraft.getInstance().gameRenderer;
        var storage = new SubmitNodeStorage();
        buffers.submit(storage);
        try (var frame = renderer.featureRenderDispatcher().prepareFrame(storage)) {
            frame.executeSolid();
            frame.executeTranslucent();
            frame.executeTranslucentAfterTerrain();
            frame.executeAlwaysOnTop();
        }
    }
}
