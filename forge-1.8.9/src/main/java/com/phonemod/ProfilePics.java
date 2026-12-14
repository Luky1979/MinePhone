package com.phonemod;

import com.google.gson.JsonObject;

import javax.imageio.ImageIO;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/** Eigenes Profilbild (wird über das Relay an Anrufpartner geschickt) und Profilbilder anderer als runde Texturen. */
public final class ProfilePics {
	private static final Path FILE = PhoneConfig.DIR.resolve("phone").resolve("profile.jpg");
	private static final int SIZE = 96;
	private static final Map<String, Tex> TEX = new HashMap<String, Tex>();

	private ProfilePics() {}

	public static boolean hasOwn() { return Files.exists(FILE); }

	public static Tex tex(String uuid) { return TEX.get(uuid.toLowerCase()); }

	public static void setOwn(Path src) {
		try {
			BufferedImage in = ImageIO.read(src.toFile());
			if (in == null) throw new IllegalArgumentException("unknown format");
			int side = Math.min(in.getWidth(), in.getHeight());
			BufferedImage out = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
			java.awt.Graphics2D g = out.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
			g.drawImage(in, 0, 0, SIZE, SIZE, (in.getWidth() - side) / 2, (in.getHeight() - side) / 2, (in.getWidth() + side) / 2, (in.getHeight() + side) / 2, null);
			g.dispose();
			Files.createDirectories(FILE.getParent());
			ImageIO.write(out, "jpg", FILE.toFile());
			put(Relay.myUuid(), Files.readAllBytes(FILE));
			upload();
			CallManager.toast("Profile picture set");
		} catch (Exception e) {
			PhoneMod.LOG.warn("profile picture failed", e);
			CallManager.toast("Image unreadable");
		}
	}

	public static void clearOwn() {
		try { Files.deleteIfExists(FILE); } catch (Exception ignored) { /* nothing to delete */ }
		TEX.remove(Relay.myUuid().toLowerCase());
		upload();
	}

	/** Eigenes Bild beim Relay hinterlegen (leer = entfernen). */
	public static void upload() {
		JsonObject o = Relay.msg("avatar");
		try { o.addProperty("data", hasOwn() ? Base64.getEncoder().encodeToString(Files.readAllBytes(FILE)) : ""); } catch (Exception e) { return; }
		Relay.send(o);
	}

	public static void loadOwn() {
		try { if (hasOwn()) put(Relay.myUuid(), Files.readAllBytes(FILE)); } catch (Exception ignored) { /* corrupt file: ignore */ }
	}

	public static void put(String uuid, String base64) {
		try { put(uuid, Base64.getDecoder().decode(base64)); } catch (Exception ignored) { /* bad data from peer */ }
	}

	private static void put(String uuid, byte[] jpg) {
		try {
			BufferedImage img = ImageIO.read(new ByteArrayInputStream(jpg));
			if (img == null || img.getWidth() > 512 || img.getHeight() > 512) return; // Größenlimit gegen böse Peers
			int w = img.getWidth(), h = img.getHeight();
			int[] px = new int[w * h];
			double r = Math.min(w, h) / 2.0;
			for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
				double d = Math.hypot(x + 0.5 - w / 2.0, y + 0.5 - h / 2.0); // runde Maske mit weichem Rand
				int a = (int) (255 * Math.max(0, Math.min(1, r - d + 0.5)));
				px[y * w + x] = (a << 24) | (img.getRGB(x, y) & 0xFFFFFF);
			}
			Tex rl = Gfx.register("pic/" + System.nanoTime(), w, h, px);
			TEX.put(uuid.toLowerCase(), rl);
		} catch (Exception e) { PhoneMod.LOG.warn("profile pic decode failed: {}", e.toString()); }
	}
}
