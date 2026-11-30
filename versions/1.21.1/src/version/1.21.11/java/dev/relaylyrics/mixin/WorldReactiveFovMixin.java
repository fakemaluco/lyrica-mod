package dev.relaylyrics.mixin;

import dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class WorldReactiveFovMixin {
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true, require = 0)
    private void lyrica$reactiveFov(Camera camera, float tickDelta, boolean changingFov, CallbackInfoReturnable<Float> cir) {
        if (!WorldReactiveRuntime.isActive()) return;
        double offset = WorldReactiveRuntime.fovOffset();
        if (Math.abs(offset) > 1e-4) {
            cir.setReturnValue((float) Math.clamp(cir.getReturnValue() + offset, 20.0, 140.0));
        }
    }
}
