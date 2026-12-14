package com.phonemod;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.PositionedSound;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Call state machine: signalling over the relay, voice via PhoneAudio, "video" as JPEG frames and avatar pose. */
public final class CallManager {
	public enum Phase { IDLE, OUTGOING, INCOMING, ACTIVE }

	/** Pose of the peer (FaceTime avatar view). */
	public static final class Remote {
		private final float rel, pitch, health;
		private final boolean sneak;
		private final String[] items;
		private final long at;
		public Remote(float rel, float pitch, float health, boolean sneak, String[] items, long at) {
			this.rel = rel; this.pitch = pitch; this.health = health; this.sneak = sneak; this.items = items; this.at = at;
		}
		public float rel() { return rel; }
		public float pitch() { return pitch; }
		public float health() { return health; }
		public boolean sneak() { return sneak; }
		public String[] items() { return items; }
		public long at() { return at; }
	}

	public static final String[] RINGTONES = {"Bell", "Chime", "Harp", "Pling", "Bit"};
	/** 1.8.9 has fewer note block sounds than 1.21: bell/chime/bit are approximated with pitch. */
	private static final String[] RING_SOUNDS = {"note.harp", "note.pling", "note.harp", "note.pling", "note.hat"};
	private static final float[] RING_PITCH = {1.33f, 1.33f, 1.0f, 1.0f, 1.0f};
	private static final float[] ARP = {1.0f, 1.26f, 1.5f};

	public static Phase phase = Phase.IDLE;
	public static String peerUuid = "", peerName = "";
	public static boolean video, muted, camOn, flip, incoming;
	public static long connectedAt, endedUntil;
	public static String endText = "";
	public static volatile Remote remote;
	/** Names of all participants in a group call (empty = normal call). */
	public static volatile List<String> group = Collections.emptyList();
	public static volatile String toast = "";
	public static volatile long toastUntil;
	private static int ticks;

	private CallManager() {}

	public static void toast(String s) { toast = s; toastUntil = System.currentTimeMillis() + 3000; }

	public static boolean inCall() { return phase != Phase.IDLE; }

	// ---- player actions ----

	public static void call(String uuid, String name, boolean withVideo) {
		if (phase != Phase.IDLE) { toast("Already in a call"); return; }
		if (Relay.state != Relay.S.ONLINE) { toast("Relay not connected"); return; }
		JsonObject o = Relay.msg("call");
		o.addProperty("to", uuid);
		o.addProperty("video", withVideo);
		Relay.send(o);
		begin(Phase.OUTGOING, uuid, name, withVideo, false);
	}

	/** Invite one more person into the running call (group call, voice only). */
	public static void invite(String uuid) {
		if (phase != Phase.ACTIVE) return;
		JsonObject o = Relay.msg("add");
		o.addProperty("to", uuid);
		Relay.send(o);
		toast("Calling…");
	}

	public static void accept() {
		if (phase == Phase.INCOMING) Relay.send(Relay.msg("accept"));
	}

	/** Decline (incoming), cancel (outgoing) or hang up (active). */
	public static void hangup() {
		if (phase == Phase.IDLE) return;
		boolean ringingIn = phase == Phase.INCOMING;
		Relay.send(Relay.msg(ringingIn ? "decline" : "end"));
		finish(ringingIn ? "Declined" : "Call Ended");
	}

	// ---- relay events (main thread) ----

	static void onRelay(JsonObject m) {
		switch (m.get("t").getAsString()) {
			case "incoming": {
				String uuid = m.get("from").getAsString(), name = m.get("name").getAsString();
				boolean v = m.get("video").getAsBoolean();
				if (phase != Phase.IDLE || PhoneConfig.I.dnd) {
					JsonObject d = Relay.msg("decline");
					d.addProperty("reason", "dnd");
					Relay.send(d);
					if (phase == Phase.IDLE) PhoneConfig.I.addRecent(new PhoneConfig.Recent(name, uuid, "missed", System.currentTimeMillis(), 0, v));
					return;
				}
				begin(Phase.INCOMING, uuid, name, v, true);
				if (m.has("group")) toast("Group call");
				break;
			}
			case "group": {
				List<String> l = new ArrayList<String>();
				for (JsonElement e : m.getAsJsonArray("names")) l.add(e.getAsString());
				group = l;
				if (!l.isEmpty()) { video = false; camOn = false; }
				break;
			}
			case "left": toast(m.get("name").getAsString() + " left"); break;
			case "invite_end": toast(m.get("name").getAsString() + ": no answer"); break;
			case "connected":
				if (phase == Phase.IDLE) return;
				phase = Phase.ACTIVE;
				PhoneAudio.start();
				connectedAt = System.currentTimeMillis();
				camOn = video && PhoneConfig.I.videoDefault;
				break;
			case "end": {
				if (phase == Phase.IDLE) return;
				String r = m.has("reason") ? m.get("reason").getAsString() : "";
				String text;
				switch (r) {
					case "offline": text = "Not available"; break;
					case "busy": text = "Busy"; break;
					case "dnd": text = "Do Not Disturb"; break;
					case "declined": text = "Declined"; break;
					case "missed": text = "No Answer"; break;
					default: text = "Call Ended";
				}
				finish(text);
				break;
			}
			default:
		}
	}

