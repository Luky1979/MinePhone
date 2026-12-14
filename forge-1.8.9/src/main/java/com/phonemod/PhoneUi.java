package com.phonemod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.world.World;


import java.nio.file.Path;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.Deque;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/** Zeichnet das Handy (iOS-Optik) mit allen Apps; Klicks laufen über im Frame registrierte Trefferflächen. */
public final class PhoneUi {
	public static final int W = 170, H = 344;
	enum Page { HOME, PHONE, FACETIME, CONTACTS, ADD, MESSAGES, CHAT, SETTINGS, CLOCK, APPSTORE, MINIAPP, WEB }
	static final class Hit {
		final int x, y, w, h;
		final DoubleConsumer fn;
		final boolean drag;
		Hit(int x, int y, int w, int h, DoubleConsumer fn, boolean drag) { this.x = x; this.y = y; this.w = w; this.h = h; this.fn = fn; this.drag = drag; }
	}

	static final int GREEN = 0xFF30D158, RED = 0xFFFF453A, BLUE = 0xFF0A84FF, GRAY = 0xFF8E8E93, ROW = 0xFF1C1C1E, WHITE = 0xFFFFFFFF;
	static final int[] CASES = {0xFFD92B2B, 0xFF2D6BD6, 0xFF26262A, 0xFFE8E8E8, 0xFF2FA05A, 0xFFE87AA8, 0xFFD9A93A,
			0xFF7E57C2, 0xFFF28C28, 0xFFB8BCC2, 0xFF1F2A44, 0xFF8FD5C0, 0xFF8A8580};
	static final String[] MODELS = {"Island", "Notch", "Punch hole", "Classic"};
	static final String[] FONTS = {"Minecraft", "Arial", "Verdana"};
	static final String[] CASE_NAMES = {"Red", "Blue", "Black", "White", "Green", "Pink", "Gold", "Purple", "Orange", "Silver", "Midnight", "Mint", "Titanium"};
	static final int[][] WALLS = {{0xFF3A2A6B, 0xFF0F0B24}, {0xFF1F6F8B, 0xFF0A1F2B}, {0xFF8B3A2A, 0xFF241008}, {0xFF2F6B3A, 0xFF0A2410}, {0xFF444A55, 0xFF0C0D10}};
	static final String[] WALL_NAMES = {"Violet", "Ocean", "Ember", "Forest", "Slate"};
	static final String HANDSET = "handset", CAMERA = "camera", PERSON = "person", GEAR = "gear", CLOCK = "clock", MIC = "mic", SPEAKER = "speaker", FLIP = "flip";

	static final int TOP = 42;
	static Page page = Page.HOME;
	static boolean keypad, editing;
	static final StringBuilder number = new StringBuilder();
	static final StringBuilder editBuf = new StringBuilder();
	static int scroll, contentH, viewH = 200, ry;
	static long seenMissed;
	static float ox, oy, s = 1;
	static final List<Hit> hits = new ArrayList<>();
	static boolean capture;
	static int clipTop = 0, clipBot = H;
	static GuiGraphics cur;
	static double mxL = -1, myL = -1;
	static boolean mouseDown;
	static double mouseX, mouseY;
	static long pageT0, hudT0, bannerT0;
	static Page lastPage;
	static boolean lastIn, lastIncoming, lastEnded, lastDocked;
	static float dScroll;
	static final Map<String, Float> knob = new HashMap<>();
	static int appIdx, rowIdx, homePage;
	static MiniApp curApp;
	static String curPage = "", webUrl = "", webTitle = "", pendingUrl, editTarget = "relay";
	static boolean webFree;
	static final Deque<String> backStack = new ArrayDeque<>();
	static final Map<String, Integer> counters = new HashMap<>();
	static boolean suppressHover;
	static float tabX = 20;
	static String dropTarget = "wall";

	private PhoneUi() {}

	private static FontRenderer font() {
		int f = PhoneConfig.I.font;
		return f > 0 && f < FONTS.length ? PhoneFont.of(FONTS[f]) : Minecraft.getMinecraft().fontRendererObj;
	}

	static int model() { return Math.floorMod(PhoneConfig.I.phoneModel, MODELS.length); }

	/** Frame size outside the screen in phone units: {sides, top and bottom}. */
	static int[] insets() { return model() == 3 ? new int[] {6, 26} : new int[] {6, 6}; }

	private static int shade(int c, float k) {
		return c & 0xFF000000 | (int) ((c >> 16 & 255) * k) << 16 | (int) ((c >> 8 & 255) * k) << 8 | (int) ((c & 255) * k);
	}

	/** Case and screen border of the chosen model. */
	private static void frame(GuiGraphics g) {
		int c = CASES[Math.floorMod(PhoneConfig.I.caseColor, CASES.length)];
		switch (model()) {
			case 3: // classic: thick bezels, square screen, speaker and home button
				rr(g, -6, -26, W + 12, H + 52, 24, c);
				rr(g, W / 2 - 16, -15, 32, 4, 2, shade(c, 0.6f));
				rr(g, W / 2 - 30, -16, 6, 6, 3, 0xFF15171A);
				rr(g, W / 2 - 10, H + 6, 20, 20, 10, shade(c, 0.75f));
				rr(g, W / 2 - 8, H + 8, 16, 16, 8, c);
				rr(g, W / 2 - 3, H + 13, 6, 6, 1, shade(c, 0.6f));
				hit(W / 2 - 10, H + 6, 20, 20, f -> { if (!CallManager.inCall()) open(Page.HOME); });
				g.fill(0, 0, W, H, 0xFF000000);
				break;
			case 2: // punch hole: thinner frame
				rr(g, -4, -4, W + 8, H + 8, 17, c);
				rr(g, 0, 0, W, H, 14, 0xFF000000);
				break;
			default:
				rr(g, -5, -5, W + 10, H + 10, 18, c);
				rr(g, 0, 0, W, H, 14, 0xFF000000);
		}
	}

	/** Camera cutout in the screen, drawn above the content. */
	private static void cutout(GuiGraphics g) {
		switch (model()) {
			case 0: rr(g, W / 2 - 18, 4, 36, 10, 5, 0xFF000000); break;
			case 1: rr(g, W / 2 - 34, 0, 68, 13, 6, 0xFF000000); g.fill(W / 2 - 34, 0, W / 2 + 34, 6, 0xFF000000); break;
			case 2: rr(g, W / 2 - 4, 5, 8, 8, 4, 0xFF000000); break;
			default: break;
		}
	}

	/** Paints the corners of a rectangle outside a rounded edge of radius r (rounds off pictures such as video). */
	static void cornerMask(GuiGraphics g, int x, int y, int w, int h, int r, int c) {
		int q = 4;
		Gfx.push(g);
		Gfx.scale(g, 1f / q, 1f / q);
		int X = x * q, Y = y * q, WQ = w * q, HQ = h * q, R = r * q;
		for (int i = 0; i < R; i++) {
			double dy = R - i - 0.5;
			int in = R - (int) Math.floor(Math.sqrt(Math.max(0, (double) R * R - dy * dy)));
			if (in <= 0) continue;
			g.fill(X, Y + i, X + in, Y + i + 1, c); g.fill(X + WQ - in, Y + i, X + WQ, Y + i + 1, c);
			g.fill(X, Y + HQ - 1 - i, X + in, Y + HQ - i, c); g.fill(X + WQ - in, Y + HQ - 1 - i, X + WQ, Y + HQ - i, c);
		}
		Gfx.pop(g);
	}

	// ================= Einstieg =================

	/** Banner bei eingehendem Anruf bzw. Overlay während des Gesprächs, solange das Handy-Fenster zu ist. */
	public static void renderHud(GuiGraphics g) {
		Minecraft mc = Minecraft.getMinecraft();
		if (Gfx.screen() instanceof PhoneScreen || Gfx.hudHidden() || mc.theWorld == null) return;
		long now = System.currentTimeMillis();
		boolean inc = CallManager.phase == CallManager.Phase.INCOMING, in = CallManager.inCall();
		if (inc && !lastIncoming) bannerT0 = now;
		PhoneConfig c = PhoneConfig.I;
		boolean layout = Gfx.screen() instanceof PhoneLayoutScreen;
		if ((in && !lastIn) || c.docked != lastDocked) hudT0 = now;
		lastDocked = c.docked;
		lastIncoming = inc;
		if (inc) banner(g, now);
		if (c.docked || layout || (in && !inc && c.hudOverlay)) {
			float sc = c.dockScale / 100f * Phone3D.fitScale(g);
			float dir = c.dockX < 0.5f ? -1 : 1;
			float slide = layout ? 0 : (1 - ease((now - hudT0) / 450f)) * (PhoneUi.W * sc + 80) * dir;
			Phone3D.draw(g, c.dockX * g.guiWidth() + slide, c.dockY * g.guiHeight(), sc, c.dockYaw, c.dockPitch, c.dockRoll, c.dockOpacity / 100f);
		}
	}

	private static void banner(GuiGraphics g, long now) {
		int w = 214, x = (g.guiWidth() - w) / 2, y = 6 - (int) ((1 - ease((now - bannerT0) / 350f)) * 46);
		rr(g, x, y, w, 30, 15, 0xEE1C1C1E);
		face(g, x + 5, y + 5, 20, CallManager.peerUuid, CallManager.peerName);
		Gfx.text(g, font(), CallManager.peerName, x + 30, y + 6, WHITE);
		String hint = (CallManager.video ? "FaceTime Video" : "Phone") + " · " + GameSettings.getKeyDisplayString(PhoneMod.ANSWER.getKeyCode()) + " to answer";
		Gfx.text(g, font(), hint, x + 30, y + 17, GRAY);
		rr(g, x + w - 52, y + 5, 20, 20, 10, RED);
		bmp(g, x + w - 42, y + 15, 1, HANDSET, WHITE, 135);
		rr(g, x + w - 27, y + 5, 20, 20, 10, GREEN);
		bmp(g, x + w - 17, y + 15, 1, HANDSET, WHITE);
	}


