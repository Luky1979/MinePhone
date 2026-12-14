package com.phonemod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** WebSocket connection to the relay: signalling (JSON) and media (binary). Survives server switches. */
public final class Relay {
	public enum S { OFF, CONNECTING, ONLINE }

	public static final class User {
		public final String uuid, name, number;
		public User(String uuid, String name, String number) { this.uuid = uuid; this.name = name; this.number = number; }
		public String uuid() { return uuid; }
		public String name() { return name; }
		public String number() { return number; }
	}

	public static volatile S state = S.OFF;
	public static volatile String myNumber = "";
	public static volatile List<User> users = Collections.emptyList();
	/** Only for special accounts (granted by the relay): all known players, also offline ones. */
	public static volatile boolean vip;
	public static volatile List<PhoneConfig.Contact> known = Collections.emptyList();
	public static volatile String lastError = "";

	private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
		Thread t = new Thread(r, "phone-relay-timer");
		t.setDaemon(true);
		return t;
	});
	private static final JsonParser PARSER = new JsonParser();
	private static volatile WsClient ws;
	private static volatile boolean want;
	/** Binary frames waiting to be written; media is dropped when the line lags behind. */
	private static final java.util.concurrent.atomic.AtomicInteger queued = new java.util.concurrent.atomic.AtomicInteger();
	private static final java.util.concurrent.ExecutorService SENDER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "phone-relay-send");
		t.setDaemon(true);
		return t;
	});

	private Relay() {}

	public static synchronized void start() {
		want = true;
		if (state != S.OFF) return;
		state = S.CONNECTING;
		lastError = "";
		try {
			ws = WsClient.create(PhoneConfig.I.relayUrl.trim(), new Listener(), 8000);
			ws.open();
		} catch (Exception e) { // bad URL
			lastError = e.getMessage();
			state = S.OFF;
			want = false;
		}
	}

	public static synchronized void stop() {
		want = false;
		WsClient w = ws;
		ws = null;
		state = S.OFF;
		users = Collections.emptyList();
		if (w != null) w.close();
	}

	public static void restart() { stop(); start(); }

	private static synchronized void dropped(WsClient from, String error) {
		if (ws != from) return; // an older connection that was already replaced
		if (error != null) lastError = error;
		ws = null;
		state = S.OFF;
		users = Collections.emptyList();
		Minecraft.getMinecraft().addScheduledTask(CallManager::onRelayLost);
		if (want) TIMER.schedule(() -> { if (want) start(); }, 5, TimeUnit.SECONDS);
	}

	/** JSON messages go through the same single sender thread as media, so their order is kept. */
	public static void send(JsonObject o) {
		final WsClient w = ws;
		if (w == null) return;
		final String s = o.toString();
		SENDER.execute(() -> w.sendText(s));
	}

	/** Video frames waiting to be written, counted apart from voice/pose so steady voice traffic does not starve the video. */
	private static final java.util.concurrent.atomic.AtomicInteger videoQueued = new java.util.concurrent.atomic.AtomicInteger();

	public static void sendBinary(byte[] b) {
		final WsClient w = ws;
		if (w == null || state != S.ONLINE) return;
		final java.util.concurrent.atomic.AtomicInteger q = b[0] == 3 ? videoQueued : queued;
		if (q.get() >= (b[0] == 3 ? 2 : 25)) return; // line lags behind: drop this frame instead of piling up delay
		q.incrementAndGet();
		SENDER.execute(() -> { try { w.sendBinary(b); } finally { q.decrementAndGet(); } });
	}

	public static JsonObject msg(String type) {
		JsonObject o = new JsonObject();
		o.addProperty("t", type);
		return o;
	}

	public static void refreshUsers() { if (state == S.ONLINE) send(msg("who")); }

	private static final class Listener implements WsClient.Listener {
		@Override public void onOpen(WsClient w) { }

		@Override public void onText(WsClient w, String text) {
			if (w != ws) return;
			try { handle(PARSER.parse(text).getAsJsonObject()); } catch (Exception e) { PhoneMod.LOG.warn("Bad relay message", e); }
		}

		@Override public void onBinary(WsClient w, byte[] data) { if (w == ws) CallManager.onBinary(data); }

		@Override public void onClose(WsClient w, String error) { dropped(w, error); }

		private void handle(final JsonObject m) {
			String t = m.get("t").getAsString();
			Minecraft mc = Minecraft.getMinecraft();
			switch (t) {
				case "hello": {
					final String nonce = m.get("nonce").getAsString();
					TIMER.execute(() -> authenticate(nonce)); // joinServer is a blocking HTTP call
					break;
				}
				case "ready":
					myNumber = m.get("number").getAsString();
					vip = m.has("vip") && m.get("vip").getAsBoolean();
					state = S.ONLINE;
					lastError = "";
					PhoneMod.LOG.info("Relay online, my number is {}", myNumber);
					refreshUsers();
					ProfilePics.upload();
					break;
				case "pic": {
					final String id = m.get("uuid").getAsString(), d = m.get("data").getAsString();
					mc.addScheduledTask(() -> ProfilePics.put(id, d));
					break;
				}
				case "users": {
					List<User> l = new ArrayList<User>();
					JsonArray a = m.getAsJsonArray("list");
					for (JsonElement e : a) {
						JsonObject u = e.getAsJsonObject();
						l.add(new User(u.get("uuid").getAsString(), u.get("name").getAsString(), u.get("number").getAsString()));
					}
					users = l;
					if (m.has("known")) {
						List<PhoneConfig.Contact> k = new ArrayList<PhoneConfig.Contact>();
						for (JsonElement e : m.getAsJsonArray("known")) k.add(new PhoneConfig.Contact(e.getAsJsonObject().get("name").getAsString(), e.getAsJsonObject().get("uuid").getAsString()));
						known = k;
					}
					break;
				}
				case "msg": mc.addScheduledTask(() -> Messages.onIncoming(m)); break;
				case "msgfail": CallManager.toast("Not delivered: recipient offline"); break;
				case "error": lastError = m.get("msg").getAsString(); break;
				default: mc.addScheduledTask(() -> CallManager.onRelay(m));
			}
		}

		private void authenticate(String nonce) {
			Minecraft mc = Minecraft.getMinecraft();
			GameProfile p = mc.getSession().getProfile();
			try { // Mojang session: the relay checks with hasJoined that we really own this UUID
				mc.getSessionService().joinServer(p, mc.getSession().getToken(), nonce);
			} catch (Exception e) { PhoneMod.LOG.warn("joinServer failed (offline account?): {}", e.toString()); }
			JsonObject o = msg("auth");
			o.addProperty("uuid", profileId(p).toString());
			o.addProperty("name", p.getName());
			send(o);
		}
	}

	/** Own UUID; offline/dev sessions may have none, then the vanilla offline UUID is used. */
	static UUID profileId(GameProfile p) {
		if (p.getId() != null) return p.getId();
		return UUID.nameUUIDFromBytes(("OfflinePlayer:" + p.getName()).getBytes(StandardCharsets.UTF_8));
	}

	static String myUuid() { return profileId(Minecraft.getMinecraft().getSession().getProfile()).toString(); }
}
