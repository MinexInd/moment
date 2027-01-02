package net.minex.moment.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Prevents vanilla updatePose() from overwriting recorded CROUCHING/GLIDING/SWIMMING poses in replay. */
@Mixin(Player.class)
public class PlayerEntityReplayMixin {
	@Inject(method = "updatePlayerPose()V", at = @At("HEAD"), cancellable = true)
	private void moment$preserveRecordedPose(CallbackInfo ci) {
		if (ReplayManager.isActive() && (Object) this == Minecraft.getInstance().player) {
			ci.cancel();
		}
	}
}
