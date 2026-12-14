package com.phonemod;

import com.google.gson.JsonObject;

/** Phase-2 placeholder: the relay hooks and toasts. Calls, ringing and media are ported in phase 4. */
public final class CallManager {
	public static volatile String toast = "";
	public static volatile long toastUntil;

	private CallManager() {}

	public static void toast(String s) { toast = s; toastUntil = System.currentTimeMillis() + 3000; }

	static void onRelay(JsonObject m) { PhoneMod.LOG.debug("Relay message not handled yet: {}", m.get("t")); }
	static void onRelayLost() { }
	static void onBinary(byte[] b) { }
	static void tick() { }
}
