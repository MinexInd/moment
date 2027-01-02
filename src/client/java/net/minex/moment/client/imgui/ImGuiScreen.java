package net.minex.moment.client.imgui;

import net.minecraft.client.Minecraft;
//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;*/
//? } else {
import net.minecraft.client.gui.GuiGraphics;
//? }
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public abstract class ImGuiScreen extends Screen {
	protected ImGuiScreen(Component title) {
		super(title);
	}

	public abstract void buildImGui(Minecraft client);

	//? if >=26.4 {
	/*@Override
	public void extractBackground(GuiGraphicsExtractor context) {
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor context) {
		String reason = ImGuiBackend.unsupportedReason();
		if (reason != null) {
			context.fill(0, 0, this.width, this.height, 0xCC121216);
			int midY = this.height / 2;
			context.centeredText(this.font, "Moment Studio UI failed to initialize.", this.width / 2, midY - 12, 0xFFEAECEF);
			context.centeredText(this.font, reason + " Press Esc to close.", this.width / 2, midY + 4, 0xFFA1A6B3);
		}
	}*/
	//? } else if >=26.1 {
	/*@Override
	public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float deltaTicks) {
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float deltaTicks) {
	}*/
	//? } else {
	@Override
	public void renderBackground(GuiGraphics context, int mouseX, int mouseY, float deltaTicks) {
	}

	@Override
	public void render(GuiGraphics context, int mouseX, int mouseY, float deltaTicks) {
		// Actual UI renders at native framebuffer resolution inside ImGuiBackend.renderFrame.
	}
	//? }

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
