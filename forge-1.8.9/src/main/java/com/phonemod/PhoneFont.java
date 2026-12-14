package com.phonemod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

/**
 * System font (Arial, Verdana, ...) for the phone, as a drop-in FontRenderer: the phone UI keeps calling drawString and
 * getStringWidth, the glyphs just come from a texture atlas drawn with Java2D (anti-aliased, at high resolution so they
 * stay sharp when the phone is scaled up). Glyphs are added to the atlas the first time they are used.
 */
final class PhoneFont extends FontRenderer {
	private static final int ATLAS = 1024, PX = 44; // atlas size, glyph size in pixels
	private static final Map<String, PhoneFont> CACHE = new HashMap<>();
	private static final int[] COLORS = new int[16];

	static {
		for (int i = 0; i < 16; i++) { // same table as Minecraft's color codes
			int j = (i >> 3 & 1) * 85;
			int r = (i >> 2 & 1) * 170 + j, g = (i >> 1 & 1) * 170 + j, b = (i & 1) * 170 + j;
			if (i == 6) r += 85;
			COLORS[i] = r << 16 | g << 8 | b;
		}
	}

	private final Font font;
	private final FontMetrics fm;
	private final float unit; // GUI units per atlas pixel
	private final BufferedImage img = new BufferedImage(ATLAS, ATLAS, BufferedImage.TYPE_INT_ARGB);
	private final Map<Character, float[]> glyphs = new HashMap<>(); // u0, v0, u1, v1, advance(units), width(px)
	private DynamicTexture tex;
	private int cx = 1, cy = 1, rowH;
	private boolean dirty;

	private PhoneFont(String family) {
		super(Minecraft.getMinecraft().gameSettings, new ResourceLocation("textures/font/ascii.png"), Minecraft.getMinecraft().getTextureManager(), false);
		font = new Font(family, Font.PLAIN, PX);
		Graphics2D g = img.createGraphics();
		g.setFont(font);
		fm = g.getFontMetrics();
		g.dispose();
		unit = 8.6f / fm.getHeight(); // line height close to Minecraft's 9 units
	}

	/** Font for the name in the settings ("Arial", "Verdana", ...); cached. */
	static PhoneFont of(String family) {
		PhoneFont f = CACHE.get(family);
		if (f == null) { f = new PhoneFont(family); CACHE.put(family, f); }
		return f;
	}

	private float[] glyph(char c) {
		float[] gl = glyphs.get(c);
		if (gl != null) return gl;
		if (!font.canDisplay(c)) c = '?';
		int w = Math.max(1, fm.charWidth(c)), h = fm.getHeight(), pad = 2;
		if (cx + w + pad > ATLAS) { cx = 1; cy += rowH + pad; rowH = 0; }
		if (cy + h + pad > ATLAS) return new float[] {0, 0, 0, 0, w * unit, 0}; // atlas full: blank advance
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.setFont(font);
		g.setColor(java.awt.Color.WHITE);
		g.drawString(String.valueOf(c), cx, cy + fm.getAscent());
		g.dispose();
		gl = new float[] {cx / (float) ATLAS, cy / (float) ATLAS, (cx + w) / (float) ATLAS, (cy + h) / (float) ATLAS, w * unit, w};
		glyphs.put(c, gl);
		cx += w + pad;
		rowH = Math.max(rowH, h);
		dirty = true;
		return gl;
	}

	private void upload() {
		if (tex == null) {
			tex = new DynamicTexture(ATLAS, ATLAS);
			GlStateManager.bindTexture(tex.getGlTextureId());
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
			dirty = true;
		}
		if (dirty) {
			img.getRGB(0, 0, ATLAS, ATLAS, tex.getTextureData(), 0, ATLAS);
			tex.updateDynamicTexture();
			GlStateManager.bindTexture(tex.getGlTextureId());
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
			dirty = false;
		}
	}

	@Override public int drawString(String text, float x, float y, int color, boolean shadow) {
		if (text == null) return 0;
		if ((color & 0xFC000000) == 0) color |= 0xFF000000;
		for (int i = 0; i < text.length(); i++) glyph(text.charAt(i)); // make sure all glyphs are in the atlas
		upload();
		float end = x;
		if (shadow) draw(text, x + 0.45f, y + 0.45f, (color & 0xFCFCFC) >> 2 | color & 0xFF000000, true);
		end = draw(text, x, y, color, false);
		return (int) Math.ceil(end);
	}

	private float draw(String text, float x, float y, int color, boolean shadow) {
		GlStateManager.enableTexture2D();
		GlStateManager.enableBlend();
		GlStateManager.disableAlpha();
		GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		GlStateManager.bindTexture(tex.getGlTextureId());
		Tessellator t = Tessellator.getInstance();
		WorldRenderer b = t.getWorldRenderer();
		b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR);
		int a = color >>> 24, rgb = color & 0xFFFFFF;
		float h = fm.getHeight() * unit, top = y - 0.6f; // glyph boxes include the ascent above the cap height
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '§' && i + 1 < text.length()) { // Minecraft color codes
				int k = "0123456789abcdef".indexOf(Character.toLowerCase(text.charAt(++i)));
				if (k >= 0) rgb = shadow ? (COLORS[k] & 0xFCFCFC) >> 2 : COLORS[k];
				else if (Character.toLowerCase(text.charAt(i)) == 'r') rgb = color & 0xFFFFFF;
				continue;
			}
			float[] gl = glyph(c);
			float w = gl[5] * unit;
			int r = rgb >> 16 & 255, g = rgb >> 8 & 255, bl = rgb & 255;
			b.pos(x, top + h, 0).tex(gl[0], gl[3]).color(r, g, bl, a).endVertex();
			b.pos(x + w, top + h, 0).tex(gl[2], gl[3]).color(r, g, bl, a).endVertex();
			b.pos(x + w, top, 0).tex(gl[2], gl[1]).color(r, g, bl, a).endVertex();
			b.pos(x, top, 0).tex(gl[0], gl[1]).color(r, g, bl, a).endVertex();
			x += gl[4];
		}
		t.draw();
		GlStateManager.enableAlpha();
		return x;
	}

	@Override public int getStringWidth(String text) {
		if (text == null) return 0;
		float w = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '§' && i + 1 < text.length()) { i++; continue; }
			w += glyph(c)[4];
		}
		return (int) Math.ceil(w);
	}

	@Override public int getCharWidth(char c) {
		if (c == '§') return -1;
		return Math.round(glyph(c)[4]);
	}
}
