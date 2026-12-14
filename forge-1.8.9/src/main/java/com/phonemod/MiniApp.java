package com.phonemod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Mini-App: reine Daten (Seiten mit Text/Buttons/Links), niemals Code. Der Parser ist absichtlich streng und
 * prüft auch dann nochmal, wenn der Server schon geprüft hat: unbekannte Felder, Steuerzeichen, Limits, nur https-Links.
 */
public final class MiniApp {
	private final String id, name, author, desc, icon, start;
	private final int color, version;
	private final Map<String, Page> pages;

	public MiniApp(String id, String name, String author, String desc, int color, String icon, int version, String start, Map<String, Page> pages) {
		this.id = id; this.name = name; this.author = author; this.desc = desc; this.color = color; this.icon = icon;
		this.version = version; this.start = start; this.pages = pages;
	}
	public String id() { return id; }
	public String name() { return name; }
	public String author() { return author; }
	public String desc() { return desc; }
	public int color() { return color; }
	public String icon() { return icon; }
	public int version() { return version; }
	public String start() { return start; }
	public Map<String, Page> pages() { return pages; }

	public static final class Page {
		private final String title;
		private final List<Item> items;
		public Page(String title, List<Item> items) { this.title = title; this.items = items; }
		public String title() { return title; }
		public List<Item> items() { return items; }
	}

	/** type: heading|text|divider|counter|button|link; arg = page (button) or URL (link). */
	public static final class Item {
		private final String type, text, arg;
		public Item(String type, String text, String arg) { this.type = type; this.text = text; this.arg = arg; }
		public String type() { return type; }
		public String text() { return text; }
		public String arg() { return arg; }
	}

	private static Set<String> set(String... a) { return Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(a))); }

	static final Set<String> ICONS = set("letter", "handset", "camera", "person", "gear", "clock", "mic", "speaker", "flip", "plus", "back");
	private static final Pattern PAGE = Pattern.compile("^[a-z0-9_]{1,16}$"), COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$"),
			BAD_CHARS = Pattern.compile("[\\u0000-\\u001f\\u007f-\\u009f\\u202a-\\u202e\\u2066-\\u2069§]");

	public static MiniApp parse(String id, JsonObject o) {
		only(o, set("id", "name", "author", "desc", "color", "icon", "version", "start", "pages"), "app");
		String icon = str(o, "icon", 1, 12);
		if (!ICONS.contains(icon)) throw new IllegalArgumentException("icon");
		String color = str(o, "color", 7, 7);
		if (!COLOR.matcher(color).matches()) throw new IllegalArgumentException("color");
		int version = o.get("version").getAsInt();
		if (version < 1 || version > 999) throw new IllegalArgumentException("version");
		if (!o.has("pages") || !o.get("pages").isJsonObject()) throw new IllegalArgumentException("pages");
		JsonObject po = o.getAsJsonObject("pages");
		int pageCount = po.entrySet().size(); // Gson 2.2.4 (bundled with 1.8.9) has no size()/keySet()
		if (pageCount < 1 || pageCount > 12) throw new IllegalArgumentException("pages count");
		for (Map.Entry<String, JsonElement> n : po.entrySet()) if (!PAGE.matcher(n.getKey()).matches()) throw new IllegalArgumentException("page name");
		String start = str(o, "start", 1, 16);
		if (!po.has(start)) throw new IllegalArgumentException("start");
		Map<String, Page> pages = new LinkedHashMap<String, Page>();
		for (Map.Entry<String, JsonElement> e : po.entrySet()) {
			JsonObject p = e.getValue().getAsJsonObject();
			only(p, set("title", "items"), "page");
			JsonArray arr = p.getAsJsonArray("items");
			if (arr.size() > 40) throw new IllegalArgumentException("items");
			List<Item> items = new ArrayList<Item>();
			for (JsonElement el : arr) {
				JsonObject it = el.getAsJsonObject();
				switch (str(it, "type", 1, 10)) {
					case "heading": only(it, set("type", "text"), "item"); items.add(new Item("heading", str(it, "text", 1, 40), "")); break;
					case "text": only(it, set("type", "text"), "item"); items.add(new Item("text", str(it, "text", 1, 200), "")); break;
					case "divider": only(it, set("type"), "item"); items.add(new Item("divider", "", "")); break;
					case "counter": only(it, set("type", "text"), "item"); items.add(new Item("counter", str(it, "text", 1, 30), "")); break;
					case "button": {
						only(it, set("type", "text", "goto"), "item");
						String g = str(it, "goto", 1, 16);
						if (!po.has(g)) throw new IllegalArgumentException("goto");
						items.add(new Item("button", str(it, "text", 1, 30), g));
						break;
					}
					case "link":
						only(it, set("type", "text", "url"), "item");
						items.add(new Item("link", str(it, "text", 1, 30), checkUrl(str(it, "url", 1, 200))));
						break;
					default: throw new IllegalArgumentException("item type");
				}
			}
			pages.put(e.getKey(), new Page(str(p, "title", 1, 24), Collections.unmodifiableList(items)));
		}
		return new MiniApp(id, str(o, "name", 1, 20), str(o, "author", 1, 20), o.has("desc") ? str(o, "desc", 0, 120) : "",
				Integer.parseInt(color.substring(1), 16) | 0xFF000000, icon, version, start, Collections.unmodifiableMap(pages));
	}

	/** Nur https, keine Zugangsdaten/Ports/IP-Adressen/lokale Namen. Wird auch vor dem Öffnen eines Links nochmals geprüft. */
	public static String checkUrl(String v) {
		try {
			URI u = new URI(v);
			String h = u.getHost();
			if (!"https".equals(u.getScheme()) || u.getUserInfo() != null || u.getPort() != -1 || h == null || v.length() > 200
					|| !h.contains(".") || h.matches("[\\d.]+") || h.contains(":") || h.equals("localhost") || h.endsWith(".local")
					|| h.endsWith(".internal") || h.startsWith("xn--") || h.contains(".xn--") || BAD_CHARS.matcher(v).find() || v.chars().anyMatch(Character::isWhitespace))
				throw new IllegalArgumentException("url");
			return u.toASCIIString();
		} catch (java.net.URISyntaxException e) { throw new IllegalArgumentException("url"); }
	}

	private static String str(JsonObject o, String k, int min, int max) {
		if (!o.has(k) || !o.get(k).isJsonPrimitive() || !o.get(k).getAsJsonPrimitive().isString()) throw new IllegalArgumentException(k);
		String s = o.get(k).getAsString().trim();
		int len = s.codePointCount(0, s.length());
		if (len < min || len > max || BAD_CHARS.matcher(s).find()) throw new IllegalArgumentException(k);
		return s;
	}

	private static void only(JsonObject o, Set<String> keys, String where) {
		for (Map.Entry<String, JsonElement> k : o.entrySet()) if (!keys.contains(k.getKey())) throw new IllegalArgumentException(where + "." + k.getKey());
	}
}
