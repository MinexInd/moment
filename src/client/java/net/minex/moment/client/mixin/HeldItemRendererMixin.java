package net.minex.moment.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.client.replay.ReplayPlayerController;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps 1st-person held items and hand raised and synced to the recorded hotbar slot during replay. */
@Mixin(HeldItemRenderer.class)
public class HeldItemRendererMixin {
	@Shadow @Final private MinecraftClient client;
	@Shadow private ItemStack mainHand;
	@Shadow private ItemStack offHand;
	@Shadow private float equipProgressMainHand;
	@Shadow private float lastEquipProgressMainHand;
	@Shadow private float equipProgressOffHand;
	@Shadow private float lastEquipProgressOffHand;

	@Unique
	private void moment$forceHeldItems() {
		if (!ReplayManager.isActive() || client.player == null) {
			return;
		}
		this.mainHand = client.player.getMainHandStack();
		this.offHand = client.player.getOffHandStack();
		float equipMain = ReplayPlayerController.currentEquipMain();
		float equipOff = ReplayPlayerController.currentEquipOff();
		this.equipProgressMainHand = equipMain;
		this.lastEquipProgressMainHand = equipMain;
		this.equipProgressOffHand = equipOff;
		this.lastEquipProgressOffHand = equipOff;
	}

	@Inject(method = "updateHeldItems()V", at = @At("TAIL"))
	private void moment$syncHeldItemsInReplay(CallbackInfo ci) {
		moment$forceHeldItems();
	}

	@Inject(method = "renderItem(FLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/client/network/ClientPlayerEntity;I)V",
			at = @At("HEAD"))
	private void moment$ensureHeldItemsOnRender(float tickProgress, MatrixStack matrices,
			OrderedRenderCommandQueue orderedRenderCommandQueue, ClientPlayerEntity player, int light, CallbackInfo ci) {
		moment$forceHeldItems();
	}

	@ModifyVariable(
			method = "renderFirstPersonItem(Lnet/minecraft/client/network/AbstractClientPlayerEntity;FFLnet/minecraft/util/Hand;FLnet/minecraft/item/ItemStack;FLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;I)V",
			at = @At("HEAD"),
			argsOnly = true,
			ordinal = 0)
	private float moment$useReplayItemUseTickProgress(float tickProgress) {
		return ReplayPlayerController.currentItemUseTickProgress(tickProgress);
	}
}
