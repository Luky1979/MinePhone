package com.phonemod;

import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

import java.io.IOException;

/** Placeholder phone screen for phase 1: draws an empty phone frame. PhoneUi is ported in phase 3. */
public class PhoneScreen extends GuiScreen {
	static final int W = 120, H = 240;

	@Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
		drawDefaultBackground();
		int x = (width - W) / 2, y = (height - H) / 2;
		drawRect(x - 4, y - 4, x + W + 4, y + H + 4, 0xFF1C1C1E); // frame
		drawRect(x, y, x + W, y + H, 0xFF000000);                 // display
		drawRect(x + W / 2 - 20, y + 4, x + W / 2 + 20, y + 12, 0xFF1C1C1E); // notch
		drawCenteredString(fontRendererObj, "MinePhone", x + W / 2, y + H / 2 - 10, 0xFFFFFF);
		drawCenteredString(fontRendererObj, "Forge 1.8.9", x + W / 2, y + H / 2 + 4, 0x8E8E93);
		super.drawScreen(mouseX, mouseY, partialTicks);
	}

	@Override protected void keyTyped(char c, int key) throws IOException {
		if (key == PhoneMod.OPEN.getKeyCode() || key == Keyboard.KEY_ESCAPE) { mc.displayGuiScreen(null); return; }
		super.keyTyped(c, key);
	}

	@Override public boolean doesGuiPauseGame() { return false; }
}
