package com.phonemod;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Text messages over the relay; history stored locally in config/phone-messages.json. The peer must be online (no queueing). */
public final class Messages {
	public static final class Msg {
		public final boolean mine;
		public final String text;
		public final long at;
		public Msg(boolean mine, String text, long at) { this.mine = mine; this.text = text; this.at = at; }
		public boolean mine() { return mine; }
		public String text() { return text; }
		public long at() { return at; }
	}

	public static final class Thread {
		public final String name;
		public final List<Msg> list;
		public Thread(String name, List<Msg> list) { this.name = name; this.list = list; }
		public String name() { return name; }
		public List<Msg> list() { return list; }
	}

	static final int MAX_LEN = 300, MAX_KEEP = 200;
	private static final Gson GSON = new Gson();
	private static final Path FILE = PhoneConfig.DIR.resolve("phone-messages.json");
	static final Map<String, Thread> threads = load();
	static final Set<String> unread = new HashSet<String>();

	private Messages() {}

	private static Map<String, Thread> load() {
		try {
			Map<String, Thread> m = GSON.fromJson(new String(Files.readAllBytes(FILE), StandardCharsets.UTF_8), new TypeToken<LinkedHashMap<String, Thread>>() {}.getType());
			if (m != null) return m;
		} catch (Exception ignored) { /* first start or corrupt file */ }
		return new LinkedHashMap<String, Thread>();
	}

	private static void save() {
		try { Files.write(FILE, GSON.toJson(threads).getBytes(StandardCharsets.UTF_8)); } catch (Exception e) { PhoneMod.LOG.warn("Cannot save messages", e); }
	}

	private static void add(String uuid, String name, Msg m) {
		Thread t = threads.get(uuid);
		if (t == null) t = new Thread(name, new ArrayList<Msg>());
		t.list().add(m);
		if (t.list().size() > MAX_KEEP) t.list().remove(0);
		threads.remove(uuid);
		threads.put(uuid, t); // most recently used goes last
		save();
	}

	static void send(String uuid, String name, String text) {
		text = text.trim();
		if (text.isEmpty() || text.length() > MAX_LEN) return;
		JsonObject o = Relay.msg("msg");
		o.addProperty("to", uuid);
		o.addProperty("text", text);
		Relay.send(o);
		add(uuid, name, new Msg(true, text, System.currentTimeMillis()));
	}

	/** Called from the relay thread, runs here on the main thread. */
	static void onIncoming(JsonObject m) {
		String from = m.get("from").getAsString(), name = m.get("name").getAsString(), text = m.get("text").getAsString();
		if (text.length() > MAX_LEN) text = text.substring(0, MAX_LEN);
		add(from, name, new Msg(false, text, System.currentTimeMillis()));
		if (!(PhoneUi.page == PhoneUi.Page.CHAT && from.equals(PhoneUi.chatUuid))) {
			unread.add(from);
			if (!PhoneConfig.I.dnd) CallManager.toast(name + ": " + (text.length() > 30 ? text.substring(0, 30) + "…" : text));
		}
	}
}