	static void onRelayLost() { if (phase != Phase.IDLE) finish("Connection Lost"); }

	/** Binary frames from the peer (relay thread): 1 = Opus (Simple Voice Chat, unsupported here), 2 = pose, 3 = video (JPEG), 4 = voice (mu-law). */
	static void onBinary(byte[] b) {
		if (b.length < 2 || phase != Phase.ACTIVE) return;
		if (b[0] == 4) {
			PhoneAudio.play(b);
		} else if (b[0] == 3) {
			VideoFeed.onFrame(b);
		} else if (b[0] == 2) {
			try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(b, 1, b.length - 1))) {
				float rel = in.readFloat(), pitch = in.readFloat(), health = in.readFloat();
				boolean sneak = (in.readByte() & 1) != 0;
				String[] items = new String[6];
				for (int i = 0; i < 6; i++) items[i] = in.readUTF();
				if (finite(rel) && finite(pitch) && finite(health))
					remote = new Remote(rel, MathHelper.clamp_float(pitch, -90, 90), health, sneak, items, System.currentTimeMillis());
			} catch (Exception ignored) { /* malformed frame from peer: drop it */ }
		}
	}

	private static boolean finite(float f) { return !Float.isNaN(f) && !Float.isInfinite(f); }

	public static boolean sendingAudio() { return phase == Phase.ACTIVE && !muted; }

	// ---- internal ----

	private static void begin(Phase p, String uuid, String name, boolean v, boolean in) {
		phase = p; peerUuid = uuid; peerName = name; video = v; incoming = in;
		group = Collections.emptyList(); muted = false; flip = false; camOn = false; remote = null; ticks = 0;
	}

	private static void finish(String text) {
		boolean was = phase == Phase.ACTIVE;
		String dir = !incoming ? "out" : was ? "in" : "missed";
		int secs = was ? (int) ((System.currentTimeMillis() - connectedAt) / 1000) : 0;
		PhoneConfig.I.addRecent(new PhoneConfig.Recent(peerName, peerUuid, dir, System.currentTimeMillis(), secs, video));
		phase = Phase.IDLE;
		endText = text;
		endedUntil = System.currentTimeMillis() + 2500;
		remote = null;
		PhoneAudio.stop();
		VideoFeed.reset();
	}

	private static void playUi(String sound, float pitch, float volume) {
		Minecraft.getMinecraft().getSoundHandler().playSound(new UiSound(new ResourceLocation(sound), volume, pitch));
	}

	/** Non-positional UI sound with free volume and pitch (the matching PositionedSoundRecord constructor is private in 1.8.9). */
	private static final class UiSound extends PositionedSound {
		UiSound(ResourceLocation rl, float volume, float pitch) {
			super(rl);
			this.volume = volume;
			this.pitch = pitch;
			this.attenuationType = ISound.AttenuationType.NONE;
		}
	}

	static void tick() {
		Minecraft mc = Minecraft.getMinecraft();
		ticks++;
		VideoFeed.tick(ticks);
		if (ticks % 100 == 0) Relay.refreshUsers();
		if (phase == Phase.INCOMING && PhoneConfig.I.ringtoneOn) {
			int t = ticks % 40;
			int rt = MathHelper.clamp_int(PhoneConfig.I.ringtone, 0, 4);
			if (t % 4 == 0 && t / 4 < ARP.length) playUi(RING_SOUNDS[rt], Math.min(2f, RING_PITCH[rt] * ARP[t / 4]), PhoneConfig.I.ringVolume / 100f);
		} else if (phase == Phase.OUTGOING && ticks % 60 == 0) {
			playUi("note.pling", 0.6f, 0.3f);
		} else if (phase == Phase.ACTIVE && camOn && ticks % 2 == 0 && mc.thePlayer != null) {
			Relay.sendBinary(poseFrame(mc.thePlayer));
		}
	}

	public static float relYaw(EntityPlayerSP p) { return MathHelper.wrapAngleTo180_float(p.rotationYawHead - p.renderYawOffset); }

	private static byte[] poseFrame(EntityPlayerSP p) {
		ByteArrayOutputStream bo = new ByteArrayOutputStream(128);
		try (DataOutputStream o = new DataOutputStream(bo)) {
			o.writeByte(2);
			o.writeFloat(relYaw(p));
			o.writeFloat(p.rotationPitch);
			o.writeFloat(p.getHealth());
			o.writeByte(p.isSneaking() ? 1 : 0);
			for (String s : Avatar.itemsOf(p)) o.writeUTF(s);
		} catch (Exception e) { throw new IllegalStateException(e); }
		return bo.toByteArray();
	}

	public static UUID peerId() { return UUID.fromString(peerUuid); }
}
