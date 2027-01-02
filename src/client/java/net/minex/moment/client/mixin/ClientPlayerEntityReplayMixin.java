package net.minex.moment.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
//? if <26.3 {
import net.minecraft.world.InteractionHand;
//? }
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import net.minex.moment.client.export.ReplayExporter;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.client.replay.ReplayPlayerController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Freezes local-player physics, gravity, and collision during replay playback
 * while letting ReplayPlayerController own pose, velocity, and clamped render look.
 */
@Mixin(LocalPlayer.class)
public class ClientPlayerEntityReplayMixin {
	@Unique
	private static void moment$clampRenderLook(LocalPlayer self) {
		float yaw = self.getYRot();
		float pitch = self.getXRot();
		float dy = Mth.wrapDegrees(self.yBob - yaw);
		if (Math.abs(dy) > 10.0f) {
			self.yBob = yaw + Math.clamp(dy, -10.0f, 10.0f);
			self.yBobO = self.yBob;
		}
		float dp = self.xBob - pitch;
		if (Math.abs(dp) > 10.0f) {
			self.xBob = pitch + Math.clamp(dp, -10.0f, 10.0f);
			self.xBobO = self.xBob;
		}
	}

	@Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
	private void moment$freezePhysicsOnTick(CallbackInfo ci) {
		if (!ReplayManager.isActive()) {
			return;
		}
		LocalPlayer self = (LocalPlayer) (Object) this;
		if (self == Minecraft.getInstance().player) {
			self.noPhysics = true;
			self.setNoGravity(true);
			if (!ReplayManager.isWorldFrozen() && !ReplayExporter.isExporting()) {
				ReplayPlayerController.tickInventoryItemAnimations(self);
			}
			if (!ReplayPlayerController.isApplyingReplayPose()) {
				moment$clampRenderLook(self);
			}
			ci.cancel();
		}
	}

	@Inject(method = "aiStep()V", at = @At("HEAD"), cancellable = true)
	private void moment$cancelLocalMovementInReplay(CallbackInfo ci) {
		if (!ReplayManager.isActive()) {
			return;
		}
		LocalPlayer self = (LocalPlayer) (Object) this;
		if (self == Minecraft.getInstance().player) {
			self.noPhysics = true;
			self.setNoGravity(true);
			moment$clampRenderLook(self);
			ci.cancel();
		}
	}

	//? if <26.3 {
	@Inject(method = "swing(Lnet/minecraft/world/InteractionHand;)V", at = @At("TAIL"))
	private void moment$captureLiveSwing(InteractionHand hand, CallbackInfo ci) {
		if (ReplayManager.isActive()) {
			return;
		}
		if ((Object) this == Minecraft.getInstance().player) {
			ReplayPlayerController.onLiveHandSwing(hand);
		}
	}
	//? }

	@Inject(method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V", at = @At("HEAD"), cancellable = true)
	private void moment$cancelExternalMoveInReplay(MoverType type, Vec3 movement, CallbackInfo ci) {
		if (!ReplayManager.isActive() || ReplayPlayerController.isApplyingReplayPose()) {
			return;
		}
		if ((Object) this == Minecraft.getInstance().player) {
			ci.cancel();
		}
	}
}
