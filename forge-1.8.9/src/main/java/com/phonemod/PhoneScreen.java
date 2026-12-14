package com.phonemod;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.List;

/** Placeholder phone screen for phase 2: shows the relay connection and who is online. PhoneUi is ported in phase 3. */
public class PhoneScreen extends GuiScreen {
	static final int W = 140, H = 240;
	private int ticks;

	@Override public void initGui() {
		buttonList.clear();
		int x = (width - W) / 2, y = (height - H) / 2;
		buttonList.add(new GuiButton(0, x + 10, y + H - 28, W - 20, 20, ""));
		if (Relay.state == Relay.S.OFF && PhoneConfig.I.autoConnect) Relay.start();
	}

	@Override public void updateScreen() {
		buttonList.get(0).displayString = Relay.state == Relay.S.OFF ? "Connect" : "Reconnect";
		if (++ticks % 100 == 0) Relay.refreshUsers();
	}

	@Override protected void actionPerformed(GuiButton b) {
		if (b.id == 0) Relay.restart();
	}

	@Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
		drawDefaultBackground();
		int x = (width - W) / 2, y = (height - H) / 2, cx = x + W / 2;
		drawRect(x - 4, y - 4, x + W + 4, y + H + 4, 0xFF1C1C1E); // frame
		drawRect(x, y, x + W, y + H, 0xFF000000);                 // display
		drawRect(cx - 20, y + 4, cx + 20, y + 12, 0xFF1C1C1E);    // notch

		int ty = y + 22;
		drawCenteredString(fontRendererObj, "MinePhone", cx, ty, 0xFFFFFF);
		ty += 14;
		String st; int col;
		switch (Relay.state) {
			case ONLINE: st = "Online"; col = 0x30D158; break;
			case CONNECTING: st = "Connecting..."; col = 0xFFD60A; break;
			default: st = "Offline"; col = 0xFF453A;
		}
		drawCenteredString(fontRendererObj, st, cx, ty, col);
		ty += 12;
		if (!Relay.myNumber.isEmpty()) { drawCenteredString(fontRendererObj, "My number: " + Relay.myNumber, cx, ty, 0xFFFFFF); ty += 12; }
		if (!Relay.lastError.isEmpty()) {
			for (String l : fontRendererObj.listFormattedStringToWidth(Relay.lastError, W - 12)) { drawCenteredString(fontRendererObj, l, cx, ty, 0xFF453A); ty += 10; }
		}
		ty += 6;
		List<Relay.User> us = Relay.users;
		drawString(fontRendererObj, "Online (" + us.size() + ")", x + 8, ty, 0x8E8E93);
		ty += 12;
		for (Relay.User u : us) {
			if (ty > y + H - 44) { drawString(fontRendererObj, "...", x + 8, ty, 0x8E8E93); break; }
			drawString(fontRendererObj, u.name(), x + 8, ty, 0xFFFFFF);
			String n = u.number();
			drawString(fontRendererObj, n, x + W - 8 - fontRendererObj.getStringWidth(n), ty, 0x8E8E93);
			ty += 11;
		}
		super.drawScreen(mouseX, mouseY, partialTicks);
	}

	@Override protected void keyTyped(char c, int key) throws IOException {
		if (key == PhoneMod.OPEN.getKeyCode() || key == Keyboard.KEY_ESCAPE) { mc.displayGuiScreen(null); return; }
		super.keyTyped(c, key);
	}

	@Override public boolean doesGuiPauseGame() { return false; }
}
