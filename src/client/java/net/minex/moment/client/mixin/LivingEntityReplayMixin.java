package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents vanilla tickHandSwing() and tickActiveItemStack() from fighting recorded
 * swingProgress and item-use animations on the local replay player.
 */
@Mixin(LivingEntity.class)
public class LivingEntityReplayMixin {
	@Inject(method = "tickHandSwing()V", at = @At("HEAD"), cancellable = true)
	private void moment$suppressTickHandSwing(CallbackInfo ci) {
		if (ReplayManager.isActive() && (Object) this == MinecraftClient.getInstance().player) {
			ci.cancel();
		}
	}

	@Inject(method = "tickActiveItemStack()V", at = @At("HEAD"), cancellable = true)
	private void moment$suppressTickActiveItem(CallbackInfo ci) {
		if (ReplayManager.isActive() && (Object) this == MinecraftClient.getInstance().player) {
			ci.cancel();
		}
	}
}
