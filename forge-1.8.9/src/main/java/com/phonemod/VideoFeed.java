package com.phonemod;

import net.minecraft.client.Minecraft;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Live-Video für FaceTime: Das eigene Spielbild wird mit ~7 Bildern/s verkleinert (Hochformat wie der Handy-Bildschirm),
 * als JPEG über das Relay geschickt (Binärframe Typ 3) und beim Gegenüber als Textur angezeigt. Nur bei eingeschalteter Kamera.
 */
final class VideoFeed {
	private static final int OUT_H = 720, MAX_FRAME = 190000;
	private static final ExecutorService POOL = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "phone-video"); t.setDaemon(true); return t; });
	private static volatile Tex local, remote;
	private static volatile long remoteAt;
	private static volatile int lw, lh, rw, rh;
	private static volatile boolean busy;
	private static volatile boolean want;
	private static int n;

	private VideoFeed() {}

	static Tex local() { return local; }
	static Tex remote() { return System.currentTimeMillis() - remoteAt < 1500 ? remote : null; }
	static int[] localSize() { return new int[] {lw, lh}; }
	static int[] remoteSize() { return new int[] {rw, rh}; }

	/** Aus dem Client-Tick: fordert bei aktiver Kamera alle 3 Ticks ein Bild an. */
	static void tick(int ticks) {
		if (CallManager.phase != CallManager.Phase.ACTIVE || !CallManager.video || !CallManager.camOn) { want = false; if (local != null) reset(); return; }
		if (ticks % 4 == 0) want = true;
	}

	/** Vom Handy-Rendering VOR dem Zeichnen des Handys aufgerufen: so enthält das Bild nur die Spielwelt, nicht das Handy. */
	static void beforePhoneDraw() {
		if (!want || busy) return;
		want = false;
		busy = true;
		int oh = OUT_H, ow = Math.round(oh * (float) PhoneUi.W / PhoneUi.H);
		try {
			// Nur die schnelle Kopie läuft im Render-Thread; Verkleinern, JPEG und Senden im Hintergrund
			Gfx.capture(shot -> POOL.execute(() -> {
				try {
					int[] px = scale(shot, ow, oh);
					Minecraft.getMinecraft().addScheduledTask(() -> setLocal(px, ow, oh));
					send(px, ow, oh);
				} finally { shot.close().run(); busy = false; }
			}));
		} catch (RuntimeException e) { busy = false; }
	}

	/** Mittiger Hochformat-Ausschnitt, per 2x2-Mittelung auf ow x oh verkleinert. */
	private static int[] scale(Shot s, int ow, int oh) {
		float ar = ow / (float) oh;
		float cw = Math.min(s.w(), s.h() * ar), ch = cw / ar;
		float x0 = (s.w() - cw) / 2f, y0 = (s.h() - ch) / 2f, dx = cw / ow, dy = ch / oh;
		int[] out = new int[ow * oh];
		for (int y = 0; y < oh; y++) for (int x = 0; x < ow; x++) {
			int r = 0, g = 0, b = 0;
			for (int k = 0; k < 4; k++) {
				int sx = Math.min(s.w() - 1, (int) (x0 + (x + 0.25f + (k & 1) * 0.5f) * dx)), sy = Math.min(s.h() - 1, (int) (y0 + (y + 0.25f + (k >> 1) * 0.5f) * dy));
				int c = s.px().applyAsInt(sx, sy);
				r += (c >> 16) & 255; g += (c >> 8) & 255; b += c & 255;
			}
			out[y * ow + x] = 0xFF000000 | ((r >> 2) << 16) | ((g >> 2) << 8) | (b >> 2);
		}
		return out;
	}

	private static void setLocal(int[] px, int w, int h) {
		Tex old = local;
		local = Gfx.register("video/local/" + n++, w, h, px);
		lw = w; lh = h;
		if (old != null) Gfx.release(old);
	}

	private static void send(int[] px, int w, int h) {
		try {
			BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			img.setRGB(0, 0, w, h, px, 0, w);
			javax.imageio.ImageWriter wr = ImageIO.getImageWritersByFormatName("jpeg").next();
			ImageWriteParam p = wr.getDefaultWriteParam();
			p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
			p.setCompressionQuality(0.88f);
			ByteArrayOutputStream bo = new ByteArrayOutputStream(8192);
			bo.write(3);
			try (MemoryCacheImageOutputStream os = new MemoryCacheImageOutputStream(bo)) { wr.setOutput(os); wr.write(null, new IIOImage(img, null, null), p); }
			wr.dispose();
			if (bo.size() <= MAX_FRAME) Relay.sendBinary(bo.toByteArray());
		} catch (Exception ignored) { /* Bild verwerfen, das nächste kommt gleich */ }
	}

	/** Videoframe vom Gegenüber (Relay-Thread). */
	static void onFrame(byte[] b) {
		if (b.length < 8 || b.length > MAX_FRAME + 1) return;
		POOL.execute(() -> {
			try {
				BufferedImage img = ImageIO.read(new ByteArrayInputStream(b, 1, b.length - 1));
				if (img == null || img.getWidth() > 900 || img.getHeight() > 1300) return; // Größenlimit gegen böse Peers
				int w = img.getWidth(), h = img.getHeight();
				int[] px = img.getRGB(0, 0, w, h, null, 0, w);
				for (int i = 0; i < px.length; i++) px[i] |= 0xFF000000;
				Minecraft.getMinecraft().addScheduledTask(() -> {
					if (CallManager.phase != CallManager.Phase.ACTIVE) return;
					Tex old = remote;
					remote = Gfx.register("video/remote/" + n++, w, h, px);
					rw = w; rh = h; remoteAt = System.currentTimeMillis();
					if (old != null) Gfx.release(old);
				});
			} catch (Exception ignored) { /* kaputter Frame vom Gegenüber */ }
		});
	}

	static void reset() {
		Tex a = local, b = remote;
		local = null; remote = null;
		if (a != null || b != null) Minecraft.getMinecraft().addScheduledTask(() -> { if (a != null) Gfx.release(a); if (b != null) Gfx.release(b); });
	}
}
