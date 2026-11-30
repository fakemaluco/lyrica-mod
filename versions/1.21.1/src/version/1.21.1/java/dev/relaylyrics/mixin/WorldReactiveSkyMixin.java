package dev.relaylyrics.mixin;

import dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime;
import dev.relaylyrics.client.studio.reactive.WorldReactiveState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientWorld.class)
public abstract class WorldReactiveSkyMixin {
    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true, require = 0)
    private void lyrica$reactiveSky(Vec3d cameraPos, float tickDelta, CallbackInfoReturnable<Vec3d> cir) {
        if (!WorldReactiveRuntime.isActive()) return;
        WorldReactiveState s = WorldReactiveRuntime.state();
        if (s.skyMix <= 0.005 && s.skyPulse <= 0.005) return;
        Vec3d orig = cir.getReturnValue();
        double sr = ((s.skyColor >> 16) & 0xFF) / 255.0;
        double sg = ((s.skyColor >> 8) & 0xFF) / 255.0;
        double sb = (s.skyColor & 0xFF) / 255.0;
        double mix = Math.clamp(s.skyMix, 0.0, 0.9);
        double r = orig.x + (sr - orig.x) * mix + sr * s.skyPulse;
        double g = orig.y + (sg - orig.y) * mix + sg * s.skyPulse;
        double b = orig.z + (sb - orig.z) * mix + sb * s.skyPulse;
        cir.setReturnValue(new Vec3d(Math.clamp(r, 0.0, 1.0), Math.clamp(g, 0.0, 1.0), Math.clamp(b, 0.0, 1.0)));
    }
}
