package com.phonemod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.client.renderer.entity.layers.LayerRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;

/**
 * Selfie camera: the own player, seen from the front at arm's length, holding the phone out towards the camera with the
 * right arm, so the whole skin is visible. Drawn into the FaceTime camera target, in front of the game picture.
 */
final class Selfie {
	private static RenderPlayer wide, slim;

	private Selfie() {}

	/** Player model whose right arm points forward (towards the camera) instead of swinging. */
	private static final class SelfieModel extends ModelPlayer {
		SelfieModel(boolean slimArms) { super(0f, slimArms); }

		@Override public void setRotationAngles(float limbSwing, float limbAmount, float age, float headYaw, float headPitch, float scale, Entity e) {
			super.setRotationAngles(0f, 0f, age, headYaw, headPitch, scale, e); // stand still: no walking swing in the selfie
			bipedRightArm.rotateAngleX = -1.45f + (float) Math.sin(age * 0.05f) * 0.03f;
			bipedRightArm.rotateAngleY = -0.28f;
			bipedRightArm.rotateAngleZ = 0f;
			ModelBase.copyModelAngles(bipedRightArm, bipedRightArmwear);
		}
	}

	/** Small phone in the right hand, in the case color. */
	private static final class PhoneLayer implements LayerRenderer<AbstractClientPlayer> {
		private final RenderPlayer r;
		PhoneLayer(RenderPlayer r) { this.r = r; }

		@Override public void doRenderLayer(AbstractClientPlayer p, float a, float b, float c, float d, float e, float f, float scale) {
			GlStateManager.pushMatrix();
			r.getMainModel().postRenderArm(0.0625f);
			GlStateManager.translate(-0.0625f, 0.6f, -0.06f); // into the palm, phone faces the player
			int col = PhoneUi.CASES[Math.floorMod(PhoneConfig.I.caseColor, PhoneUi.CASES.length)];
			box(-0.11f, -0.02f, -0.2f, 0.11f, 0.02f, 0.2f, col);
			GlStateManager.popMatrix();
		}

		@Override public boolean shouldCombineTextures() { return false; }
	}

	private static RenderPlayer renderer(boolean slimArms) {
		RenderManager rm = Minecraft.getMinecraft().getRenderManager();
		if (slimArms) { if (slim == null) slim = make(rm, true); return slim; }
		if (wide == null) wide = make(rm, false);
		return wide;
	}

	private static RenderPlayer make(RenderManager rm, boolean slimArms) {
		RenderPlayer r = new RenderPlayer(rm, slimArms) {
			{ mainModel = new SelfieModel(slimArms); }
			@Override public ModelPlayer getMainModel() { return (ModelPlayer) mainModel; }
		};
		r.addLayer(new PhoneLayer(r));
		return r;
	}

	/** Draws the own player into an ow x oh target with a GUI-style projection (y down). */
	static void draw(int ow, int oh) {
		EntityPlayerSP p = Minecraft.getMinecraft().thePlayer;
		if (p == null) return;
		Avatar a = Avatar.of(p.getUniqueID(), p.getName());
		if (a == null) return;
		a.pose(CallManager.relYaw(p) * 0.3f, Math.max(-20f, Math.min(10f, p.rotationPitch * 0.3f)), false, Avatar.itemsOf(p));
		a.setSkin(p.getLocationSkin());
		RenderPlayer r = renderer("slim".equals(p.getSkinType()));

		float sc = oh * 0.42f; // pixels per block: the whole body (1.8 blocks) fits with some room
		GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
		GlStateManager.enableDepth();
		GlStateManager.enableColorMaterial();
		GlStateManager.pushMatrix();
		GlStateManager.translate(ow / 2f, oh * 0.95f, 100f);
		GlStateManager.scale(-sc, sc, sc);
		GlStateManager.rotate(180f, 0f, 0f, 1f);
		RenderHelper.enableStandardItemLighting();
		RenderManager rm = Minecraft.getMinecraft().getRenderManager();
		rm.setPlayerViewY(180f);
		r.doRender(a, 0, 0, 0, 0, 1f);
		GlStateManager.popMatrix();
		RenderHelper.disableStandardItemLighting();
		GlStateManager.disableRescaleNormal();
		GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
		GlStateManager.disableTexture2D();
		GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
		GlStateManager.enableTexture2D();
		GlStateManager.disableDepth();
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
				{x0, y0, z0, x0, y0, z1, x1, y0, z1, x1, y0, z0, 1.0f}, {x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, 0.15f}};
		for (float[] f : faces) {
			float k = f[12];
			for (int i = 0; i < 12; i += 3) w.pos(f[i], f[i + 1], f[i + 2]).color((int) (r * k), (int) (g * k), (int) (b * k), 255).endVertex();
		}
		t.draw();
		GlStateManager.enableLighting();
		GlStateManager.enableTexture2D();
	}
}
