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
		int pw = mc.displayWidth, ph = mc.displayHeight;
		if (rt == null) { rt = new Framebuffer(pw, ph, true); rt.setFramebufferFilter(GL11.GL_LINEAR); rt.setFramebufferColor(0f, 0f, 0f, 0f); }
		else if (rt.framebufferWidth != pw || rt.framebufferHeight != ph) rt.createBindFramebuffer(pw, ph);

		int gw = g.guiWidth(), gh = g.guiHeight();
		float fx = (gw - PhoneUi.W * scale) / 2f, fy = (gh - PhoneUi.H * scale) / 2f; // flat position in the offscreen picture

		VideoFeed.beforePhoneDraw(); // grab the camera picture from the game image before the offscreen target is bound
		int prevFbo = GL11.glGetInteger(0x8CA6); // GL_FRAMEBUFFER_BINDING: may be a client's own HUD framebuffer (e.g. Lunar)
		java.nio.IntBuffer vp = BufferUtils.createIntBuffer(16);
		GL11.glGetInteger(GL11.GL_VIEWPORT, vp);
		rt.framebufferClear();
		rt.bindFramebuffer(true);
		GlStateManager.enableDepth();
		// text and everything else must accumulate alpha too, or transparent pixels punch holes into the picture
		GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		PhoneUi.render(g, fx, fy, scale, false);
		GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
		OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, prevFbo);
		GlStateManager.viewport(vp.get(0), vp.get(1), vp.get(2), vp.get(3));

		float bez = 6 * scale, w = PhoneUi.W * scale + 2 * bez, h = PhoneUi.H * scale + 2 * bez;
		float x0 = fx - bez, y0 = fy - bez;
		float su = rt.framebufferWidth / (float) rt.framebufferTextureWidth / gw, sv = rt.framebufferHeight / (float) rt.framebufferTextureHeight / gh;
		float u0 = x0 * su, u1 = (x0 + w) * su;
		float v0 = (gh - y0) * sv, v1 = (gh - y0 - h) * sv; // texture rows count from the bottom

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
