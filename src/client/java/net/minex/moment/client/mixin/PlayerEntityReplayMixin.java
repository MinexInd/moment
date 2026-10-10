package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Prevents vanilla updatePose() from overwriting recorded CROUCHING/GLIDING/SWIMMING poses in replay. */
@Mixin(PlayerEntity.class)
public class PlayerEntityReplayMixin {
	@Inject(method = "updatePose()V", at = @At("HEAD"), cancellable = true)
	private void moment$preserveRecordedPose(CallbackInfo ci) {
		if (ReplayManager.isActive() && (Object) this == MinecraftClient.getInstance().player) {
			ci.cancel();
		}
	}
}
