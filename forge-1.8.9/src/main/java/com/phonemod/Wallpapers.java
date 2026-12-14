package com.phonemod;


import javax.imageio.ImageIO;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Eigene Hintergrundbilder aus config/phone/wallpapers (png/jpg/gif/bmp), zugeschnitten auf das Handy-Format. */
public final class Wallpapers {
	public static final Path DIR = PhoneConfig.DIR.resolve("phone").resolve("wallpapers");
	private static final int TW = 510, TH = 1032, RADIUS = 42; // 3x der Logikgröße 170x344 (Ecken passend zum 14er Radius)
	private static final Map<String, Tex> TEX = new HashMap<String, Tex>();
	private static final List<String> BAD = new ArrayList<String>();
	private static List<String> files = java.util.Collections.emptyList();
	private static long lastScan;

	private Wallpapers() {}

	public static List<String> files() {
		long now = System.currentTimeMillis();
		if (now - lastScan > 3000) rescan();
		return files;
	}

	public static void rescan() {
		lastScan = System.currentTimeMillis();
		try {
			Files.createDirectories(DIR);
			try (Stream<Path> s = Files.list(DIR)) {
				files = s.map(p -> p.getFileName().toString()).filter(n -> {
					String l = n.toLowerCase(Locale.ROOT);
					return (l.endsWith(".png") || l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".gif") || l.endsWith(".bmp")) && !BAD.contains(n);
				}).sorted().collect(Collectors.toList());
			}
		} catch (Exception e) { files = java.util.Collections.emptyList(); }
	}

	/** Textur der Datei (lädt beim ersten Zugriff); null bei Fehler. */
	public static Tex tex(String name) {
		if (TEX.containsKey(name)) return TEX.get(name);
		Tex rl = null;
		try {
			rl = load(name);
		} catch (Exception e) {
			PhoneMod.LOG.warn("Wallpaper {} unusable: {}", name, e.toString());
			BAD.add(name);
			CallManager.toast("Image unreadable");
			rescan();
		}
		TEX.put(name, rl);
		return rl;
	}

	private static Tex load(String name) throws Exception {
		BufferedImage src = ImageIO.read(DIR.resolve(name).toFile());
		if (src == null) throw new IllegalArgumentException("unknown format");
		// Mittiger Zuschnitt (cover) auf das Handy-Seitenverhältnis
		double aspect = TW / (double) TH;
		int cw = src.getWidth(), ch = src.getHeight();
		if (cw / (double) ch > aspect) cw = (int) (ch * aspect); else ch = (int) (cw / aspect);
		BufferedImage dst = new BufferedImage(TW, TH, BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g2 = dst.createGraphics();
		g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g2.drawImage(src, 0, 0, TW, TH, (src.getWidth() - cw) / 2, (src.getHeight() - ch) / 2, (src.getWidth() + cw) / 2, (src.getHeight() + ch) / 2, null);
		g2.dispose();
		int[] px = new int[TW * TH];
		for (int y = 0; y < TH; y++) for (int x = 0; x < TW; x++) px[y * TW + x] = ((corner(x, y) ? 0 : 255) << 24) | (dst.getRGB(x, y) & 0xFFFFFF);
		Tex rl = Gfx.register("wallpaper/" + Integer.toHexString(name.hashCode()) + System.nanoTime(), TW, TH, px);
		return rl;
	}

	private static boolean corner(int x, int y) {
		int dx = x < RADIUS ? RADIUS - x : x >= TW - RADIUS ? x - (TW - RADIUS - 1) : 0;
		int dy = y < RADIUS ? RADIUS - y : y >= TH - RADIUS ? y - (TH - RADIUS - 1) : 0;
		return dx > 0 && dy > 0 && dx * dx + dy * dy > RADIUS * RADIUS;
	}

	/** Per Drag&Drop abgelegte Bilder kopieren; liefert den Namen der letzten kopierten Datei oder null. */
	public static String importFiles(List<Path> paths) {
		String last = null;
		for (Path p : paths) {
			String n = p.getFileName().toString();
			String l = n.toLowerCase(Locale.ROOT);
			if (!(l.endsWith(".png") || l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".gif") || l.endsWith(".bmp"))) continue;
			try {
				Files.createDirectories(DIR);
				Files.copy(p, DIR.resolve(n), StandardCopyOption.REPLACE_EXISTING);
				TEX.remove(n);
				last = n;
			} catch (Exception e) { PhoneMod.LOG.warn("import failed", e); }
		}
		rescan();
		return last;
	}
}
