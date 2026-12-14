package com.phonemod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.client.renderer.entity.layers.LayerRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.entity.Entity;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.lang.reflect.Field;
import java.nio.IntBuffer;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Real selfie camera: the world is rendered a second time, small, from a camera in front of the own player looking back
 * at them (like the front F5 view, but at arm's length). The player holds the phone out towards the camera with the left
 * arm, so the whole skin and the world behind it are in the picture. Done after the frame is finished (render tick end),
 * into a target of its own, so the normal picture is not touched.
 */
final class Selfie {
	/** Camera distance from the head in blocks: far enough for most of the body, close enough to look like arm's length. */
	private static final float DISTANCE = 1.9f;
	private static Framebuffer target;
	private static IntBuffer pixels;
	private static Field mainModel, layers, camDist, camDistTemp;
	private static final Set<RendererLivingEntity<?>> WITH_LAYER = Collections.newSetFromMap(new WeakHashMap<RendererLivingEntity<?>, Boolean>());
	private static final ModelPlayer[] MODELS = new ModelPlayer[2];
	/** True during the selfie pass: poses the arm and shows the phone in the hand. */
	static volatile boolean active;
	private static boolean broken;

	private Selfie() {}

	/** Player model with the left arm held out towards the camera; the rest moves like the normal model. */
	private static final class SelfieModel extends ModelPlayer {
		SelfieModel(boolean slimArms) { super(0f, slimArms); }

		@Override public void setRotationAngles(float limbSwing, float limbAmount, float age, float headYaw, float headPitch, float scale, Entity e) {
			super.setRotationAngles(limbSwing, limbAmount, age, headYaw, headPitch, scale, e);
			bipedLeftArm.rotateAngleX = -1.5f + headPitch / (180f / (float) Math.PI) + (float) Math.sin(age * 0.05f) * 0.02f; // towards the camera
			bipedLeftArm.rotateAngleY = 0.35f + headYaw / (180f / (float) Math.PI);
			bipedLeftArm.rotateAngleZ = 0f;
			ModelBase.copyModelAngles(bipedLeftArm, bipedLeftArmwear);
		}
	}

	/** Phone in the left hand, back side towards the camera, in the case color. */
	private static final class PhoneLayer implements LayerRenderer<AbstractClientPlayer> {
		private final RendererLivingEntity<?> r;
		PhoneLayer(RendererLivingEntity<?> r) { this.r = r; }

		@Override public void doRenderLayer(AbstractClientPlayer p, float a, float b, float c, float d, float e, float f, float scale) {
			if (!active || !(r.getMainModel() instanceof SelfieModel) || p != Minecraft.getMinecraft().thePlayer) return;
			GlStateManager.pushMatrix();
			((ModelPlayer) r.getMainModel()).bipedLeftArm.postRender(0.0625f);
			GlStateManager.translate(0.06f, 0.68f, 0f); // in the palm
			int col = PhoneUi.CASES[Math.floorMod(PhoneConfig.I.caseColor, PhoneUi.CASES.length)];
			box(-0.13f, -0.025f, -0.24f, 0.13f, 0.025f, 0.24f, col);
			GlStateManager.popMatrix();
		}

		@Override public boolean shouldCombineTextures() { return false; }
	}

	/** Selfie frame of ow x oh pixels (ARGB, top row first), or null if the selfie pass is not possible here. Render thread. */
	@SuppressWarnings({"unchecked", "rawtypes"})
	static int[] capture(int ow, int oh, float partialTicks) {
		Minecraft mc = Minecraft.getMinecraft();
		EntityPlayerSP p = mc.thePlayer;
		if (broken || p == null || mc.theWorld == null || !OpenGlHelper.isFramebufferEnabled()) return null;
		try {
			if (mainModel == null) {
				mainModel = ReflectionHelper.findField(RendererLivingEntity.class, "mainModel", "field_77045_g");
				layers = ReflectionHelper.findField(RendererLivingEntity.class, "layerRenderers", "field_177097_h");
				camDist = ReflectionHelper.findField(EntityRenderer.class, "thirdPersonDistance", "field_78490_B");
				camDistTemp = ReflectionHelper.findField(EntityRenderer.class, "thirdPersonDistanceTemp", "field_78491_C");
			}
		} catch (Throwable e) {
			PhoneMod.LOG.warn("Selfie camera unavailable: {}", e.toString());
			broken = true;
			return null;
		}
		if (target == null) target = new Framebuffer(ow, oh, true);
		else if (target.framebufferWidth != ow || target.framebufferHeight != oh) target.createBindFramebuffer(ow, oh);
		if (pixels == null || pixels.capacity() < ow * oh) pixels = BufferUtils.createIntBuffer(ow * oh);

		Render<?> render = mc.getRenderManager().getEntityRenderObject(p);
		RendererLivingEntity<?> rl = render instanceof RendererLivingEntity ? (RendererLivingEntity<?>) render : null;
		EntityRenderer er = mc.entityRenderer;
		int view = mc.gameSettings.thirdPersonView, dw = mc.displayWidth, dh = mc.displayHeight;
		Object oldModel = null;
		float d0 = 0, d1 = 0;
		boolean ok = false;
		GlStateManager.matrixMode(GL11.GL_PROJECTION);
		GlStateManager.pushMatrix();
		GlStateManager.matrixMode(GL11.GL_MODELVIEW);
		GlStateManager.pushMatrix();
		try {
			d0 = camDist.getFloat(er); d1 = camDistTemp.getFloat(er);
			if (rl != null) {
				if (WITH_LAYER.add(rl)) ((List) layers.get(rl)).add(new PhoneLayer(rl));
				oldModel = mainModel.get(rl);
				int slim = "slim".equals(p.getSkinType()) ? 1 : 0;
				if (MODELS[slim] == null) MODELS[slim] = new SelfieModel(slim == 1);
				mainModel.set(rl, MODELS[slim]);
			}
			camDist.setFloat(er, DISTANCE); camDistTemp.setFloat(er, DISTANCE);
			mc.gameSettings.thirdPersonView = 2; // front view: camera in front of the player, looking back
			mc.displayWidth = ow; mc.displayHeight = oh; // the world pass draws at this size and aspect
			active = true;
			target.bindFramebuffer(true);
			er.renderWorld(partialTicks, System.nanoTime());
			target.bindFramebuffer(true);
			GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
			pixels.clear();
			GL11.glReadPixels(0, 0, ow, oh, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, pixels);
			ok = true;
		} catch (Throwable e) {
			PhoneMod.LOG.warn("Selfie pass failed, using the simple selfie: {}", e.toString());
			broken = true;
		} finally {
			active = false;
			mc.displayWidth = dw; mc.displayHeight = dh;
			mc.gameSettings.thirdPersonView = view;
			try { camDist.setFloat(er, d0); camDistTemp.setFloat(er, d1); if (rl != null && oldModel != null) mainModel.set(rl, oldModel); } catch (Throwable ignored) { /* fields were readable above */ }
			GlStateManager.matrixMode(GL11.GL_PROJECTION);
			GlStateManager.popMatrix();
			GlStateManager.matrixMode(GL11.GL_MODELVIEW);
			GlStateManager.popMatrix();
			mc.getFramebuffer().bindFramebuffer(true);
			GlStateManager.viewport(0, 0, dw, dh);
			GlStateManager.disableFog();
			GlStateManager.disableLighting();
			GlStateManager.enableTexture2D();
			GlStateManager.color(1f, 1f, 1f, 1f);
		}
		if (!ok) return null;
		int[] out = new int[ow * oh];
		for (int y = 0; y < oh; y++) { // GL rows start at the bottom
			pixels.position((oh - 1 - y) * ow);
			pixels.get(out, y * ow, ow);
			for (int x = y * ow; x < y * ow + ow; x++) out[x] |= 0xFF000000;
		}
		return out;
	}

	/** Untextured box with simple per-face shading. */
	private static void box(float x0, float y0, float z0, float x1, float y1, float z1, int c) {
		GlStateManager.disableTexture2D();
		GlStateManager.disableLighting();
		int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
		Tessellator t = Tessellator.getInstance();
		WorldRenderer w = t.getWorldRenderer();
		w.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
		float[][] faces = {
				{x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, 0.8f}, {x0, y0, z1, x0, y1, z1, x1, y1, z1, x1, y0, z1, 0.8f},
				{x0, y0, z0, x0, y1, z0, x0, y1, z1, x0, y0, z1, 0.6f}, {x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, 0.6f},
				{x0, y0, z0, x0, y0, z1, x1, y0, z1, x1, y0, z0, 0.15f}, {x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, 1.0f}};
		for (float[] f : faces) {
			float k = f[12];
			for (int i = 0; i < 12; i += 3) w.pos(f[i], f[i + 1], f[i + 2]).color((int) (r * k), (int) (g * k), (int) (b * k), 255).endVertex();
		}
		t.draw();
		GlStateManager.enableLighting();
		GlStateManager.enableTexture2D();
	}
}
