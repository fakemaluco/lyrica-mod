package dev.relaylyrics.mixin;

import dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime;
import dev.relaylyrics.client.studio.reactive.WorldReactiveState;
import net.minecraft.client.render.BackgroundRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BackgroundRenderer.class)
public abstract class WorldReactiveFogMixin {
    @Shadow private static float red;
    @Shadow private static float green;
    @Shadow private static float blue;

    @Inject(method = "render", at = @At("TAIL"), require = 0)
    private static void lyrica$reactiveFog(Camera camera, float tickDelta, ClientWorld world, int viewDistance, float skyDarkness, CallbackInfo ci) {
        if (!WorldReactiveRuntime.isActive()) return;
        WorldReactiveState s = WorldReactiveRuntime.state();
        if (s.fogMix > 0.005) {
            float fr = ((s.fogColor >> 16) & 0xFF) / 255.0f;
            float fg = ((s.fogColor >> 8) & 0xFF) / 255.0f;
            float fb = (s.fogColor & 0xFF) / 255.0f;
            float mix = (float) Math.clamp(s.fogMix, 0.0, 0.92);
            red = Math.clamp(red + (fr - red) * mix, 0.0f, 1.0f);
            green = Math.clamp(green + (fg - green) * mix, 0.0f, 1.0f);
            blue = Math.clamp(blue + (fb - blue) * mix, 0.0f, 1.0f);
        } else if (s.skyMix > 0.005 || s.skyPulse > 0.005) {
            float sr = ((s.skyColor >> 16) & 0xFF) / 255.0f;
            float sg = ((s.skyColor >> 8) & 0xFF) / 255.0f;
            float sb = (s.skyColor & 0xFF) / 255.0f;
            float mix = (float) Math.clamp(s.skyMix * 0.6, 0.0, 0.75);
            float pulse = (float) (s.skyPulse * 0.45);
            red = Math.clamp(red + (sr - red) * mix + sr * pulse, 0.0f, 1.0f);
            green = Math.clamp(green + (sg - green) * mix + sg * pulse, 0.0f, 1.0f);
            blue = Math.clamp(blue + (sb - blue) * mix + sb * pulse, 0.0f, 1.0f);
        }
    }
}
