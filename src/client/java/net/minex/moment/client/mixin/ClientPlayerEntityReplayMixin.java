package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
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
@Mixin(ClientPlayerEntity.class)
public class ClientPlayerEntityReplayMixin {
	@Unique
	private static void moment$clampRenderLook(ClientPlayerEntity self) {
		float yaw = self.getYaw();
		float pitch = self.getPitch();
		float dy = MathHelper.wrapDegrees(self.renderYaw - yaw);
		if (Math.abs(dy) > 10.0f) {
			self.renderYaw = yaw + MathHelper.clamp(dy, -10.0f, 10.0f);
			self.lastRenderYaw = self.renderYaw;
		}
		float dp = self.renderPitch - pitch;
		if (Math.abs(dp) > 10.0f) {
			self.renderPitch = pitch + MathHelper.clamp(dp, -10.0f, 10.0f);
			self.lastRenderPitch = self.renderPitch;
		}
	}

	@Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
	private void moment$freezePhysicsOnTick(CallbackInfo ci) {
		if (!ReplayManager.isActive()) {
			return;
		}
		ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
		if (self == MinecraftClient.getInstance().player) {
			self.noClip = true;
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

	@Inject(method = "tickMovement()V", at = @At("HEAD"), cancellable = true)
	private void moment$cancelLocalMovementInReplay(CallbackInfo ci) {
		if (!ReplayManager.isActive()) {
			return;
		}
		ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
		if (self == MinecraftClient.getInstance().player) {
			self.noClip = true;
			self.setNoGravity(true);
			moment$clampRenderLook(self);
			ci.cancel();
		}
	}

	@Inject(method = "swingHand(Lnet/minecraft/util/Hand;)V", at = @At("TAIL"))
	private void moment$captureLiveSwing(Hand hand, CallbackInfo ci) {
		if (ReplayManager.isActive()) {
			return;
		}
		if ((Object) this == MinecraftClient.getInstance().player) {
			ReplayPlayerController.onLiveHandSwing(hand);
		}
	}

	@Inject(method = "move(Lnet/minecraft/entity/MovementType;Lnet/minecraft/util/math/Vec3d;)V", at = @At("HEAD"), cancellable = true)
	private void moment$cancelExternalMoveInReplay(MovementType type, Vec3d movement, CallbackInfo ci) {
		if (!ReplayManager.isActive() || ReplayPlayerController.isApplyingReplayPose()) {
			return;
		}
		if ((Object) this == MinecraftClient.getInstance().player) {
			ci.cancel();
		}
	}
}
