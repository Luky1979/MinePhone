package com.phonemod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.awt.Desktop;
import java.awt.FileDialog;
import java.awt.Frame;
import java.io.File;
import java.net.URI;
import java.nio.IntBuffer;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Consumer;

/** Everything that differs between Minecraft versions (variant: Forge 1.8.9, fixed-function OpenGL). */
public final class Gfx {
	private Gfx() {}

	public static void push(GuiGraphics g) { GlStateManager.pushMatrix(); }
	public static void pop(GuiGraphics g) { GlStateManager.popMatrix(); }
	public static void translate(GuiGraphics g, float x, float y) { GlStateManager.translate(x, y, 0); }
	public static void scale(GuiGraphics g, float x, float y) { GlStateManager.scale(x, y, 1f); }
	public static void rotate(GuiGraphics g, float deg) { GlStateManager.rotate(deg, 0, 0, 1); }
	/** Lifts everything after it above the avatar views (which render at z=50). */
	public static void front(GuiGraphics g) { GlStateManager.translate(0, 0, 300); }

	public static Tex tex(String path) { return new Tex(new ResourceLocation("phone", path)); }

	/** Whole texture (tw x th) onto x,y,w,h; tint = ARGB color. tw/th only matter for partial blits, which we do not use. */
	public static void blit(GuiGraphics g, Tex t, int x, int y, int w, int h, int tw, int th, int tint) {
		Minecraft.getMinecraft().getTextureManager().bindTexture((ResourceLocation) t.id());
		quad(x, y, w, h, 0, 0, 1, 1, tint);
	}

