package com.phonemod;

import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;

/** Interactive phone window; the world keeps running behind it. */
public class PhoneScreen extends GuiScreen {
	private long openedAt;
	private boolean down;

	@Override public void initGui() {
		openedAt = System.currentTimeMillis();
		Keyboard.enableRepeatEvents(true);
	}

	@Override public void onGuiClosed() {
		Keyboard.enableRepeatEvents(false);
		PhoneUi.mouseDown = false;
		PhoneConfig.save();
	}

	@Override public boolean doesGuiPauseGame() { return false; }

	/** Mouse position in GUI units with sub-pixel precision (GuiScreen only passes whole GUI pixels). */
	private double mx() { return Mouse.getX() * width / (double) mc.displayWidth; }
	private double my() { return height - Mouse.getY() * height / (double) mc.displayHeight - 1; }

	@Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
		float s = Math.min(2f, (height - 16) / (float) PhoneUi.H);
		float rise = (1 - PhoneUi.ease((System.currentTimeMillis() - openedAt) / 320f)) * height * 0.5f; // phone slides up
		PhoneUi.mouseX = mx(); PhoneUi.mouseY = my();
		GuiGraphics g = new GuiGraphics();
		PhoneUi.render(g, (width - PhoneUi.W * s) / 2, (height - PhoneUi.H * s) / 2 + rise, s, true);
	}

	@Override protected void mouseClicked(int x, int y, int b) throws IOException {
		PhoneUi.mouseDown = true;
		down = true;
		if (b == 0) PhoneUi.click(mx(), my());
	}

	@Override protected void mouseClickMove(int x, int y, int b, long since) {
		if (down) PhoneUi.drag(mx(), my());
	}

	@Override protected void mouseReleased(int x, int y, int state) {
		PhoneUi.mouseDown = false;
		down = false;
		PhoneConfig.save();
	}

	@Override public void handleMouseInput() throws IOException {
		super.handleMouseInput();
		int wheel = Mouse.getEventDWheel();
		if (wheel != 0) PhoneUi.scroll(Math.signum(wheel));
	}

	@Override protected void keyTyped(char c, int key) throws IOException {
		if (key == Keyboard.KEY_BACK && PhoneUi.backspace()) return;
		if ((key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) && PhoneUi.enter()) return;
		if (key == Keyboard.KEY_ESCAPE) {
			if (PhoneUi.editing) { PhoneUi.editing = false; return; }
			mc.displayGuiScreen(null);
			return;
		}
		boolean typing = PhoneUi.editing || (PhoneUi.page == PhoneUi.Page.PHONE && PhoneUi.keypad);
		if (!typing && key == PhoneMod.OPEN.getKeyCode()) { mc.displayGuiScreen(null); return; }
		if (!typing && key == PhoneMod.DOCK.getKeyCode()) { PhoneConfig.I.docked = true; PhoneConfig.save(); mc.displayGuiScreen(null); return; }
		if (!typing && key == PhoneMod.MUTE.getKeyCode()) { if (CallManager.phase == CallManager.Phase.ACTIVE) CallManager.muted = !CallManager.muted; return; }
		if (!typing && key == PhoneMod.ANSWER.getKeyCode()) { CallManager.accept(); return; }
		if (!typing && key == PhoneMod.DECLINE.getKeyCode()) { CallManager.hangup(); return; }
		PhoneUi.charTyped(c);
	}
}
