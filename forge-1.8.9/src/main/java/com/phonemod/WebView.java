package com.phonemod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import org.lwjgl.input.Keyboard;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Built-in browser for 1.8.9 without MCEF. There is no Chromium mod for this version, so the phone drives a Chromium browser
 * that is already installed (Edge, Chrome, Brave, Vivaldi, Opera or Chromium) in headless mode, with its own profile inside
 * the game's config folder, over the Chrome DevTools Protocol:
 *  - the page is rendered by the browser at phone size and streamed back as JPEG frames (Page.startScreencast),
 *    which are shown as a texture like the FaceTime video;
 *  - clicks, wheel and keys are sent as Input.dispatch* events;
 *  - sound plays from the browser process itself.
 * Nothing needs to be downloaded and everything runs in Java 8. The browser only listens on 127.0.0.1, on a random port,
 * and is ended with the game. The API matches the Fabric version, so PhoneUi is unchanged.
 */
public final class WebView {
	/** Browser pixels per phone UI unit (sharper pages). */
	public static final int PPU = 3;
	/** CSS width of the page: mobile layout, a bit wider than a real phone so more fits on the small screen. */
	private static final int CSS_W = 390;
	private static final String MOBILE_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
	/** Run on every page: links and window.open stay in this one view (there are no other windows to show). */
	private static final String SAME_WINDOW = "(()=>{window.open=function(u){if(u)location.href=u;return null;};"
			+ "document.addEventListener('click',e=>{const a=e.target&&e.target.closest&&e.target.closest('a[target]');if(a)a.removeAttribute('target');},true);})()";

	private enum St { OFF, STARTING, READY, FAILED }