	/** Textured quad with UVs u0..u1 / v0..v1 from the currently bound texture. */
	static void quad(float x, float y, float w, float h, float u0, float v0, float u1, float v1, int tint) {
		GlStateManager.enableTexture2D();
		GlStateManager.enableBlend();
		GlStateManager.disableAlpha();
		GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA); // alpha accumulates: no holes in offscreen targets
		GlStateManager.color(((tint >> 16) & 255) / 255f, ((tint >> 8) & 255) / 255f, (tint & 255) / 255f, ((tint >>> 24) & 255) / 255f);
		Tessellator t = Tessellator.getInstance();
		WorldRenderer b = t.getWorldRenderer();
		b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
		b.pos(x, y + h, 0).tex(u0, v1).endVertex();
		b.pos(x + w, y + h, 0).tex(u1, v1).endVertex();
		b.pos(x + w, y, 0).tex(u1, v0).endVertex();
		b.pos(x, y, 0).tex(u0, v0).endVertex();
		t.draw();
		GlStateManager.color(1f, 1f, 1f, 1f);
		GlStateManager.enableAlpha();
	}

	/** New dynamic texture from ARGB pixels, bilinear filtered. */
	public static Tex register(String path, int w, int h, int[] argb) {
		DynamicTexture t = new DynamicTexture(w, h);
		System.arraycopy(argb, 0, t.getTextureData(), 0, Math.min(argb.length, w * h));
		t.updateDynamicTexture();
		GlStateManager.bindTexture(t.getGlTextureId());
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
		ResourceLocation rl = new ResourceLocation("phone", path);
		Minecraft.getMinecraft().getTextureManager().loadTexture(rl, t);
		return new Tex(rl, t, w, h);
	}

	/** Puts new pixels into an existing dynamic texture of the same size (no new GL texture per video frame), else makes a new one. */
	public static Tex update(Tex old, String path, int w, int h, int[] argb) {
		if (old != null && old.dyn() instanceof DynamicTexture && old.w() == w && old.h() == h) {
			DynamicTexture t = (DynamicTexture) old.dyn();
			System.arraycopy(argb, 0, t.getTextureData(), 0, Math.min(argb.length, w * h));
			t.updateDynamicTexture();
			return old;
		}
		if (old != null) release(old);
		return register(path, w, h, argb);
	}

	/** Player head (face + hat layer) from the skin. */
	public static void face(GuiGraphics g, Avatar a, UUID id, int x, int y, int size) {
		ResourceLocation skin = a != null ? a.getLocationSkin() : DefaultPlayerSkin.getDefaultSkin(id);
		Minecraft.getMinecraft().getTextureManager().bindTexture(skin);
		quad(x, y, size, size, 8 / 64f, 8 / 64f, 16 / 64f, 16 / 64f, 0xFFFFFFFF);
		quad(x, y, size, size, 40 / 64f, 8 / 64f, 48 / 64f, 16 / 64f, 0xFFFFFFFF);
	}

	/**
	 * Renders the avatar facing the viewer, centered on (cx, cy) like the Fabric version's renderEntityInInventory call
	 * (sc = GUI units per block). Afterwards the depth buffer is cleared, so the 2D UI drawn later stays in front of it.
	 */
	public static void entity(GuiGraphics g, Avatar a, float cx, float cy, int sc) {
		boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
		GlStateManager.enableColorMaterial();
		GlStateManager.enableDepth();
		GlStateManager.pushMatrix();
		GlStateManager.translate(cx, cy + a.height / 2f * sc, 50f); // entity origin is at the feet
		GlStateManager.scale(-sc, sc, sc);
		GlStateManager.rotate(180f, 0f, 0f, 1f);
		RenderHelper.enableStandardItemLighting();
		RenderManager rm = Minecraft.getMinecraft().getRenderManager();
		rm.setPlayerViewY(180f);
		rm.setRenderShadow(false);
		rm.renderEntityWithPosYaw(a, 0, 0, 0, 0, 1f);
		rm.setRenderShadow(true);
		GlStateManager.popMatrix();
		RenderHelper.disableStandardItemLighting();
		GlStateManager.disableRescaleNormal();
		GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
		GlStateManager.disableTexture2D();
		GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
		GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
		if (!depth) GlStateManager.disableDepth();
	}

	public static void openUri(String u) {
		try { Desktop.getDesktop().browse(new URI(u)); }
		catch (Throwable e) {
			try { org.lwjgl.Sys.openURL(u); } catch (Throwable e2) { PhoneMod.LOG.warn("Cannot open {}", u); }
		}
	}

	public static void openFile(File f) {
		try { Desktop.getDesktop().open(f); }
		catch (Throwable e) {
			try { org.lwjgl.Sys.openURL(f.toURI().toString()); } catch (Throwable e2) { PhoneMod.LOG.warn("Cannot open {}", f); }
		}
	}

	public static void text(GuiGraphics g, FontRenderer f, String s, int x, int y, int color) {
		GlStateManager.enableBlend();
		f.drawString(s, x, y, color, true);
	}

	public static long dayTime(World l) { return l.getWorldTime(); }

	public static void scissor(GuiGraphics g, int ax1, int ay1, int ax2, int ay2, int lx, int ly, int lw, int lh) { g.enableScissor(ax1, ay1, ax2, ay2); }

	public static void release(Tex t) { Minecraft.getMinecraft().getTextureManager().deleteTexture((ResourceLocation) t.id()); }

	/** Copy of the current game image (main framebuffer), read with glReadPixels. */
	public static void capture(Consumer<Shot> cb) {
		Minecraft mc = Minecraft.getMinecraft();
		final int w = mc.displayWidth, h = mc.displayHeight;
		IntBuffer buf = BufferUtils.createIntBuffer(w * h);
		GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
		GL11.glReadPixels(0, 0, w, h, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, buf);
		final int[] px = new int[w * h];
		buf.get(px);
		cb.accept(new Shot(w, h, (x, y) -> px[(h - 1 - y) * w + x], () -> { }));
	}

	public static GuiScreen screen() { return Minecraft.getMinecraft().currentScreen; }
	public static void show(GuiScreen s) { Minecraft.getMinecraft().displayGuiScreen(s); }
	public static boolean hudHidden() { return Minecraft.getMinecraft().gameSettings.hideGUI; }

	/** System file dialog (AWT, on its own thread); callback runs on the main thread. LWJGL 2 has no native dialog. */
	public static void pickImage(final Consumer<Path> cb) {
		Thread t = new Thread(() -> {
			try {
				FileDialog d = new FileDialog((Frame) null, "Choose image", FileDialog.LOAD);
				d.setFilenameFilter((dir, name) -> name.toLowerCase().matches(".*\\.(png|jpe?g|gif|bmp)$"));
				d.setFile("*.png;*.jpg;*.jpeg;*.gif;*.bmp");
				d.setAlwaysOnTop(true);
				d.setVisible(true);
				if (d.getFile() != null) {
					final Path p = new File(d.getDirectory(), d.getFile()).toPath();
					Minecraft.getMinecraft().addScheduledTask(() -> cb.accept(p));
				}
				d.dispose();
			} catch (Throwable e) {
				PhoneMod.LOG.warn("File dialog unavailable: {}", e.toString());
				Minecraft.getMinecraft().addScheduledTask(() -> CallManager.toast("Use the wallpaper folder"));
			}
		}, "phone-file-dialog");
		t.setDaemon(true);
		t.start();
	}

	/** Own player UUID (offline UUID as fallback in dev/offline sessions). */
	public static UUID myId() { return Relay.profileId(Minecraft.getMinecraft().getSession().getProfile()); }

	static AbstractClientPlayer player() { return Minecraft.getMinecraft().thePlayer; }
}
