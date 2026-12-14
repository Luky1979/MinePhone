package com.phonemod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Small stand-in for the modern GuiGraphics on Minecraft 1.8.9 (fixed-function OpenGL), so the shared phone UI code keeps
 * its shape. One instance per frame; holds the GUI size and a scissor stack.
 */
public final class GuiGraphics {
	private final int guiW, guiH;
	/** Pixels per GUI unit and the height of the render target in pixels (for scissor rectangles). */
	private final float scaleFactor;
	private final int targetH;
	private final Deque<int[]> scissors = new ArrayDeque<int[]>();

	public GuiGraphics() {
		Minecraft mc = Minecraft.getMinecraft();
		ScaledResolution sr = new ScaledResolution(mc);
		guiW = sr.getScaledWidth();
		guiH = sr.getScaledHeight();
		scaleFactor = sr.getScaleFactor();
		targetH = mc.displayHeight;
	}

	/** For drawing into an offscreen target of w x h units at pxPerUnit pixels per unit (its own projection, not the screen's). */
	GuiGraphics(int w, int h, float pxPerUnit, int targetPixelsH) {
		guiW = w; guiH = h; scaleFactor = pxPerUnit; targetH = targetPixelsH;
	}

	public int guiWidth() { return guiW; }
	public int guiHeight() { return guiH; }

	/** Solid rectangle; color is ARGB. */
	public void fill(int x1, int y1, int x2, int y2, int c) { fillGradient(x1, y1, x2, y2, c, c); }

	/** Vertical gradient from c1 (top) to c2 (bottom). */
	public void fillGradient(int x1, int y1, int x2, int y2, int c1, int c2) {
		if (x1 > x2) { int t = x1; x1 = x2; x2 = t; }
		if (y1 > y2) { int t = y1; y1 = y2; y2 = t; }
		GlStateManager.disableTexture2D();
		GlStateManager.enableBlend();
		GlStateManager.disableAlpha();
		GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA); // alpha accumulates: no holes in offscreen targets
		GlStateManager.shadeModel(GL11.GL_SMOOTH);
		Tessellator t = Tessellator.getInstance();
		WorldRenderer b = t.getWorldRenderer();
		b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
		b.pos(x2, y1, 0).color((c1 >> 16) & 255, (c1 >> 8) & 255, c1 & 255, (c1 >>> 24) & 255).endVertex();
		b.pos(x1, y1, 0).color((c1 >> 16) & 255, (c1 >> 8) & 255, c1 & 255, (c1 >>> 24) & 255).endVertex();
		b.pos(x1, y2, 0).color((c2 >> 16) & 255, (c2 >> 8) & 255, c2 & 255, (c2 >>> 24) & 255).endVertex();
		b.pos(x2, y2, 0).color((c2 >> 16) & 255, (c2 >> 8) & 255, c2 & 255, (c2 >>> 24) & 255).endVertex();
		t.draw();
		GlStateManager.shadeModel(GL11.GL_FLAT);
		GlStateManager.enableAlpha();
		GlStateManager.enableTexture2D();
	}

	/** Clip to a rectangle in absolute GUI coordinates; nests (the intersection with the outer clip is used). */
	public void enableScissor(int x1, int y1, int x2, int y2) {
		int[] r = {x1, y1, x2, y2};
		int[] o = scissors.peek();
		if (o != null) r = new int[] {Math.max(x1, o[0]), Math.max(y1, o[1]), Math.min(x2, o[2]), Math.min(y2, o[3])};
		scissors.push(r);
		apply(r);
	}

	public void disableScissor() {
		scissors.poll();
		int[] o = scissors.peek();
		if (o == null) GL11.glDisable(GL11.GL_SCISSOR_TEST); else apply(o);
	}

	private void apply(int[] r) {
		int x = Math.round(r[0] * scaleFactor), w = Math.max(0, Math.round((r[2] - r[0]) * scaleFactor)), h = Math.max(0, Math.round((r[3] - r[1]) * scaleFactor));
		int y = targetH - Math.round(r[3] * scaleFactor); // OpenGL counts from the bottom
		GL11.glEnable(GL11.GL_SCISSOR_TEST);
		GL11.glScissor(x, y, w, h);
	}
}
