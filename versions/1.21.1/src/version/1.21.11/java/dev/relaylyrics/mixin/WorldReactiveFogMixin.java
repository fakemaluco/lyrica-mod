package dev.relaylyrics.mixin;

import dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime;
import dev.relaylyrics.client.studio.reactive.WorldReactiveState;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.fog.FogRenderer;
import net.minecraft.client.world.ClientWorld;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FogRenderer.class)
public abstract class WorldReactiveFogMixin {
    @Inject(method = "getFogColor", at = @At("RETURN"))
    private void lyrica$reactiveFog(Camera camera, float tickProgress, ClientWorld world, int viewDistance, float skyDarkness, CallbackInfoReturnable<Vector4f> cir) {
        if (!WorldReactiveRuntime.isActive()) return;
        Vector4f fog = cir.getReturnValue();
        if (fog == null) return;
        WorldReactiveState s = WorldReactiveRuntime.state();
        if (s.fogMix > 0.005) {
            float fr = ((s.fogColor >> 16) & 0xFF) / 255.0f;
            float fg = ((s.fogColor >> 8) & 0xFF) / 255.0f;
            float fb = (s.fogColor & 0xFF) / 255.0f;
            float mix = (float) Math.clamp(s.fogMix, 0.0, 0.92);
            fog.x = Math.clamp(fog.x + (fr - fog.x) * mix, 0.0f, 1.0f);
            fog.y = Math.clamp(fog.y + (fg - fog.y) * mix, 0.0f, 1.0f);
            fog.z = Math.clamp(fog.z + (fb - fog.z) * mix, 0.0f, 1.0f);
        } else if (s.skyMix > 0.005 || s.skyPulse > 0.005) {
            float sr = ((s.skyColor >> 16) & 0xFF) / 255.0f;
            float sg = ((s.skyColor >> 8) & 0xFF) / 255.0f;
            float sb = (s.skyColor & 0xFF) / 255.0f;
            float mix = (float) Math.clamp(s.skyMix * 0.6, 0.0, 0.75);
            float pulse = (float) (s.skyPulse * 0.45);
            fog.x = Math.clamp(fog.x + (sr - fog.x) * mix + sr * pulse, 0.0f, 1.0f);
            fog.y = Math.clamp(fog.y + (sg - fog.y) * mix + sg * pulse, 0.0f, 1.0f);
            fog.z = Math.clamp(fog.z + (sb - fog.z) * mix + sb * pulse, 0.0f, 1.0f);
        }
    }
}
