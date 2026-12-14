package com.phonemod;

import net.minecraft.client.Minecraft;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Live video for FaceTime: the own game picture (or, with flip, a selfie of the own player) is grabbed at up to ~15 frames/s
 * in portrait format, sent as JPEG over the relay (binary frame type 3) and shown as a texture on the other side.
 * Only while the camera is on. Same wire format as the Fabric versions, so 1.8.9 and newer clients can video-call.
 *
 * 1.8.9 port changes: the picture is shrunk on the GPU (Camera), it is grabbed before the HUD is drawn, frames are
 * time-based instead of every 4th tick, and received frames reuse one texture instead of creating one per frame.
 */
final class VideoFeed {
	private static final int OUT_H = 480, MAX_FRAME = 190000;
	private static final long INTERVAL_MS = 66; // ~15 frames/s
	private static final float QUALITY = 0.72f;
	/** Encoder thread: one frame in flight at a time; the next is grabbed only when the previous one is out. */
	private static final ExecutorService ENC = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "phone-video-enc"); t.setDaemon(true); return t; });
	/** Decoder thread for incoming frames. */
	private static final ExecutorService DEC = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "phone-video-dec"); t.setDaemon(true); return t; });
	private static volatile Tex local, remote;
	private static volatile long remoteAt, lastGrab, lastWorld;
	private static volatile int lw, lh, rw, rh;
	private static volatile boolean busy, active, decoding;

	private VideoFeed() {}

	static Tex local() { return local; }
	static Tex remote() { return System.currentTimeMillis() - remoteAt < 1500 ? remote : null; }
	static int[] localSize() { return new int[] {lw, lh}; }
	static int[] remoteSize() { return new int[] {rw, rh}; }

	/** From the client tick: is the camera running right now? */
	static void tick(int ticks) {
		active = CallManager.phase == CallManager.Phase.ACTIVE && CallManager.video && CallManager.camOn;
		if (!active && local != null) reset();
	}

	private static int outW() { return Math.round(OUT_H * (float) PhoneUi.W / PhoneUi.H) & ~1; }

	private static boolean due() {
		if (!active || busy) return false;
		return System.currentTimeMillis() - lastGrab >= INTERVAL_MS;
	}

	/** End of world rendering (before hand and HUD), whatever framebuffer the client uses: the normal camera picture. */
	static void onWorldLast() {
		if (Selfie.active || CallManager.flip || !due()) return;
		int[] px;
		try { px = Camera.copyWorld(outW(), OUT_H); } catch (RuntimeException e) { px = null; }
		if (px == null) return; // no blit: the HUD-time capture below takes over
		lastWorld = lastGrab = System.currentTimeMillis();
		deliver(px, outW(), OUT_H);
	}

	/** End of the frame: the selfie camera renders the world once more from the front. */
	static void onFrameEnd(float partialTicks) {
		if (!CallManager.flip || !due()) return;
		lastGrab = System.currentTimeMillis();
		int[] px = Selfie.capture(outW(), OUT_H, partialTicks);
		if (px == null) { CallManager.flip = false; CallManager.toast("Selfie camera not available"); return; }
		deliver(px, outW(), OUT_H);
	}

	/** Fallback when the world copy is not possible: before the HUD and before the phone is drawn. Render thread. */
	static void beforePhoneDraw() {
		long now = System.currentTimeMillis();
		if (CallManager.flip || !due() || now - lastWorld < 500) return;
		lastGrab = now;
		final int oh = OUT_H, ow = outW();
		int[] px;
		try {
			px = Camera.grab(ow, oh, false);
			if (px == null) px = Camera.grabSlow(ow, oh);
		} catch (RuntimeException e) {
			PhoneMod.LOG.warn("camera failed: {}", e.toString());
			return;
		}
		deliver(px, ow, oh);
	}

	private static void deliver(int[] px, final int ow, final int oh) {
		local = Gfx.update(local, "video/local", ow, oh, px);
		lw = ow; lh = oh;
		busy = true;
		final int[] frame = px;
		ENC.execute(() -> { try { send(frame, ow, oh); } finally { busy = false; } });
	}

	private static void send(int[] px, int w, int h) {
		try {
			BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			img.setRGB(0, 0, w, h, px, 0, w);
			ImageWriter wr = ImageIO.getImageWritersByFormatName("jpeg").next();
			ImageWriteParam p = wr.getDefaultWriteParam();
			p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
			p.setCompressionQuality(QUALITY);
			ByteArrayOutputStream bo = new ByteArrayOutputStream(16384);
			bo.write(3);
			try (MemoryCacheImageOutputStream os = new MemoryCacheImageOutputStream(bo)) { wr.setOutput(os); wr.write(null, new IIOImage(img, null, null), p); }
			wr.dispose();
			if (bo.size() <= MAX_FRAME) Relay.sendBinary(bo.toByteArray());
		} catch (Exception ignored) { /* drop this frame, the next one follows */ }
	}

	/** Video frame from the peer (relay thread). Frames that arrive while one is still decoding are skipped. */
	static void onFrame(final byte[] b) {
		if (b.length < 8 || b.length > MAX_FRAME + 1 || decoding) return;
		decoding = true;
		DEC.execute(() -> {
			try {
				BufferedImage img = ImageIO.read(new ByteArrayInputStream(b, 1, b.length - 1));
				if (img == null || img.getWidth() > 900 || img.getHeight() > 1300) return; // size limit against hostile peers
				final int w = img.getWidth(), h = img.getHeight();
				final int[] px = img.getRGB(0, 0, w, h, null, 0, w);
				for (int i = 0; i < px.length; i++) px[i] |= 0xFF000000;
				Minecraft.getMinecraft().addScheduledTask(() -> {
					if (CallManager.phase != CallManager.Phase.ACTIVE) return;
					remote = Gfx.update(remote, "video/remote", w, h, px);
					rw = w; rh = h; remoteAt = System.currentTimeMillis();
				});
			} catch (Exception ignored) { /* broken frame from the peer */ }
			finally { decoding = false; }
		});
	}

	static void reset() {
		final Tex a = local, b = remote;
		local = null; remote = null;
		if (a != null || b != null) Minecraft.getMinecraft().addScheduledTask(() -> { if (a != null) Gfx.release(a); if (b != null) Gfx.release(b); });
	}
}
