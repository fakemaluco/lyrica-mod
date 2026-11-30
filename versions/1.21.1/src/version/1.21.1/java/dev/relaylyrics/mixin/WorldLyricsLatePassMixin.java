package dev.relaylyrics.mixin;

import dev.relaylyrics.client.WorldLyricsRenderHook;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draw only the always-visible lyrics after world/shader composition and before the GUI. */
@Mixin(value = GameRenderer.class, priority = 500)
abstract class WorldLyricsLatePassMixin {
    @Inject(method = "renderWorld", at = @At("HEAD"))
    private void lyrica$beginWorld(CallbackInfo ci) {
        WorldLyricsRenderHook.clearLatePass();
    }

    @Inject(method = "renderWorld", at = @At("RETURN"))
    private void lyrica$finishWorld(CallbackInfo ci) {
        WorldLyricsRenderHook.renderLatePass();
    }
}
