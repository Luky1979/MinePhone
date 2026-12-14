package com.phonemod;

import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;

/**
 * Docked phone with a real 3D tilt on 1.8.9: the flat phone UI is drawn under a yaw/pitch/roll rotation plus a small
 * perspective matrix (w = 1 - z/d), straight into the fixed-function matrix stack. Depth testing is off while it draws,
 * so the coplanar UI layers keep their painter's order instead of z-fighting.
 * Opacity is not applied yet (it needs an offscreen framebuffer).
 */
public final class Phone3D {
	private static final FloatBuffer PERSP = BufferUtils.createFloatBuffer(16);

	private Phone3D() {}

	/** Scale at which the phone fills the window height (base for the size slider). */
	public static float fitScale(GuiGraphics g) { return (g.guiHeight() - 12f) / PhoneUi.H; }

	/** cx/cy: center on screen in GUI units; scale: phone scale; angles in degrees; alpha 0..1 (ignored for now). */
	public static void draw(GuiGraphics g, float cx, float cy, float scale, float yaw, float pitch, float roll, float alpha) {
		float dist = Math.max(g.guiWidth(), g.guiHeight()) * 1.4f + 300f; // camera distance for the perspective
		PERSP.clear();
		PERSP.put(new float[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, -1f / dist, 0, 0, 0, 1}).flip(); // column-major
		boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
		GlStateManager.disableDepth();
		GlStateManager.pushMatrix();
		GlStateManager.translate(cx, cy, 0);
		GL11.glMultMatrix(PERSP);
		GlStateManager.rotate(yaw, 0, 1, 0);
		GlStateManager.rotate(pitch, 1, 0, 0);
		GlStateManager.rotate(roll, 0, 0, 1);
		GlStateManager.translate(-PhoneUi.W * scale / 2f, -PhoneUi.H * scale / 2f, 0);
		PhoneUi.render(g, 0, 0, scale, false);
		GlStateManager.popMatrix();
		if (depth) GlStateManager.enableDepth();
	}
}
