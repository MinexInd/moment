package net.minex.moment.client.mixin;

import net.minecraft.client.DeltaTracker;
//? if >=26.2 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;*/
//? } else if >=26.1 {
/*import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;*/
//? } else {
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
//? }
//? if >=1.21.11 {
import net.minecraft.util.Util;
//? } else {
/*import net.minecraft.Util;*/
//? }
import net.minecraft.world.item.ItemStack;
import net.minex.moment.client.replay.EnvironmentOverride.HudElement;
import net.minex.moment.client.replay.InGameHudReplayState;
import net.minex.moment.client.replay.ReplayCameraController;
import net.minex.moment.client.replay.ReplayManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

//? if >=26.2 {
/*@Mixin(Hud.class)*/
//? } else {
@Mixin(Gui.class)
//? }
public class InGameHudMixin implements InGameHudReplayState {
	@Shadow
	private int tickCount;
	@Shadow
	private int toolHighlightTimer;
	@Shadow
	private ItemStack lastToolHighlight;
	@Shadow
	private int lastHealth;
	@Shadow
	private int displayHealth;
	@Shadow
	private long lastHealthTime;
	@Shadow
	private long healthBlinkTime;
	@Shadow
	private int overlayMessageTime;

	@Override
	public void moment$resetReplayHudState() {
		this.toolHighlightTimer = 0;
		this.lastToolHighlight = ItemStack.EMPTY;
		this.lastHealth = 0;
		this.displayHealth = 0;
		// start past the 1s threshold so the first frame snaps cleanly without a damage flash
		this.lastHealthTime = (long) this.tickCount * 50L - 2000L;
		this.healthBlinkTime = 0L;
		this.overlayMessageTime = 0;
	}

	//? if >=26.4 {
	/*@Redirect(
			method = "tickPlayerHealth()V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getMillis()J")
	)
	private long moment$replayHealthClockMs() {
		if (ReplayManager.isActive()) {
			return (long) this.tickCount * 50L;
		}
		return Util.getMillis();
	}

	@Inject(method = "extractHotbarAndDecorations(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideMainHud(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractCrosshair(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideCrosshair(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractCameraOverlays(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideMiscOverlays(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractEffects(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideStatusEffects(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideScoreboard(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.SCOREBOARD)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractBossOverlay(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideBossBar(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.BOSS_BAR)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractChat(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideChat(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.CHAT)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractOverlayMessage(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideOverlayMessage(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractTitle(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideTitleAndSubtitle(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractSleepOverlay(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideSleepOverlay(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Redirect(
			method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V")
	)
	private void moment$hidePlayerList(net.minecraft.client.gui.components.PlayerTabOverlay tabList, GuiGraphicsExtractor context) {
		if (!ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			tabList.extractRenderState(context);
		}
	}*/
	//? } else if >=26.1 {
	/*@Redirect(
			method = "extractPlayerHealth(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getMillis()J")
	)
	private long moment$replayHealthClockMs() {
		if (ReplayManager.isActive()) {
			return (long) this.tickCount * 50L;
		}
		return Util.getMillis();
	}

	@Inject(method = "extractHotbarAndDecorations(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideMainHud(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractCrosshair(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideCrosshair(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractCameraOverlays(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideMiscOverlays(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractEffects(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideStatusEffects(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideScoreboard(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.SCOREBOARD)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractBossOverlay(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideBossBar(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.BOSS_BAR)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractChat(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideChat(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.CHAT)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractOverlayMessage(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideOverlayMessage(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractTitle(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideTitleAndSubtitle(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractSleepOverlay(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideSleepOverlay(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractTabList(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hidePlayerList(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}*/
	//? } else {
	@Redirect(
			method = "renderPlayerHealth(Lnet/minecraft/client/gui/GuiGraphics;)V",
			//? if >=1.21.11 {
			at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getMillis()J")
			//? } else {
			/*at = @At(value = "INVOKE", target = "Lnet/minecraft/Util;getMillis()J")*/
			//? }
	)
	private long moment$replayHealthClockMs() {
		if (ReplayManager.isActive()) {
			return (long) this.tickCount * 50L;
		}
		return Util.getMillis();
	}
	@Inject(method = "renderHotbarAndDecorations(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideMainHud(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderCrosshair(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideCrosshair(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderCameraOverlays(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideMiscOverlays(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderEffects(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideStatusEffects(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideScoreboard(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.SCOREBOARD)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderBossOverlay(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideBossBar(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.BOSS_BAR)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderChat(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideChat(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.CHAT)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderOverlayMessage(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideOverlayMessage(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderTitle(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideTitleAndSubtitle(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderSleepOverlay(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideSleepOverlay(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderTabList(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hidePlayerList(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}
	//? }
}
