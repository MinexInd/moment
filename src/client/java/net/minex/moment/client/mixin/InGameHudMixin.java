package net.minex.moment.client.mixin;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Util;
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

@Mixin(InGameHud.class)
public class InGameHudMixin implements InGameHudReplayState {
	@Shadow
	private int ticks;
	@Shadow
	private int heldItemTooltipFade;
	@Shadow
	private ItemStack currentStack;
	@Shadow
	private int lastHealthValue;
	@Shadow
	private int renderHealthValue;
	@Shadow
	private long lastHealthCheckTime;
	@Shadow
	private long heartJumpEndTick;
	@Shadow
	private int overlayRemaining;

	@Override
	public void moment$resetReplayHudState() {
		this.heldItemTooltipFade = 0;
		this.currentStack = ItemStack.EMPTY;
		this.lastHealthValue = 0;
		this.renderHealthValue = 0;
		// start past the 1s threshold so the first frame snaps cleanly without a damage flash
		this.lastHealthCheckTime = (long) this.ticks * 50L - 2000L;
		this.heartJumpEndTick = 0L;
		this.overlayRemaining = 0;
	}

	@Redirect(
			method = "renderStatusBars(Lnet/minecraft/client/gui/DrawContext;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getMeasuringTimeMs()J")
	)
	private long moment$replayHealthClockMs() {
		if (ReplayManager.isActive()) {
			return (long) this.ticks * 50L;
		}
		return Util.getMeasuringTimeMs();
	}
	@Inject(method = "renderMainHud(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideMainHud(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderCrosshair(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideCrosshair(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderMiscOverlays(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideMiscOverlays(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderStatusEffectOverlay(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideStatusEffects(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderScoreboardSidebar(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideScoreboard(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.SCOREBOARD)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderBossBarHud(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideBossBar(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.BOSS_BAR)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderChat(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideChat(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.CHAT)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderOverlayMessage(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideOverlayMessage(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderTitleAndSubtitle(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideTitleAndSubtitle(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderSleepOverlay(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hideSleepOverlay(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderPlayerList(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @At("HEAD"), cancellable = true)
	private void moment$hidePlayerList(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
		if (ReplayCameraController.shouldHideHudElement(HudElement.MAIN)) {
			ci.cancel();
		}
	}
}
