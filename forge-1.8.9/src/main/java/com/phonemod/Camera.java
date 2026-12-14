package com.phonemod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.nio.IntBuffer;

/**
 * FaceTime camera for 1.8.9. Instead of reading the whole window back and shrinking it on the CPU, the game picture is
 * drawn from Minecraft's main framebuffer texture into a small offscreen target of the video size, so only a few hundred
 * KB come back from the GPU. Reading the main framebuffer's texture (not "whatever is bound") also works with clients
 * such as Lunar that draw the HUD into their own framebuffer. In selfie mode the own player is drawn in front of it,
 * facing the camera with the phone held out.
 */
final class Camera {
	private static final int GL_FRAMEBUFFER_BINDING = 0x8CA6;
	private static Framebuffer target;
	private static IntBuffer pixels;

	private Camera() {}

	/** Video frame of ow x oh pixels (ARGB, top row first), or null when there is nothing to capture. Call on the render thread. */
	static int[] grab(int ow, int oh, boolean selfie) {
		Minecraft mc = Minecraft.getMinecraft();
		Framebuffer main = mc.getFramebuffer();
		if (!OpenGlHelper.isFramebufferEnabled() || main == null || main.framebufferTexture < 0) return null;
		if (target == null) { target = new Framebuffer(ow, oh, true); target.setFramebufferColor(0f, 0f, 0f, 1f); }
		else if (target.framebufferWidth != ow || target.framebufferHeight != oh) target.createBindFramebuffer(ow, oh);
		if (pixels == null || pixels.capacity() < ow * oh) pixels = BufferUtils.createIntBuffer(ow * oh);

		int prevFbo = GL11.glGetInteger(GL_FRAMEBUFFER_BINDING);
		IntBuffer vp = BufferUtils.createIntBuffer(16);
		GL11.glGetInteger(GL11.GL_VIEWPORT, vp);
		boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST), blend = GL11.glIsEnabled(GL11.GL_BLEND);
		boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
		GL11.glDisable(GL11.GL_SCISSOR_TEST);

		target.framebufferClear();
		target.bindFramebuffer(true);
		GlStateManager.matrixMode(GL11.GL_PROJECTION);
		GlStateManager.pushMatrix();
		GlStateManager.loadIdentity();
		GlStateManager.ortho(0, ow, oh, 0, 1000, 3000);
		GlStateManager.matrixMode(GL11.GL_MODELVIEW);
		GlStateManager.pushMatrix();
		GlStateManager.loadIdentity();
		GlStateManager.translate(0, 0, -2000);

		drawWorld(main, ow, oh);

		GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
		pixels.clear();
		GL11.glReadPixels(0, 0, ow, oh, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, pixels);