	public static void render(GuiGraphics g, float ox, float oy, float s, boolean interactive) {
		PhoneUi.ox = ox; PhoneUi.oy = oy; PhoneUi.s = s; capture = interactive; cur = g;
		mxL = interactive ? (mouseX - ox) / s : -1;
		myL = interactive ? (mouseY - oy) / s : -1;
		long t0 = System.currentTimeMillis();
		boolean ended = t0 < CallManager.endedUntil;
		if (page != lastPage || CallManager.inCall() != lastIn || ended != lastEnded) { pageT0 = t0; lastPage = page; lastIn = CallManager.inCall(); lastEnded = ended; }
		appIdx = 0;
		if (interactive) hits.clear();
		clipTop = 0; clipBot = H;
		Gfx.push(g);
		Gfx.translate(g, ox, oy);
		Gfx.scale(g, s, s);
		frame(g);
		long now = System.currentTimeMillis();
		float tr = ease((now - pageT0) / 280f);
		Gfx.push(g);
		Gfx.translate(g, W / 2f, H / 2f); // sanftes Heranzoomen beim Seitenwechsel
		Gfx.scale(g, 0.94f + 0.06f * tr, 0.94f + 0.06f * tr);
		Gfx.translate(g, -W / 2f, -H / 2f);
		if (CallManager.inCall()) callScreen(g, now);
		else if (now < CallManager.endedUntil) endedScreen(g);
		else switch (page) {
			case HOME: home(g); break;
			case PHONE: phoneApp(g); break;
			case FACETIME: faceTime(g); break;
			case CONTACTS: contacts(g); break;
			case ADD: addContact(g); break;
			case MESSAGES: messages(g); break;
			case CHAT: chat(g); break;
			case SETTINGS: settings(g); break;
			case CLOCK: clock(g); break;
			case APPSTORE: appStore(g); break;
			case MINIAPP: miniApp(g); break;
			case WEB: web(g); break;
		}
		Gfx.pop(g);
		if (tr < 1) rr(g, 0, 0, W, H, 14, ((int) ((1 - tr) * 150) << 24));
		if (interactive) { // side buttons: dock / stow away / layout editor
			String[] labels = {"Dock", "Hide", "Layout"};
			for (int i = 0; i < 3; i++) {
				int bx = W + 14, by = 14 + i * 26, k = i;
				pressBegin(g, bx + 23, by + 10, mouseDown && hovered(bx, by, 46, 20));
				rr(g, bx, by, 46, 20, 10, 0xCC1C1C1E);
				textC(g, labels[i], bx + 23, by + 6, 0.8f, WHITE);
				hit(bx, by, 46, 20, f -> {
					PhoneConfig.I.docked = k == 0;
					PhoneConfig.save();
					Gfx.show(k == 2 ? new PhoneLayoutScreen() : null);
				});
				Gfx.pop(g);
			}
		}
		Gfx.push(g);
		Gfx.front(g); // über den Avatar-Ansichten (die bei z=50 rendern)
		statusBar(g);
		if (interactive) {
			rr(g, W / 2 - 28, H - 8, 56, 3, 1, 0xCCFFFFFF);
			hit(W / 2 - 40, H - 14, 80, 12, f -> { if (!CallManager.inCall()) open(Page.HOME); });
		}
		if (now < CallManager.toastUntil) {
			long age = now - (CallManager.toastUntil - 3000), left = CallManager.toastUntil - now;
			int slide = (int) ((1 - Math.min(ease(age / 220f), ease(left / 250f))) * 18);
			int tw = font().getStringWidth(CallManager.toast) + 14;
			rr(g, (W - tw) / 2, H - 40 + slide, tw, 16, 8, 0xEE3A3A3C);
			Gfx.text(g, font(), CallManager.toast, (W - tw) / 2 + 7, H - 36 + slide, WHITE);
		}
		if (pendingUrl != null && interactive) linkModal(g);
		Gfx.pop(g);
		Gfx.pop(g);
	}

	private static void linkModal(GuiGraphics g) {
		rr(g, 0, 0, W, H, 14, 0xB0000000);
		hit(0, 0, W, H, f -> { });
		rr(g, 14, 104, W - 28, 124, 14, 0xFF2C2C2E);
		textC(g, "Open link?", W / 2, 116, 1.1f, WHITE);
		String host;
		try { host = new URI(pendingUrl).getHost(); } catch (Exception e) { host = "?"; }
		textC(g, fit(host == null ? "?" : host, W - 44), W / 2, 140, 1f, 0xFFFFD60A);
		textC(g, "Opens in your web browser.", W / 2, 158, 0.7f, GRAY);
		textC(g, "Only open if you trust the site.", W / 2, 168, 0.7f, GRAY);
		rr(g, 22, 190, 56, 24, 12, 0xFF48484A);
		textC(g, "Cancel", 50, 198, 0.8f, WHITE);
		hit(22, 190, 56, 24, f -> pendingUrl = null);
		rr(g, W - 78, 190, 56, 24, 12, BLUE);
		textC(g, "Open", W - 50, 198, 0.9f, WHITE);
		hit(W - 78, 190, 56, 24, f -> { String u = pendingUrl; pendingUrl = null; Gfx.openUri(u); });
	}

	static float ease(float t) { t = Math.max(0, Math.min(1, t)); return 1 - (1 - t) * (1 - t) * (1 - t); }

	static void open(Page pg) {
		if (page == Page.WEB && pg != Page.WEB) WebView.close();
		if (pg == Page.APPSTORE) AppStore.refresh();
		page = pg; scroll = 0; dScroll = 0; editing = false;
		if (pg == Page.PHONE) seenMissed = System.currentTimeMillis();
	}

	// ================= Eingabe =================

