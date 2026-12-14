package com.phonemod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraftforge.fml.common.Loader;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Persistent phone settings, contacts and call log (config/phone.json). Same file format as the Fabric version. */
public final class PhoneConfig {
	/** Java 8 stand-in for the upstream record; accessor names kept so shared code ports unchanged. */
	public static final class Contact {
		public final String name, uuid;
		public Contact(String name, String uuid) { this.name = name; this.uuid = uuid; }
		public String name() { return name; }
		public String uuid() { return uuid; }
	}

	/** dir: in | out | missed */
	public static final class Recent {
		public final String name, uuid, dir;
		public final long time;
		public final int secs;
		public final boolean video;
		public Recent(String name, String uuid, String dir, long time, int secs, boolean video) {
			this.name = name; this.uuid = uuid; this.dir = dir; this.time = time; this.secs = secs; this.video = video;
		}
		public String name() { return name; }
		public String uuid() { return uuid; }
		public String dir() { return dir; }
		public long time() { return time; }
		public int secs() { return secs; }
		public boolean video() { return video; }
	}

	/** Relay of this port (the Fabric versions default to the original author's relay, 5.231.54.117). */
	public static final String DEFAULT_RELAY = "ws://151.243.213.147:45590";
	public String relayUrl = DEFAULT_RELAY;
	public boolean autoConnect = true, dnd = false, ringtoneOn = true, muteProximity = true,
			videoDefault = true, hudOverlay = true, speaker = true;
	public int ringtone = 0, ringVolume = 70, micGain = 100, caseColor = 0, wallpaper = 0;
	/** 1.8.9 port: phone model (0 island, 1 notch, 2 punch hole, 3 classic) and UI font (0 Minecraft, 1 Arial, 2 Verdana). */
	public int phoneModel = 0, font = 0;
	/** Empty = built-in wallpaper, otherwise a file name in config/phone/wallpapers. */
	public String wallpaperFile = "";
	/** Optional path to a Chromium-based browser for the built-in browser; empty = search Edge/Chrome/Brave/... */
	public String browserPath = "";
	/** Docked phone: small always-on display at a screen edge while the game keeps running. */
	public boolean docked = false;
	public float dockX = 0.12f, dockY = 0.82f;
	public int dockScale = 70, dockYaw = 20, dockPitch = 0, dockRoll = 4, dockOpacity = 100;
	public List<Contact> contacts = new ArrayList<Contact>();
	public List<Recent> recents = new ArrayList<Recent>();

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	static final Path DIR = configDir();
	private static final Path FILE = DIR.resolve("phone.json");
	public static final PhoneConfig I = load();

	private static Path configDir() {
		File d = Loader.instance().getConfigDir();
		return (d != null ? d : new File("config")).toPath();
	}

	private static PhoneConfig load() {
		try {
			PhoneConfig c = GSON.fromJson(new String(Files.readAllBytes(FILE), StandardCharsets.UTF_8), PhoneConfig.class);
			if (c != null) {
				if (c.relayUrl == null || c.relayUrl.trim().isEmpty() || c.relayUrl.equals("ws://localhost:8765")) c.relayUrl = DEFAULT_RELAY;
				if (c.contacts == null) c.contacts = new ArrayList<Contact>();
				if (c.recents == null) c.recents = new ArrayList<Recent>();
				return c;
			}
		} catch (Exception ignored) { /* first start or corrupt file: use defaults */ }
		return new PhoneConfig();
	}

	public static void save() {
		try {
			Files.createDirectories(DIR);
			Files.write(FILE, GSON.toJson(I).getBytes(StandardCharsets.UTF_8));
		} catch (Exception e) { PhoneMod.LOG.warn("Cannot save phone.json", e); }
	}

	public Contact contact(String uuid) {
		for (Contact c : contacts) if (c.uuid().equals(uuid)) return c;
		return null;
	}

	public void addRecent(Recent r) {
		recents.add(0, r);
		if (recents.size() > 40) recents.remove(recents.size() - 1);
		save();
	}
}