		GlStateManager.matrixMode(GL11.GL_PROJECTION);
		GlStateManager.popMatrix();
		GlStateManager.matrixMode(GL11.GL_MODELVIEW);
		GlStateManager.popMatrix();
		OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, prevFbo);
		GlStateManager.viewport(vp.get(0), vp.get(1), vp.get(2), vp.get(3));
		if (depth) GlStateManager.enableDepth(); else GlStateManager.disableDepth();
		if (blend) GlStateManager.enableBlend(); else GlStateManager.disableBlend();
		if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
		GlStateManager.color(1f, 1f, 1f, 1f);

		int[] out = new int[ow * oh];
		for (int y = 0; y < oh; y++) { // GL rows start at the bottom
			pixels.position((oh - 1 - y) * ow);
			pixels.get(out, y * ow, ow);
			for (int x = y * ow; x < y * ow + ow; x++) out[x] |= 0xFF000000;
		}
		return out;
	}

	private static Framebuffer copy;

	/**
	 * Copies the finished world picture (called at the end of world rendering, before the hand and the HUD) from whatever
	 * framebuffer the client draws into - Minecraft's, OptiFine's or Lunar's - by a scaled GPU blit into a small target, and
	 * reads it back. Null if the driver has no framebuffer blit.
	 */
	static int[] copyWorld(int ow, int oh) {
		org.lwjgl.opengl.ContextCapabilities caps = org.lwjgl.opengl.GLContext.getCapabilities();
		boolean gl30 = caps.OpenGL30, ext = caps.GL_EXT_framebuffer_blit;
		if (!OpenGlHelper.isFramebufferEnabled() || !(gl30 || ext)) return null;
		if (copy == null) copy = new Framebuffer(ow, oh, false);
		else if (copy.framebufferWidth != ow || copy.framebufferHeight != oh) copy.createBindFramebuffer(ow, oh);
		if (pixels == null || pixels.capacity() < ow * oh) pixels = BufferUtils.createIntBuffer(ow * oh);
		final int READ = 0x8CA8, DRAW = 0x8CA9, READ_BINDING = 0x8CAA, DRAW_BINDING = 0x8CA6;
		int prevRead = GL11.glGetInteger(READ_BINDING), prevDraw = GL11.glGetInteger(DRAW_BINDING);
		IntBuffer vp = BufferUtils.createIntBuffer(16);
		GL11.glGetInteger(GL11.GL_VIEWPORT, vp);
		int fx = vp.get(0), fy = vp.get(1), fw = vp.get(2), fh = vp.get(3);
		if (fw <= 0 || fh <= 0) return null;
		float ar = ow / (float) oh;
		int cw = Math.round(Math.min(fw, fh * ar)), ch = Math.round(cw / ar), x0 = fx + (fw - cw) / 2, y0 = fy + (fh - ch) / 2;
		boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
		GL11.glDisable(GL11.GL_SCISSOR_TEST);
		for (int i = 0; i < 8 && GL11.glGetError() != GL11.GL_NO_ERROR; i++) { /* drop older errors, so only the blit's count */ }
		try {
			bind(gl30, DRAW, copy.framebufferObject);
			if (gl30) org.lwjgl.opengl.GL30.glBlitFramebuffer(x0, y0, x0 + cw, y0 + ch, 0, 0, ow, oh, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
			else org.lwjgl.opengl.EXTFramebufferBlit.glBlitFramebufferEXT(x0, y0, x0 + cw, y0 + ch, 0, 0, ow, oh, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
			bind(gl30, READ, copy.framebufferObject);
			GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
			pixels.clear();
			GL11.glReadPixels(0, 0, ow, oh, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, pixels);
		} finally {
			bind(gl30, READ, prevRead);
			bind(gl30, DRAW, prevDraw);
			if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
		}
		if (GL11.glGetError() != GL11.GL_NO_ERROR) return null; // e.g. multisampled source: let the fallback try
		int[] out = new int[ow * oh];
		for (int y = 0; y < oh; y++) {
			pixels.position((oh - 1 - y) * ow);
			pixels.get(out, y * ow, ow);
			for (int x = y * ow; x < y * ow + ow; x++) out[x] |= 0xFF000000;
		}
		return out;
	}

	private static void bind(boolean gl30, int target, int fbo) {
		if (gl30) org.lwjgl.opengl.GL30.glBindFramebuffer(target, fbo);
		else org.lwjgl.opengl.EXTFramebufferObject.glBindFramebufferEXT(target, fbo);
	}

	/** Centered portrait crop of the game picture, bilinear-filtered down to the target size. */
	private static void drawWorld(Framebuffer main, int ow, int oh) {
		float ar = ow / (float) oh;
		float fw = main.framebufferWidth, fh = main.framebufferHeight;
		float cw = Math.min(fw, fh * ar), ch = cw / ar, x0 = (fw - cw) / 2f, y0 = (fh - ch) / 2f;
		float tw = main.framebufferTextureWidth, th = main.framebufferTextureHeight;
		float u0 = x0 / tw, u1 = (x0 + cw) / tw, vTop = (y0 + ch) / th, vBot = y0 / th;
		GlStateManager.disableDepth();
		GlStateManager.disableBlend();
		GlStateManager.disableAlpha();
		GlStateManager.disableLighting();
		GlStateManager.enableTexture2D();
		GlStateManager.color(1f, 1f, 1f, 1f);
		main.bindFramebufferTexture();
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
		Tessellator t = Tessellator.getInstance();
		WorldRenderer b = t.getWorldRenderer();
		b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
		b.pos(0, oh, 0).tex(u0, vBot).endVertex();
		b.pos(ow, oh, 0).tex(u1, vBot).endVertex();
		b.pos(ow, 0, 0).tex(u1, vTop).endVertex();
		b.pos(0, 0, 0).tex(u0, vTop).endVertex();
		t.draw();
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST); // vanilla setting
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
		main.unbindFramebufferTexture();
		GlStateManager.enableAlpha();
	}

	/** Fallback without framebuffer support: read the whole window and shrink on the CPU (slower). */
	static int[] grabSlow(int ow, int oh) {
		Minecraft mc = Minecraft.getMinecraft();
		final int w = mc.displayWidth, h = mc.displayHeight;
		IntBuffer buf = BufferUtils.createIntBuffer(w * h);
		GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
		GL11.glReadPixels(0, 0, w, h, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, buf);
		int[] px = new int[w * h];
		buf.get(px);
		float ar = ow / (float) oh;
		float cw = Math.min(w, h * ar), ch = cw / ar, x0 = (w - cw) / 2f, y0 = (h - ch) / 2f, dx = cw / ow, dy = ch / oh;
		int[] out = new int[ow * oh];
		for (int y = 0; y < oh; y++) for (int x = 0; x < ow; x++) {
			int sx = Math.min(w - 1, (int) (x0 + (x + 0.5f) * dx)), sy = Math.min(h - 1, (int) (y0 + (y + 0.5f) * dy));
			out[y * ow + x] = px[(h - 1 - sy) * w + sx] | 0xFF000000;
		}
		return out;
	}

	static boolean canSelfie() {
		EntityPlayerSP p = Minecraft.getMinecraft().thePlayer;
		return p != null && OpenGlHelper.isFramebufferEnabled();
	}

	static void lighting(boolean on) { if (on) RenderHelper.enableStandardItemLighting(); else RenderHelper.disableStandardItemLighting(); }
}
