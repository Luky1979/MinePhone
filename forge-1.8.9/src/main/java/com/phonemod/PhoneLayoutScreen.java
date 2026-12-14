package com.phonemod;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.client.config.GuiSlider;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.function.IntConsumer;

/** Vanilla-style UI to place the docked phone: drag = move, right-drag = rotate (3D), middle-drag / Q,E = roll, wheel = size. */
public class PhoneLayoutScreen extends GuiScreen {
	private static final int RESET = 100, DONE = 101;
	private int lastX, lastY;
	private boolean dragging;

	@Override public boolean doesGuiPauseGame() { return false; }

	@Override public void initGui() {
		buttonList.clear();
		final PhoneConfig c = PhoneConfig.I;
		int w = 82, gap = 4, x = (width - (5 * w + 4 * gap)) / 2, y = height - 52;
		buttonList.add(slider(0, x, y, w, "Size", 20, 100, c.dockScale, v -> c.dockScale = v));
		buttonList.add(slider(1, x + (w + gap), y, w, "Yaw", -80, 80, c.dockYaw, v -> c.dockYaw = v));
		buttonList.add(slider(2, x + 2 * (w + gap), y, w, "Pitch", -60, 60, c.dockPitch, v -> c.dockPitch = v));
		buttonList.add(slider(3, x + 3 * (w + gap), y, w, "Roll", -90, 90, c.dockRoll, v -> c.dockRoll = v));
		buttonList.add(slider(4, x + 4 * (w + gap), y, w, "Opacity", 20, 100, c.dockOpacity, v -> c.dockOpacity = v));
		buttonList.add(new GuiButton(RESET, width / 2 - 104, height - 28, 100, 20, "Reset"));
		buttonList.add(new GuiButton(DONE, width / 2 + 4, height - 28, 100, 20, "Done"));
	}

	private static GuiSlider slider(int id, int x, int y, int w, String name, int min, int max, int cur, final IntConsumer set) {
		return new GuiSlider(id, x, y, w, 20, name + ": ", "", min, max, cur, false, true, s -> set.accept(s.getValueInt()));
	}

	@Override protected void actionPerformed(GuiButton b) {
		PhoneConfig c = PhoneConfig.I;
		if (b.id == RESET) {
			PhoneConfig d = new PhoneConfig();
			c.dockX = d.dockX; c.dockY = d.dockY; c.dockScale = d.dockScale; c.dockYaw = d.dockYaw; c.dockPitch = d.dockPitch; c.dockRoll = d.dockRoll; c.dockOpacity = d.dockOpacity;
			initGui();
		} else if (b.id == DONE) mc.displayGuiScreen(null);
	}

	@Override public void drawScreen(int mx, int my, float delta) {
		// the docked phone itself is drawn by the HUD overlay (PhoneUi.renderHud), which also runs under screens
		super.drawScreen(mx, my, delta);
		drawCenteredString(fontRendererObj, "Drag: move   Right-drag: rotate   Middle-drag / Q,E: roll   Wheel: size", width / 2, height - 70, 0xFFFFFFFF);
	}

	@Override protected void mouseClicked(int x, int y, int b) throws IOException {
		super.mouseClicked(x, y, b);
		dragging = true;
		for (GuiButton btn : buttonList) if (btn.isMouseOver()) dragging = false;
		lastX = x; lastY = y;
	}

	@Override protected void mouseClickMove(int x, int y, int b, long since) {
		super.mouseClickMove(x, y, b, since);
		if (!dragging) return;
		PhoneConfig c = PhoneConfig.I;
		int dx = x - lastX, dy = y - lastY;
		lastX = x; lastY = y;
		if (b == 0) { c.dockX = clamp(c.dockX + dx / (float) width, -0.3f, 1.3f); c.dockY = clamp(c.dockY + dy / (float) height, -0.3f, 1.3f); }
		else if (b == 1) { c.dockYaw = Math.round(clamp(c.dockYaw + dx * 0.5f, -80, 80)); c.dockPitch = Math.round(clamp(c.dockPitch - dy * 0.5f, -60, 60)); }
		else if (b == 2) c.dockRoll = Math.round(clamp(c.dockRoll + dx * 0.5f, -90, 90));
	}

	@Override protected void mouseReleased(int x, int y, int state) {
		super.mouseReleased(x, y, state);
		if (dragging) initGui(); // refresh slider positions
		dragging = false;
	}

	@Override public void handleMouseInput() throws IOException {
		super.handleMouseInput();
		int wheel = Mouse.getEventDWheel();
		if (wheel != 0) { PhoneConfig.I.dockScale = Math.round(clamp(PhoneConfig.I.dockScale + Math.signum(wheel) * 3, 20, 100)); initGui(); }
	}

	@Override protected void keyTyped(char ch, int key) throws IOException {
		if (key == Keyboard.KEY_Q) { PhoneConfig.I.dockRoll = Math.round(clamp(PhoneConfig.I.dockRoll - 3, -90, 90)); initGui(); return; }
		if (key == Keyboard.KEY_E) { PhoneConfig.I.dockRoll = Math.round(clamp(PhoneConfig.I.dockRoll + 3, -90, 90)); initGui(); return; }
		super.keyTyped(ch, key);
	}

	@Override public void onGuiClosed() { PhoneConfig.save(); }

	private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
}
