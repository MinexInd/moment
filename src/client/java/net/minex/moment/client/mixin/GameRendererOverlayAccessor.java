package net.minex.moment.client.mixin;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes GameRenderer's InGameOverlayRenderer so ReplayManager can clear stale totem overlays on seek/load. */
@Mixin(GameRenderer.class)
public interface GameRendererOverlayAccessor {
	@Accessor("screenEffectRenderer")
	ScreenEffectRenderer moment$getOverlayRenderer();
}