	public static boolean click(double mx, double my) {
		double lx = (mx - ox) / s, ly = (my - oy) / s;
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hit h = hits.get(i);
			if (lx >= h.x && lx < h.x + h.w && ly >= h.y && ly < h.y + h.h) { h.fn.accept((lx - h.x) / h.w); return true; }
		}
		editing = false;
		return false;
	}

	public static void drag(double mx, double my) {
		double lx = (mx - ox) / s, ly = (my - oy) / s;
		for (Hit h : hits) if (h.drag && ly >= h.y - 4 && ly < h.y + h.h + 4 && lx >= h.x - 6 && lx < h.x + h.w + 6)
			h.fn.accept(Math.max(0, Math.min(1, (lx - h.x) / h.w)));
	}

	public static void scroll(double amount) {
		if (page == Page.HOME) { homePage = Math.max(0, Math.min(homePages() - 1, homePage - (int) Math.signum(amount))); return; } scroll = Math.max(0, Math.min(Math.max(0, contentH - viewH), scroll - (int) (amount * 18))); }

	public static boolean charTyped(char ch) {
		if (ch < 32) return false;
		if (editing) { if (editBuf.length() < 200) editBuf.append(ch); return true; }
		if (page == Page.WEB && WebView.ready()) { WebView.typed(ch, 0); return true; }
		if (page == Page.PHONE && keypad && !CallManager.inCall() && number.length() < 24) { number.append(ch); return true; }
		return false;
	}

	public static boolean backspace() {
		StringBuilder b = editing ? editBuf : (page == Page.PHONE && keypad ? number : null);
		if (b == null || b.length() == 0) return false;
		b.setLength(b.length() - 1);
		return true;
	}

	public static boolean enter() {
		if (editing) {
			String in = editBuf.toString().trim();
			if (editTarget.equals("chat")) { editBuf.setLength(0); Messages.send(chatUuid, chatName, in); scroll = 1 << 20; editing = true; return true; }
			editing = false;
			if (editTarget.equals("url")) navigate(in);
			else if (!in.isEmpty()) { PhoneConfig.I.relayUrl = in; PhoneConfig.save(); Relay.restart(); }
			return true;
		}
		if (page == Page.PHONE && keypad && number.length() > 0 && !CallManager.inCall()) { dial(false); return true; }
		return false;
	}

	// ================= Anrufe starten =================

	static void dial(boolean video) {
		String q = number.toString().trim();
		String digits = q.replaceAll("\\D", "");
		for (Relay.User u : Relay.users)
			if (u.name().equalsIgnoreCase(q) || (!digits.isEmpty() && u.number().replaceAll("\\D", "").equals(digits))) {
				number.setLength(0);
				CallManager.call(u.uuid(), u.name(), video);
				return;
			}
		for (PhoneConfig.Contact c : PhoneConfig.I.contacts)
			if (c.name().equalsIgnoreCase(q)) { callUuid(c.uuid(), c.name(), video); return; }
		CallManager.toast("Unreachable");
	}

	static void callUuid(String uuid, String name, boolean video) {
		if (online(uuid) == null) CallManager.toast(name + " is offline");
		else CallManager.call(uuid, name, video);
	}

	static Relay.User online(String uuid) {
		for (Relay.User u : Relay.users) if (u.uuid().equals(uuid)) return u;
		return null;
	}

	/** Eigene Kontakte; Sonderkonten sehen zusätzlich alle bekannten Spieler (nicht löschbar). */
	static List<PhoneConfig.Contact> allContacts() {
		List<PhoneConfig.Contact> l = new ArrayList<>(PhoneConfig.I.contacts);
		if (Relay.vip) {
			String me = myUuid();
			for (PhoneConfig.Contact k : Relay.known)
				if (!k.uuid().equals(me) && l.stream().noneMatch(c -> c.uuid().equals(k.uuid()))) l.add(k);
		}
		return l;
	}

	static String myUuid() { return Relay.myUuid(); }

	// ================= Seiten =================

	private static void home(GuiGraphics g) {
		String wf = PhoneConfig.I.wallpaperFile;
		Tex wt = wf.isEmpty() ? null : Wallpapers.tex(wf);
		if (wt != null) {
			Gfx.blit(g, wt, 0, 0, W, H, 510, 1032, 0xFFFFFFFF);
			rrGrad(g, 0, 0, W, H, 14, 0x1A000000, 0x66000000); // Lesbarkeit
		} else {
			int[] w = WALLS[Math.floorMod(PhoneConfig.I.wallpaper, WALLS.length)];
			rrGrad(g, 0, 0, W, H, 14, w[0], w[1]);
		}
		textC(g, LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")), W / 2, 40, 3f, WHITE);
		textC(g, LocalDate.now().format(DateTimeFormatter.ofPattern("MMMM d, yyyy", java.util.Locale.ENGLISH)), W / 2, 72, 1f, 0xCCFFFFFF);
		tiles(g);
		rr(g, 8, H - 68, W - 16, 50, 14, 0x55FFFFFF);
		int missed = 0;
		for (PhoneConfig.Recent r : PhoneConfig.I.recents) if (r.dir().equals("missed") && r.time() > seenMissed) missed++;
		app(g, 16, H - 61, "", GREEN, HANDSET, () -> open(Page.PHONE), missed);
		app(g, W / 2 - 18, H - 61, "", 0xFF30D158, "bubble", () -> open(Page.MESSAGES), Messages.unread.size());
		app(g, W - 16 - 36, H - 61, "", GREEN, CAMERA, () -> open(Page.FACETIME), 0);
	}

	private static void app(GuiGraphics g, int x, int y, String label, int col, String icon, Runnable r, int badge) {
		float pop = ease((System.currentTimeMillis() - pageT0 - appIdx++ * 70L) / 260f);
		boolean hv = hovered(x, y, 36, 44);
		float pk = hv && mouseDown ? 0.9f : 1f;
		Gfx.push(g);
		Gfx.translate(g, x + 18, y + 18);
		Gfx.scale(g, (0.5f + 0.5f * pop) * pk, (0.5f + 0.5f * pop) * pk);
		Gfx.translate(g, -x - 18, -y - 18);
		rr(g, x, y, 36, 36, 9, col);
		bmp(g, x + 18, y + 18, 3, icon, WHITE);
		if (!label.isEmpty()) textC(g, label, x + 18, y + 40, 0.75f, WHITE);
		if (badge > 0) { rr(g, x + 26, y - 4, 14, 14, 7, RED); textC(g, String.valueOf(badge), x + 33, y - 1, 0.9f, WHITE); }
		if (hv) rr(g, x, y, 36, 36, 9, 0x22FFFFFF);
		Gfx.pop(g);
		suppressHover = true;
		hit(x, y, 36, 44, f -> r.run());
		suppressHover = false;
	}

	private static void header(GuiGraphics g, String title) {
		rr(g, 2, 2, W - 4, H - 4, 12, 0xFF000000);
		text(g, title, 14, 22, 1.4f, WHITE);
	}

	private static void phoneApp(GuiGraphics g) {
		header(g, keypad ? "Keypad" : "Recents");
		tab(g, 20, "Recents", !keypad, () -> { keypad = false; scroll = 0; pageT0 = System.currentTimeMillis(); });
		tab(g, 92, "Keypad", keypad, () -> { keypad = true; pageT0 = System.currentTimeMillis(); });
		tabX += ((keypad ? 92 : 20) - tabX) * 0.25f; // Unterstreichung gleitet
		rr(g, Math.round(tabX), H - 18, 42, 2, 1, BLUE);
		if (keypad) {
			if (!Relay.myNumber.isEmpty()) text(g, "Me: " + Relay.myNumber, W - 14 - (int) (font().getStringWidth("Me: " + Relay.myNumber) * 0.7f), 27, 0.7f, GRAY);
			String shown = number.length() == 0 ? "Name or number" : fit(number + "_", W - 24);
			textC(g, shown, W / 2, 46, 1f, number.length() == 0 ? GRAY : WHITE);
			String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#"};
			for (int i = 0; i < 12; i++) {
				String k = keys[i];
				float kp = ease((System.currentTimeMillis() - pageT0 - i * 28L) / 220f);
				Gfx.push(g);
				Gfx.translate(g, 30 + (i % 3) * 55, 82 + (i / 3) * 42);
				Gfx.scale(g, kp, kp);
				Gfx.translate(g, -(30 + (i % 3) * 55), -(82 + (i / 3) * 42));
				circle(g, 30 + (i % 3) * 55, 82 + (i / 3) * 42, 17, 0xFF333336, k, () -> { if (number.length() < 24) number.append(k); });
				Gfx.pop(g);
			}
			circleIcon(g, 30, 262, 17, BLUE, CAMERA, () -> { if (number.length() > 0) dial(true); });
			circleIcon(g, W / 2, 262, 19, GREEN, HANDSET, () -> { if (number.length() > 0) dial(false); });
			circle(g, W - 30, 262, 17, 0xFF333336, "<", () -> { if (number.length() > 0) number.setLength(number.length() - 1); });
		} else {
			List<PhoneConfig.Recent> rs = PhoneConfig.I.recents;
			scrollArea(g, TOP, H - 34, () -> {
				if (rs.isEmpty()) hint(g, "No calls yet");
				for (PhoneConfig.Recent r : rs)
					row(g, r.name(), (r.video() ? "FaceTime " : "Phone ") + dirText(r) + " · " + ago(r.time()),
							r.dir().equals("missed") ? RED : WHITE, () -> callUuid(r.uuid(), r.name(), r.video()));
			});
		}
	}

	private static void faceTime(GuiGraphics g) {
		header(g, "FaceTime");
		String me = myUuid();
		scrollArea(g, TOP, H - 20, () -> {
			label(g, "Online");
			int n = 0;
			for (Relay.User u : Relay.users) if (!u.uuid().equals(me)) {
				n++;
				row(g, u.name(), "Tap for video call", WHITE, () -> CallManager.call(u.uuid(), u.name(), true));
			}
			if (n == 0) hint(g, Relay.state == Relay.S.ONLINE ? "Nobody else online" : "Relay not connected");
			label(g, "Contacts");
			for (PhoneConfig.Contact c : allContacts())
				if (online(c.uuid()) == null) row(g, c.name(), "Offline", GRAY, () -> CallManager.toast(c.name() + " is offline"));
		});
	}

	private static void contacts(GuiGraphics g) {
		header(g, "Contacts");
		circle(g, W - 24, 22, 9, BLUE, "+", () -> open(Page.ADD));
		scrollArea(g, TOP, H - 20, () -> {
			List<PhoneConfig.Contact> all = allContacts();
			if (all.isEmpty()) hint(g, "Tap + to add");
			for (PhoneConfig.Contact c : all) {
				Relay.User u = online(c.uuid());
				int y = ry;
				row(g, fit(c.name(), 66), u != null ? "Online · " + u.number() : "Offline", u != null ? WHITE : GRAY, () -> { });
				miniBtn(g, W - 8 - 66, y + 4, GREEN, HANDSET, () -> callUuid(c.uuid(), c.name(), false));
				miniBtn(g, W - 8 - 44, y + 4, BLUE, CAMERA, () -> callUuid(c.uuid(), c.name(), true));
				if (PhoneConfig.I.contacts.contains(c)) miniBtn(g, W - 8 - 22, y + 4, 0xFF48484A, null, () -> { PhoneConfig.I.contacts.remove(c); PhoneConfig.save(); });
			}
		});
	}

	private static void addContact(GuiGraphics g) {
		header(g, "New Contact");
		rr(g, W - 58, 17, 46, 16, 8, 0xFF2C2C2E);
		textC(g, "Back", W - 35, 21, 0.85f, BLUE);
		hit(W - 58, 17, 46, 16, f -> open(Page.CONTACTS));
		String me = myUuid();
		Map<String, String> cand = new LinkedHashMap<>(); // uuid -> name
		for (Relay.User u : Relay.users) cand.put(u.uuid(), u.name());
		NetHandlerPlayClient conn = Minecraft.getMinecraft().getNetHandler();
		if (conn != null) for (NetworkPlayerInfo pi : conn.getPlayerInfoMap())
			if (pi.getGameProfile().getId() != null) cand.putIfAbsent(pi.getGameProfile().getId().toString(), pi.getGameProfile().getName());
		scrollArea(g, TOP, H - 20, () -> {
			int n = 0;
			for (Map.Entry<String, String> e : cand.entrySet()) {
				if (e.getKey().equals(me) || PhoneConfig.I.contact(e.getKey()) != null) continue;
				n++;
				row(g, e.getValue(), online(e.getKey()) != null ? "Online via relay" : "On this server", WHITE, () -> {
					PhoneConfig.I.contacts.add(new PhoneConfig.Contact(e.getValue(), e.getKey()));
					PhoneConfig.save();
					open(Page.CONTACTS);
				});
			}
			if (n == 0) hint(g, "Nobody to add");
		});
	}

	private static void settings(GuiGraphics g) {
		header(g, "Settings");
		PhoneConfig c = PhoneConfig.I;
		scrollArea(g, TOP, H - 20, () -> {
			rowBegin(g);
			rr(g, 8, ry, W - 16, 44, 10, ROW);
			face(g, 16, ry + 6, 32, myUuid(), "");
			text(g, fit(Minecraft.getMinecraft().getSession().getUsername(), 96), 54, ry + 10, 1f, WHITE);
			text(g, Relay.myNumber.isEmpty() ? "–" : Relay.myNumber, 54, ry + 24, 0.8f, GRAY);
			rowEnd(g);
			ry += 48;
			value(g, "Profile picture", ProfilePics.hasOwn() ? "Change" : "Choose", BLUE, () -> { dropTarget = "profile"; pickImage(ProfilePics::setOwn); });
			if (ProfilePics.hasOwn()) value(g, "Remove profile picture", "", RED, ProfilePics::clearOwn);
			label(g, "Connection");
			String st = Relay.state == Relay.S.ONLINE ? "Connected" : Relay.state == Relay.S.CONNECTING ? "Connecting…" : "Disconnected";
			value(g, "Relay", st, Relay.state == Relay.S.ONLINE ? GREEN : RED, () -> { if (Relay.state == Relay.S.OFF) Relay.start(); else Relay.restart(); });
			value(g, "Default server", "Reset", BLUE, () -> { c.relayUrl = PhoneConfig.DEFAULT_RELAY; PhoneConfig.save(); Relay.restart(); });
			if (editing) {
				int y = ry;
				rr(g, 8, y, W - 16, 28, 8, 0xFF2C2C2E);
				text(g, "Server URL (Enter)", 16, y + 3, 0.7f, GRAY);
				text(g, fit(editBuf + (System.currentTimeMillis() / 500 % 2 == 0 ? "_" : ""), W - 32), 16, y + 14, 0.9f, WHITE);
				ry += 32;
			} else value(g, "Server URL", fit(c.relayUrl, 90), GRAY, () -> { editing = true; editTarget = "relay"; editBuf.setLength(0); editBuf.append(c.relayUrl); });
			if (!Relay.lastError.isEmpty() && Relay.state != Relay.S.ONLINE) hint(g, fit(Relay.lastError, W - 24));
			value(g, "My number", Relay.myNumber.isEmpty() ? "–" : Relay.myNumber, GRAY, () -> {
				if (!Relay.myNumber.isEmpty()) { GuiScreen.setClipboardString(Relay.myNumber); CallManager.toast("Number copied"); }
			});
			value(g, "Voice Chat", PhoneAudio.status().isEmpty() ? "Built-in" : PhoneAudio.status(), PhoneAudio.status().isEmpty() ? GREEN : RED, () -> { });
			label(g, "Calls");
			toggle(g, "Do Not Disturb", c.dnd, v -> c.dnd = v);
			toggle(g, "Ringtone", c.ringtoneOn, v -> c.ringtoneOn = v);
			value(g, "Ringtone sound", CallManager.RINGTONES[Math.floorMod(c.ringtone, 5)], BLUE, () -> { c.ringtone = (c.ringtone + 1) % 5; PhoneConfig.save(); });
			slider(g, "Ringtone volume", c.ringVolume, 0, 100, v -> c.ringVolume = v, "%");
			slider(g, "Microphone gain", c.micGain, 50, 200, v -> c.micGain = v, "%");
			toggle(g, "Speaker (louder)", c.speaker, v -> c.speaker = v);
			toggle(g, "Mute server voice chat", c.muteProximity, v -> c.muteProximity = v);
			toggle(g, "Camera on in FaceTime", c.videoDefault, v -> c.videoDefault = v);
			toggle(g, "Overlay during calls", c.hudOverlay, v -> c.hudOverlay = v);
			toggle(g, "Dock to screen edge", c.docked, v -> c.docked = v);
			value(g, "Position / rotation", "Edit layout…", BLUE, () -> Gfx.show(new PhoneLayoutScreen()));
			toggle(g, "Auto-connect", c.autoConnect, v -> c.autoConnect = v);
			label(g, "Appearance");
			value(g, "Browser logins", "Sign out of all", RED, () -> { WebView.clearCookies(); CallManager.toast("Signed out everywhere"); });
			value(g, "Phone model", MODELS[model()], BLUE, () -> { c.phoneModel = (model() + 1) % MODELS.length; PhoneConfig.save(); });
			value(g, "Case color", CASE_NAMES[Math.floorMod(c.caseColor, CASES.length)], BLUE, () -> { c.caseColor = (c.caseColor + 1) % CASES.length; PhoneConfig.save(); });
			value(g, "Font", FONTS[Math.floorMod(c.font, FONTS.length)], BLUE, () -> { c.font = (Math.floorMod(c.font, FONTS.length) + 1) % FONTS.length; PhoneConfig.save(); });
			value(g, "Wallpaper", fit(wallpaperName(), 80), BLUE, PhoneUi::nextWallpaper);
			value(g, "Choose wallpaper image", "Choose…", BLUE, () -> {
				dropTarget = "wall";
				pickImage(p -> { String n = Wallpapers.importFiles(Collections.singletonList(p)); if (n != null) { c.wallpaperFile = n; PhoneConfig.save(); } });
			});
			value(g, "Wallpaper folder", "Open folder", BLUE, () -> { Wallpapers.rescan(); Gfx.openFile(Wallpapers.DIR.toFile()); });
			hint(g, "Or put images into that folder");
		});
	}

	/** Systemdialog zur Bildauswahl (läuft asynchron, Callback im Hauptthread). */
	static void pickImage(Consumer<Path> cb) { Gfx.pickImage(cb); }

	static String wallpaperName() {
		PhoneConfig c = PhoneConfig.I;
		return !c.wallpaperFile.isEmpty() && Wallpapers.files().contains(c.wallpaperFile) ? c.wallpaperFile : WALL_NAMES[Math.floorMod(c.wallpaper, WALLS.length)];
	}

	/** Reihenfolge: eingebaute Hintergründe, dann Dateien aus config/phone/wallpapers. */
	static void nextWallpaper() {
		PhoneConfig c = PhoneConfig.I;
		List<String> f = Wallpapers.files();
		int cur = !c.wallpaperFile.isEmpty() && f.contains(c.wallpaperFile) ? WALLS.length + f.indexOf(c.wallpaperFile) : Math.floorMod(c.wallpaper, WALLS.length);
		int n = (cur + 1) % (WALLS.length + f.size());
		if (n < WALLS.length) { c.wallpaper = n; c.wallpaperFile = ""; } else c.wallpaperFile = f.get(n - WALLS.length);
		PhoneConfig.save();
	}

	// ================= Home-Raster, Store, Mini-Apps, Web =================

	static final class Tile {
		final String label, icon, letter;
		final int color;
		final Runnable r;
		Tile(String label, int color, String icon, String letter, Runnable r) { this.label = label; this.color = color; this.icon = icon; this.letter = letter; this.r = r; }
		String label() { return label; }
		int color() { return color; }
		String icon() { return icon; }
		String letter() { return letter; }
		Runnable r() { return r; }
	}

	static List<Tile> allTiles() {
		List<Tile> l = new ArrayList<>(Arrays.asList(
				new Tile("Contacts", 0xFF8E8E93, PERSON, null, () -> open(Page.CONTACTS)),
				new Tile("Settings", 0xFF636366, GEAR, null, () -> open(Page.SETTINGS)),
				new Tile("Clock", 0xFF2C2C2E, CLOCK, null, () -> open(Page.CLOCK)),
				new Tile("App Store", 0xFF0A84FF, "bag", null, () -> open(Page.APPSTORE)),
				new Tile("YouTube", 0xFFFF0033, "play", null, () -> openWeb("YouTube", "https://m.youtube.com/")),
				new Tile("Twitch", 0xFF9146FF, "bubble", null, () -> openWeb("Twitch", "https://m.twitch.tv/")),
				new Tile("TikTok", 0xFF111111, "note", null, () -> openWeb("TikTok", "https://www.tiktok.com/")),
				new Tile("Browser", 0xFF1E88E5, "globe", null, () -> { openWeb("Browser", "https://duckduckgo.com/"); webFree = true; })));
		for (MiniApp a : AppStore.installed())
			l.add(new Tile(a.name(), a.color(), a.icon().equals("letter") ? null : a.icon(), a.icon().equals("letter") ? a.name().substring(0, 1).toUpperCase() : null, () -> openApp(a)));
		return l;
	}

	static int homePages() { return Math.max(1, (allTiles().size() + 11) / 12); }

	private static void tiles(GuiGraphics g) {
		List<Tile> all = allTiles();
		homePage = Math.min(homePage, homePages() - 1);
		for (int i = homePage * 12; i < Math.min(all.size(), homePage * 12 + 12); i++) {
			int k = i - homePage * 12, x = 9 + (k % 4) * 40, y = 104 + (k / 4) * 52;
			Tile t = all.get(i);
			float pop = ease((System.currentTimeMillis() - pageT0 - k * 50L) / 260f);
			boolean hv = hovered(x, y, 32, 44);
			float sc = (0.5f + 0.5f * pop) * (hv && mouseDown ? 0.9f : 1f);
			Gfx.push(g);
			Gfx.translate(g, x + 16, y + 16);
			Gfx.scale(g, sc, sc);
			Gfx.translate(g, -x - 16, -y - 16);
			rr(g, x, y, 32, 32, 8, t.color());
			if (t.icon() != null) bmp(g, x + 16, y + 16, 2, t.icon(), WHITE); else textC(g, t.letter(), x + 16, y + 9, 1.8f, WHITE);
			if (hv) rr(g, x, y, 32, 32, 8, 0x22FFFFFF);
			Gfx.pop(g);
			textC(g, fit(t.label(), 52), x + 16, y + 36, 0.65f, WHITE);
			suppressHover = true;
			hit(x, y, 32, 44, f -> t.r().run());
			suppressHover = false;
		}
		int pg = homePages();
		if (pg > 1) for (int p = 0; p < pg; p++) {
			int dx = W / 2 - pg * 5 + p * 10;
			rr(g, dx, H - 82, 6, 6, 3, p == homePage ? WHITE : 0x66FFFFFF);
			int pp = p;
			hit(dx - 2, H - 84, 10, 10, f -> { homePage = pp; pageT0 = System.currentTimeMillis(); });
		}
	}

	/** Address bar input: full URL, bare domain, or a search query (DuckDuckGo). */
	static void navigate(String in) {
		if (in.isEmpty()) return;
		String url = in.matches("(?i)^https?://\\S+$") ? in
				: in.matches("^[^\\s/]+\\.[^\\s]+$") ? "https://" + in
				: "https://duckduckgo.com/?q=" + urlEncode(in);
		WebView.load(url);
	}

	private static String urlEncode(String s) {
		try { return java.net.URLEncoder.encode(s, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { throw new IllegalStateException(e); }
	}

	static void openWeb(String title, String url) { webTitle = title; webUrl = url; webFree = false; open(Page.WEB); }

	static void openApp(MiniApp a) { curApp = a; curPage = a.start(); backStack.clear(); open(Page.MINIAPP); }

	/** Links werden nie automatisch geöffnet: erst Bestätigung mit sichtbarer Domain; nur https (Store-Website: eigener Server). */
	static void confirmUrl(String url) {
		try {
			if (!url.startsWith(AppStore.baseUrl())) MiniApp.checkUrl(url);
			pendingUrl = url;
		} catch (IllegalArgumentException e) { CallManager.toast("Link blocked"); }
	}

	private static void backPill(GuiGraphics g, Runnable r) {
		rr(g, W - 58, 17, 46, 16, 8, 0xFF2C2C2E);
		textC(g, "Back", W - 35, 21, 0.85f, BLUE);
		hit(W - 58, 17, 46, 16, f -> r.run());
	}

	private static void appStore(GuiGraphics g) {
		header(g, "App Store");
		scrollArea(g, TOP, H - 20, () -> {
			if (!AppStore.status.isEmpty()) hint(g, AppStore.status);
			for (AppStore.Entry e : AppStore.entries) {
				boolean inst = AppStore.isInstalled(e.id());
				int y = ry;
				row(g, fit(e.name(), 80), fit(e.author() + ": " + e.desc(), (int) ((W - 56) / 0.7f)), WHITE, () -> {
					MiniApp a = AppStore.app(e.id());
					if (inst && a != null) openApp(a); else if (!inst) AppStore.install(e.id());
				});
				miniBtn(g, W - 8 - 22, y + 4, inst ? 0xFF48484A : GREEN, inst ? null : "plus", () -> { if (inst) AppStore.remove(e.id()); else AppStore.install(e.id()); });
			}
			value(g, "Upload apps", "Website", BLUE, () -> confirmUrl(AppStore.baseUrl()));
		});
	}

	private static void miniApp(GuiGraphics g) {
		MiniApp a = curApp;
		MiniApp.Page p = a == null ? null : a.pages().get(curPage);
		if (p == null) { header(g, "App"); return; }
		header(g, fit(p.title(), 75));
		if (!backStack.isEmpty()) backPill(g, () -> { curPage = backStack.pop(); scroll = 0; pageT0 = System.currentTimeMillis(); });
		scrollArea(g, TOP, H - 20, () -> {
			int idx = 0;
			for (MiniApp.Item it : p.items()) {
				int i = idx++;
				switch (it.type()) {
					case "heading": { text(g, fit(it.text(), (int) ((W - 28) / 1.2f)), 14, ry + 2, 1.2f, WHITE); ry += 18; break; }
					case "text": {
						for (String line : font().listFormattedStringToWidth(it.text(), (int) ((W - 28) / 0.85f))) {
							Gfx.push(g);
							Gfx.translate(g, 14, ry);
							Gfx.scale(g, 0.85f, 0.85f);
							Gfx.text(g, font(), line, 0, 0, 0xFFDDDDDD);
							Gfx.pop(g);
							ry += 10;
						}
						ry += 4;
						break;
					}
					case "divider": { g.fill(14, ry + 3, W - 14, ry + 4, 0xFF38383A); ry += 8; break; }
					case "counter": {
						String key = a.id() + curPage + i;
						int n = counters.getOrDefault(key, 0);
						value(g, fit(it.text(), 90), String.valueOf(n), GREEN, () -> counters.merge(key, 1, Integer::sum));
						break;
					}
					case "button": {
						rowBegin(g);
						rr(g, 12, ry, W - 24, 22, 11, BLUE);
						textC(g, fit(it.text(), W - 40), W / 2, ry + 7, 0.9f, WHITE);
						hit(12, ry, W - 24, 22, f -> { backStack.push(curPage); curPage = it.arg(); scroll = 0; pageT0 = System.currentTimeMillis(); });
						rowEnd(g);
						ry += 26;
						break;
					}
					case "link": {
						rowBegin(g);
						rr(g, 8, ry, W - 16, 22, 8, ROW);
						text(g, fit(it.text(), W - 50), 16, ry + 7, 0.9f, BLUE);
						text(g, "›", W - 22, ry + 6, 1f, GRAY);
						hit(8, ry, W - 16, 22, f -> confirmUrl(it.arg()));
						rowEnd(g);
						ry += 25;
						break;
					}
					default:
				}
			}
		});
	}

	static String chatUuid = "", chatName = "";

	private static void openChat(String uuid, String name) {
		chatUuid = uuid; chatName = name;
		Messages.unread.remove(uuid);
		open(Page.CHAT);
		scroll = 1 << 20; // ans Ende
		editing = true; editTarget = "chat"; editBuf.setLength(0); // Eingabefeld sofort aktiv: einfach lostippen
	}

	private static void messages(GuiGraphics g) {
		header(g, "Messages");
		scrollArea(g, TOP, H - 20, () -> {
			Map<String, String> all = new LinkedHashMap<>(); // uuid -> name; neueste Unterhaltung zuerst
			List<String> keys = new ArrayList<>(Messages.threads.keySet());
			java.util.Collections.reverse(keys);
			for (String k : keys) all.put(k, Messages.threads.get(k).name());
			for (PhoneConfig.Contact c : allContacts()) all.putIfAbsent(c.uuid(), c.name());
			if (all.isEmpty()) hint(g, "Add a contact first");
			for (Map.Entry<String, String> e : all.entrySet()) {
				Messages.Thread t = Messages.threads.get(e.getKey());
				String last = t == null || t.list().isEmpty() ? "No messages yet" : t.list().get(t.list().size() - 1).text();
				String name = Messages.unread.contains(e.getKey()) ? "● " + e.getValue() : e.getValue();
				row(g, fit(name, W - 40), fit(last, (int) ((W - 40) / 0.7f)), WHITE, () -> openChat(e.getKey(), e.getValue()));
			}
		});
	}

	private static List<String> wrap(String s, float maxPx, float sc) {
		List<String> out = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		for (String w : s.split(" ")) {
			while (font().getStringWidth(w) * sc > maxPx && w.length() > 1) { // zu langes Wort hart trennen
				int n = w.length();
				while (n > 1 && font().getStringWidth(w.substring(0, n)) * sc > maxPx) n--;
				if (cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); }
				out.add(w.substring(0, n));
				w = w.substring(n);
			}
			String t = cur.length() == 0 ? w : cur + " " + w;
			if (font().getStringWidth(t) * sc > maxPx && cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); cur.append(w); }
			else { cur.setLength(0); cur.append(t); }
		}
		if (cur.length() > 0 || out.isEmpty()) out.add(cur.toString());
		return out;
	}

	private static void chat(GuiGraphics g) {
		header(g, fit(chatName, 90));
		rr(g, W - 58, 17, 46, 16, 8, 0xFF2C2C2E);
		textC(g, "Back", W - 35, 21, 0.85f, BLUE);
		hit(W - 58, 17, 46, 16, f -> open(Page.MESSAGES));
		Messages.Thread t = Messages.threads.get(chatUuid);
		scrollArea(g, TOP, H - 46, () -> {
			if (t == null || t.list().isEmpty()) hint(g, "Say hi!");
			else for (Messages.Msg m : t.list()) {
				List<String> lines = wrap(m.text(), W - 70, 0.85f);
				int w = 12, h = lines.size() * 10 + 6;
				for (String l : lines) w = Math.max(w, (int) (font().getStringWidth(l) * 0.85f) + 12);
				int x = m.mine() ? W - 8 - w : 8;
				rr(g, x, ry, w, h, 8, m.mine() ? BLUE : 0xFF2C2C2E);
				for (int i = 0; i < lines.size(); i++) text(g, lines.get(i), x + 6, ry + 4 + i * 10, 0.85f, WHITE);
				ry += h + 4;
			}
		});
		boolean ed = editing && editTarget.equals("chat");
		rr(g, 6, H - 42, W - 44, 20, 10, 0xFF2C2C2E);
		String shown = ed ? fit(editBuf + (System.currentTimeMillis() / 500 % 2 == 0 ? "_" : ""), W - 62) : "Message";
		text(g, shown, 13, H - 36, 0.85f, ed ? WHITE : GRAY);
		hit(6, H - 42, W - 44, 20, f -> { editing = true; editTarget = "chat"; });
		circle(g, W - 20, H - 32, 9, GREEN, "↑", () -> { if (editBuf.length() > 0 && editTarget.equals("chat")) { Messages.send(chatUuid, chatName, editBuf.toString()); editBuf.setLength(0); scroll = 1 << 20; } });
	}

	static final int WV_X = 6, WV_W = W - 12;
	static int wvY() { return webFree ? 42 : 32; }
	static int wvH() { return H - 38 - wvY(); }

	private static void web(GuiGraphics g) {
		header(g, webFree ? "" : webTitle);
		if (!WebView.installed()) {
			hint2(g, "No Chrome, Edge or Brave found", 70); hint2(g, "for the built-in browser.", 82);
			rr(g, 12, 110, W - 24, 22, 11, BLUE);
			textC(g, "Open in browser", W / 2, 117, 0.9f, WHITE);
			hit(12, 110, W - 24, 22, f -> confirmUrl(webUrl));
			return;
		}
		if (!WebView.ready()) { WebView.open(webUrl, WV_W, wvH()); hint2(g, fit(WebView.status(), W - 20), 70); return; }
		if (webFree) { // address bar
			boolean ed = editing && editTarget.equals("url");
			rr(g, 6, 20, W - 12, 18, 9, 0xFF2C2C2E);
			String shown = ed ? fit(editBuf + (System.currentTimeMillis() / 500 % 2 == 0 ? "_" : ""), W - 30) : fit(WebView.url().replaceFirst("^https?://", ""), W - 30);
			text(g, shown, 14, 25, 0.85f, ed ? WHITE : GRAY);
			hit(6, 20, W - 12, 18, f -> { editing = true; editTarget = "url"; editBuf.setLength(0); editBuf.append(WebView.url()); });
		}
		rr(g, WV_X - 1, wvY() - 1, WV_W + 2, wvH() + 2, 4, 0xFF000000);
		WebView.open(webUrl, WV_W, wvH());
		clip(g, WV_X, wvY(), WV_W, wvH());
		WebView.draw(g, WV_X, wvY(), WV_W, wvH());
		g.disableScissor();
		int by = H - 34;
		webBtn(g, 6, by, "Back", WebView::back);
		webBtn(g, 47, by, "Home", () -> WebView.reload(webUrl));
		webBtn(g, 88, by, "Reload", () -> WebView.reload(null));
		webBtn(g, 129, by, "Login", () -> { WebView.signIn(WebView.url().isEmpty() ? webUrl : WebView.url()); CallManager.toast("Sign in in the window, then close it"); });
	}

	private static void webBtn(GuiGraphics g, int x, int y, String label, Runnable r) {
		rr(g, x, y, 36, 16, 8, 0xFF2C2C2E);
		textC(g, label, x + 18, y + 4, 0.75f, WHITE);
		hit(x, y, 36, 16, f -> r.run());
	}

	private static void hint2(GuiGraphics g, String t, int y) { textC(g, t, W / 2, y, 0.8f, GRAY); }

	/** Weiterleitung von Maus/Tastatur in den Browser, solange der Zeiger über der Ansicht liegt. */
	static boolean inWeb(double mx, double my) {
		if (page != Page.WEB || !WebView.ready() || CallManager.phase == CallManager.Phase.INCOMING) return false;
		double lx = (mx - ox) / s - WV_X, ly = (my - oy) / s - wvY();
		return lx >= 0 && ly >= 0 && lx < WV_W && ly < wvH() && pendingUrl == null;
	}
	static double webX(double mx) { return (mx - ox) / s - WV_X; }
	static double webY(double my) { return (my - oy) / s - wvY(); }

	private static void clock(GuiGraphics g) {
		header(g, "Clock");
		textC(g, LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")), W / 2, 70, 2.4f, WHITE);
		textC(g, LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d", java.util.Locale.ENGLISH)), W / 2, 100, 1f, GRAY);
		World lvl = Minecraft.getMinecraft().theWorld;
		if (lvl != null) {
			long t = Gfx.dayTime(lvl);
			long mins = (t % 24000) * 60 / 1000, h = (mins / 60 + 6) % 24;
			rr(g, 12, 140, W - 24, 56, 10, ROW);
			textC(g, "Minecraft", W / 2, 148, 0.9f, GRAY);
			textC(g, String.format("%02d:%02d", h, mins % 60), W / 2, 162, 2f, WHITE);
			textC(g, "Day " + (t / 24000 + 1), W / 2, 184, 0.8f, GRAY);
		}
	}

	// ================= Anruf-Bildschirme =================

	private static void callScreen(GuiGraphics g, long now) {
		CallManager.Phase ph = CallManager.phase;
		boolean videoView = ph == CallManager.Phase.ACTIVE && CallManager.video;
		String secs = String.format("%d:%02d", (now - CallManager.connectedAt) / 60000, (now - CallManager.connectedAt) / 1000 % 60);
		if (!videoView) {
			rrGrad(g, 0, 0, W, H, 14, 0xFF343A44, 0xFF0B0D10);
			if (ph != CallManager.Phase.ACTIVE) for (int k = 0; k < 2; k++) { // Klingel-Wellen
				float t = ((now % 2000) / 2000f + k * 0.5f) % 1f, rad = 34 + t * 50;
				rr(g, (int) (W / 2 - rad), (int) (86 - rad), (int) (rad * 2), (int) (rad * 2), (int) rad, ((int) ((1 - t) * 46) << 24) | 0xFFFFFF);
			}
			if (ph == CallManager.Phase.ACTIVE && now - CallManager.connectedAt < 900) { // Verbindungs-Welle
				float t = (now - CallManager.connectedAt) / 900f, rad = 34 + t * 60;
				rr(g, (int) (W / 2 - rad), (int) (86 - rad), (int) (rad * 2), (int) (rad * 2), (int) rad, ((int) ((1 - t) * 80) << 24) | 0x30D158);
			}
			float br = 1 + 0.025f * (float) Math.sin(now / 450.0);
			Gfx.push(g);
			Gfx.translate(g, W / 2f, 86);
			Gfx.scale(g, br, br);
			Gfx.translate(g, -W / 2f, -86);
			face(g, W / 2 - 32, 54, 64, CallManager.peerUuid, CallManager.peerName);
			Gfx.pop(g);
			textC(g, fit(CallManager.peerName, W - 20), W / 2, 130, 1.5f, WHITE);
			if (!CallManager.group.isEmpty()) textC(g, fit("Group: " + String.join(", ", CallManager.group), W - 16), W / 2, 142, 0.7f, GRAY);
			String dots = "...".substring(0, (int) (now / 400 % 4));
			String sub = ph == CallManager.Phase.OUTGOING ? (CallManager.video ? "FaceTime Video" : "Calling") + dots
					: ph == CallManager.Phase.INCOMING ? (CallManager.video ? "FaceTime Video" : "Phone") : secs;
			textC(g, sub, W / 2, 152, 1f, GRAY);
			if (ph == CallManager.Phase.ACTIVE && !PhoneAudio.status().isEmpty())
				textC(g, PhoneAudio.status()+": no audio", W / 2, 168, 0.8f, RED);
		} else videoView(g, now, secs);
		switch (ph) {
			case INCOMING: {
				circleIconR(g, 40, H - 62, 21, RED, HANDSET, 135, CallManager::hangup);
				textC(g, "Decline", 40, H - 36, 0.8f, WHITE);
				float pulse = 1 + 0.07f * (float) Math.sin(now / 160.0);
				Gfx.push(g);
				Gfx.translate(g, W - 40, H - 62);
				Gfx.scale(g, pulse, pulse);
				Gfx.translate(g, -(W - 40), -(H - 62));
				circleIcon(g, W - 40, H - 62, 21, GREEN, CallManager.video ? CAMERA : HANDSET, CallManager::accept);
				Gfx.pop(g);
				textC(g, "Accept", W - 40, H - 36, 0.8f, WHITE);
				break;
			}
			case OUTGOING: {
				circleIconR(g, W / 2, H - 56, 21, RED, HANDSET, 135, CallManager::hangup);
				textC(g, "End", W / 2, H - 30, 0.8f, WHITE);
				break;
			}
			case ACTIVE: controls(g); break;
			default:
		}
	}

	private static void controls(GuiGraphics g) {
		PhoneConfig c = PhoneConfig.I;
		boolean v = CallManager.video;
		if (v) rr(g, 8, H - 98, W - 16, 86, 16, 0x99000000);
		int n = v ? 5 : 3, cy = H - 76;
		for (int i = 0; i < n; i++) {
			int cx = (int) ((i + 0.5f) * W / n);
			switch (i) {
				case 0: toggleCircle(g, cx, cy, MIC, CallManager.muted, "mute", () -> { CallManager.muted = !CallManager.muted; }); break;
				case 1: toggleCircle(g, cx, cy, SPEAKER, c.speaker, "speaker", () -> { c.speaker = !c.speaker; PhoneConfig.save(); }); break;
				case 2: if (v) toggleCircle(g, cx, cy, CAMERA, CallManager.camOn, "camera", () -> { CallManager.camOn = !CallManager.camOn; }); else addBtn(g, cx, cy); break;
				case 3: toggleCircle(g, cx, cy, FLIP, CallManager.flip, "selfie", () -> { CallManager.flip = !CallManager.flip; }); break; // 1.8.9: flip = front camera
				default: addBtn(g, cx, cy);
			}
		}
		circleIconR(g, W / 2, H - 38, 18, RED, HANDSET, 135, CallManager::hangup);
		textC(g, "end", W / 2, H - 16, 0.7f, WHITE);
		if (addPick) addOverlay(g);
	}

	static boolean addPick;

	private static void addBtn(GuiGraphics g, int cx, int cy) {
		toggleCircle(g, cx, cy, PERSON, false, "add", () -> { addPick = true; scroll = 0; });
	}

	/** Auswahl, wen man zum laufenden Anruf hinzufügt (Gruppenanruf, nur Sprache). */
	private static void addOverlay(GuiGraphics g) {
		rr(g, 2, 2, W - 4, H - 4, 12, 0xF2000000);
		hit(0, 0, W, H, f -> { });
		text(g, "Add to call", 14, 22, 1.2f, WHITE);
		rr(g, W - 58, 17, 46, 16, 8, 0xFF2C2C2E);
		textC(g, "Cancel", W - 35, 21, 0.85f, BLUE);
		hit(W - 58, 17, 46, 16, f -> addPick = false);
		scrollArea(g, TOP, H - 20, () -> {
			int n = 0;
			for (PhoneConfig.Contact c : allContacts()) {
				Relay.User u = online(c.uuid());
				if (u == null || c.uuid().equals(CallManager.peerUuid) || CallManager.group.contains(c.name())) continue;
				n++;
				row(g, fit(c.name(), W - 40), u.number(), WHITE, () -> { CallManager.invite(c.uuid()); addPick = false; });
			}
			if (n == 0) hint(g, "Nobody online to add");
		});
	}

	private static void toggleCircle(GuiGraphics g, int cx, int cy, String icon, boolean on, String label, Runnable r) {
		float k = knob.getOrDefault("tc" + label, on ? 1f : 0f);
		k += ((on ? 1f : 0f) - k) * 0.3f;
		knob.put("tc" + label, k);
		pressBegin(g, cx, cy, mouseDown && hovered(cx - 15, cy - 15, 30, 30));
		rr(g, cx - 15, cy - 15, 30, 30, 15, lerp(0xAA48484A, 0xFFFFFFFF, k));
		bmp(g, cx, cy, 2, icon, lerp(0xFFFFFFFF, 0xFF000000, k));
		textC(g, label, cx, cy + 18, 0.7f, WHITE);
		hit(cx - 15, cy - 15, 30, 30, f -> r.run());
		Gfx.pop(g);
	}

	private static void videoView(GuiGraphics g, long now, String secs) {
		rrGrad(g, 0, 0, W, H, 14, 0xFF3B5B7A, 0xFF16222E);
		boolean flip = false; // 1.8.9 port: flip switches the own camera to a selfie (see Selfie) instead of swapping the views
		clip(g, 2, 2, W - 4, H - 4);
		Tex big = flip ? VideoFeed.local() : VideoFeed.remote();
		boolean mainOk = big != null;
		if (mainOk) { int[] sz = flip ? VideoFeed.localSize() : VideoFeed.remoteSize(); Gfx.blit(g, big, 2, 2, W - 4, H - 4, sz[0], sz[1], 0xFFFFFFFF); }
		else mainOk = avatarView(g, false, W / 2f, 44 + 126, 140); // peer without video frames (e.g. older mod version): player figure
		g.disableScissor();
		if (big != null) cornerMask(g, 2, 2, W - 4, H - 4, 12, 0xFF000000); // video has the screen's round corners
		if (!mainOk) {
			face(g, W / 2 - 24, 70, 48, flip ? myUuid() : CallManager.peerUuid, flip ? "" : CallManager.peerName);
			textC(g, flip ? "Camera off" : "Waiting for video…", W / 2, 124, 0.9f, GRAY);
		}
		// Selbstansicht / Gegenüber als Bild-im-Bild
		rr(g, W - 64, 24, 58, 76, 8, 0xFF14181D);
		clip(g, W - 62, 26, 54, 72);
		Tex small = flip ? VideoFeed.remote() : VideoFeed.local();
		boolean pipOk = small != null;
		if (pipOk) { int[] sz = flip ? VideoFeed.remoteSize() : VideoFeed.localSize(); int pw = 72 * sz[0] / Math.max(1, sz[1]); Gfx.blit(g, small, W - 35 - pw / 2, 26, pw, 72, sz[0], sz[1], 0xFFFFFFFF); }
		else pipOk = avatarView(g, true, W - 35, 30 + 32, 36); // own figure (only while the own camera is on)
		g.disableScissor();
		cornerMask(g, W - 62, 26, 54, 72, 6, 0xFF14181D);
		if (!pipOk) textC(g, "off", W - 35, 58, 0.8f, GRAY);
		CallManager.Remote r = CallManager.remote;
		textC(g, fit(CallManager.peerName, 90), 52, 24, 1.3f, WHITE);
		textC(g, secs, 52, 38, 0.9f, 0xCCFFFFFF);
		if (r != null && now - r.at() < 1500) textC(g, "♥ " + String.format("%.1f", r.health()), 52, 50, 1.2f, 0xFFFF5555);
	}

	/** Rendert die Spielerfigur (self=eigene, sonst Gegenüber) mittig bei cx/cy. Liefert false, wenn kein Bild vorliegt. */
	private static boolean avatarView(GuiGraphics g, boolean self, float cx, float cy, int sc) {
		Minecraft mc = Minecraft.getMinecraft();
		Avatar a;
		if (self) {
			EntityPlayerSP p = mc.thePlayer;
			if (p == null || !CallManager.camOn) return false;
			a = Avatar.of(p.getUniqueID(), p.getName());
			if (a == null) return false;
			a.pose(CallManager.relYaw(p), p.rotationPitch, p.isSneaking(), Avatar.itemsOf(p));
		} else {
			CallManager.Remote r = CallManager.remote;
			if (r == null || System.currentTimeMillis() - r.at() > 1500) return false;
			a = Avatar.of(CallManager.peerId(), CallManager.peerName);
			if (a == null) return false;
			a.pose(r.rel(), r.pitch(), r.sneak(), r.items());
		}
		Gfx.entity(g, a, cx, cy, sc);
		return true;
	}

	private static void endedScreen(GuiGraphics g) {
		rrGrad(g, 0, 0, W, H, 14, 0xFF343A44, 0xFF0B0D10);
		face(g, W / 2 - 32, 80, 64, CallManager.peerUuid, CallManager.peerName);
		textC(g, fit(CallManager.peerName, W - 20), W / 2, 156, 1.5f, WHITE);
		textC(g, CallManager.endText, W / 2, 178, 1f, GRAY);
		long left = CallManager.endedUntil - System.currentTimeMillis();
		if (left < 600) rr(g, 0, 0, W, H, 14, ((int) ((1 - left / 600f) * 255) << 24)); // blendet aus
	}

	private static void statusBar(GuiGraphics g) {
		text(g, LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")), 16, 6, 0.9f, WHITE);
		cutout(g);
		int col = Relay.state == Relay.S.ONLINE ? WHITE : Relay.state == Relay.S.CONNECTING ? 0xFFFFD60A : 0xFF636366;
		int lit = Relay.state == Relay.S.CONNECTING ? (int) (System.currentTimeMillis() / 250 % 5) : 4;
		for (int i = 0; i < 4; i++) g.fill(W - 44 + i * 4, 13 - i * 2, W - 42 + i * 4, 14, i < lit ? col : 0xFF3A3A3C);
		if (CallManager.phase == CallManager.Phase.ACTIVE && PhoneAudio.micOk()) text(g, "MIC", W - 26, 6, 0.8f, GREEN);
	}

	// ================= Zeilen / Widgets =================

	private static void scrollArea(GuiGraphics g, int top, int bot, Runnable body) {
		viewH = bot - top;
		clip(g, 2, top, W - 4, viewH);
		clipTop = top; clipBot = bot;
		dScroll += (scroll - dScroll) * 0.3f;
		if (Math.abs(scroll - dScroll) < 0.5f) dScroll = scroll;
		int off = Math.round(dScroll);
		ry = top - off;
		rowIdx = 0;
		body.run();
		contentH = ry + off - top;
		g.disableScissor();
		clipTop = 0; clipBot = H;
		scroll = Math.max(0, Math.min(scroll, Math.max(0, contentH - viewH)));
	}

	private static void row(GuiGraphics g, String title, String sub, int color, Runnable r) {
		rowBegin(g);
		rr(g, 8, ry, W - 16, 28, 8, ROW);
		text(g, title, 16, ry + 4, 1f, color);
		text(g, sub, 16, ry + 16, 0.7f, GRAY);
		hit(8, ry, W - 16, 28, f -> r.run());
		rowEnd(g);
		ry += 31;
	}

	private static void value(GuiGraphics g, String label, String val, int valColor, Runnable r) {
		rowBegin(g);
		rr(g, 8, ry, W - 16, 22, 8, ROW);
		text(g, label, 16, ry + 7, 0.9f, WHITE);
		text(g, val, W - 16 - (int) (font().getStringWidth(val) * 0.9f), ry + 7, 0.9f, valColor);
		hit(8, ry, W - 16, 22, f -> r.run());
		rowEnd(g);
		ry += 25;
	}

	private static void toggle(GuiGraphics g, String label, boolean on, Consumer<Boolean> set) {
		rowBegin(g);
		rr(g, 8, ry, W - 16, 22, 8, ROW);
		text(g, label, 16, ry + 7, 0.9f, WHITE);
		float k = knob.getOrDefault(label, on ? 1f : 0f);
		k += ((on ? 1f : 0f) - k) * 0.3f;
		knob.put(label, k);
		rr(g, W - 16 - 26, ry + 4, 26, 14, 7, lerp(0xFF48484A, GREEN, k));
		rr(g, W - 16 - 24 + Math.round(12 * k), ry + 6, 10, 10, 5, WHITE);
		hit(8, ry, W - 16, 22, f -> { set.accept(!on); PhoneConfig.save(); });
		rowEnd(g);
		ry += 25;
	}

	private static void slider(GuiGraphics g, String label, int val, int min, int max, Consumer<Integer> set, String unit) {
		rowBegin(g);
		rr(g, 8, ry, W - 16, 34, 8, ROW);
		text(g, label, 16, ry + 5, 0.9f, WHITE);
		String v = val + unit;
		text(g, v, W - 16 - (int) (font().getStringWidth(v) * 0.9f), ry + 5, 0.9f, GRAY);
		int tx = 16, tw = W - 32, ty = ry + 22;
		rr(g, tx, ty, tw, 4, 2, 0xFF48484A);
		int kx = tx + (int) (tw * (val - min) / (float) (max - min));
		rr(g, tx, ty, Math.max(2, kx - tx), 4, 2, BLUE);
		rr(g, kx - 4, ty - 2, 8, 8, 4, WHITE);
		hit(tx, ry + 16, tw, 14, f -> { set.accept((int) Math.round(min + f * (max - min))); }, true);
		rowEnd(g);
		ry += 37;
	}

	private static void label(GuiGraphics g, String t) {
		text(g, t.toUpperCase(), 14, ry + 3, 0.7f, GRAY);
		ry += 14;
	}

	private static void hint(GuiGraphics g, String t) {
		text(g, t, 14, ry + 3, 0.8f, GRAY);
		ry += 16;
	}

	private static void tab(GuiGraphics g, int x, String label, boolean active, Runnable r) {
		text(g, label, x, H - 28, 1f, active ? BLUE : GRAY);
		hit(x - 6, H - 32, 64, 16, f -> r.run());
	}

	private static void miniBtn(GuiGraphics g, int x, int y, int col, String icon, Runnable r) {
		rr(g, x, y, 20, 20, 10, col);
		if (icon != null) bmp(g, x + 10, y + 10, 1, icon, WHITE); else textC(g, "x", x + 10, y + 6, 1f, WHITE);
		hit(x, y, 20, 20, f -> r.run());
	}

	private static void circle(GuiGraphics g, int cx, int cy, int r, int bg, String label, Runnable run) {
		pressBegin(g, cx, cy, mouseDown && hovered(cx - r, cy - r, r * 2, r * 2));
		rr(g, cx - r, cy - r, r * 2, r * 2, r, bg);
		textC(g, label, cx, cy - 4, 1.2f, WHITE);
		hit(cx - r, cy - r, r * 2, r * 2, f -> run.run());
		Gfx.pop(g);
	}

	private static void circleIcon(GuiGraphics g, int cx, int cy, int r, int bg, String icon, Runnable run) { circleIconR(g, cx, cy, r, bg, icon, 0, run); }

	private static void circleIconR(GuiGraphics g, int cx, int cy, int r, int bg, String icon, float rot, Runnable run) {
		pressBegin(g, cx, cy, mouseDown && hovered(cx - r, cy - r, r * 2, r * 2));
		rr(g, cx - r, cy - r, r * 2, r * 2, r, bg);
		bmp(g, cx, cy, 2, icon, WHITE, rot);
		hit(cx - r, cy - r, r * 2, r * 2, f -> run.run());
		Gfx.pop(g);
	}

	// ================= Zeichen-Helfer =================

	static boolean hovered(int x, int y, int w, int h) { return mxL >= x && mxL < x + w && myL >= y && myL < y + h; }

	/** Druck-Animation: Element schrumpft leicht, solange die Maus darauf gedrückt ist. */
	private static void pressBegin(GuiGraphics g, int cx, int cy, boolean pressed) {
		Gfx.push(g);
		float k = pressed ? 0.92f : 1f;
		Gfx.translate(g, cx, cy);
		Gfx.scale(g, k, k);
		Gfx.translate(g, -cx, -cy);
	}

	private static void rowBegin(GuiGraphics g) {
		float t = ease((System.currentTimeMillis() - pageT0 - rowIdx++ * 45L) / 300f);
		Gfx.push(g);
		Gfx.translate(g, (1 - t) * 26, 0);
	}

	private static void rowEnd(GuiGraphics g) { Gfx.pop(g); }

	private static void hit(int x, int y, int w, int h, DoubleConsumer fn) { hit(x, y, w, h, fn, false); }

	private static void hit(int x, int y, int w, int h, DoubleConsumer fn, boolean drag) {
		if (!capture) return;
		int y0 = Math.max(y, clipTop), y1 = Math.min(y + h, clipBot);
		if (y1 <= y0) return;
		hits.add(new Hit(x, y0, w, y1 - y0, fn, drag));
		if (!suppressHover && !drag && mxL >= x && mxL < x + w && myL >= y0 && myL < y1) // Hover-/Druck-Feedback
			rr(cur, x, y0, w, y1 - y0, w == h ? w / 2 : Math.min(9, w / 2), mouseDown ? 0x40FFFFFF : 0x1CFFFFFF);
	}

	private static void clip(GuiGraphics g, int x, int y, int w, int h) {
		Gfx.scissor(g, Math.round(ox + x * s), Math.round(oy + y * s), Math.round(ox + (x + w) * s), Math.round(oy + (y + h) * s), x, y, w, h);
	}

	static void rr(GuiGraphics g, int x, int y, int w, int h, int r, int c) { rrGrad(g, x, y, w, h, r, c, c); }

	/** Abgerundetes Rechteck in höherer Auflösung (Ecken in 1/q-Schritten, damit sie bei jeder Skalierung glatt bleiben). */
	static void rrGrad(GuiGraphics g, int x, int y, int w, int h, int r, int c1, int c2) {
		r = Math.min(r, Math.min(w, h) / 2);
		int q = r >= 40 ? 1 : r >= 20 ? 2 : 4;
		Gfx.push(g);
		Gfx.scale(g, 1f / q, 1f / q);
		int X = x * q, Y = y * q, WQ = w * q, HQ = h * q, R = r * q;
		boolean solid = c1 == c2;
		float den = Math.max(1, HQ - 1);
		for (int i = 0; i < R; i++) {
			double dy = R - i - 0.5;
			int in = R - (int) Math.floor(Math.sqrt(Math.max(0, (double) R * R - dy * dy)));
			g.fill(X + in, Y + i, X + WQ - in, Y + i + 1, solid ? c1 : lerp(c1, c2, i / den));
			g.fill(X + in, Y + HQ - 1 - i, X + WQ - in, Y + HQ - i, solid ? c1 : lerp(c1, c2, (HQ - 1 - i) / den));
		}
		if (HQ - 2 * R > 0) {
			if (solid) g.fill(X, Y + R, X + WQ, Y + HQ - R, c1);
			else g.fillGradient(X, Y + R, X + WQ, Y + HQ - R, lerp(c1, c2, R / den), lerp(c1, c2, (HQ - R) / den));
		}
		Gfx.pop(g);
	}

	private static int lerp(int a, int b, float t) {
		int out = 0;
		for (int sh = 0; sh <= 24; sh += 8) out |= ((int) (((a >> sh) & 255) * (1 - t) + ((b >> sh) & 255) * t) & 255) << sh;
		return out;
	}

	private static final Map<String, Tex> ICONS = new HashMap<>();

	/** Hochaufgelöstes Icon (weiße Textur, getönt), zentriert bei cx/cy; px*10 Logikeinheiten groß. */
	private static void bmp(GuiGraphics g, int cx, int cy, int px, String icon, int color) { bmp(g, cx, cy, px, icon, color, 0); }

	private static void bmp(GuiGraphics g, int cx, int cy, int px, String icon, int color, float rot) {
		int sz = px * 10;
		Tex rl = ICONS.computeIfAbsent(icon, n -> Gfx.tex("textures/gui/icons/" + n + ".png"));
		Gfx.push(g);
		Gfx.translate(g, cx, cy);
		if (rot != 0) Gfx.rotate(g, rot);
		Gfx.blit(g, rl, -sz / 2, -sz / 2, sz, sz, 128, 128, color);
		Gfx.pop(g);
	}

	private static void text(GuiGraphics g, String t, int x, int y, float sc, int color) {
		Gfx.push(g);
		Gfx.translate(g, x, y);
		Gfx.scale(g, sc, sc);
		Gfx.text(g, font(), t, 0, 0, color);
		Gfx.pop(g);
	}

	private static void textC(GuiGraphics g, String t, int cx, int y, float sc, int color) {
		text(g, t, cx - (int) (font().getStringWidth(t) * sc / 2), y, sc, color);
	}

	private static String fit(String t, int maxPx) {
		FontRenderer f = font();
		return f.getStringWidth(t) <= maxPx ? t : f.trimStringToWidth(t, maxPx - f.getStringWidth("…")) + "…";
	}

	private static void face(GuiGraphics g, int x, int y, int size, String uuid, String name) {
		try {
			UUID id = UUID.fromString(uuid);
			Tex pic = ProfilePics.tex(uuid);
			if (pic != null) { Gfx.blit(g, pic, x, y, size, size, 96, 96, 0xFFFFFFFF); return; }
			Avatar a = Avatar.of(id, name);
			Gfx.face(g, a, id, x, y, size);
		} catch (IllegalArgumentException ignored) { /* leere UUID im Moment ohne Anruf */ }
	}

	private static String dirText(PhoneConfig.Recent r) {
		switch (r.dir()) {
			case "in": return "In " + dur(r.secs());
			case "out": return "Out " + (r.secs() > 0 ? dur(r.secs()) : "–");
			default: return "Missed";
		}
	}

	private static String dur(int s) { return s / 60 + ":" + String.format("%02d", s % 60); }

	private static String ago(long t) {
		long m = (System.currentTimeMillis() - t) / 60000;
		return m < 1 ? "now" : m < 60 ? m + "m" : m < 1440 ? m / 60 + "h" : m / 1440 + "d";
	}
}
