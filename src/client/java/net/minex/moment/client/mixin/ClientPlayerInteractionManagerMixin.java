package net.minex.moment.client.mixin;

import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.screen.slot.SlotActionType;
import net.minex.moment.capture.ClientboundCapture;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.rec.MomentFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Captures inventory/container slot clicks during live gameplay so GUI interactions replay visibly. */
@Mixin(ClientPlayerInteractionManager.class)
public class ClientPlayerInteractionManagerMixin {
	@Inject(method = "clickSlot(IIILnet/minecraft/screen/slot/SlotActionType;Lnet/minecraft/entity/player/PlayerEntity;)V",
			at = @At("HEAD"))
	private void moment$recordSlotClick(int syncId, int slotId, int button, SlotActionType actionType,
			PlayerEntity player, CallbackInfo ci) {
		if (!ReplayManager.isActive() && actionType != null) {
			ClientboundCapture.recordClientEvent(
					MomentFormat.EVT_SLOT_CLICK,
					slotId,
					(float) button,
					(float) actionType.ordinal(),
					String.valueOf(syncId));
		}
	}
}
