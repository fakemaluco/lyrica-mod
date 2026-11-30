package dev.relaylyrics.mixin;

import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;

/** Reactive fog on 26.2 / 26.3 is handled by {@link dev.relaylyrics.client.music.WorldReactivePostRenderer}. */
@Mixin(GameRenderer.class)
public abstract class WorldReactiveFogMixin {
}
