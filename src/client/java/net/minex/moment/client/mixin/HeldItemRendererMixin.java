package net.minex.moment.client.mixin;

//? if >=26.3 {
/*import net.minecraft.client.Minecraft;
import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minex.moment.client.replay.ReplayManager;
import net.minex.moment.client.replay.ReplayPlayerController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Keeps 1st-person held items and hand raised and synced to the recorded hotbar slot during replay.
@Mixin(FirstPersonHandsAndItems.class)
public class HeldItemRendererMixin {
	@Shadow private ItemStack mainHandItem;
	@Shadow private ItemStack offHandItem;
	@Shadow private float mainHandHeight;
	@Shadow private float oMainHandHeight;
	@Shadow private float offHandHeight;
	@Shadow private float oOffHandHeight;

	@Inject(method = "tick(Lnet/minecraft/client/player/LocalPlayer;)V", at = @At("TAIL"))
	private void moment$syncHeldItemsInReplay(LocalPlayer player, CallbackInfo ci) {
		Minecraft minecraft = Minecraft.getInstance();
		if (!ReplayManager.isActive() || minecraft == null || minecraft.player == null || player != minecraft.player) {
			return;
		}
		this.mainHandItem = minecraft.player.getMainHandItem();
		this.offHandItem = minecraft.player.getOffhandItem();
		float equipMain = ReplayPlayerController.currentEquipMain();
		float equipOff = ReplayPlayerController.currentEquipOff();
		this.mainHandHeight = equipMain;
		this.oMainHandHeight = equipMain;
		this.offHandHeight = equipOff;
		this.oOffHandHeight = equipOff;
	}
}*/
//? } else {
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.item.ItemStack;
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
@Mixin(ItemInHandRenderer.class)
public class HeldItemRendererMixin {
	@Shadow @Final private Minecraft minecraft;
	@Shadow private ItemStack mainHandItem;
	@Shadow private ItemStack offHandItem;
	@Shadow private float mainHandHeight;
	@Shadow private float oMainHandHeight;
	@Shadow private float offHandHeight;
	@Shadow private float oOffHandHeight;

	@Unique
	private void moment$forceHeldItems() {
		if (!ReplayManager.isActive() || minecraft.player == null) {
			return;
		}
		this.mainHandItem = minecraft.player.getMainHandItem();
		this.offHandItem = minecraft.player.getOffhandItem();
		float equipMain = ReplayPlayerController.currentEquipMain();
		float equipOff = ReplayPlayerController.currentEquipOff();
		this.mainHandHeight = equipMain;
		this.oMainHandHeight = equipMain;
		this.offHandHeight = equipOff;
		this.oOffHandHeight = equipOff;
	}

	@Inject(method = "tick()V", at = @At("TAIL"))
	private void moment$syncHeldItemsInReplay(CallbackInfo ci) {
		moment$forceHeldItems();
	}

	//? if >=26.2 {
	/*@Inject(method = "submitHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/player/LocalPlayer;I)V",
			at = @At("HEAD"))
	private void moment$ensureHeldItemsOnRender(float tickProgress, PoseStack matrices,
			SubmitNodeCollector orderedRenderCommandQueue, LocalPlayer player, int light, CallbackInfo ci) {
		moment$forceHeldItems();
	}

	@ModifyVariable(
			method = "submitArmWithItem(Lnet/minecraft/client/player/AbstractClientPlayer;FFLnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
			at = @At("HEAD"),
			argsOnly = true,
			ordinal = 0)
	private float moment$useReplayItemUseTickProgress(float tickProgress) {
		return ReplayPlayerController.currentItemUseTickProgress(tickProgress);
	}*/
	//? } else {
	@Inject(method = "renderHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/player/LocalPlayer;I)V",
			at = @At("HEAD"))
	private void moment$ensureHeldItemsOnRender(float tickProgress, PoseStack matrices,
			SubmitNodeCollector orderedRenderCommandQueue, LocalPlayer player, int light, CallbackInfo ci) {
		moment$forceHeldItems();
	}

	@ModifyVariable(
			method = "renderArmWithItem(Lnet/minecraft/client/player/AbstractClientPlayer;FFLnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
			at = @At("HEAD"),
			argsOnly = true,
			ordinal = 0)
	private float moment$useReplayItemUseTickProgress(float tickProgress) {
		return ReplayPlayerController.currentItemUseTickProgress(tickProgress);
	}
	//? }
}
//? }
