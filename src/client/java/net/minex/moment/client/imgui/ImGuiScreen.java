package net.minex.moment.client.imgui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

public abstract class ImGuiScreen extends Screen {
	protected ImGuiScreen(Text title) {
		super(title);
	}

	public abstract void buildImGui(MinecraftClient client);

	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		// Actual UI renders at native framebuffer resolution inside ImGuiBackend.renderFrame.
	}

	@Override
	public boolean shouldPause() {
		return false;
	}
}
