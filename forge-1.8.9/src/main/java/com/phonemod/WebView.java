package com.phonemod;

/**
 * Built-in browser bridge. There is no MCEF (Chromium) for Minecraft 1.8.9, so on this port the browser is never
 * installed and the web apps offer "Open in browser" instead. The API matches the Fabric version so PhoneUi is unchanged.
 */
public final class WebView {
	public static final int PPU = 3;

	private WebView() {}

	public static boolean installed() { return false; }
	public static boolean ready() { return false; }
	public static void open(String url, int w, int h) { }
	public static void draw(GuiGraphics g, int x, int y, int w, int h) { }
	public static void load(String url) { }
	public static String url() { return ""; }
	public static void clearCookies() { }
	public static void close() { }
	public static void back() { }
	public static void reload(String home) { }
	public static void mouseMove(double x, double y) { }
	public static void mouse(double x, double y, int button, boolean down) { }
	public static void wheel(double x, double y, double d) { }
	public static void key(int key, int scan, int mods, boolean down) { }
	public static void typed(char c, int mods) { }
}