	private static volatile St state = St.OFF;
	private static volatile String error = "";
	private static volatile Process proc;
	private static volatile WsClient ws;
	private static final AtomicInteger IDS = new AtomicInteger();
	private static final ExecutorService DEC = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "phone-web-dec"); t.setDaemon(true); return t; });
	private static volatile boolean decoding, casting;
	private static volatile String curUrl = "", wantUrl;
	private static volatile int pw, ph; // page size in device pixels
	private static volatile Tex tex;
	private static volatile int tw, th;
	private static volatile int buttons;
	private static File exe;
	private static boolean searched;

	private WebView() {}

	// ================= browser discovery =================

	/** Installed Chromium-based browser, or the one set in phone.json ("browserPath"); null if none. */
	static synchronized File findBrowser() {
		if (searched) return exe;
		searched = true;
		List<String> c = new ArrayList<>();
		String own = PhoneConfig.I.browserPath;
		if (own != null && !own.trim().isEmpty()) c.add(own.trim());
		String os = System.getProperty("os.name", "").toLowerCase();
		if (os.contains("win")) {
			String[] roots = {System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)"), System.getenv("LOCALAPPDATA")};
			String[] rel = {"Microsoft\\Edge\\Application\\msedge.exe", "Google\\Chrome\\Application\\chrome.exe",
					"BraveSoftware\\Brave-Browser\\Application\\brave.exe", "Vivaldi\\Application\\vivaldi.exe", "Chromium\\Application\\chrome.exe"};
			for (String r : rel) for (String root : roots) if (root != null) c.add(root + "\\" + r);
		} else if (os.contains("mac")) {
			for (String app : new String[] {"Google Chrome", "Microsoft Edge", "Brave Browser", "Chromium", "Vivaldi"})
				c.add("/Applications/" + app + ".app/Contents/MacOS/" + app);
		} else {
			for (String n : new String[] {"google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "microsoft-edge", "brave-browser", "vivaldi"})
				for (String d : new String[] {"/usr/bin/", "/usr/local/bin/", "/snap/bin/", "/opt/google/chrome/"}) c.add(d + n);
		}
		for (String p : c) { File f = new File(p); if (f.isFile() && f.canExecute()) { exe = f; break; } }
		return exe;
	}

	// ================= API used by PhoneUi =================

	/** True while a browser can be used: one is installed (the page then shows "Loading" until it is up). */
	public static boolean installed() { return findBrowser() != null; }
	public static boolean ready() { return state == St.READY && ws != null; }
	static String status() { return signingIn ? "Sign in in the browser window, then close it" : state == St.FAILED ? "Browser failed: " + error : "Starting " + (exe != null ? exe.getName() : "browser") + "…"; }

	/** Called every frame while the web page is shown. Starts the browser the first time, then keeps size and URL in step. */
	public static void open(String url, int w, int h) {
		if (signingIn) return;
		int nw = w * PPU, nh = h * PPU;
		if (state == St.OFF) {
			if (!allowed(url)) return;
			wantUrl = url; pw = nw; ph = nh;
			state = St.STARTING;
			Thread t = new Thread(WebView::launch, "phone-web-start");
			t.setDaemon(true);
			t.start();
			return;
		}
		if (!ready()) return;
		if (!casting) { // came back to the page: resume showing it
			wantUrl = null;
			if (!url.equals(curUrl) && allowed(url) && "about:blank".equals(curUrl)) load(url);
			startCast();
		}
		if (nw != pw || nh != ph) { pw = nw; ph = nh; metrics(); startCast(); }
	}

	public static void draw(GuiGraphics g, int x, int y, int w, int h) {
		Tex t = tex;
		if (t == null) return;
		Gfx.blit(g, t, x, y, w, h, tw, th, 0xFFFFFFFF);
	}

	public static void load(String url) {
		if (!allowed(url)) return;
		if (!ready()) { wantUrl = url; return; }
		JsonObject p = new JsonObject(); p.addProperty("url", url);
		cmd("Page.navigate", p);
	}

	public static String url() { return curUrl; }

	/** Signs out everywhere: cookies live only in this game's config folder (phone/browser-profile). */
	public static void clearCookies() { if (ready()) { cmd("Network.clearBrowserCookies", null); cmd("Network.clearBrowserCache", null); } }

	/** Leaving the browser page: stop the picture and the sound, but keep the process for a quick return. */
	public static void close() {
		if (!ready()) return;
		stopCast();
		JsonObject p = new JsonObject(); p.addProperty("url", "about:blank");
		cmd("Page.navigate", p);
		Tex t = tex; tex = null;
		if (t != null) Minecraft.getMinecraft().addScheduledTask(() -> Gfx.release(t));
	}

	public static void back() { eval("history.back()"); }
	public static void reload(String home) { if (home != null && allowed(home)) load(home); else cmd("Page.reload", null); }

	public static void mouseMove(double x, double y) { mouseEvent("mouseMoved", x, y, "none", 0); }

	public static void mouse(double x, double y, int button, boolean down) {
		String b = button == 1 ? "right" : button == 2 ? "middle" : "left";
		int bit = button == 1 ? 2 : button == 2 ? 4 : 1;
		buttons = down ? buttons | bit : buttons & ~bit;
		mouseEvent(down ? "mousePressed" : "mouseReleased", x, y, b, 1);
	}

	public static void wheel(double x, double y, double d) {
		if (!ready()) return;
		JsonObject p = pos("mouseWheel", x, y);
		p.addProperty("deltaX", 0);
		p.addProperty("deltaY", -d * 120);
		cmd("Input.dispatchMouseEvent", p);
	}

	/** Non-text keys (LWJGL key codes): backspace, enter, arrows, tab, delete, home/end, page up/down. */
	public static void key(int key, int scan, int mods, boolean down) {
		if (!ready()) return;
		String name; int vk; String text = null;
		switch (key) {
			case Keyboard.KEY_BACK: name = "Backspace"; vk = 8; break;
			case Keyboard.KEY_TAB: name = "Tab"; vk = 9; break;
			case Keyboard.KEY_RETURN: case Keyboard.KEY_NUMPADENTER: name = "Enter"; vk = 13; text = "\r"; break;
			case Keyboard.KEY_LEFT: name = "ArrowLeft"; vk = 37; break;
			case Keyboard.KEY_UP: name = "ArrowUp"; vk = 38; break;
			case Keyboard.KEY_RIGHT: name = "ArrowRight"; vk = 39; break;
			case Keyboard.KEY_DOWN: name = "ArrowDown"; vk = 40; break;
			case Keyboard.KEY_DELETE: name = "Delete"; vk = 46; break;
			case Keyboard.KEY_HOME: name = "Home"; vk = 36; break;
			case Keyboard.KEY_END: name = "End"; vk = 35; break;
			case Keyboard.KEY_PRIOR: name = "PageUp"; vk = 33; break;
			case Keyboard.KEY_NEXT: name = "PageDown"; vk = 34; break;
			default: return;
		}
		JsonObject p = new JsonObject();
		p.addProperty("type", down ? (text != null ? "keyDown" : "rawKeyDown") : "keyUp");
		p.addProperty("key", name);
		p.addProperty("code", name);
		p.addProperty("windowsVirtualKeyCode", vk);
		if (down && text != null) p.addProperty("text", text);
		cmd("Input.dispatchKeyEvent", p);
	}

	/** Is this LWJGL key one that {@link #key} sends to the page? */
	static boolean isPageKey(int key) {
		switch (key) {
			case Keyboard.KEY_BACK: case Keyboard.KEY_TAB: case Keyboard.KEY_RETURN: case Keyboard.KEY_NUMPADENTER:
			case Keyboard.KEY_LEFT: case Keyboard.KEY_UP: case Keyboard.KEY_RIGHT: case Keyboard.KEY_DOWN:
			case Keyboard.KEY_DELETE: case Keyboard.KEY_HOME: case Keyboard.KEY_END: case Keyboard.KEY_PRIOR: case Keyboard.KEY_NEXT: return true;
			default: return false;
		}
	}

	public static void typed(char c, int mods) {
		if (!ready() || c < 32) return;
		JsonObject p = new JsonObject();
		p.addProperty("type", "char");
		p.addProperty("text", String.valueOf(c));
		cmd("Input.dispatchKeyEvent", p);
	}

	/** Only http(s): file:, javascript:, data:, chrome: and the like are blocked. */
	static boolean allowed(String url) {
		try {
			URI u = new URI(url);
			return ("https".equals(u.getScheme()) || "http".equals(u.getScheme())) && u.getHost() != null;
		} catch (Exception e) { return false; }
	}

	private static volatile boolean signingIn;

	/**
	 * Google and some other sites refuse logins in a remote-controlled browser. So for signing in, the hidden browser is
	 * stopped and the same profile is opened as a normal, visible window, without the DevTools connection. When the user
	 * closes that window, the hidden browser starts again with the new cookies, so the phone is signed in too.
	 */
	public static void signIn(final String url) {
		final File b = findBrowser();
		if (signingIn || b == null) return;
		signingIn = true;
		Thread t = new Thread(() -> {
			try {
				stop();
				Path profile = PhoneConfig.DIR.resolve("phone").resolve("browser-profile");
				Files.createDirectories(profile);
				Process p = new ProcessBuilder(b.getAbsolutePath(), "--user-data-dir=" + profile.toAbsolutePath(), "--no-first-run",
						"--no-default-browser-check", "--window-size=480,860", "--app=" + (allowed(url) ? url : "https://accounts.google.com/"))
						.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.to(profile.resolve("login.log").toFile())).start();
				p.waitFor();
			} catch (Exception e) {
				PhoneMod.LOG.warn("Phone browser login window failed: {}", e.toString());
			} finally {
				wantUrl = url;
				signingIn = false;
			}
		}, "phone-web-login");
		t.setDaemon(true);
		t.start();
	}

	/** Ends the hidden browser and waits for it, so its profile is free. */
	private static void stop() throws InterruptedException {
		state = St.OFF;
		casting = false;
		WsClient w = ws;
		ws = null;
		if (w != null) w.close();
		Process p = proc;
		kill();
		if (p != null) p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
		Thread.sleep(800); // child processes let go of the profile
		Tex t = tex; tex = null;
		if (t != null) Minecraft.getMinecraft().addScheduledTask(() -> Gfx.release(t));
	}

	// ================= browser process and DevTools connection =================

	private static void launch() {
		try {
			File browser = findBrowser();
			Path profile = PhoneConfig.DIR.resolve("phone").resolve("browser-profile");
			Files.createDirectories(profile);
			Path portFile = profile.resolve("DevToolsActivePort");
			Files.deleteIfExists(portFile);
			List<String> cmd = new ArrayList<>();
			cmd.add(browser.getAbsolutePath());
			cmd.add("--headless=new");
			cmd.add("--remote-debugging-port=0");
			cmd.add("--remote-debugging-address=127.0.0.1");
			cmd.add("--user-data-dir=" + profile.toAbsolutePath());
			cmd.add("--no-first-run");
			cmd.add("--no-default-browser-check");
			cmd.add("--disable-extensions");
			cmd.add("--disable-background-networking");
			cmd.add("--disable-sync");
			cmd.add("--autoplay-policy=no-user-gesture-required");
			cmd.add("--hide-scrollbars");
			cmd.add("--window-size=" + Math.max(400, pw) + "," + Math.max(400, ph));
			cmd.add("--user-agent=" + MOBILE_UA);
			cmd.add("about:blank");
			ProcessBuilder pb = new ProcessBuilder(cmd);
			pb.redirectErrorStream(true);
			pb.redirectOutput(ProcessBuilder.Redirect.to(profile.resolve("browser.log").toFile()));
			proc = pb.start();
			Runtime.getRuntime().addShutdownHook(new Thread(WebView::kill, "phone-web-stop"));

			int port = -1;
			for (int i = 0; i < 300 && port < 0; i++) { // up to 15 s for the first start (profile creation)
				if (!proc.isAlive()) throw new IllegalStateException("browser exited (code " + proc.exitValue() + ")");
				if (Files.isRegularFile(portFile)) {
					List<String> lines = Files.readAllLines(portFile, StandardCharsets.UTF_8);
					if (!lines.isEmpty() && !lines.get(0).trim().isEmpty()) port = Integer.parseInt(lines.get(0).trim());
				}
				if (port < 0) Thread.sleep(50);
			}
			if (port < 0) throw new IllegalStateException("no DevTools port");

			String page = null;
			for (int i = 0; i < 40 && page == null; i++) {
				JsonArray list = new JsonParser().parse(get("http://127.0.0.1:" + port + "/json/list")).getAsJsonArray();
				for (JsonElement e : list) {
					JsonObject o = e.getAsJsonObject();
					if ("page".equals(str(o, "type")) && o.has("webSocketDebuggerUrl")) { page = str(o, "webSocketDebuggerUrl"); break; }
				}
				if (page == null) Thread.sleep(100);
			}
			if (page == null) throw new IllegalStateException("no page target");

			WsClient c = WsClient.create(page, new WsClient.Listener() {
				@Override public void onOpen(WsClient w) { ws = w; setup(); }
				@Override public void onText(WsClient w, String text) { onMessage(text); }
				@Override public void onBinary(WsClient w, byte[] data) { }
				@Override public void onClose(WsClient w, String err) {
					ws = null; casting = false;
					if (state != St.OFF) { state = St.FAILED; error = err != null ? err : "connection closed"; }
					kill();
				}
			}, 5000);
			c.open();
		} catch (Throwable e) {
			PhoneMod.LOG.warn("Phone browser could not start: {}", e.toString());
			error = e.getMessage() != null ? e.getMessage() : e.toString();
			state = St.FAILED;
			kill();
		}
	}

	private static void setup() {
		cmd("Page.enable", null);
		JsonObject s = new JsonObject(); s.addProperty("source", SAME_WINDOW);
		cmd("Page.addScriptToEvaluateOnNewDocument", s);
		JsonObject ua = new JsonObject(); ua.addProperty("userAgent", MOBILE_UA); ua.addProperty("platform", "Android");
		cmd("Emulation.setUserAgentOverride", ua);
		metrics();
		state = St.READY;
		String u = wantUrl;
		wantUrl = null;
		if (u != null) load(u);
		startCast();
	}

	/** Phone-shaped mobile viewport. Scale factor 1: headless screencasts come in CSS pixels anyway, so more would only cost time. */
	private static void metrics() {
		JsonObject p = new JsonObject();
		p.addProperty("width", CSS_W);
		p.addProperty("height", Math.round(ph * CSS_W / (float) pw));
		p.addProperty("deviceScaleFactor", 1);
		p.addProperty("mobile", true);
		cmd("Emulation.setDeviceMetricsOverride", p);
	}

	private static void startCast() {
		JsonObject p = new JsonObject();
		p.addProperty("format", "jpeg");
		p.addProperty("quality", 80);
		p.addProperty("maxWidth", CSS_W);
		p.addProperty("maxHeight", Math.round(ph * CSS_W / (float) pw));
		p.addProperty("everyNthFrame", 1);
		cmd("Page.startScreencast", p);
		casting = true;
	}

	private static void stopCast() { cmd("Page.stopScreencast", null); casting = false; }

	private static void onMessage(String text) {
		JsonObject m;
		try { m = new JsonParser().parse(text).getAsJsonObject(); } catch (Exception e) { return; }
		String method = str(m, "method");
		if (method == null) return;
		JsonObject p = m.has("params") ? m.getAsJsonObject("params") : new JsonObject();
		switch (method) {
			case "Page.screencastFrame": {
				JsonObject ack = new JsonObject(); ack.add("sessionId", p.get("sessionId"));
				cmd("Page.screencastFrameAck", ack); // the browser sends the next frame only after this
				if (!casting || decoding) return;
				final String data = str(p, "data");
				if (data == null) return;
				decoding = true;
				DEC.execute(() -> {
					try {
						byte[] jpg = java.util.Base64.getDecoder().decode(data);
						BufferedImage img = ImageIO.read(new ByteArrayInputStream(jpg));
						if (img == null) return;
						final int w = img.getWidth(), h = img.getHeight();
						final int[] px = img.getRGB(0, 0, w, h, null, 0, w);
						for (int i = 0; i < px.length; i++) px[i] |= 0xFF000000;
						Minecraft.getMinecraft().addScheduledTask(() -> {
							if (!casting) return;
							tex = Gfx.update(tex, "web/page", w, h, px);
							tw = w; th = h;
						});
					} catch (Exception ignored) { /* broken frame */ }
					finally { decoding = false; }
				});
				break;
			}
			case "Page.frameNavigated": {
				JsonObject f = p.has("frame") ? p.getAsJsonObject("frame") : null;
				if (f != null && !f.has("parentId")) curUrl = str(f, "url") + (f.has("urlFragment") ? str(f, "urlFragment") : "");
				if (f != null && !f.has("parentId") && !allowed(curUrl) && !"about:blank".equals(curUrl)) eval("history.back()"); // left http(s)
				break;
			}
			case "Page.navigatedWithinDocument": curUrl = str(p, "url"); break;
			default: break;
		}
	}

	private static void mouseEvent(String type, double x, double y, String button, int clicks) {
		if (!ready()) return;
		JsonObject p = pos(type, x, y);
		p.addProperty("button", button);
		p.addProperty("buttons", buttons);
		if (clicks > 0) p.addProperty("clickCount", clicks);
		cmd("Input.dispatchMouseEvent", p);
	}

	/** Phone UI units -> CSS pixels of the page. */
	private static JsonObject pos(String type, double x, double y) {
		double k = PPU / (pw / (double) CSS_W);
		JsonObject p = new JsonObject();
		p.addProperty("type", type);
		p.addProperty("x", x * k);
		p.addProperty("y", y * k);
		return p;
	}

	private static void eval(String js) {
		if (!ready()) return;
		JsonObject p = new JsonObject(); p.addProperty("expression", js);
		cmd("Runtime.evaluate", p);
	}

	private static void cmd(String method, JsonObject params) {
		WsClient w = ws;
		if (w == null) return;
		JsonObject o = new JsonObject();
		o.addProperty("id", IDS.incrementAndGet());
		o.addProperty("method", method);
		if (params != null) o.add("params", params);
		w.sendText(o.toString());
	}

	private static String get(String url) throws Exception {
		HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
		c.setConnectTimeout(2000);
		c.setReadTimeout(3000);
		try (InputStream in = c.getInputStream(); Scanner s = new Scanner(in, "UTF-8")) {
			s.useDelimiter("\\A");
			return s.hasNext() ? s.next() : "";
		}
	}

	private static String str(JsonObject o, String k) {
		JsonElement e = o.get(k);
		return e == null || e.isJsonNull() ? null : e.getAsString();
	}

	private static void kill() {
		Process p = proc;
		proc = null;
		if (p != null) p.destroy();
	}
}
