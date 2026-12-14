package com.phonemod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;

/**
 * Docked phone with a real 3D tilt on 1.8.9. Like the Fabric version, the phone is first drawn flat into an offscreen
 * framebuffer and that picture is then laid onto the screen with yaw/pitch/roll and a perspective matrix (w = 1 - z/d).
 * Drawing flat first keeps clipping (video, scroll areas) and the z-lift of the status bar correct, and allows opacity.
 * Without framebuffer support the phone is drawn directly with an orthographic tilt instead.
 */
public final class Phone3D {
	private static final FloatBuffer PERSP = BufferUtils.createFloatBuffer(16);
	private static Framebuffer rt;

	private Phone3D() {}

	/** Scale at which the phone fills the window height (base for the size slider). */
	public static float fitScale(GuiGraphics g) { return (g.guiHeight() - 12f) / PhoneUi.H; }

	/** cx/cy: center on screen in GUI units; scale: phone scale; angles in degrees; alpha 0..1. */
	public static void draw(GuiGraphics g, float cx, float cy, float scale, float yaw, float pitch, float roll, float alpha) {
		if (!OpenGlHelper.isFramebufferEnabled()) { drawDirect(g, cx, cy, scale, yaw, pitch, roll); return; }
		Minecraft mc = Minecraft.getMinecraft();
		// The phone is drawn into a target of its own, with its own projection: independent of the window, the GUI scale
		// and of mods that change the HUD projection (Patcher and the like), which shifted and zoomed the old full-screen copy.
		final int[] in = PhoneUi.insets();
		final int bezU = in[0], bezV = in[1], uw = PhoneUi.W + 2 * bezU, uh = PhoneUi.H + 2 * bezV;
		float k = Math.max(1f, Math.min(4f, scale * new net.minecraft.client.gui.ScaledResolution(mc).getScaleFactor())); // screen pixels per phone unit
		int pw = (int) Math.ceil(uw * k), ph = (int) Math.ceil(uh * k);
		if (rt == null) { rt = new Framebuffer(pw, ph, true); rt.setFramebufferFilter(GL11.GL_LINEAR); rt.setFramebufferColor(0f, 0f, 0f, 0f); }
		else if (rt.framebufferWidth != pw || rt.framebufferHeight != ph) rt.createBindFramebuffer(pw, ph);

		int prevFbo = GL11.glGetInteger(0x8CA6); // GL_FRAMEBUFFER_BINDING: may be a client's own HUD framebuffer (e.g. Lunar)
		java.nio.IntBuffer vp = BufferUtils.createIntBuffer(16);
		GL11.glGetInteger(GL11.GL_VIEWPORT, vp);
		boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
		GL11.glDisable(GL11.GL_SCISSOR_TEST);
		rt.framebufferClear();
		rt.bindFramebuffer(true);
		GlStateManager.matrixMode(GL11.GL_PROJECTION);
		GlStateManager.pushMatrix();
		GlStateManager.loadIdentity();
		GlStateManager.ortho(0, uw, uh, 0, 1000, 3000);
		GlStateManager.matrixMode(GL11.GL_MODELVIEW);
		GlStateManager.pushMatrix();
		GlStateManager.loadIdentity();
		GlStateManager.translate(0, 0, -2000);
		GlStateManager.enableDepth();
		// text and everything else must accumulate alpha too, or transparent pixels punch holes into the picture
		GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		PhoneUi.render(new GuiGraphics(uw, uh, pw / (float) uw, ph), bezU, bezV, 1f, false);
		GL11.glDisable(GL11.GL_SCISSOR_TEST);
		GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
		GlStateManager.matrixMode(GL11.GL_PROJECTION);
		GlStateManager.popMatrix();
		GlStateManager.matrixMode(GL11.GL_MODELVIEW);
		GlStateManager.popMatrix();
		OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, prevFbo);
		GlStateManager.viewport(vp.get(0), vp.get(1), vp.get(2), vp.get(3));
		if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);

		float w = uw * scale, h = uh * scale;
		float u0 = 0, u1 = pw / (float) rt.framebufferTextureWidth;
		float v0 = ph / (float) rt.framebufferTextureHeight, v1 = 0; // texture rows count from the bottom

		boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
		GlStateManager.disableDepth();
		GlStateManager.pushMatrix();
		tilt(g, cx, cy, yaw, pitch, roll);
		rt.bindFramebufferTexture();
		GlStateManager.enableTexture2D();
		GlStateManager.enableBlend();
		GlStateManager.disableAlpha();
		GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, GL11.GL_ONE_MINUS_SRC_ALPHA);
		GlStateManager.color(1f, 1f, 1f, Math.max(0f, Math.min(1f, alpha)));
		Tessellator t = Tessellator.getInstance();
		WorldRenderer b = t.getWorldRenderer();
		b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
		b.pos(-w / 2, h / 2, 0).tex(u0, v1).endVertex();
		b.pos(w / 2, h / 2, 0).tex(u1, v1).endVertex();
		b.pos(w / 2, -h / 2, 0).tex(u1, v0).endVertex();
		b.pos(-w / 2, -h / 2, 0).tex(u0, v0).endVertex();
		t.draw();
		rt.unbindFramebufferTexture();
		GlStateManager.color(1f, 1f, 1f, 1f);
		GlStateManager.enableAlpha();
		GlStateManager.popMatrix();
		if (depth) GlStateManager.enableDepth();
	}

	/** Moves to (cx, cy) and applies perspective + rotation; geometry is then drawn centered on the origin. */
	private static void tilt(GuiGraphics g, float cx, float cy, float yaw, float pitch, float roll) {
		float dist = Math.max(g.guiWidth(), g.guiHeight()) * 1.4f + 300f; // camera distance for the perspective
		PERSP.clear();
		PERSP.put(new float[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, -1f / dist, 0, 0, 0, 1}).flip(); // column-major
		GlStateManager.translate(cx, cy, 0);
		GL11.glMultMatrix(PERSP);
		GlStateManager.rotate(yaw, 0, 1, 0);
		GlStateManager.rotate(pitch, 1, 0, 0);
		GlStateManager.rotate(roll, 0, 0, 1);
	}

	/** Fallback without framebuffers: orthographic tilt, no opacity. */
	private static void drawDirect(GuiGraphics g, float cx, float cy, float scale, float yaw, float pitch, float roll) {
		boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
		GlStateManager.disableDepth();
		GlStateManager.pushMatrix();
		GlStateManager.translate(cx, cy, 0);
		GlStateManager.rotate(yaw, 0, 1, 0);
		GlStateManager.rotate(pitch, 1, 0, 0);
		GlStateManager.rotate(roll, 0, 0, 1);
		GlStateManager.translate(-PhoneUi.W * scale / 2f, -PhoneUi.H * scale / 2f, 0);
		PhoneUi.render(g, 0, 0, scale, false);
		GlStateManager.popMatrix();
		if (depth) GlStateManager.enableDepth();
	}
}
