package dev.relaylyrics.mixin;

import dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime;
import dev.relaylyrics.client.studio.reactive.WorldReactiveState;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.SkyRendering;
import net.minecraft.client.render.state.SkyRenderState;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyRendering.class)
public abstract class WorldReactiveSkyMixin {
    @Inject(method = "updateRenderState", at = @At("TAIL"))
    private void lyrica$reactiveSky(ClientWorld world, float tickProgress, Camera camera, SkyRenderState state, CallbackInfo ci) {
        if (state == null || !WorldReactiveRuntime.isActive()) return;
        WorldReactiveState s = WorldReactiveRuntime.state();
        if (s.skyMix <= 0.005 && s.skyPulse <= 0.005) return;
        int orig = state.skyColor;
        double or = ((orig >> 16) & 0xFF) / 255.0;
        double og = ((orig >> 8) & 0xFF) / 255.0;
        double ob = (orig & 0xFF) / 255.0;
        double sr = ((s.skyColor >> 16) & 0xFF) / 255.0;
        double sg = ((s.skyColor >> 8) & 0xFF) / 255.0;
        double sb = (s.skyColor & 0xFF) / 255.0;
        double mix = Math.clamp(s.skyMix, 0.0, 0.95);
        int r = (int) Math.round(Math.clamp(or + (sr - or) * mix + sr * s.skyPulse, 0.0, 1.0) * 255.0);
        int g = (int) Math.round(Math.clamp(og + (sg - og) * mix + sg * s.skyPulse, 0.0, 1.0) * 255.0);
        int b = (int) Math.round(Math.clamp(ob + (sb - ob) * mix + sb * s.skyPulse, 0.0, 1.0) * 255.0);
        state.skyColor = (orig & 0xFF000000) | (r << 16) | (g << 8) | b;
    }
}
